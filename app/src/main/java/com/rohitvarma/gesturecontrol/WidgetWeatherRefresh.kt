package com.rohitvarma.gesturecontrol

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.content.res.Configuration
import android.os.Handler
import android.os.LocaleList
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.RemoteViews
import android.widget.TextView
import java.io.PrintWriter
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.hypot

internal const val PIXEL_WEATHER_PACKAGE = "com.google.android.apps.weather"

/** One view of a widget, as [findWidgetRefreshButton] needs to see it. */
internal interface WidgetNode {
    val label: String?
    val clickable: Boolean
    val widthDp: Float
    val heightDp: Float
    val children: List<WidgetNode>
}

/**
 * The refresh button inside [root]: the view labelled with one of [labels], or the small clickable
 * view it sits in or holds. Never anything as large as a card: the widget's own click opens its app.
 */
internal fun findWidgetRefreshButton(root: WidgetNode, labels: Set<String>): WidgetNode? {
    fun small(node: WidgetNode) = node.widthDp <= MAX_BUTTON_DP && node.heightDp <= MAX_BUTTON_DP
    fun clickableIn(node: WidgetNode): WidgetNode? =
        if (node.clickable && small(node)) node else node.children.firstNotNullOfOrNull(::clickableIn)
    // The path from the root down to the labelled view, if there is one.
    fun pathTo(node: WidgetNode, path: List<WidgetNode>): List<WidgetNode>? {
        val here = path + node
        if (node.label in labels) return here
        return node.children.firstNotNullOfOrNull { pathTo(it, here) }
    }
    val path = pathTo(root, emptyList()) ?: return null
    if (!small(path.last())) return null
    clickableIn(path.last())?.let { return it }
    return path.asReversed().drop(1).takeWhile(::small).firstOrNull { it.clickable }
}

private const val MAX_BUTTON_DP = 72f

private class ViewWidgetNode(val view: View) : WidgetNode {
    private val density = view.resources.displayMetrics.density
    override val label get() = view.contentDescription?.toString()
    override val clickable get() = view.hasOnClickListeners()
    override val widthDp get() = view.width / density
    override val heightDp get() = view.height / density
    override val children
        get() = (view as? ViewGroup)?.let { group ->
            (0 until group.childCount).map(group::getChildAt)
                .filter { it.visibility == View.VISIBLE }
                .map(::ViewWidgetNode)
        }.orEmpty()
}

/** An update with [next] texts may replace one showing [now]: a forecast, not a spinner on its way to one. */
internal fun keepsWidgetReadable(now: Int, next: Int): Boolean = next > 0 && next * 2 >= now

/**
 * A widget on the panel. While a refresh of ours runs, an update with little to read (Pixel Weather
 * blanks itself to a spinner) is left out, so the last forecast stays until the new one arrives. A
 * tap of his own ends that: the spinner is then his answer.
 */
internal class WidgetPanelHostView(context: Context) : AppWidgetHostView(context) {
    private var holdUntil = 0L
    // Updates in the order they came, so a slow read never puts an older one over a newer one.
    private var arrivals = 0
    private var lastShown = 0
    private val mainHandler = Handler(Looper.getMainLooper())
    private var downX = 0f
    private var downY = 0f

    fun holdLoading() {
        holdUntil = SystemClock.uptimeMillis() + HOLD_MILLIS
    }

    override fun updateAppWidget(remoteViews: RemoteViews?) {
        val arrival = ++arrivals
        if (remoteViews == null || SystemClock.uptimeMillis() >= holdUntil) {
            lastShown = arrival
            super.updateAppWidget(remoteViews)
            return
        }
        val now = texts(this)
        // Read on a copy off screen, off the main thread (as RemoteViews.applyAsync does): up to
        // 24 ms, which a page turn at that moment would show.
        reader.execute {
            val startedAt = SystemClock.elapsedRealtime()
            val next = runCatching { texts(remoteViews.apply(context, this)) }.getOrNull()
            val took = SystemClock.elapsedRealtime() - startedAt
            mainHandler.post {
                // An update that cannot be read goes through as always; so does one his own tap
                // meanwhile asked for. A newer one shown meanwhile stays.
                val shown = next == null || SystemClock.uptimeMillis() >= holdUntil || keepsWidgetReadable(now, next)
                Log.i(
                    WEATHER_TAG,
                    "Widget $appWidgetId update while refreshing: ${if (shown) "shown" else "left out"} " +
                        "(texts $now then $next, read in ${took}ms)",
                )
                if (shown && arrival > lastShown) apply(remoteViews, arrival)
            }
        }
    }

    private fun apply(remoteViews: RemoteViews, arrival: Int) {
        lastShown = arrival
        super.updateAppWidget(remoteViews)
    }

    private fun texts(view: View): Int = when {
        view.visibility != View.VISIBLE -> 0
        view is TextView -> if (view.text.isNotBlank()) 1 else 0
        view is ViewGroup -> (0 until view.childCount).sumOf { texts(view.getChildAt(it)) }
        else -> 0
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
            }
            // A tap, not a page turn passing over it.
            MotionEvent.ACTION_UP -> {
                val slop = ViewConfiguration.get(context).scaledTouchSlop
                if (hypot(event.x - downX, event.y - downY) <= slop) holdUntil = 0L
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private companion object {
        const val HOLD_MILLIS = 10_000L
        val reader: java.util.concurrent.ExecutorService = java.util.concurrent.Executors.newSingleThreadExecutor { work ->
            Thread(work, "widget-reader").apply { isDaemon = true }
        }
    }
}

private const val WEATHER_TAG = "GestureWidgetWeather"

/**
 * Refreshes the Pixel Weather widget as the Widgets panel opens, by pressing its own refresh
 * button (a background broadcast to Pixel Weather; it opens nothing). Pixel Weather takes no update
 * request from another app, and its own schedule is every 45 minutes.
 *
 * Found by its label inside that widget, never by a place on the screen, so a moved or resized
 * widget cannot make it press anything else. Pressed once per opening per widget.
 */
internal class WidgetWeatherRefresh(private val context: Context, private val handler: Handler) {
    // Widgets this opening has still to refresh.
    private val waiting = linkedSetOf<Int>()
    private var opening = 0
    private var lastResult = "never asked"
    @Volatile private var labels: Pair<String, Set<String>>? = null

    /** Starts an opening's refresh of [appWidgetIds]; a page not built yet is pressed once it is ([retry]). */
    fun onOpened(appWidgetIds: List<Int>, viewFor: (Int) -> AppWidgetHostView?) {
        onClosed()
        if (appWidgetIds.isEmpty()) return
        waiting += appWidgetIds
        press(opening, viewFor, TRIES)
    }

    /** Presses whatever this opening has not refreshed yet (its page has just come into view). */
    fun retry(viewFor: (Int) -> AppWidgetHostView?) {
        if (waiting.isNotEmpty()) press(opening, viewFor, TRIES)
    }

    fun onClosed() {
        opening += 1
        waiting.clear()
        handler.removeCallbacksAndMessages(this)
    }

    private fun press(run: Int, viewFor: (Int) -> AppWidgetHostView?, triesLeft: Int) {
        if (run != opening) return
        val key = labelsKey()
        val known = labels?.takeIf { it.first == key }?.second
        if (known == null) {
            loadLabels(key) { press(run, viewFor, triesLeft) }
            return
        }
        waiting.toList().forEach { id ->
            val view = viewFor(id) ?: return@forEach
            val button = findWidgetRefreshButton(ViewWidgetNode(view), known) as? ViewWidgetNode ?: return@forEach
            waiting -= id
            // Without performClick's sound: he has not touched anything.
            (view as? WidgetPanelHostView)?.holdLoading()
            val pressed = runCatching { button.view.callOnClick() }.getOrDefault(false)
            note("widget $id: pressed its refresh button ($pressed)")
        }
        if (waiting.isEmpty()) return
        if (triesLeft > 1) {
            handler.postAtTime({ press(run, viewFor, triesLeft - 1) }, this, SystemClock.uptimeMillis() + RETRY_MILLIS)
        } else {
            note("widgets $waiting: no refresh button found (labels $known), nothing pressed")
        }
    }

    private fun labelsKey(): String {
        val version = runCatching {
            context.packageManager.getPackageInfo(PIXEL_WEATHER_PACKAGE, 0).lastUpdateTime
        }.getOrDefault(0L)
        return "$version/${context.resources.configuration.locales.toLanguageTags()}"
    }

    /**
     * The button's label in the phone's language: Pixel Weather's own string, found by its English
     * text (its resource names are stripped, and ids change with each version).
     */
    private fun loadLabels(key: String, then: () -> Unit) {
        thread(name = "weather-label", isDaemon = true) {
            val startedAt = SystemClock.elapsedRealtime()
            val found = runCatching { readLabels() }.getOrElse { error ->
                Log.w(WEATHER_TAG, "Could not read Pixel Weather's label", error)
                emptySet()
            }
            Log.i(WEATHER_TAG, "Refresh label for $key: $found in ${SystemClock.elapsedRealtime() - startedAt}ms")
            labels = key to (found + ENGLISH_LABEL)
            handler.post(then)
        }
    }

    private fun readLabels(locales: LocaleList = context.resources.configuration.locales): Set<String> {
        val theirs = context.createPackageContext(PIXEL_WEATHER_PACKAGE, 0)
        val english = theirs.createConfigurationContext(
            Configuration(theirs.resources.configuration).apply { setLocale(Locale.ENGLISH) },
        ).resources
        val ours = theirs.createConfigurationContext(
            Configuration(theirs.resources.configuration).apply { setLocales(locales) },
        ).resources
        val found = mutableSetOf<String>()
        for (type in 1..0x3f) {
            val base = 0x7f000000 or (type shl 16)
            val typeName = (0..0xff).firstNotNullOfOrNull { runCatching { english.getResourceTypeName(base + it) }.getOrNull() }
            if (typeName != "string") continue
            // The ids have gaps (stripped strings), so the whole range is read.
            for (entry in 0..0x1fff) {
                val text = runCatching { english.getString(base + entry) }.getOrNull()
                if (text == ENGLISH_LABEL) found += ours.getString(base + entry)
            }
            break
        }
        return found
    }

    private fun note(result: String) {
        lastResult = result
        Log.i(WEATHER_TAG, "Weather refresh: $result")
    }

    /** Test hook: the last result and what the widgets' views are. */
    fun dump(writer: PrintWriter, views: List<AppWidgetHostView>) {
        writer.println("Weather refresh: last=$lastResult waiting=$waiting labels=$labels")
        val inLanguages = listOf("es", "de", "ja", "hi").map { it to runCatching { readLabels(LocaleList.forLanguageTags(it)) }.getOrNull() }
        writer.println("Labels in other languages: $inLanguages")
        fun line(view: View, depth: Int) {
            val node = ViewWidgetNode(view)
            val scroll = (view as? AbsListView)?.let { " first=${it.firstVisiblePosition} of ${it.count}" }.orEmpty()
            writer.println(
                "  ".repeat(depth) + "${view.javaClass.simpleName} ${node.widthDp.toInt()}x${node.heightDp.toInt()}dp " +
                    "label=${node.label} click=${node.clickable}$scroll",
            )
            (view as? ViewGroup)?.let { g -> for (i in 0 until g.childCount) line(g.getChildAt(i), depth + 1) }
        }
        views.forEach { view ->
            writer.println("widget ${view.appWidgetId}")
            line(view, 1)
        }
    }

    private companion object {
        const val ENGLISH_LABEL = "Refresh weather data"
        const val TRIES = 8
        const val RETRY_MILLIS = 200L
    }
}

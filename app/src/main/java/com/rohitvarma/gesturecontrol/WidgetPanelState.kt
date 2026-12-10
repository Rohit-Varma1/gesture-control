package com.rohitvarma.gesturecontrol

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import androidx.core.content.edit

internal const val WIDGET_PANEL_HOST_ID = 0x57494447
internal const val WIDGET_PANEL_FREEFORM_HOST_OPTION =
    "com.rohitvarma.gesturecontrol.option.FREEFORM_WIDGET_HOST"

/**
 * The Widgets panel's card size in dp: the same on every phone and in landscape, made smaller only
 * where the screen has no room. (It used to be a share of the screen, so widgets stretched with it.)
 * On a 411 x 918 dp phone these match the old shares.
 */
internal enum class WidgetPanelSize(
    val preferenceValue: String,
    val displayName: String,
    val widthDp: Int,
    val heightDp: Int,
) {
    COMPACT("compact", "Compact", 344, 292),
    STANDARD("standard", "Standard", 376, 384),
    LARGE("large", "Large", 392, 620);

    companion object {
        fun fromPreference(value: String?): WidgetPanelSize =
            entries.firstOrNull { it.preferenceValue == value } ?: STANDARD
    }
}

internal data class WidgetPanelState(
    val pages: List<List<Int>> = listOf(emptyList()),
    val widgetFrames: Map<Int, WidgetPanelFrame> = emptyMap(),
    val panelSize: WidgetPanelSize = WidgetPanelSize.STANDARD,
    val currentPage: Int = 0,
)

/** Very old panels kept only page 0's widget list: one under the other, full width (dp). */
internal fun legacyWidgetPanelFrames(
    widgetIds: List<Int>,
    pageWidth: Float,
    pageHeight: Float,
): Map<Int, WidgetPanelFrame> {
    if (widgetIds.isEmpty()) return emptyMap()
    val itemHeight = (pageHeight - WIDGET_GAP_DP * (widgetIds.size - 1)) / widgetIds.size
    return widgetIds.mapIndexed { index, appWidgetId ->
        appWidgetId to WidgetPanelFrame(
            x = 0f,
            y = index * (itemHeight + WIDGET_GAP_DP),
            width = pageWidth,
            height = itemHeight,
        ).fitIn(pageWidth, pageHeight)
    }.toMap()
}

/** Moves [appWidgetId] to page [targetPage] (a new page at the end if it is one past the last), at [frame]. */
internal fun WidgetPanelState.withWidgetMovedToPage(
    appWidgetId: Int,
    targetPage: Int,
    frame: WidgetPanelFrame,
): WidgetPanelState {
    val fromPage = pages.indexOfFirst { appWidgetId in it }
    if (fromPage < 0 || targetPage < 0 || targetPage > pages.size || targetPage == fromPage) return this
    val withPage = if (targetPage == pages.size) pages + listOf(emptyList()) else pages
    return copy(
        pages = withPage.mapIndexed { index, ids ->
            when (index) {
                fromPage -> ids - appWidgetId
                targetPage -> ids + appWidgetId
                else -> ids
            }
        },
        widgetFrames = widgetFrames + (appWidgetId to frame),
        currentPage = targetPage,
    )
}

internal fun WidgetPanelState.withoutPage(pageIndex: Int): WidgetPanelState {
    if (pages.size <= 1 || pageIndex !in pages.indices) return this
    val removedIds = pages[pageIndex].toSet()
    val updatedPages = pages.filterIndexed { index, _ -> index != pageIndex }
    val updatedCurrentPage = when {
        currentPage > pageIndex -> currentPage - 1
        currentPage == pageIndex -> pageIndex.coerceAtMost(updatedPages.lastIndex)
        else -> currentPage.coerceAtMost(updatedPages.lastIndex)
    }
    return copy(
        pages = updatedPages,
        widgetFrames = widgetFrames - removedIds,
        currentPage = updatedCurrentPage,
    )
}

/** Puts a removed widget back on [pageIndex] at [position], at its old [frame] (Undo). */
internal fun WidgetPanelState.withWidgetRestored(
    pageIndex: Int,
    position: Int,
    appWidgetId: Int,
    frame: WidgetPanelFrame?,
): WidgetPanelState {
    if (pages.any { appWidgetId in it }) return this
    val page = pageIndex.coerceIn(0, pages.lastIndex)
    return copy(
        pages = pages.mapIndexed { index, ids ->
            if (index == page) {
                ids.toMutableList().apply { add(position.coerceIn(0, size), appWidgetId) }
            } else {
                ids
            }
        },
        widgetFrames = if (frame != null) widgetFrames + (appWidgetId to frame) else widgetFrames,
    )
}

/** Puts a removed page back at [pageIndex] with its widgets and their frames (Undo). */
internal fun WidgetPanelState.withPageRestored(
    pageIndex: Int,
    widgetIds: List<Int>,
    frames: Map<Int, WidgetPanelFrame>,
): WidgetPanelState {
    val restoredIds = widgetIds.filter { id -> pages.none { id in it } }
    val index = pageIndex.coerceIn(0, pages.size)
    return copy(
        pages = pages.toMutableList().apply { add(index, restoredIds) },
        widgetFrames = widgetFrames + frames.filterKeys(restoredIds::contains),
        currentPage = index,
    )
}

internal object WidgetPanelStore {
    private const val PREFERENCES_NAME = "widget_panel_state"
    private const val KEY_PAGE_COUNT = "page_count"
    private const val KEY_PAGE_PREFIX = "page_"
    private const val KEY_WIDGET_FRAME_PREFIX = "widget_frame_"
    // The widget's name, kept so a widget whose app is briefly unavailable can still be named.
    private const val KEY_WIDGET_LABEL_PREFIX = "widget_label_"
    private const val KEY_PANEL_SIZE = "panel_size"
    // Frames are dp since the steady sizes (2026-10-05); before, they were shares of the page.
    private const val KEY_FRAMES_IN_DP = "frames_in_dp"
    private const val KEY_CURRENT_PAGE = "current_page"

    // Keys written by the rejected preset-size prototype. They are scrubbed on the next write.
    private const val KEY_PAGE_LAYOUT_PREFIX = "page_layout_"
    private const val KEY_PAGE_SIZE_PREFIX = "page_size_"
    private const val KEY_WIDGET_LAYOUT_PREFIX = "widget_layout_"

    fun read(context: Context): WidgetPanelState {
        val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        val pageCount = preferences.getInt(KEY_PAGE_COUNT, 1).coerceAtLeast(1)
        val pages = List(pageCount) { index ->
            decodeWidgetIds(preferences.getString(KEY_PAGE_PREFIX + index, null))
        }
        val panelSize = WidgetPanelSize.fromPreference(preferences.getString(KEY_PANEL_SIZE, null))
        val framesInDp = preferences.getBoolean(KEY_FRAMES_IN_DP, false)
        // Only worked out when needed: a missing frame, or frames still stored as shares.
        val pageSize by lazy { widgetPageSizeDp(context, panelSize) }
        val appWidgetManager = AppWidgetManager.getInstance(context)
        val frames = linkedMapOf<Int, WidgetPanelFrame>()
        var migrated = false

        pages.forEachIndexed { pageIndex, widgetIds ->
            val storedFrames = widgetIds.mapNotNull { appWidgetId ->
                WidgetPanelFrame.decode(
                    preferences.getString(KEY_WIDGET_FRAME_PREFIX + appWidgetId, null),
                )?.let { frame ->
                    if (framesInDp) {
                        appWidgetId to frame
                    } else {
                        // A share of the page, as stored before: the same place on this size's page.
                        migrated = true
                        val (pageWidth, pageHeight) = pageSize
                        appWidgetId to WidgetPanelFrame(
                            frame.x * pageWidth,
                            frame.y * pageHeight,
                            frame.width * pageWidth,
                            frame.height * pageHeight,
                        )
                    }
                }
            }.toMap()

            if (storedFrames.isEmpty() && pageIndex == 0 && widgetIds.size > 1) {
                migrated = true
                frames.putAll(legacyWidgetPanelFrames(widgetIds, pageSize.first, pageSize.second))
            } else {
                frames.putAll(storedFrames)
                widgetIds.filterNot(frames::containsKey).forEach { appWidgetId ->
                    val (pageWidth, pageHeight) = pageSize
                    val info = appWidgetManager.getAppWidgetInfo(appWidgetId)
                    val density = context.resources.displayMetrics.density
                    val preferred = preferredWidgetFrame(
                        minWidthDp = (info?.minWidth ?: 0) / density,
                        minHeightDp = (info?.minHeight ?: 0) / density,
                        pageWidth = pageWidth,
                        pageHeight = pageHeight,
                    )
                    frames[appWidgetId] = placeWidgetFrame(
                        widgetIds.mapNotNull(frames::get),
                        preferred,
                        pageWidth,
                        pageHeight,
                    )
                }
            }
        }

        return WidgetPanelState(
            pages = pages,
            widgetFrames = frames,
            panelSize = panelSize,
            currentPage = preferences.getInt(KEY_CURRENT_PAGE, 0)
                .coerceIn(0, pages.lastIndex),
        ).also { state -> if (migrated || !framesInDp) write(context, state) }
    }

    fun addPage(context: Context): WidgetPanelState {
        val state = read(context)
        return state.copy(
            pages = state.pages + listOf(emptyList()),
            currentPage = state.pages.size,
        ).also { write(context, it) }
    }

    fun addWidget(context: Context, pageIndex: Int, appWidgetId: Int): WidgetPanelState {
        val state = read(context)
        val safePageIndex = pageIndex.coerceIn(0, state.pages.lastIndex)
        val currentIds = state.pages[safePageIndex]
        if (appWidgetId in currentIds) return state

        val (pageWidth, pageHeight) = widgetPageSizeDp(context, state.panelSize)
        val info = AppWidgetManager.getInstance(context).getAppWidgetInfo(appWidgetId)
        val density = context.resources.displayMetrics.density
        val frame = placeWidgetFrame(
            existing = currentIds.mapNotNull(state.widgetFrames::get),
            preferred = preferredWidgetFrame(
                minWidthDp = (info?.minWidth ?: 0) / density,
                minHeightDp = (info?.minHeight ?: 0) / density,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
            ),
            pageWidth = pageWidth,
            pageHeight = pageHeight,
        )
        val pages = state.pages.mapIndexed { index, widgetIds ->
            if (index == safePageIndex) widgetIds + appWidgetId else widgetIds
        }
        return state.copy(
            pages = pages,
            widgetFrames = state.widgetFrames + (appWidgetId to frame),
            currentPage = safePageIndex,
        ).also { write(context, it) }
    }

    fun removeWidget(context: Context, appWidgetId: Int): WidgetPanelState {
        val state = read(context)
        return state.copy(
            pages = state.pages.map { widgetIds -> widgetIds - appWidgetId },
            widgetFrames = state.widgetFrames - appWidgetId,
        ).also { write(context, it) }
    }

    fun removePage(context: Context, pageIndex: Int): WidgetPanelState =
        read(context).withoutPage(pageIndex).also { write(context, it) }

    fun savePanelSize(context: Context, panelSize: WidgetPanelSize): WidgetPanelState =
        read(context).copy(panelSize = panelSize).also { write(context, it) }

    /** Saves where the widgets on one page are now (every frame an edit moved). */
    fun saveWidgetFrames(context: Context, frames: Map<Int, WidgetPanelFrame>): WidgetPanelState {
        val state = read(context)
        val stored = frames.filterKeys { id -> state.pages.any { id in it } }
        if (stored.isEmpty()) return state
        return state.copy(widgetFrames = state.widgetFrames + stored).also { write(context, it) }
    }

    /** Applies [change] to the stored state and saves it. */
    fun update(context: Context, change: (WidgetPanelState) -> WidgetPanelState): WidgetPanelState =
        change(read(context)).also { write(context, it) }

    fun label(context: Context, appWidgetId: Int): String? =
        context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .getString(KEY_WIDGET_LABEL_PREFIX + appWidgetId, null)

    fun saveLabel(context: Context, appWidgetId: Int, label: String) {
        val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        if (preferences.getString(KEY_WIDGET_LABEL_PREFIX + appWidgetId, null) == label) return
        preferences.edit { putString(KEY_WIDGET_LABEL_PREFIX + appWidgetId, label) }
    }

    fun saveCurrentPage(context: Context, pageIndex: Int) {
        val state = read(context)
        val safePageIndex = pageIndex.coerceIn(0, state.pages.lastIndex)
        if (safePageIndex != state.currentPage) {
            write(context, state.copy(currentPage = safePageIndex))
        }
    }

    private fun write(context: Context, state: WidgetPanelState) {
        val pages = state.pages.ifEmpty { listOf(emptyList()) }
        val activeWidgetIds = pages.flatten().toSet()
        val preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
        val previousPageCount = preferences.getInt(KEY_PAGE_COUNT, 1).coerceAtLeast(1)
        preferences.edit {
            putInt(KEY_PAGE_COUNT, pages.size)
            putString(KEY_PANEL_SIZE, state.panelSize.preferenceValue)
            putBoolean(KEY_FRAMES_IN_DP, true)
            putInt(KEY_CURRENT_PAGE, state.currentPage.coerceIn(0, pages.lastIndex))
            pages.forEachIndexed { index, widgetIds ->
                putString(KEY_PAGE_PREFIX + index, encodeWidgetIds(widgetIds))
            }
            activeWidgetIds.forEach { appWidgetId ->
                state.widgetFrames[appWidgetId]?.let { frame ->
                    putString(KEY_WIDGET_FRAME_PREFIX + appWidgetId, frame.encode())
                }
            }
            preferences.all.keys
                .filter { key ->
                    key.startsWith(KEY_PAGE_LAYOUT_PREFIX) ||
                        key.startsWith(KEY_PAGE_SIZE_PREFIX) ||
                        key.startsWith(KEY_WIDGET_LAYOUT_PREFIX) ||
                        key.startsWith(KEY_WIDGET_FRAME_PREFIX) &&
                        key.removePrefix(KEY_WIDGET_FRAME_PREFIX).toIntOrNull() !in activeWidgetIds ||
                        key.startsWith(KEY_WIDGET_LABEL_PREFIX) &&
                        key.removePrefix(KEY_WIDGET_LABEL_PREFIX).toIntOrNull() !in activeWidgetIds
                }
                .forEach(::remove)
            for (index in pages.size until previousPageCount) {
                remove(KEY_PAGE_PREFIX + index)
            }
        }
    }
}

internal fun encodeWidgetIds(widgetIds: List<Int>): String =
    widgetIds.distinct().joinToString(",")

internal fun decodeWidgetIds(value: String?): List<Int> = value
    .orEmpty()
    .split(',')
    .mapNotNull { it.trim().toIntOrNull() }
    .filter { it > AppWidgetManager.INVALID_APPWIDGET_ID }
    .distinct()

internal class WidgetPanelAppWidgetHost(
    private val appContext: Context,
    // Android removed a widget for good (its app was uninstalled); runs on a binder thread.
    private val onRemoved: (Int) -> Unit = {},
) : AppWidgetHost(appContext, WIDGET_PANEL_HOST_ID) {
    override fun onCreateView(
        context: Context,
        appWidgetId: Int,
        appWidget: AppWidgetProviderInfo,
    ): AppWidgetHostView = WidgetPanelHostView(context)

    override fun onAppWidgetRemoved(appWidgetId: Int) {
        WidgetPanelStore.removeWidget(context = appContext, appWidgetId = appWidgetId)
        super.onAppWidgetRemoved(appWidgetId)
        onRemoved(appWidgetId)
    }
}

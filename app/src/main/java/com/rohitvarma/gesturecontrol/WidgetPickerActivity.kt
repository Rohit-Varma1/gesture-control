package com.rohitvarma.gesturecontrol

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.FrameLayout
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class WidgetPickerActivity : ComponentActivity() {
    companion object {
        const val EXTRA_PAGE_INDEX = "widget_panel_page_index"
        private const val PREVIEW_CELL_DP = 96f
        private const val REQUEST_BIND_WIDGET = 7101
        private const val REQUEST_CONFIGURE_WIDGET = 7102
        private const val STATE_PENDING_WIDGET_ID = "pending_widget_id"
        private const val STATE_PENDING_PAGE_INDEX = "pending_page_index"
    }

    private lateinit var appWidgetManager: AppWidgetManager
    private lateinit var appWidgetHost: WidgetPanelAppWidgetHost
    private var targetPageIndex = 0
    private var pendingAppWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
    private var reopenBroadcastSent = false
    // Left for another app (Home, a notification) rather than closed: the panel stays closed.
    private var leftWithoutChoosing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        appWidgetManager = AppWidgetManager.getInstance(this)
        appWidgetHost = WidgetPanelAppWidgetHost(this)
        targetPageIndex = savedInstanceState?.getInt(STATE_PENDING_PAGE_INDEX)
            ?: intent.getIntExtra(EXTRA_PAGE_INDEX, 0)
        pendingAppWidgetId = savedInstanceState?.getInt(
            STATE_PENDING_WIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        enableEdgeToEdge()
        setContent {
            GestureControlTheme {
                WidgetPickerScreen(
                    loadWidgets = ::loadWidgetChoices,
                    onWidgetSelected = ::beginWidgetBinding,
                    onBack = ::finish,
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(STATE_PENDING_WIDGET_ID, pendingAppWidgetId)
        outState.putInt(STATE_PENDING_PAGE_INDEX, targetPageIndex)
        super.onSaveInstanceState(outState)
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val returnedId = data?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            pendingAppWidgetId,
        ) ?: pendingAppWidgetId
        if (returnedId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            pendingAppWidgetId = returnedId
        }
        when (requestCode) {
            REQUEST_BIND_WIDGET -> {
                if (resultCode == Activity.RESULT_OK) {
                    configureOrCompleteWidget()
                } else {
                    cancelPendingWidget()
                }
            }
            REQUEST_CONFIGURE_WIDGET -> {
                if (resultCode == Activity.RESULT_OK) {
                    completePendingWidget()
                } else {
                    cancelPendingWidget()
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Gone for good once something else is in front, so a stale picker never lingers to
        // reopen the panel later. Waiting on Android's bind screen or the widget's own setup
        // (a widget is pending then) is not leaving.
        if (!isChangingConfigurations && !isFinishing &&
            pendingAppWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID
        ) {
            leftWithoutChoosing = true
            finish()
        }
    }

    override fun onDestroy() {
        // Closed (Back, a widget added or cancelled): the panel comes back where it was.
        if (isFinishing && !leftWithoutChoosing) reopenWidgetPanel()
        super.onDestroy()
    }

    private fun beginWidgetBinding(choice: WidgetChoice) {
        if (pendingAppWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) return
        pendingAppWidgetId = appWidgetHost.allocateAppWidgetId()
        val options = widgetOptions(targetPageIndex)
        val bound = runCatching {
            appWidgetManager.bindAppWidgetIdIfAllowed(
                pendingAppWidgetId,
                choice.providerInfo.profile,
                choice.providerInfo.provider,
                options,
            )
        }.getOrDefault(false)
        if (bound) {
            configureOrCompleteWidget()
        } else {
            @Suppress("DEPRECATION")
            startActivityForResult(
                Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingAppWidgetId)
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, choice.providerInfo.provider)
                    putExtra(
                        AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE,
                        choice.providerInfo.profile,
                    )
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_OPTIONS, options)
                },
                REQUEST_BIND_WIDGET,
            )
        }
    }

    private fun configureOrCompleteWidget() {
        val providerInfo = appWidgetManager.getAppWidgetInfo(pendingAppWidgetId)
        if (providerInfo == null) {
            cancelPendingWidget()
            return
        }
        if (providerInfo.configure == null) {
            completePendingWidget()
            return
        }
        val launched = runCatching {
            appWidgetHost.startAppWidgetConfigureActivityForResult(
                this,
                pendingAppWidgetId,
                0,
                REQUEST_CONFIGURE_WIDGET,
                widgetOptions(targetPageIndex),
            )
        }.isSuccess
        if (!launched) completePendingWidget()
    }

    private fun completePendingWidget() {
        val appWidgetId = pendingAppWidgetId
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return
        WidgetPanelStore.addWidget(this, targetPageIndex, appWidgetId)
        pendingAppWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        reopenWidgetPanel()
        finish()
    }

    private fun cancelPendingWidget() {
        val appWidgetId = pendingAppWidgetId
        pendingAppWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            runCatching { appWidgetHost.deleteAppWidgetId(appWidgetId) }
        }
        finish()
    }

    private fun reopenWidgetPanel() {
        if (reopenBroadcastSent) return
        reopenBroadcastSent = true
        sendBroadcast(
            Intent(GestureOverlayService.ACTION_QUICK_CONTROL_COMMAND)
                .setPackage(packageName)
                .putExtra(
                    GestureOverlayService.EXTRA_QUICK_CONTROL_COMMAND,
                    GestureOverlayService.COMMAND_SHOW_WIDGET_PANEL,
                ),
        )
    }

    private fun widgetOptions(pageIndex: Int): Bundle {
        val state = WidgetPanelStore.read(this)
        val size = state.panelSize
        val bounds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds
        } else {
            @Suppress("DEPRECATION")
            android.graphics.Rect(
                0,
                0,
                resources.displayMetrics.widthPixels,
                resources.displayMetrics.heightPixels,
            )
        }
        val density = resources.displayMetrics.density
        // A first guess; the panel reports the widget's real size once it is laid out.
        val cardWidthDp = minOf(size.widthDp.toFloat(), bounds.width() / density - 34f)
        val cardHeightDp = minOf(size.heightDp.toFloat(), bounds.height() / density - 160f)
        val widthDp = (cardWidthDp - 22f).coerceAtLeast(1f)
        val existingCount = state.pages.getOrNull(pageIndex)?.size ?: 0
        val heightDp = (cardHeightDp / (existingCount + 1) - 52f).coerceAtLeast(1f)
        return Bundle().apply {
            putBoolean(WIDGET_PANEL_FREEFORM_HOST_OPTION, true)
            putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, widthDp.roundToInt())
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, widthDp.roundToInt())
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, heightDp.roundToInt())
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, heightDp.roundToInt())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                putParcelableArrayList(
                    AppWidgetManager.OPTION_APPWIDGET_SIZES,
                    arrayListOf(SizeF(widthDp, heightDp)),
                )
            }
        }
    }

    private fun loadWidgetChoices(): List<WidgetChoice> {
        val densityDpi = resources.displayMetrics.densityDpi
        val maxPreviewWidth = dp(220)
        val maxPreviewHeight = dp(120)
        return appWidgetManager.installedProviders
            .asSequence()
            .filter {
                it.widgetCategory == 0 ||
                    it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0
            }
            .mapNotNull { providerInfo ->
                runCatching {
                    @Suppress("DEPRECATION")
                    val applicationInfo = packageManager.getApplicationInfo(
                        providerInfo.provider.packageName,
                        0,
                    )
                    val appLabel = applicationInfo.loadLabel(packageManager)
                        .toString()
                        .ifBlank { providerInfo.provider.packageName }
                    val widgetLabel = providerInfo.loadLabel(packageManager)
                        .ifBlank { appLabel }
                    val previewViews = livePreview(providerInfo)
                    // An image only when there is no live preview; the app's icon last of all.
                    val previewDrawable = if (previewViews == null) {
                        providerInfo.loadPreviewImage(this, densityDpi)
                            ?: providerInfo.loadIcon(this, densityDpi)
                    } else {
                        null
                    }
                    WidgetChoice(
                        providerInfo = providerInfo,
                        appLabel = appLabel,
                        widgetLabel = widgetLabel,
                        preview = previewDrawable?.toConstrainedBitmap(
                            maxPreviewWidth,
                            maxPreviewHeight,
                        ),
                        previewViews = previewViews,
                        previewSize = previewSizePx(providerInfo),
                    )
                }.getOrNull()
            }
            .sortedWith(compareBy({ it.appLabel.lowercase() }, { it.widgetLabel.lowercase() }))
            .toList()
    }

    /**
     * The widget as it really looks: the preview Android generated from the widget itself
     * (Android 15+), else the layout the app ships for its preview (Android 12+). Null when the
     * app has neither, and the picker shows its preview image or icon instead.
     */
    private fun livePreview(info: AppWidgetProviderInfo): RemoteViews? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM &&
            info.generatedPreviewCategories and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0
        ) {
            runCatching {
                appWidgetManager.getWidgetPreview(
                    info.provider,
                    info.profile,
                    AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                )
            }.getOrNull()?.let { return it }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.previewLayout != 0) {
            return RemoteViews(info.provider.packageName, info.previewLayout)
        }
        return null
    }

    /** The size a live preview is laid out at before it is scaled into its card: about home-screen size. */
    private fun previewSizePx(info: AppWidgetProviderInfo): Pair<Int, Int> {
        val cell = PREVIEW_CELL_DP * resources.displayMetrics.density
        val width = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.targetCellWidth > 0) {
            info.targetCellWidth * cell
        } else {
            info.minWidth.toFloat()
        }
        val height = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && info.targetCellHeight > 0) {
            info.targetCellHeight * cell
        } else {
            info.minHeight.toFloat()
        }
        return width.roundToInt().coerceIn(dp(120), dp(420)) to height.roundToInt().coerceIn(dp(80), dp(420))
    }

    private fun Drawable.toConstrainedBitmap(maxWidth: Int, maxHeight: Int): ImageBitmap {
        val sourceWidth = intrinsicWidth.coerceAtLeast(1)
        val sourceHeight = intrinsicHeight.coerceAtLeast(1)
        val scale = minOf(
            maxWidth.toFloat() / sourceWidth,
            maxHeight.toFloat() / sourceHeight,
            1f,
        )
        return toBitmap(
            width = (sourceWidth * scale).roundToInt().coerceAtLeast(1),
            height = (sourceHeight * scale).roundToInt().coerceAtLeast(1),
        ).asImageBitmap()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}

private data class WidgetChoice(
    val providerInfo: AppWidgetProviderInfo,
    val appLabel: String,
    val widgetLabel: String,
    val preview: ImageBitmap?,
    // The live widget preview, laid out at [previewSize] (px) and scaled to fit its card.
    val previewViews: RemoteViews? = null,
    val previewSize: Pair<Int, Int> = 0 to 0,
)

@Composable
private fun WidgetPickerScreen(
    loadWidgets: () -> List<WidgetChoice>,
    onWidgetSelected: (WidgetChoice) -> Unit,
    onBack: () -> Unit,
) {
    var widgets by remember { mutableStateOf<List<WidgetChoice>?>(null) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        widgets = withContext(Dispatchers.Default) { loadWidgets() }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 42.dp, start = 12.dp, end = 16.dp, bottom = 10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                    Column {
                        Text(
                            "Add widget",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Choose a live widget for this page",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp,
                        )
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    singleLine = true,
                    shape = RoundedCornerShape(22.dp),
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                    },
                    placeholder = { Text("Search widgets") },
                )
            }
        },
    ) { contentPadding ->
        val loadedWidgets = widgets
        when {
            loadedWidgets == null -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(contentPadding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
            loadedWidgets.isEmpty() -> EmptyWidgetPicker(
                text = "No widgets are available on this device",
                modifier = Modifier.padding(contentPadding),
            )
            else -> {
                val filteredWidgets = loadedWidgets.filter { choice ->
                    query.isBlank() ||
                        choice.appLabel.contains(query, ignoreCase = true) ||
                        choice.widgetLabel.contains(query, ignoreCase = true)
                }
                if (filteredWidgets.isEmpty()) {
                    EmptyWidgetPicker(
                        text = "No widgets match “$query”",
                        modifier = Modifier.padding(contentPadding),
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 156.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(contentPadding),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(
                            items = filteredWidgets,
                            key = {
                                "${it.providerInfo.profile.hashCode()}:" +
                                    it.providerInfo.provider.flattenToShortString()
                            },
                        ) { choice ->
                            WidgetChoiceCard(choice = choice) {
                                onWidgetSelected(choice)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetChoiceCard(
    choice: WidgetChoice,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(190.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .border(
                1.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                RoundedCornerShape(24.dp),
            )
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = "Add ${choice.widgetLabel} from ${choice.appLabel}"
            }
            .padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(116.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (choice.previewViews != null) {
                LivePreview(choice.previewViews, choice.previewSize) {
                    Icon(
                        Icons.Rounded.Widgets,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(44.dp),
                    )
                }
            } else if (choice.preview != null) {
                Image(
                    bitmap = choice.preview,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(8.dp),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Icon(
                    Icons.Rounded.Widgets,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(44.dp),
                )
            }
        }
        Column {
            Text(
                choice.widgetLabel,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                choice.appLabel,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun EmptyWidgetPicker(
    text: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                Icons.Rounded.Widgets,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp),
            )
            Text(
                text,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 28.dp),
            )
        }
    }
}

/** A widget's live preview, inflated from its RemoteViews and scaled down into the card. */
@Composable
private fun LivePreview(
    views: RemoteViews,
    size: Pair<Int, Int>,
    fallback: @Composable () -> Unit,
) {
    var failed by remember(views) { mutableStateOf(false) }
    if (failed) {
        fallback()
        return
    }
    AndroidView(
        factory = { context ->
            ScaledPreviewFrame(context, size.first, size.second).also { frame ->
                runCatching { views.apply(context, frame) }
                    .onSuccess(frame::addView)
                    .onFailure { failed = true }
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .padding(8.dp),
    )
}

/** Lays its one child out at the widget's own size, centred, and scales it to fit. */
private class ScaledPreviewFrame(
    context: android.content.Context,
    private val contentWidth: Int,
    private val contentHeight: Int,
) : FrameLayout(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
        getChildAt(0)?.measure(
            MeasureSpec.makeMeasureSpec(contentWidth.coerceAtLeast(1), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(contentHeight.coerceAtLeast(1), MeasureSpec.EXACTLY),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val child = getChildAt(0) ?: return
        val width = right - left
        val height = bottom - top
        val childLeft = (width - contentWidth) / 2
        val childTop = (height - contentHeight) / 2
        child.layout(childLeft, childTop, childLeft + contentWidth, childTop + contentHeight)
        val scale = minOf(width / contentWidth.toFloat(), height / contentHeight.toFloat(), 1f)
        child.pivotX = contentWidth / 2f
        child.pivotY = contentHeight / 2f
        child.scaleX = scale
        child.scaleY = scale
    }
}

package com.rohitvarma.gesturecontrol

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.RectF
import android.graphics.Region
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.util.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Trims a long screenshot before it is kept. The whole picture is fitted to the screen with a
 * handle at its top and bottom; what is cut away is dimmed, and while a handle moves, a strip
 * across the screen shows the real rows at the cut, away from the finger. Save keeps the trimmed
 * picture where screenshots go (Back does the same, so nothing is lost by a slip), Share saves
 * and shares it, Discard throws it away. It lives in an overlay window over the capture's ribbon
 * ([LongScreenshotController]), not an activity: opening an activity from the service played
 * Android's task animation, which showed the app sliding over the ribbon for a few frames.
 */
internal object LongScreenshotEditor {
    /**
     * [pose] is where the capture's ribbon had the picture; the editor starts there and glides
     * into place. [onShown] runs once the picture is drawn there (the ribbon may then go), and
     * [onClose] when it is saved, shared or thrown away. Each change of [back] is a Back press.
     */
    @Composable
    fun Editor(
        file: File,
        info: LongScreenshotRaw.Info,
        pose: LongScreenshotRibbon.Pose?,
        /** Where the bottom handle starts: the row Stop cut at, or the picture's end. */
        initialBottomRow: Int,
        back: Int,
        onShown: () -> Unit,
        onClose: () -> Unit,
        /** Opened from the screenshot card: the dark ground fades in (nothing dark is under it) and it is a plain screenshot. */
        fromCard: Boolean = false,
    ) {
        val context = LocalContext.current
        val onDone = onClose
        val scope = rememberCoroutineScope()
        var preview by remember { mutableStateOf<ImageBitmap?>(null) }
        var top by remember { mutableFloatStateOf(0f) }
        var bottom by remember { mutableFloatStateOf((initialBottomRow.toFloat() / info.height).coerceIn(0.05f, 1f)) }
        var dragging by remember { mutableStateOf<Boolean?>(null) } // true top, false bottom
        // The side cuts, as fractions of the width; and which is moving (true left, false right).
        var leftCut by remember { mutableFloatStateOf(0f) }
        var rightCut by remember { mutableFloatStateOf(1f) }
        var sideDragging by remember { mutableStateOf<Boolean?>(null) }
        var busy by remember { mutableStateOf(false) }

        // Marking up. null is Crop: one finger moves the handles or the picture, as before.
        var tool by remember { mutableStateOf<MarkTool?>(null) }
        var markColour by remember { mutableStateOf(MARK_COLOURS[0]) }
        var markerColour by remember { mutableStateOf(MARK_COLOURS[1]) }
        var markSize by remember { mutableStateOf(MarkSize.MEDIUM) }
        // Every state of the marks, for Undo and Redo; [at] is the one shown.
        var history by remember { mutableStateOf(listOf<List<Mark>>(emptyList())) }
        var at by remember { mutableStateOf(0) }
        // Read where it is used: the touch handler outlives compositions, so a copy kept here goes stale.
        val marks = history[at]
        fun commit(next: List<Mark>) {
            history = history.take(at + 1) + listOf(next)
            at = history.size - 1
        }
        var nextId by remember { mutableStateOf(1L) }
        fun newId(): Long = nextId.also { nextId++ }
        // The mark being drawn, and a tick to redraw as it grows.
        var draft by remember { mutableStateOf<Mark?>(null) }
        // Each Hide's blocks, read from the picture's rows, kept per place (a moved Hide reads again).
        val hiddenPictures = remember { mutableStateMapOf<String, Bitmap>() }
        fun hideKey(mark: Mark.Hide) = "${mark.id}:${mark.rect.left.roundToInt()}:${mark.rect.top.roundToInt()}:" +
            "${mark.rect.right.roundToInt()}:${mark.rect.bottom.roundToInt()}"
        LaunchedEffect(marks) {
            for (mark in marks) {
                if (mark !is Mark.Hide || hiddenPictures.containsKey(hideKey(mark))) continue
                val small = withContext(Dispatchers.IO) {
                    runCatching {
                        val first = mark.rect.top.roundToInt().coerceIn(0, info.height - 1)
                        val count = (mark.rect.bottom.roundToInt() - first).coerceAtLeast(1)
                        val rows = LongScreenshotRaw.rows(file, info, first, count)
                        MarkPainter.pixelate(rows, RectF(mark.rect).apply { offset(0f, -first.toFloat()) }, info.width)
                            .also { if (it !== rows) rows.recycle() }
                    }.onFailure { Log.w(TAG, "Could not read rows to hide", it) }.getOrNull()
                } ?: continue
                hiddenPictures[hideKey(mark)] = small
            }
            // Places no Hide is at any more (moved or undone past) are dropped.
            val wanted = history.flatten().filterIsInstance<Mark.Hide>().map { hideKey(it) }.toSet()
            hiddenPictures.keys.filterNot { it in wanted }.forEach { hiddenPictures.remove(it) }
        }
        // The mark picked up (grab dots and a delete button), and its new shape while a finger moves it.
        var selectedId by remember { mutableStateOf<Long?>(null) }
        var live by remember { mutableStateOf<Mark?>(null) }
        // Where the finger is while drawing or moving something (the magnifier shows it), in the picture's area.
        var lens by remember { mutableStateOf<Offset?>(null) }
        // Full-size rows around the finger for the magnifier, when the picture on screen is shrunk.
        var lensRows by remember { mutableStateOf<Sharp?>(null) }
        // A text mark being typed: where it is, its colour and size; its words are [editText].
        var editing by remember { mutableStateOf<Mark.Text?>(null) }
        var editText by remember { mutableStateOf(TextFieldValue("")) }
        // How far the picture is lifted while typing, so the words stay above the keyboard.
        val lift = remember { Animatable(0f) }
        fun commitText() {
            val edit = editing ?: return
            editing = null
            val words = editText.text.trimEnd()
            val index = history[at].indexOfFirst { it.id == edit.id }
            val rest = history[at].filterNot { it.id == edit.id }.toMutableList()
            if (words.isNotBlank()) {
                val done = Mark.Text(edit.id, edit.x, edit.y, words, edit.colour, edit.size)
                rest.add(if (index >= 0) index.coerceAtMost(rest.size) else rest.size, done)
            }
            val unchanged = index >= 0 && (history[at][index] as? Mark.Text)?.let {
                it.text == words && it.colour == edit.colour && it.size == edit.size
            } == true
            if (!unchanged && !(index < 0 && words.isBlank())) commit(rest)
            scope.launch { lift.animateTo(0f, tween(220, easing = FastOutSlowInEasing)) }
        }
        fun chooseTool(next: MarkTool?) {
            commitText()
            selectedId = null
            tool = next
        }
        // The rows the ribbon showed, sharp, for the first frames; and how far the glide has got.
        var band by remember { mutableStateOf<ImageBitmap?>(null) }
        val intro = remember { Animatable(if (pose == null) 1f else 0f) }
        var origin by remember { mutableStateOf(Offset.Zero) }
        // Until its picture is ready the editor draws nothing, so the ribbon below shows through.
        var ready by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            preview = withContext(Dispatchers.IO) { LongScreenshotRaw.preview(file, info, PREVIEW_ROWS).asImageBitmap() }
            if (pose != null) {
                band = withContext(Dispatchers.IO) {
                    runCatching {
                        val rows = LongScreenshotRaw.rows(file, info, pose.firstRow, pose.lastRow - pose.firstRow)
                        val width = (info.width * pose.scale).roundToInt().coerceAtLeast(1)
                        val small = Bitmap.createScaledBitmap(rows, width, (rows.height * pose.scale).roundToInt().coerceAtLeast(1), true)
                        if (small !== rows) rows.recycle()
                        small.asImageBitmap()
                    }.getOrNull()
                }
            }
            ready = true
            // Two frames with the picture where the ribbon has it, then the ribbon may go.
            withFrameNanos { }
            withFrameNanos { }
            onShown()
            if (pose != null) {
                delay(INTRO_HOLD_MILLIS)
                intro.animateTo(1f, tween(INTRO_MILLIS, easing = FastOutSlowInEasing))
            }
        }

        fun finishWith(share: Boolean) {
            if (busy) return
            commitText()
            busy = true
            val from = (top * info.height).roundToInt()
            val to = (bottom * info.height).roundToInt()
            val fromX = (leftCut * info.width).roundToInt()
            val toX = (rightCut * info.width).roundToInt()
            val kept = history[at]
            scope.launch {
                val uri = withContext(Dispatchers.IO) {
                    runCatching {
                        LongScreenshotRaw.save(context, file, info, from, to, fromX, toX, kept, suffix = if (fromCard) "" else "_long")
                    }
                        .onFailure { Log.w(TAG, "Could not save", it) }.getOrNull()
                }
                if (uri == null) {
                    Toast.makeText(context, "Could not save the long screenshot", Toast.LENGTH_SHORT).show()
                    busy = false
                    return@launch
                }
                file.delete()
                if (share) {
                    val send = Intent(Intent.ACTION_SEND).setType("image/png")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching {
                        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                } else {
                    Toast.makeText(context, "Saved to Screenshots", Toast.LENGTH_SHORT).show()
                }
                onDone()
            }
        }

        // Back while typing puts the words down; otherwise it saves, as before.
        LaunchedEffect(back) {
            if (back <= 0) return@LaunchedEffect
            if (editing != null) commitText() else finishWith(share = false)
        }

        // The keyboard lies under this window (an accessibility overlay is above it). While it is
        // up, this window draws nothing over it and takes no touches there (Android 14+), so the
        // keys show through and reach the keyboard; nothing is laid out again.
        val density = LocalDensity.current
        val imeBottom = WindowInsets.ime.getBottom(density)
        val typing = editing != null && imeBottom > 0
        var windowHeight by remember { mutableStateOf(0) }
        val keyboardTop = if (typing) (windowHeight - imeBottom).toFloat() else Float.MAX_VALUE
        val view = LocalView.current
        SideEffect {
            if (Build.VERSION.SDK_INT >= 34) {
                runCatching {
                    view.rootSurfaceControl?.setTouchableRegion(
                        if (typing && windowHeight > 0) Region(0, 0, view.rootView.width, (windowHeight - imeBottom).coerceAtLeast(0)) else null,
                    )
                }
            }
        }

        Column(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { windowHeight = it.size.height }
                .drawBehind {
                    if (ready) {
                        val h = minOf(size.height, keyboardTop)
                        drawRect(EDITOR_BACKGROUND.copy(alpha = if (fromCard) intro.value else 1f), size = Size(size.width, h))
                    }
                }
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = intro.value }
                    .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(if (fromCard) "Screenshot" else "Long screenshot", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    val rows = ((bottom - top) * info.height).roundToInt()
                    val cols = ((rightCut - leftCut) * info.width).roundToInt()
                    Text(
                        "${"%,d".format(cols)} × ${"%,d".format(rows)} px" +
                            if (rows < info.height || cols < info.width) "  ·  trimmed" else "",
                        fontSize = 13.sp,
                        color = Color.White.copy(alpha = 0.6f),
                    )
                }
            }
            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                val density = LocalDensity.current
                val areaW = with(density) { maxWidth.toPx() }
                val areaFullH = with(density) { maxHeight.toPx() }
                val areaH = areaFullH - with(density) { 24.dp.toPx() }
                // Fitted to the height, but never wider than the screen.
                val scale = minOf(areaH / info.height, (areaW - with(density) { 48.dp.toPx() }) / info.width)
                val left = (areaW - info.width * scale) / 2
                val topEdge = (areaFullH - info.height * scale) / 2
                // Up to two and a half times the screen's width: small text read comfortably.
                val maxScale = maxOf(scale * 1.5f, areaW / info.width * 2.5f)
                val grab = with(density) { 30.dp.toPx() }
                // The camera: the picture's scale and where its top left is. It starts fitted.
                var viewScale by remember(scale) { mutableFloatStateOf(scale) }
                var viewLeft by remember(scale) { mutableFloatStateOf(left) }
                var viewTop by remember(scale) { mutableFloatStateOf(topEdge) }
                val margin = with(density) { 24.dp.toPx() }

                fun clampView() {
                    // Fully out, the whole picture sits still where it was fitted.
                    if (viewScale <= scale * 1.001f) {
                        viewScale = scale
                        viewLeft = left
                        viewTop = topEdge
                        return
                    }
                    val w = info.width * viewScale
                    val h = info.height * viewScale
                    viewLeft = if (w <= areaW) (areaW - w) / 2 else viewLeft.coerceIn(areaW - w, 0f)
                    viewTop = if (h <= areaFullH - margin * 2) (areaFullH - h) / 2 else viewTop.coerceIn(areaFullH - margin - h, margin)
                }

                fun zoomAbout(focus: Offset, newScale: Float, pan: Offset = Offset.Zero) {
                    val target = newScale.coerceIn(scale, maxScale)
                    val pictureX = (focus.x - viewLeft) / viewScale
                    val pictureY = (focus.y - viewTop) / viewScale
                    viewScale = target
                    viewLeft = focus.x - pictureX * target + pan.x
                    viewTop = focus.y - pictureY * target + pan.y
                    clampView()
                }

                /** Glides the camera to a scale around a point (double tap), or back to fitted. */
                fun glideTo(focus: Offset?, newScale: Float) {
                    val fromS = viewScale
                    val fromL = viewLeft
                    val fromT = viewTop
                    val toS = newScale.coerceIn(scale, maxScale)
                    val (toL, toT) = if (focus == null) {
                        left to topEdge
                    } else {
                        val px = (focus.x - fromL) / fromS
                        val py = (focus.y - fromT) / fromS
                        // The tapped row stays under the finger; the picture spans the width.
                        val w = info.width * toS
                        val l = if (w <= areaW) (areaW - w) / 2 else (focus.x - px * toS).coerceIn(areaW - w, 0f)
                        l to (focus.y - py * toS)
                    }
                    scope.launch {
                        animate(0f, 1f, animationSpec = tween(320, easing = FastOutSlowInEasing)) { t, _ ->
                            viewScale = lerp(fromS, toS, t)
                            viewLeft = lerp(fromL, toL, t)
                            viewTop = lerp(fromT, toT, t)
                        }
                        clampView()
                    }
                }

                // Sharp rows for what is on screen once the camera rests closer than the preview's detail.
                var sharp by remember { mutableStateOf<Sharp?>(null) }
                val previewDetail = (preview?.height ?: PREVIEW_ROWS).toFloat() / info.height
                LaunchedEffect((viewScale * 200).roundToInt(), (viewTop / 40).roundToInt(), (viewLeft / 40).roundToInt()) {
                    if (viewScale <= previewDetail * 1.25f) {
                        sharp = null
                        return@LaunchedEffect
                    }
                    delay(SHARP_SETTLE_MILLIS)
                    val first = ((0f - viewTop) / viewScale).toInt().coerceIn(0, info.height - 1)
                    val last = ((areaFullH - viewTop) / viewScale).toInt().coerceIn(first + 1, info.height)
                    val count = (last - first).coerceAtMost(SHARP_MAX_ROWS)
                    val drawnScale = viewScale
                    val loaded = withContext(Dispatchers.IO) {
                        runCatching {
                            val rows = LongScreenshotRaw.rows(file, info, first, count)
                            val width = (info.width * minOf(1f, drawnScale)).roundToInt().coerceAtLeast(1)
                            val fitted = if (width == rows.width) rows else Bitmap.createScaledBitmap(rows, width, (rows.height * width / rows.width.toFloat()).roundToInt().coerceAtLeast(1), true).also { rows.recycle() }
                            Sharp(first, first + count, fitted.asImageBitmap())
                        }.getOrNull()
                    }
                    sharp = loaded
                }

                var lastTapAt by remember { mutableStateOf(0L) }
                var lastTapAt2 by remember { mutableStateOf(Offset.Zero) }
                // Where a picked-up mark's grab dots and delete button sit on screen.
                fun toScreen(x: Float, y: Float) = Offset(viewLeft + x * viewScale, viewTop + lift.value + y * viewScale)
                fun deleteSpot(mark: Mark): Offset {
                    val b = MarkEdits.bounds(mark)
                    val gap = with(density) { 18.dp.toPx() }
                    val corner = toScreen(b.right, b.top)
                    return Offset(
                        (corner.x + gap).coerceIn(gap, areaW - gap),
                        (corner.y - gap).coerceIn(gap, areaFullH - gap),
                    )
                }
                fun DrawScope.drawPicture(contentOnly: Boolean = false) {
                    val p = intro.value
                    // From where the ribbon had the picture (screen pixels) to where the camera has it.
                    val from = pose
                    val drawScale = if (from == null || p >= 1f) viewScale else lerp(from.scale, viewScale, p)
                    val drawLeft = if (from == null || p >= 1f) viewLeft else lerp(from.left - origin.x, viewLeft, p)
                    val drawTop = (if (from == null || p >= 1f) viewTop else lerp(from.rowZeroTop - origin.y, viewTop, p)) + lift.value
                    val rect = androidx.compose.ui.geometry.Rect(drawLeft, drawTop, drawLeft + info.width * drawScale, drawTop + info.height * drawScale)
                    val startRadius = if (from != null && from.radius >= 0f) from.radius else with(density) { 18.dp.toPx() }
                    val radius = lerp(startRadius, with(density) { 6.dp.toPx() }, p)
                    // Only the rows the ribbon or the card showed, opening out to the whole picture.
                    val shown = if (from == null || p >= 1f) rect else androidx.compose.ui.geometry.Rect(
                        rect.left,
                        rect.top + from.firstRow * drawScale * (1f - p),
                        rect.right,
                        rect.top + lerp(from.lastRow.toFloat(), info.height.toFloat(), p) * drawScale,
                    )
                    if (!contentOnly) for (i in 1..6) {
                        val spread = with(density) { (i * 3).dp.toPx() }
                        drawRoundRect(
                            Color.Black.copy(alpha = 14f / 255f),
                            Offset(shown.left - spread, shown.top - spread / 2),
                            Size(shown.width + spread * 2, shown.height + spread * 2),
                            androidx.compose.ui.geometry.CornerRadius(radius + spread),
                        )
                    }
                    clipPath(Path().apply { addRoundRect(RoundRect(shown, androidx.compose.ui.geometry.CornerRadius(radius))) }) {
                        preview?.let { image ->
                            drawImage(
                                image,
                                dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
                                dstSize = IntSize(rect.width.roundToInt().coerceAtLeast(1), rect.height.roundToInt().coerceAtLeast(1)),
                                filterQuality = FilterQuality.Medium,
                            )
                        }
                        sharp?.let { detail ->
                            if (p >= 1f) {
                                drawImage(
                                    detail.image,
                                    dstOffset = IntOffset(rect.left.roundToInt(), (rect.top + detail.first * drawScale).roundToInt()),
                                    dstSize = IntSize(rect.width.roundToInt().coerceAtLeast(1), ((detail.last - detail.first) * drawScale).roundToInt().coerceAtLeast(1)),
                                    filterQuality = FilterQuality.Medium,
                                )
                            }
                        }
                        val near = lensRows
                        if (contentOnly && near != null) {
                            drawImage(
                                near.image,
                                dstOffset = IntOffset(rect.left.roundToInt(), (rect.top + near.first * drawScale).roundToInt()),
                                dstSize = IntSize(rect.width.roundToInt().coerceAtLeast(1), ((near.last - near.first) * drawScale).roundToInt().coerceAtLeast(1)),
                                filterQuality = FilterQuality.High,
                            )
                        }
                        val ribbonBand = band
                        if (from != null && ribbonBand != null && p < 1f) {
                            val bandTop = rect.top + from.firstRow * drawScale
                            drawImage(
                                ribbonBand,
                                dstOffset = IntOffset(rect.left.roundToInt(), bandTop.roundToInt()),
                                dstSize = IntSize(rect.width.roundToInt().coerceAtLeast(1), ((from.lastRow - from.firstRow) * drawScale).roundToInt().coerceAtLeast(1)),
                                alpha = 1f - ((p - 0.25f) / 0.6f).coerceIn(0f, 1f),
                                filterQuality = FilterQuality.Medium,
                            )
                        }
                        // The marks, in the picture's own pixels.
                        val edit = editing
                        val moving = live
                        val shownMarks = marks
                            .map { if (moving != null && it.id == moving.id) moving else it }
                            .let { all -> if (edit == null) all else all.filterNot { it.id == edit.id } }
                        val drawing = draft
                        if (shownMarks.isNotEmpty() || drawing != null || edit != null) {
                            drawIntoCanvas { c ->
                                val n = c.nativeCanvas
                                n.save()
                                n.translate(rect.left, rect.top)
                                n.scale(drawScale, drawScale)
                                MarkPainter.draw(n, shownMarks) { hiddenPictures[hideKey(it)] }
                                drawing?.let { MarkPainter.drawMark(n, it) }
                                if (edit != null) {
                                    val words = editText.text
                                    val live = Mark.Text(edit.id, edit.x, edit.y, words.ifEmpty { " " }, edit.colour, edit.size)
                                    if (words.isNotEmpty()) MarkPainter.drawMark(n, live)
                                    // Where the words go: a dashed frame in the accent colour.
                                    val b = MarkPainter.textBounds(Mark.Text(edit.id, edit.x, edit.y, words.ifEmpty { "Text" }, edit.colour, edit.size))
                                    val frame = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                        style = android.graphics.Paint.Style.STROKE
                                        strokeWidth = 2f * density.density / drawScale
                                        color = android.graphics.Color.rgb(0x8F, 0xD3, 0xE8)
                                        pathEffect = android.graphics.DashPathEffect(floatArrayOf(8f / drawScale * density.density, 5f / drawScale * density.density), 0f)
                                    }
                                    n.drawRoundRect(b, edit.size * 0.2f, edit.size * 0.2f, frame)
                                }
                                n.restore()
                            }
                        }
                    }
                    if (p < 1f) {
                        // The handles and the dimming come in as the picture lands.
                        if (p < 0.6f) return
                    }
                    if (contentOnly) return
                    // While marking, the handles step back: the cut is shown, the grips are not.
                    val chrome = (if (p < 1f) (p - 0.6f) / 0.4f else 1f) * (if (tool == null) 1f else 0.35f)
                    val shade = Color.Black.copy(alpha = 0.62f * (if (p < 1f) (p - 0.6f) / 0.4f else 1f))
                    val cutTop = rect.top + top * rect.height
                    val cutBottom = rect.top + bottom * rect.height
                    val cutLeft = rect.left + leftCut * rect.width
                    val cutRight = rect.left + rightCut * rect.width
                    drawRect(shade, Offset(rect.left, rect.top), Size(rect.width, cutTop - rect.top))
                    drawRect(shade, Offset(rect.left, cutBottom), Size(rect.width, rect.bottom - cutBottom))
                    drawRect(shade, Offset(rect.left, cutTop), Size(cutLeft - rect.left, cutBottom - cutTop))
                    drawRect(shade, Offset(cutRight, cutTop), Size(rect.right - cutRight, cutBottom - cutTop))
                    val line = with(density) { 2.dp.toPx() }
                    val handleW = with(density) { 44.dp.toPx() }
                    val handleH = with(density) { 6.dp.toPx() }
                    val middleX = (cutLeft + cutRight) / 2
                    val lineLeft = maxOf(0f, minOf(cutLeft, middleX - handleW))
                    val lineRight = minOf(size.width, maxOf(cutRight, middleX + handleW))
                    for ((y, active) in listOf(cutTop to (dragging == true), cutBottom to (dragging == false))) {
                        val colour = (if (active) ACCENT else Color.White).copy(alpha = chrome)
                        drawRect(colour, Offset(lineLeft, y - line / 2), Size(lineRight - lineLeft, line))
                        drawRoundRect(
                            colour,
                            Offset(middleX - handleW / 2, y - handleH / 2),
                            Size(handleW, handleH),
                            androidx.compose.ui.geometry.CornerRadius(handleH / 2),
                        )
                    }
                    // The side cuts: a line down each side and a grip halfway down what is in view.
                    val sideTop = maxOf(cutTop, 0f)
                    val sideBottom = minOf(cutBottom, size.height)
                    if (sideBottom - sideTop > handleW) {
                        val middleY = (sideTop + sideBottom) / 2
                        for ((x, active) in listOf(cutLeft to (sideDragging == true), cutRight to (sideDragging == false))) {
                            val colour = (if (active) ACCENT else Color.White).copy(alpha = chrome)
                            drawRect(colour, Offset(x - line / 2, cutTop), Size(line, cutBottom - cutTop))
                            drawRoundRect(
                                colour,
                                Offset(x - handleH / 2, middleY - handleW / 2),
                                Size(handleH, handleW),
                                androidx.compose.ui.geometry.CornerRadius(handleH / 2),
                            )
                        }
                    }
                    // The mark picked up: a dashed frame, its grab dots and a delete button.
                    val picked = selectedId?.let { id -> live?.takeIf { it.id == id } ?: marks.firstOrNull { it.id == id } }
                    if (picked != null && p >= 1f && tool != null) {
                        val b = MarkEdits.bounds(picked)
                        val tl = toScreen(b.left, b.top)
                        val br = toScreen(b.right, b.bottom)
                        val pad = with(density) { 6.dp.toPx() }
                        val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(with(density) { 6.dp.toPx() }, with(density) { 4.dp.toPx() }))
                        drawRoundRect(
                            ACCENT.copy(alpha = 0.9f),
                            Offset(tl.x - pad, tl.y - pad),
                            Size(br.x - tl.x + pad * 2, br.y - tl.y + pad * 2),
                            androidx.compose.ui.geometry.CornerRadius(pad),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = with(density) { 1.5.dp.toPx() }, pathEffect = dash),
                        )
                        val dot = with(density) { 8.dp.toPx() }
                        for (h in MarkEdits.handles(picked)) {
                            val c = toScreen(h.x, h.y)
                            drawCircle(Color.Black.copy(alpha = 0.35f), dot + with(density) { 2.dp.toPx() }, c)
                            drawCircle(Color.White, dot, c)
                            drawCircle(ACCENT, dot * 0.55f, c)
                        }
                        val del = deleteSpot(picked)
                        val r = with(density) { 15.dp.toPx() }
                        drawCircle(Color.Black.copy(alpha = 0.35f), r + with(density) { 2.dp.toPx() }, del)
                        drawCircle(Color(0xFF2C303A), r, del)
                        drawCircle(Color.White.copy(alpha = 0.25f), r, del, style = androidx.compose.ui.graphics.drawscope.Stroke(width = with(density) { 1.dp.toPx() }))
                        val arm = r * 0.38f
                        val crossWidth = with(density) { 2.dp.toPx() }
                        drawLine(Color.White, Offset(del.x - arm, del.y - arm), Offset(del.x + arm, del.y + arm), crossWidth, androidx.compose.ui.graphics.StrokeCap.Round)
                        drawLine(Color.White, Offset(del.x - arm, del.y + arm), Offset(del.x + arm, del.y - arm), crossWidth, androidx.compose.ui.graphics.StrokeCap.Round)
                    }
                }

                // The magnifier: what is under the finger at twice the size, above the thumb (below it near the top).
                fun DrawScope.drawLens() {
                    val finger = lens ?: return
                    val r = with(density) { 62.dp.toPx() }
                    val rise = with(density) { 118.dp.toPx() }
                    val above = finger.y - rise
                    val centre = Offset(
                        finger.x.coerceIn(r + 8f, size.width - r - 8f),
                        if (above - r > 0f) above else finger.y + rise,
                    )
                    for (i in 1..5) {
                        drawCircle(Color.Black.copy(alpha = 0.07f), r + i * with(density) { 2.dp.toPx() }, centre + Offset(0f, i * 1.5f))
                    }
                    clipPath(Path().apply { addOval(androidx.compose.ui.geometry.Rect(centre, r)) }) {
                        drawRect(EDITOR_BACKGROUND)
                        withTransform({
                            translate(centre.x - finger.x, centre.y - finger.y)
                            scale(LENS_ZOOM, LENS_ZOOM, pivot = finger)
                        }) { drawPicture(contentOnly = true) }
                        val ring = with(density) { 7.dp.toPx() }
                        drawCircle(Color.Black.copy(alpha = 0.55f), ring, centre, style = androidx.compose.ui.graphics.drawscope.Stroke(width = with(density) { 3.dp.toPx() }))
                        drawCircle(Color.White, ring, centre, style = androidx.compose.ui.graphics.drawscope.Stroke(width = with(density) { 1.5.dp.toPx() }))
                    }
                    drawCircle(Color.White.copy(alpha = 0.9f), r, centre, style = androidx.compose.ui.graphics.drawscope.Stroke(width = with(density) { 2.dp.toPx() }))
                }

                // The magnifier reads full-size rows round the finger when the picture shown is shrunk.
                val lensRow = lens?.let { ((it.y - viewTop - lift.value) / viewScale).roundToInt() }
                LaunchedEffect(lensRow?.div(LENS_ROWS / 4), viewScale <= previewDetail * 1.25f) {
                    val row = lensRow ?: return@LaunchedEffect
                    if (viewScale > previewDetail * 1.25f) {
                        lensRows = null
                        return@LaunchedEffect
                    }
                    val first = (row - LENS_ROWS / 2).coerceIn(0, maxOf(0, info.height - LENS_ROWS))
                    val count = LENS_ROWS.coerceAtMost(info.height - first)
                    val held = lensRows
                    if (held != null && held.first <= row - LENS_ROWS / 4 && held.last >= row + LENS_ROWS / 4) return@LaunchedEffect
                    lensRows = withContext(Dispatchers.IO) {
                        runCatching { Sharp(first, first + count, LongScreenshotRaw.rows(file, info, first, count).asImageBitmap()) }.getOrNull()
                    }
                }

                Canvas(
                    Modifier
                        .fillMaxSize()
                        .onGloballyPositioned { origin = it.positionInWindow() }
                        .pointerInput(info, scale) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                if (intro.value < 1f) return@awaitEachGesture
                                fun pictureAt(at: Offset) = Offset((at.x - viewLeft) / viewScale, (at.y - viewTop - lift.value) / viewScale)
                                val marking = tool
                                // While words are being typed, any touch on the picture puts them down.
                                if (editing != null) {
                                    commitText()
                                    while (awaitPointerEvent().changes.any { it.pressed }) { }
                                    return@awaitEachGesture
                                }
                                if (marking != null) {
                                    val start = pictureAt(down.position)
                                    // The picked-up mark: its delete button, a grab dot, or the mark itself to move it.
                                    val picked = if (marking == MarkTool.TEXT) null else selectedId?.let { id -> history[at].firstOrNull { it.id == id } }
                                    if (picked != null) {
                                        val onDelete = (down.position - deleteSpot(picked)).getDistance() < with(density) { 22.dp.toPx() }
                                        val handleIndex = if (onDelete) -1 else MarkEdits.handles(picked).indexOfFirst { (toScreen(it.x, it.y) - down.position).getDistance() < grab }
                                        val onBody = !onDelete && handleIndex < 0 && MarkEdits.hit(picked, start.x, start.y, grab / viewScale)
                                        if (onDelete || handleIndex >= 0 || onBody) {
                                            if (!onDelete) lens = down.position
                                            var moved = 0f
                                            var pinched = false
                                            while (true) {
                                                val event = awaitPointerEvent()
                                                val pressed = event.changes.filter { it.pressed }
                                                if (pressed.isEmpty()) break
                                                if (pressed.size >= 2) {
                                                    pinched = true
                                                    live = null
                                                    lens = null
                                                    zoomAbout(event.calculateCentroid(), viewScale * event.calculateZoom(), event.calculatePan())
                                                    event.changes.forEach { it.consume() }
                                                    continue
                                                }
                                                if (pinched) continue
                                                val change = pressed.first()
                                                moved += change.positionChange().getDistance()
                                                if (moved < viewConfiguration.touchSlop / 2 || onDelete) continue
                                                change.consume()
                                                val now = pictureAt(change.position)
                                                lens = change.position
                                                // Kept on the picture: a dot stops at its edge, a moved mark stops where it would leave it.
                                                live = if (handleIndex >= 0) {
                                                    MarkEdits.withHandle(picked, handleIndex, now.x.coerceIn(0f, info.width.toFloat()), now.y.coerceIn(0f, info.height.toFloat()))
                                                } else {
                                                    val b = MarkEdits.bounds(picked)
                                                    fun keep(d: Float, low: Float, high: Float, size: Float) =
                                                        if (high - low <= size) d.coerceIn(-low, size - high) else d
                                                    MarkEdits.moved(
                                                        picked,
                                                        keep(now.x - start.x, b.left, b.right, info.width.toFloat()),
                                                        keep(now.y - start.y, b.top, b.bottom, info.height.toFloat()),
                                                    )
                                                }
                                            }
                                            lens = null
                                            val result = live
                                            live = null
                                            if (pinched) return@awaitEachGesture
                                            if (onDelete) {
                                                if (moved < viewConfiguration.touchSlop) {
                                                    commit(history[at].filterNot { it.id == picked.id })
                                                    selectedId = null
                                                }
                                            } else if (result != null) {
                                                val kept = if (result is Mark.Hide) {
                                                    val r = result.rect
                                                    Mark.Hide(result.id, RectF(r.left.coerceAtLeast(0f), r.top.coerceAtLeast(0f), r.right.coerceAtMost(info.width.toFloat()), r.bottom.coerceAtMost(info.height.toFloat())))
                                                } else {
                                                    result
                                                }
                                                commit(history[at].map { if (it.id == kept.id) kept else it })
                                            }
                                            return@awaitEachGesture
                                        }
                                    }
                                    // Text: a drag on words moves them, a tap on them edits them, a tap elsewhere starts new ones.
                                    val onText = if (marking == MarkTool.TEXT) {
                                        history[at].lastOrNull { it is Mark.Text && MarkPainter.textBounds(it).contains(start.x, start.y) } as Mark.Text?
                                    } else {
                                        null
                                    }
                                    val points = ArrayList<Float>()
                                    var moved = 0f
                                    var pinched = false
                                    var movedText: Mark.Text? = null
                                    val colour = if (marking == MarkTool.HIGHLIGHT) markerColour else markColour
                                    val penWidth = info.width * markSize.pen
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val pressed = event.changes.filter { it.pressed }
                                        if (pressed.isEmpty()) break
                                        if (pressed.size >= 2) {
                                            // Two fingers: zoom and move; whatever was being drawn is let go.
                                            pinched = true
                                            draft = null
                                            movedText = null
                                            lens = null
                                            zoomAbout(event.calculateCentroid(), viewScale * event.calculateZoom(), event.calculatePan())
                                            event.changes.forEach { it.consume() }
                                            continue
                                        }
                                        if (pinched) continue
                                        val change = pressed.first()
                                        moved += change.positionChange().getDistance()
                                        if (moved < viewConfiguration.touchSlop / 2) continue
                                        change.consume()
                                        val now = pictureAt(change.position)
                                        lens = change.position
                                        draft = when (marking) {
                                            MarkTool.PEN, MarkTool.HIGHLIGHT -> {
                                                if (points.isEmpty()) { points.add(start.x); points.add(start.y) }
                                                points.add(now.x); points.add(now.y)
                                                Mark.Stroke(0, marking == MarkTool.HIGHLIGHT, colour, if (marking == MarkTool.HIGHLIGHT) info.width * markSize.marker else penWidth, points.toFloatArray())
                                            }
                                            MarkTool.ARROW -> Mark.Arrow(0, start.x, start.y, now.x, now.y, colour, penWidth)
                                            MarkTool.BOX -> Mark.Box(0, RectF(minOf(start.x, now.x), minOf(start.y, now.y), maxOf(start.x, now.x), maxOf(start.y, now.y)), colour, penWidth)
                                            MarkTool.HIDE -> Mark.Hide(0, RectF(minOf(start.x, now.x), minOf(start.y, now.y), maxOf(start.x, now.x), maxOf(start.y, now.y)))
                                            MarkTool.TEXT -> {
                                                if (onText != null && moved >= viewConfiguration.touchSlop) {
                                                    val shifted = Mark.Text(onText.id, onText.x + now.x - start.x, onText.y + now.y - start.y, onText.text, onText.colour, onText.size)
                                                    movedText = shifted
                                                    shifted
                                                } else {
                                                    null
                                                }
                                            }
                                        }
                                    }
                                    val drawn = draft
                                    draft = null
                                    lens = null
                                    if (pinched) return@awaitEachGesture
                                    if (marking != MarkTool.TEXT && moved < viewConfiguration.touchSlop) {
                                        // A tap picks up the mark under it, or puts the picked one down.
                                        selectedId = history[at].lastOrNull { MarkEdits.hit(it, start.x, start.y, grab / viewScale) }?.id
                                        return@awaitEachGesture
                                    }
                                    val big = 10f * density.density / viewScale
                                    if (marking == MarkTool.TEXT) {
                                        val shifted = movedText
                                        if (shifted != null) {
                                            commit(history[at].map { if (it.id == shifted.id) shifted else it })
                                        } else if (moved < viewConfiguration.touchSlop) {
                                            // Start typing: the toolbar's colour and size, or the tapped words' own.
                                            val edit = onText ?: Mark.Text(
                                                newId(),
                                                start.x,
                                                (start.y - info.width * markSize.text * 0.6f).coerceAtLeast(0f),
                                                "",
                                                markColour,
                                                info.width * markSize.text,
                                            )
                                            editing = edit
                                            editText = TextFieldValue(edit.text, TextRange(edit.text.length))
                                        }
                                        return@awaitEachGesture
                                    }
                                    val kept: Mark? = when (drawn) {
                                        is Mark.Stroke -> Mark.Stroke(
                                            newId(),
                                            drawn.marker,
                                            drawn.colour,
                                            drawn.width,
                                            if (drawn.marker) MarkPainter.straightened(drawn.points) else drawn.points,
                                        )
                                        is Mark.Arrow -> if (kotlin.math.hypot(drawn.x2 - drawn.x1, drawn.y2 - drawn.y1) > big * 2) Mark.Arrow(newId(), drawn.x1, drawn.y1, drawn.x2, drawn.y2, drawn.colour, drawn.width) else null
                                        is Mark.Box -> if (drawn.rect.width() > big && drawn.rect.height() > big) Mark.Box(newId(), drawn.rect, drawn.colour, drawn.width) else null
                                        is Mark.Hide -> if (drawn.rect.width() > big && drawn.rect.height() > big) {
                                            val r = drawn.rect
                                            Mark.Hide(newId(), RectF(r.left.coerceAtLeast(0f), r.top.coerceAtLeast(0f), r.right.coerceAtMost(info.width.toFloat()), r.bottom.coerceAtMost(info.height.toFloat())))
                                        } else {
                                            null
                                        }
                                        else -> null
                                    }
                                    if (kept != null) commit(history[at] + kept)
                                    // An arrow, box or hidden area stays picked up, so it can be reshaped at once.
                                    selectedId = if (kept is Mark.Arrow || kept is Mark.Box || kept is Mark.Hide) kept.id else null
                                    return@awaitEachGesture
                                }
                                val imageW = info.width * viewScale
                                val imageH = info.height * viewScale
                                val yTop = viewTop + top * imageH
                                val yBottom = viewTop + bottom * imageH
                                val xLeft = viewLeft + leftCut * imageW
                                val xRight = viewLeft + rightCut * imageW
                                val toTop = abs(down.position.y - yTop)
                                val toBottom = abs(down.position.y - yBottom)
                                val inCutRows = down.position.y > yTop + grab && down.position.y < yBottom - grab
                                val toLeft = if (inCutRows) abs(down.position.x - xLeft) else Float.MAX_VALUE
                                val toRight = if (inCutRows) abs(down.position.x - xRight) else Float.MAX_VALUE
                                // One finger on a handle moves it; anywhere else it moves the picture.
                                var handle: Boolean? = when {
                                    toTop <= grab && toTop <= toBottom -> true
                                    toBottom <= grab -> false
                                    else -> null
                                }
                                var side: Boolean? = if (handle != null) null else when {
                                    toLeft <= grab && toLeft <= toRight -> true
                                    toRight <= grab -> false
                                    else -> null
                                }
                                var moved = 0f
                                var pinched = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.filter { it.pressed }
                                    if (pressed.isEmpty()) break
                                    if (pressed.size >= 2) {
                                        // Two fingers: zoom and move, never the handles.
                                        pinched = true
                                        handle = null
                                        side = null
                                        dragging = null
                                        sideDragging = null
                                        zoomAbout(event.calculateCentroid(), viewScale * event.calculateZoom(), event.calculatePan())
                                        event.changes.forEach { it.consume() }
                                        continue
                                    }
                                    if (pinched) continue
                                    val change = pressed.first()
                                    val delta = change.positionChange()
                                    moved += delta.getDistance()
                                    if (moved < viewConfiguration.touchSlop) continue
                                    change.consume()
                                    if (handle != null) {
                                        dragging = handle
                                        val minGap = MIN_ROWS.toFloat() / info.height
                                        val step = delta.y / (info.height * viewScale)
                                        if (handle == true) top = (top + step).coerceIn(0f, bottom - minGap)
                                        else bottom = (bottom + step).coerceIn(top + minGap, 1f)
                                    } else if (side != null) {
                                        sideDragging = side
                                        lens = change.position
                                        val minGap = MIN_COLUMNS.toFloat() / info.width
                                        val step = delta.x / (info.width * viewScale)
                                        if (side == true) leftCut = (leftCut + step).coerceIn(0f, rightCut - minGap)
                                        else rightCut = (rightCut + step).coerceIn(leftCut + minGap, 1f)
                                    } else {
                                        viewLeft += delta.x
                                        viewTop += delta.y
                                        clampView()
                                    }
                                }
                                dragging = null
                                sideDragging = null
                                lens = null
                                if (!pinched && moved < viewConfiguration.touchSlop) {
                                    // A tap: two in quick succession zoom in there, or back out.
                                    val now = down.uptimeMillis
                                    if (now - lastTapAt < DOUBLE_TAP_MILLIS && (down.position - lastTapAt2).getDistance() < grab * 2) {
                                        lastTapAt = 0L
                                        if (viewScale > scale * 1.05f) glideTo(null, scale)
                                        else glideTo(down.position, maxOf(areaW / info.width, scale * 2.5f))
                                    } else {
                                        lastTapAt = now
                                        lastTapAt2 = down.position
                                    }
                                }
                            }
                        },
                ) {
                    if (!ready) return@Canvas
                    // Once landed, the picture stays inside its own area (under the title, above the
                    // buttons) however far it is zoomed; while it glides in from the ribbon it may not.
                    // While typing, nothing is drawn over the keyboard, which lies under this window.
                    val visible = minOf(size.height, keyboardTop - origin.y)
                    if (intro.value >= 1f) clipRect(bottom = visible) { drawPicture(); drawLens() } else drawPicture()
                }
                editing?.let { edit ->
                    // Keep the words above the keyboard: lift the picture as far as it needs.
                    val lines = editText.text.count { it == '\n' } + 1
                    LaunchedEffect(typing, imeBottom, lines) {
                        if (!typing) return@LaunchedEffect
                        val wordsBottom = viewTop + (edit.y + edit.size * (0.3f + 1.2f * lines)) * viewScale
                        val room = keyboardTop - origin.y - with(density) { 16.dp.toPx() }
                        val wordsTop = viewTop + edit.y * viewScale
                        val barBottom = with(density) { TEXT_BAR_HEIGHT.toPx() }
                        val wanted = when {
                            wordsBottom > room -> maxOf(room - wordsBottom, barBottom - wordsTop)
                            wordsTop < barBottom -> barBottom - wordsTop
                            else -> 0f
                        }
                        lift.animateTo(wanted, tween(220, easing = FastOutSlowInEasing))
                    }
                    TextBar(
                        value = editText,
                        onValue = { editText = it },
                        colour = edit.colour,
                        onColour = {
                            editing = Mark.Text(edit.id, edit.x, edit.y, edit.text, it, edit.size)
                            markColour = it
                        },
                        size = MarkSize.entries.minBy { abs(info.width * it.text - edit.size) },
                        onSize = {
                            editing = Mark.Text(edit.id, edit.x, edit.y, edit.text, edit.colour, info.width * it.text)
                            markSize = it
                        },
                        onDone = { commitText() },
                        onDelete = {
                            editText = TextFieldValue("")
                            commitText()
                        },
                        modifier = Modifier.align(Alignment.TopCenter),
                    )
                }
                dragging?.let { topHandle ->
                    val cut = if (topHandle) top else bottom
                    val cutY = viewTop + cut * info.height * viewScale
                    Loupe(
                        file = file,
                        info = info,
                        row = (cut * info.height).roundToInt(),
                        topHandle = topHandle,
                        // Away from the finger: below a handle in the upper half, above one in the lower.
                        atTop = cutY > areaFullH / 2,
                    )
                }
            }
            // While typing these lie under the keyboard: not drawn, and their touches go to it.
            val chromeShown = !typing
            MarkupToolbar(
                tool = tool,
                onTool = { chooseTool(it) },
                colour = if (tool == MarkTool.HIGHLIGHT) markerColour else markColour,
                onColour = { if (tool == MarkTool.HIGHLIGHT) markerColour = it else markColour = it },
                size = markSize,
                onSize = { markSize = it },
                canUndo = at > 0,
                canRedo = at < history.size - 1,
                onUndo = { commitText(); live = null; if (at > 0) at-- },
                onRedo = { commitText(); live = null; if (at < history.size - 1) at++ },
                accent = ACCENT,
                textTool = Build.VERSION.SDK_INT >= 34,
                modifier = Modifier.graphicsLayer { alpha = if (chromeShown) intro.value else 0f },
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = if (chromeShown) intro.value else 0f }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = {
                        file.delete()
                        onDone()
                    },
                    enabled = !busy,
                ) { Text("Discard", color = Color.White.copy(alpha = 0.8f)) }
                Spacer(Modifier.weight(1f))
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = ACCENT)
                FilledTonalButton(onClick = { finishWith(share = true) }, enabled = !busy) { Text("Share") }
                Button(
                    onClick = { finishWith(share = false) },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = ACCENT, contentColor = Color(0xFF10131A)),
                ) { Text("Save", fontWeight = FontWeight.SemiBold) }
            }
        }
    }

    /** The real rows at the cut, full width, with the cut marked and what goes dimmed. */
    @Composable
    private fun Loupe(file: File, info: LongScreenshotRaw.Info, row: Int, topHandle: Boolean, atTop: Boolean) {
        val density = LocalDensity.current
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = if (atTop) Alignment.TopCenter else Alignment.BottomCenter) {
            val widthPx = with(density) { (maxWidth - 24.dp).toPx() }
            val heightPx = with(density) { LOUPE_HEIGHT.toPx() }
            val pxPerRow = widthPx / info.width
            val rows = (heightPx / pxPerRow).roundToInt()
            // Read again only when the cut has moved a few rows.
            val key = row / 4 * 4
            var band by remember { mutableStateOf<Pair<Int, ImageBitmap>?>(null) }
            LaunchedEffect(key) {
                val first = (key - rows / 2).coerceIn(0, maxOf(0, info.height - rows))
                val bitmap: Bitmap = withContext(Dispatchers.IO) { LongScreenshotRaw.rows(file, info, first, rows) }
                band = first to bitmap.asImageBitmap()
            }
            Box(
                Modifier
                    .padding(12.dp)
                    .width(maxWidth - 24.dp)
                    .height(LOUPE_HEIGHT)
                    .shadow(12.dp, RoundedCornerShape(18.dp))
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF22252D)),
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val current = band ?: return@Canvas
                    val (first, image) = current
                    // The band is drawn so the cut sits in the middle.
                    val offsetY = size.height / 2 - (row - first) * pxPerRow
                    drawImage(
                        image,
                        dstOffset = IntOffset(0, offsetY.roundToInt()),
                        dstSize = IntSize(size.width.roundToInt(), (image.height * pxPerRow).roundToInt()),
                        filterQuality = FilterQuality.High,
                    )
                    val cut = size.height / 2
                    val shade = Color.Black.copy(alpha = 0.55f)
                    if (topHandle) drawRect(shade, Offset.Zero, Size(size.width, cut)) else drawRect(shade, Offset(0f, cut), Size(size.width, size.height - cut))
                    drawRect(ACCENT, Offset(0f, cut - 1.dp.toPx()), Size(size.width, 2.dp.toPx()))
                }
                Text(
                    "%,d px".format(row),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-10).dp, y = 8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xCC14161C))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    color = Color.White,
                    fontSize = 12.sp,
                )
            }
        }
    }


    private const val TAG = "GestureLongShot"
    private const val PREVIEW_ROWS = 3_000
    private const val MIN_ROWS = 200
    private const val MIN_COLUMNS = 120
    private const val INTRO_HOLD_MILLIS = 80L
    private const val INTRO_MILLIS = 650
    private const val SHARP_SETTLE_MILLIS = 140L
    private const val SHARP_MAX_ROWS = 12_000
    private const val DOUBLE_TAP_MILLIS = 300L
    private const val LENS_ZOOM = 2f
    private const val LENS_ROWS = 600

    /** Full-size rows [first, last) for the part of the picture the camera shows. */
    private class Sharp(val first: Int, val last: Int, val image: ImageBitmap)
    private val LOUPE_HEIGHT = 190.dp
    private val TEXT_BAR_HEIGHT = 124.dp
    private val EDITOR_BACKGROUND = Color(0xFF1A1C22)
    private val ACCENT = Color(0xFF8FD3E8)
    val colours = darkColorScheme(
        primary = ACCENT,
        onPrimary = Color(0xFF10131A),
        secondaryContainer = Color(0xFF2E3340),
        onSecondaryContainer = Color.White,
        background = EDITOR_BACKGROUND,
        surface = EDITOR_BACKGROUND,
    )
}

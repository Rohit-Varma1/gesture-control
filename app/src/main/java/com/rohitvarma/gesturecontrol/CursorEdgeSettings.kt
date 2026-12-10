package com.rohitvarma.gesturecontrol

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.Choreographer
import android.view.View
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import kotlin.math.abs
import kotlin.math.min

/** Under One-hand cursor › Edge actions: add edges, split them into zones, pick each zone's action. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CursorEdgeSettingsContent(settings: GestureControlSettings, preferences: SharedPreferences) {
    val context = LocalContext.current
    val edges = settings.cursorEdges
    var selected by remember { mutableStateOf(0 to 0) }
    val (selEdge, selZone) = selected.let { (e, z) ->
        val ee = e.coerceIn(0, (edges.size - 1).coerceAtLeast(0))
        ee to z.coerceIn(0, ((edges.getOrNull(ee)?.zones?.size ?: 1) - 1).coerceAtLeast(0))
    }
    val apps = remember(context) { loadLaunchableApps(context) }
    var pickApp by remember { mutableStateOf(false) }
    val accent = MaterialTheme.colorScheme.primary

    fun save(list: List<CursorEdgeSetup>) = GestureControlPreferences.saveCursorEdges(preferences, list)
    fun labelOf(binding: GestureBinding): String = if (binding.action == GestureAction.LAUNCH_APP) {
        apps.firstOrNull { it.packageName == binding.appPackageName }?.label ?: "Open an app"
    } else {
        binding.action.edgeLabel()
    }

    SettingsCard(title = "Edges", subtitle = "Push the cursor into an edge to run an action") {
        Text(
            "Tap a zone on the little phone to choose its action; drag a handle to resize it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.searchAnchor("Edge actions"),
        )
        EdgeMiniPhone(
            edges = edges,
            selected = selEdge to selZone,
            labelOf = ::labelOf,
            accent = accent,
            onSelect = { selected = it },
            onMoveSplit = { ei, si, f ->
                val e = edges[ei]
                val lo = if (si == 0) MIN_CURSOR_EDGE_ZONE else e.splits[si - 1] + MIN_CURSOR_EDGE_ZONE
                val hi = if (si == e.splits.lastIndex) 1f - MIN_CURSOR_EDGE_ZONE else e.splits[si + 1] - MIN_CURSOR_EDGE_ZONE
                val splits = e.splits.toMutableList().also { it[si] = f.coerceIn(lo, hi) }
                save(edges.toMutableList().also { it[ei] = e.copy(splits = splits) })
            },
        )
        if (edges.isEmpty()) {
            Text("No edges yet. Add one below.", style = MaterialTheme.typography.bodyMedium)
        }
        edges.forEachIndexed { ei, e ->
            if (ei > 0) HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("${e.edge.displayName} edge", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                ZoneCountChips(count = e.zones.size, accent = accent) { n ->
                    val defaults = defaultEdgeActions(e.edge)
                    save(edges.toMutableList().also { it[ei] = e.withZoneCount(n) { i -> GestureBinding(defaults[i % defaults.size]) } })
                    selected = ei to 0
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .clickable {
                            save(edges.toMutableList().also { it.removeAt(ei) })
                            selected = 0 to 0
                        },
                    contentAlignment = Alignment.Center,
                ) { Text("×", fontWeight = FontWeight.SemiBold) }
            }
            e.zones.forEachIndexed { zi, binding ->
                val isSel = ei == selEdge && zi == selZone
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isSel) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(1.dp, if (isSel) accent else Color.Transparent, RoundedCornerShape(14.dp))
                        .clickable { selected = ei to zi }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(labelOf(binding), fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text(
                        zoneWhere(e.edge, e.zones.size, zi),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        val missing = CursorEdge.entries.filter { edge -> edges.none { it.edge == edge } }
        if (missing.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                missing.forEach { edge ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(50))
                            .clickable {
                                val defaults = defaultEdgeActions(edge)
                                save(edges + CursorEdgeSetup(edge, emptyList(), listOf(GestureBinding(defaults[0]))))
                                selected = edges.size to 0
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) { Text("+ Add ${edge.displayName.lowercase()} edge", color = accent, fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }

    edges.getOrNull(selEdge)?.let { e ->
        val current = e.zones[selZone]
        SettingsCard(title = "Action", subtitle = "${e.edge.displayName} edge, ${zoneWhere(e.edge, e.zones.size, selZone)}") {
            Text(
                "${e.edge.displayName} edge, ${zoneWhere(e.edge, e.zones.size, selZone)}",
                fontWeight = FontWeight.SemiBold,
                color = accent,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                cursorEdgeActions.forEach { action ->
                    val on = current.action == action
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (on) accent.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainerHigh)
                            .border(1.dp, if (on) accent else Color.Transparent, RoundedCornerShape(50))
                            .clickable {
                                if (action == GestureAction.LAUNCH_APP) {
                                    pickApp = true
                                } else {
                                    val zones = e.zones.toMutableList().also { it[selZone] = GestureBinding(action) }
                                    save(edges.toMutableList().also { it[selEdge] = e.copy(zones = zones) })
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            if (action == GestureAction.LAUNCH_APP && on) labelOf(current) else action.edgeLabel(),
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
        if (pickApp) {
            AppPickerDialog(
                apps = apps,
                onDismiss = { pickApp = false },
                onSelected = { app ->
                    val zones = e.zones.toMutableList().also { it[selZone] = GestureBinding(GestureAction.LAUNCH_APP, app.packageName) }
                    save(edges.toMutableList().also { it[selEdge] = e.copy(zones = zones) })
                    pickApp = false
                },
            )
        }
    }

    SettingsCard(title = "For every edge", subtitle = "When it runs, the look and its dials") {
        Text("When it runs", fontWeight = FontWeight.SemiBold, modifier = Modifier.searchAnchor("Edge action trigger"))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CursorEdgeTrigger.entries.forEach { t ->
                val on = settings.cursorEdgeTrigger == t
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (on) accent else MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable { preferences.edit { putString(GestureControlPreferences.KEY_CURSOR_EDGE_TRIGGER, t.preferenceValue) } }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(
                        t.displayName,
                        fontWeight = FontWeight.SemiBold,
                        color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        Text(
            settings.cursorEdgeTrigger.hint + if (settings.cursorEdgeTrigger == CursorEdgeTrigger.TOUCH) " (the default)" else "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text("Look", fontWeight = FontWeight.SemiBold, modifier = Modifier.searchAnchor("Edge action look"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            CursorEdgeLook.entries.forEach { look ->
                val on = settings.cursorEdgeLook == look
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (on) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(1.dp, if (on) accent else Color.Transparent, RoundedCornerShape(16.dp))
                        .clickable { preferences.edit { putString(GestureControlPreferences.KEY_CURSOR_EDGE_LOOK, look.preferenceValue) } }
                        .padding(6.dp),
                ) {
                    EdgeLookPreview(
                        look = look,
                        settings = settings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(12.dp)),
                    )
                    Text(look.displayName, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Text(settings.cursorEdgeLook.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        SettingSlider(
            label = "Glow starts",
            valueLabel = "${settings.cursorEdgeGlowStartDp} dp",
            value = settings.cursorEdgeGlowStartDp,
            range = GestureControlPreferences.MIN_CURSOR_EDGE_GLOW_START_DP..GestureControlPreferences.MAX_CURSOR_EDGE_GLOW_START_DP,
            increment = 4,
            manualEntryUnit = "dp",
            hint = "How far from the edge the glow begins",
            onValueChanged = { v -> preferences.edit { putInt(GestureControlPreferences.KEY_CURSOR_EDGE_GLOW_START, v) } },
        )
        SettingSlider(
            label = "Glow strength",
            valueLabel = "${settings.cursorEdgeGlowPercent}%",
            value = settings.cursorEdgeGlowPercent,
            range = 0..200,
            increment = 10,
            hint = "Glow bar's light. 0 shows no glow, only the action",
            onValueChanged = { v -> preferences.edit { putInt(GestureControlPreferences.KEY_CURSOR_EDGE_GLOW_PERCENT, v) } },
        )
        if (settings.cursorEdgeTrigger == CursorEdgeTrigger.HOLD) {
            SettingSlider(
                label = "Hold time",
                valueLabel = "%.2f s".format(java.util.Locale.US, settings.cursorEdgeHoldMillis / 1000f),
                value = settings.cursorEdgeHoldMillis,
                range = GestureControlPreferences.MIN_CURSOR_EDGE_HOLD_MILLIS..GestureControlPreferences.MAX_CURSOR_EDGE_HOLD_MILLIS,
                increment = 50,
                manualEntryUnit = "ms",
                hint = "How long Hold waits before it runs",
                onValueChanged = { v -> preferences.edit { putInt(GestureControlPreferences.KEY_CURSOR_EDGE_HOLD_MILLIS, v) } },
            )
        }
        EdgeSwitchRow("Show the action's name", "Its name beside the cursor, or on the tab", settings.cursorEdgeShowName) {
            preferences.edit { putBoolean(GestureControlPreferences.KEY_CURSOR_EDGE_SHOW_NAME, it) }
        }
        EdgeSwitchRow("Tick when it runs", "The name turns into a tick for a moment", settings.cursorEdgeTick) {
            preferences.edit { putBoolean(GestureControlPreferences.KEY_CURSOR_EDGE_TICK, it) }
        }
        EdgeSwitchRow(
            "Close the cursor after",
            "After Home, Recents, an app or a panel. Off keeps it open whenever it can",
            settings.cursorEdgeCloseAfter,
        ) {
            preferences.edit { putBoolean(GestureControlPreferences.KEY_CURSOR_EDGE_CLOSE_AFTER, it) }
        }
    }
}

@Composable
private fun EdgeSwitchRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, modifier = Modifier.searchAnchor(title))
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun ZoneCountChips(count: Int, accent: Color, onChange: (Int) -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        (1..MAX_CURSOR_EDGE_ZONES).forEach { n ->
            val on = n == count
            Box(
                Modifier
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (on) accent else Color.Transparent)
                    .clickable { if (!on) onChange(n) }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text("$n", fontWeight = FontWeight.SemiBold, color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

private fun zoneWhere(edge: CursorEdge, count: Int, index: Int): String = when (count) {
    1 -> "whole edge"
    2 -> if (edge.vertical) listOf("top half", "bottom half")[index] else listOf("left half", "right half")[index]
    else -> if (edge.vertical) listOf("top third", "middle", "bottom third")[index] else listOf("left third", "middle", "right third")[index]
}

/** What a new edge or zone starts with. */
internal fun defaultEdgeActions(edge: CursorEdge): List<GestureAction> = when (edge) {
    CursorEdge.TOP -> listOf(GestureAction.NOTIFICATION_PANEL, GestureAction.QUICK_CONTROL_PANEL, GestureAction.QUICK_SETTINGS_PANEL)
    CursorEdge.LEFT -> listOf(GestureAction.BACK, GestureAction.RECENTS, GestureAction.HOME)
    CursorEdge.RIGHT -> listOf(GestureAction.BACK, GestureAction.VISUAL_TASK_SWITCHER, GestureAction.HOME)
    CursorEdge.BOTTOM -> listOf(GestureAction.QUICK_APPS_PANEL, GestureAction.HOME, GestureAction.RECENTS)
}

/** The little phone: zones along its edges as pills with their names, and drag handles. */
@Composable
private fun EdgeMiniPhone(
    edges: List<CursorEdgeSetup>,
    selected: Pair<Int, Int>,
    labelOf: (GestureBinding) -> String,
    accent: Color,
    onSelect: (Pair<Int, Int>) -> Unit,
    onMoveSplit: (Int, Int, Float) -> Unit,
) {
    val currentEdges by rememberUpdatedState(edges)
    val labelPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; typeface = android.graphics.Typeface.DEFAULT_BOLD } }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        ComposeCanvas(
            modifier = Modifier
                .fillMaxWidth(0.62f)
                .aspectRatio(0.5f)
                .clip(RoundedCornerShape(26.dp))
                .pointerInput(Unit) {
                    detectTapGestures { pos ->
                        hitZone(currentEdges, Size(size.width.toFloat(), size.height.toFloat()), pos)?.let(onSelect)
                    }
                }
                .pointerInput(Unit) {
                    var drag: Pair<Int, Int>? = null
                    detectDragGestures(
                        onDragStart = { pos -> drag = hitHandle(currentEdges, Size(size.width.toFloat(), size.height.toFloat()), pos) },
                        onDragEnd = { drag = null },
                        onDragCancel = { drag = null },
                    ) { change, _ ->
                        val (ei, si) = drag ?: return@detectDragGestures
                        val e = currentEdges.getOrNull(ei) ?: return@detectDragGestures
                        val f = if (e.edge.vertical) change.position.y / size.height else change.position.x / size.width
                        onMoveSplit(ei, si, f)
                    }
                },
        ) {
            drawMiniPhone(currentEdges, selected, labelOf, accent, labelPaint)
        }
    }
}

private fun bandFor(edge: CursorEdge, size: Size, f0: Float, f1: Float, band: Float, inset: Float): androidx.compose.ui.geometry.Rect {
    val l = if (edge.vertical) size.height else size.width
    val a = f0 * l + inset
    val b = f1 * l - inset
    return when (edge) {
        CursorEdge.TOP -> androidx.compose.ui.geometry.Rect(a, 0f, b, band)
        CursorEdge.BOTTOM -> androidx.compose.ui.geometry.Rect(a, size.height - band, b, size.height)
        CursorEdge.LEFT -> androidx.compose.ui.geometry.Rect(0f, a, band, b)
        CursorEdge.RIGHT -> androidx.compose.ui.geometry.Rect(size.width - band, a, size.width, b)
    }
}

private fun hitZone(edges: List<CursorEdgeSetup>, size: Size, pos: Offset): Pair<Int, Int>? {
    val reach = min(size.width, size.height) * 0.3f
    edges.forEachIndexed { ei, e ->
        val depth = when (e.edge) {
            CursorEdge.TOP -> pos.y
            CursorEdge.BOTTOM -> size.height - pos.y
            CursorEdge.LEFT -> pos.x
            CursorEdge.RIGHT -> size.width - pos.x
        }
        if (depth > reach) return@forEachIndexed
        val l = if (e.edge.vertical) size.height else size.width
        val along = (if (e.edge.vertical) pos.y else pos.x) / l
        e.spans.forEachIndexed { zi, (f0, f1) -> if (along in f0..f1) return ei to zi }
    }
    return null
}

private fun hitHandle(edges: List<CursorEdgeSetup>, size: Size, pos: Offset): Pair<Int, Int>? {
    val grab = min(size.width, size.height) * 0.12f
    edges.forEachIndexed { ei, e ->
        val l = if (e.edge.vertical) size.height else size.width
        e.splits.forEachIndexed { si, f ->
            val c = when (e.edge) {
                CursorEdge.TOP -> Offset(f * l, 0f)
                CursorEdge.BOTTOM -> Offset(f * l, size.height)
                CursorEdge.LEFT -> Offset(0f, f * l)
                CursorEdge.RIGHT -> Offset(size.width, f * l)
            }
            if (abs(pos.x - c.x) < grab * 1.6f && abs(pos.y - c.y) < grab * 1.6f) return ei to si
        }
    }
    return null
}

private fun DrawScope.drawMiniPhone(
    edges: List<CursorEdgeSetup>,
    selected: Pair<Int, Int>,
    labelOf: (GestureBinding) -> String,
    accent: Color,
    labelPaint: Paint,
) {
    // A dark home screen: status line, a clock, rows of app icons, a dock.
    drawRect(Brush.verticalGradient(listOf(Color(0xFF1B1530), Color(0xFF0B0B14), Color(0xFF16222E))))
    val w = size.width
    val h = size.height
    val u = w / 100f
    drawRoundRect(Color.White.copy(alpha = 0.18f), Offset(8 * u, 4 * u), Size(16 * u, 2.2f * u), CornerRadius(u))
    drawRoundRect(Color.White.copy(alpha = 0.18f), Offset(70 * u, 4 * u), Size(22 * u, 2.2f * u), CornerRadius(u))
    drawRoundRect(Color.White.copy(alpha = 0.12f), Offset(10 * u, 16 * u), Size(80 * u, 26 * u), CornerRadius(5 * u))
    for (row in 0 until 3) for (col in 0 until 4) {
        drawCircle(Color.White.copy(alpha = 0.16f), 6.2f * u, Offset((17 + col * 22) * u, h - (70 - row * 17) * u))
    }
    drawRoundRect(Color.White.copy(alpha = 0.1f), Offset(8 * u, h - 14 * u), Size(84 * u, 9 * u), CornerRadius(4.5f * u))
    val band = 4.6f * u
    labelPaint.textSize = 4.6f * u
    edges.forEachIndexed { ei, e ->
        e.spans.forEachIndexed { zi, (f0, f1) ->
            val sel = selected.first == ei && selected.second == zi
            val r = bandFor(e.edge, size, f0, f1, band, 1.2f * u)
            if (sel) {
                drawRoundRect(accent.copy(alpha = 0.35f), Offset(r.left - u, r.top - u), Size(r.width + 2 * u, r.height + 2 * u), CornerRadius(band))
            }
            drawRoundRect(if (sel) accent else Color.White.copy(alpha = 0.45f), r.topLeft, r.size, CornerRadius(band / 2f))
            val name = labelOf(e.zones[zi])
            val tw = labelPaint.measureText(name)
            val pw = tw + 6 * u
            val ph = 8 * u
            val c = when (e.edge) {
                CursorEdge.TOP -> Offset(r.center.x, band + 7.5f * u)
                CursorEdge.BOTTOM -> Offset(r.center.x, h - band - 7.5f * u)
                CursorEdge.LEFT -> Offset(band + 4 * u + ph / 2f, r.center.y)
                CursorEdge.RIGHT -> Offset(w - band - 4 * u - ph / 2f, r.center.y)
            }
            val turn = when (e.edge) { CursorEdge.LEFT -> 90f; CursorEdge.RIGHT -> -90f; else -> 0f }
            rotate(turn, c) {
                drawRoundRect(
                    if (sel) accent.copy(alpha = 0.9f) else Color(0xE60A0A10),
                    Offset(c.x - pw / 2f, c.y - ph / 2f), Size(pw, ph), CornerRadius(ph / 2f),
                )
                drawContext.canvas.nativeCanvas.drawText(name, c.x - tw / 2f, c.y + labelPaint.textSize * 0.36f, labelPaint)
            }
        }
        val l = if (e.edge.vertical) h else w
        e.splits.forEach { f ->
            val c = when (e.edge) {
                CursorEdge.TOP -> Offset(f * l, band / 2f)
                CursorEdge.BOTTOM -> Offset(f * l, h - band / 2f)
                CursorEdge.LEFT -> Offset(band / 2f, f * l)
                CursorEdge.RIGHT -> Offset(w - band / 2f, f * l)
            }
            val hs = if (e.edge.vertical) Size(7 * u, 4.4f * u) else Size(4.4f * u, 7 * u)
            drawRoundRect(Color.White, Offset(c.x - hs.width / 2f, c.y - hs.height / 2f), hs, CornerRadius(1.6f * u))
            for (g in -1..1) {
                if (e.edge.vertical) {
                    drawLine(Color(0xFF7A1428), Offset(c.x - 2 * u, c.y + g * 1.1f * u), Offset(c.x + 2 * u, c.y + g * 1.1f * u), 0.5f * u)
                } else {
                    drawLine(Color(0xFF7A1428), Offset(c.x + g * 1.1f * u, c.y - 2 * u), Offset(c.x + g * 1.1f * u, c.y + 2 * u), 0.5f * u)
                }
            }
        }
    }
}

/** A look card: the real look, playing the cursor pushing into a corner of a little screen. */
@Composable
private fun EdgeLookPreview(look: CursorEdgeLook, settings: GestureControlSettings, modifier: Modifier) {
    val preview = settings.copy(
        cursorEdgeLook = look,
        cursorEdgeTrigger = CursorEdgeTrigger.TOUCH,
        cursorEdgeShowName = true,
        cursorEdgeTick = true,
        cursorEdges = listOf(
            CursorEdgeSetup(CursorEdge.TOP, emptyList(), listOf(GestureBinding(GestureAction.NOTIFICATION_PANEL))),
            CursorEdgeSetup(CursorEdge.LEFT, emptyList(), listOf(GestureBinding(GestureAction.BACK))),
        ),
    )
    AndroidView(
        factory = { EdgeLookPreviewView(it, preview) },
        update = { it.setSettings(preview) },
        modifier = modifier,
    )
}

/**
 * Plays a look with a scripted cursor on a little dark screen. Uses [CursorEdgeActions] itself,
 * so the card shows exactly what the cursor draws.
 */
private class EdgeLookPreviewView(context: Context, private var settings: GestureControlSettings) : View(context) {
    private val density = resources.displayMetrics.density
    private var edges: CursorEdgeActions? = null
    private var picture: CursorScreenPicture? = null
    private var t = 0f
    private var last = 0L
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bgPaint = Paint()
    private var running = false
    private val frame = Choreographer.FrameCallback { now ->
        if (!running) return@FrameCallback
        val dt = if (last == 0L) 1f / 60f else ((now - last) / 1e9f).coerceIn(0f, 0.05f)
        last = now
        t += dt
        edges?.step(dt)
        invalidate()
        Choreographer.getInstance().postFrameCallback(this.frameCb)
    }
    private val frameCb: Choreographer.FrameCallback get() = frame

    fun setSettings(next: GestureControlSettings) {
        if (next.cursorEdgeLook != settings.cursorEdgeLook || next.cursorEdgeGlowPercent != settings.cursorEdgeGlowPercent) {
            settings = next
            edges = null
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        running = true
        last = 0L
        Choreographer.getInstance().postFrameCallback(frame)
    }

    override fun onDetachedFromWindow() {
        running = false
        Choreographer.getInstance().removeFrameCallback(frame)
        super.onDetachedFromWindow()
    }

    private fun build(w: Int, h: Int): CursorEdgeActions {
        // Drawn at a little over half size, so a look fits the small card as it fits the phone.
        val e = CursorEdgeActions(context, settings, density * 0.55f, onFire = { _, _, _ -> }, onApproach = {}, haptic = {})
        if (picture == null && w > 0 && h > 0) {
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            c.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF2A1F4A.toInt(), 0xFF0E1622.toInt(), Shader.TileMode.CLAMP) })
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            val colours = intArrayOf(0xFF4C8DFF.toInt(), 0xFFFF6B8B.toInt(), 0xFF3DDC97.toInt(), 0xFFFFC857.toInt())
            for (row in 0 until 3) for (col in 0 until 3) {
                p.color = colours[(row * 3 + col) % colours.size]
                c.drawCircle(w * (0.3f + col * 0.25f), h * (0.42f + row * 0.2f), w * 0.07f, p)
            }
            p.color = 0x66FFFFFF
            c.drawRoundRect(w * 0.08f, h * 0.06f, w * 0.34f, h * 0.1f, 6f, 6f, p)
            picture = CursorScreenPicture(bmp, 0f, 0f, null, 1f)
        }
        e.setScreen(picture, 0f, 0f)
        return e
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f) return
        val e = edges ?: build(width, height).also { edges = it }
        val r = 9f * density
        val wall = r + 3f * density
        e.layout(w, h, wall, w - wall, wall, h - wall, 14f * density)
        // A loop: rest, into the top, back out, into the left.
        val cycle = 4.4f
        val k = t % cycle
        val home = floatArrayOf(w * 0.62f, h * 0.6f)
        val (x, y) = when {
            k < 0.6f -> home[0] to home[1]
            k < 1.2f -> lerp2(home, floatArrayOf(w * 0.55f, wall), ease((k - 0.6f) / 0.6f))
            k < 2.0f -> w * 0.55f to wall
            k < 2.6f -> lerp2(floatArrayOf(w * 0.55f, wall), floatArrayOf(wall, h * 0.62f), ease((k - 2.0f) / 0.6f))
            k < 3.6f -> wall to h * 0.62f
            else -> lerp2(floatArrayOf(wall, h * 0.62f), home, ease((k - 3.6f) / 0.8f))
        }
        e.update(x, y)
        picture?.let { canvas.drawBitmap(it.bitmap, 0f, 0f, null) } ?: canvas.drawColor(0xFF151826.toInt())
        e.draw(canvas, x, y, r)
        cursorPaint.shader = RadialGradient(x - r * 0.35f, y - r * 0.4f, r * 1.4f, intArrayOf(0xEEFFFFFF.toInt(), 0x88CFE6FF.toInt(), 0x663A4A66), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(x, y, r, cursorPaint)
        rimPaint.strokeWidth = density
        rimPaint.color = 0x99FFFFFF.toInt()
        canvas.drawCircle(x, y, r, rimPaint)
        e.drawOver(canvas, x, y, r)
    }

    private fun ease(f: Float): Float {
        val c = f.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    private fun lerp2(a: FloatArray, b: FloatArray, f: Float): Pair<Float, Float> = (a[0] + (b[0] - a[0]) * f) to (a[1] + (b[1] - a[1]) * f)
}

package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import kotlin.math.*
import org.json.JSONObject
import org.json.JSONTokener

internal enum class PanelPaletteStyle(val id: String, val title: String, val hint: String) {
    TONAL_SPOT("TONAL_SPOT", "Calm", "Balanced tones"),
    VIBRANT("VIBRANT", "Vivid", "Stronger colour"),
    EXPRESSIVE("EXPRESSIVE", "Expressive", "Contrasting accents"),
    FRUIT_SALAD("FRUIT_SALAD", "Shifted", "Shifted accent hues"),
    RAINBOW("RAINBOW", "Rainbow", "A wider range of hues"),
    SPRITZ("SPRITZ", "Muted", "Soft grey tones");
    companion object { fun from(id: String?) = entries.find { it.id == id } ?: TONAL_SPOT }
}

internal data class PanelPalettePreset(val title: String, val colour: Int, val style: PanelPaletteStyle)
internal data class PixelPanelLook(val paletteOn: Boolean, val paletteColour: Int, val paletteStyle: PanelPaletteStyle)

/**
 * Pixel panel colours: the colour of the lit tiles, slider and buttons of the Pixel's own Quick Settings, set
 * through Android's palette (which recolours the whole phone). Android paints it, so it is there at once.
 * A colour layer of ours on the tiles, and a backdrop behind the panel, were tried and taken out on 2026-11-23:
 * see docs/notes/pixel-panel.md before trying either again.
 */
internal object PixelPanelSettings {
    const val KEY_PALETTE_ON = "pixel_panel_palette_on"
    const val KEY_PALETTE_COLOUR = "pixel_panel_palette_colour"
    const val KEY_PALETTE_STYLE = "pixel_panel_palette_style"
    /** What Android's palette held before ours, to put back; never carried to another phone. */
    const val REMEMBERED = "pixel_panel_palette_remembered"
    const val DEFAULT_PALETTE_COLOUR = 0x7C4DFF
    /** Settings of the removed tile colour and backdrop, cleared once so backups do not carry them. */
    val REMOVED_KEYS = listOf("backdrop_on","gel_on","gradient","backdrop_strength","gel_strength","angle","hue_a","hue_b",
        "overlay_op_before").map { "pixel_panel_"+it }
    val PRESETS = listOf(
        PanelPalettePreset("Teal", 0x00BFA5, PanelPaletteStyle.VIBRANT),
        PanelPalettePreset("Pink", 0xE91E63, PanelPaletteStyle.EXPRESSIVE),
        PanelPalettePreset("Violet", DEFAULT_PALETTE_COLOUR, PanelPaletteStyle.TONAL_SPOT)
    )
    fun concerns(key: String?) = key?.startsWith("pixel_panel_") == true
    fun read(preferences: SharedPreferences) = with(preferences) {
        PixelPanelLook(getBoolean(KEY_PALETTE_ON,false), getInt(KEY_PALETTE_COLOUR,DEFAULT_PALETTE_COLOUR) and 0xffffff,
            PanelPaletteStyle.from(getString(KEY_PALETTE_STYLE,null)))
    }
    fun colourForHue(hue: Int) = hsv(hue,1.0,1.0) and 0xffffff
    fun hueOf(colour: Int): Int {
        val r = colour ushr 16 and 255
        val g = colour ushr 8 and 255
        val b = colour and 255
        val top = maxOf(r,g,b)
        val diff = (top - minOf(r,g,b)).toDouble()
        if (diff == 0.0) return 0
        val sector = when(top) { r -> (g-b)/diff; g -> 2+(b-r)/diff; else -> 4+(r-g)/diff }
        return ((sector*60).roundToInt()+360)%360
    }
}

private fun hsv(hue: Int, saturation: Double, value: Double): Int {
    fun channel(n: Int): Int {
        val k = (n + Math.floorMod(hue,360)/60.0)%6
        return (255*value*(1-saturation*max(0.0,minOf(k,4-k,1.0)))).roundToInt()
    }
    return (255 shl 24) or (channel(5) shl 16) or (channel(3) shl 8) or channel(1)
}

// Keep scalar tokens verbatim so unknown numbers retain precision and type.
private val scalarString = """ "(?:[^"\\\x00-\x1f]|\\(?:["\\/bfnrt]|u[0-9a-fA-F]{4}))*" """.trim()
private val member = Regex("""\s*($scalarString)\s*:\s*($scalarString|-?(?:0|[1-9][0-9]*)(?:\.[0-9]+)?(?:[eE][+-]?[0-9]+)?)\s*""")
private fun flatObject(json: String?): LinkedHashMap<String,String>? {
    val body = json?.trim() ?: return null
    if (!body.startsWith('{') || !body.endsWith('}')) return null
    val fields = linkedMapOf<String,String>()
    val content = body.substring(1,body.length-1)
    if (content.isBlank()) return fields
    var index = 0
    while (true) {
        val m = member.matchAt(content,index) ?: return null
        val key = JSONTokener(m.groupValues[1]).nextValue() as String
        if (fields.put(key,m.groupValues[2]) != null) return null
        index = m.range.last+1
        if (index == content.length) return fields
        if (content[index++] != ',') return null
    }
}
private fun Map<String,String>.encode() = entries.joinToString(",", "{","}") { JSONObject.quote(it.key)+":"+it.value }
private fun equalScalar(a: String?, b: String?) = a == b || (a?.startsWith('"') == true && b?.startsWith('"') == true &&
    JSONTokener(a).nextValue() == JSONTokener(b).nextValue())
internal data class PanelPaletteWrite(val json: String, val remembered: String)
private val paletteFields = listOf("system_palette","accent_color","color_source","theme_style").map { "android.theme.customization."+it }
internal fun mergePanelPalette(liveJson: String?, colour: Int, style: PanelPaletteStyle) =
    mergePanelPalette(liveJson,colour,style,null)
internal fun mergePanelPalette(liveJson: String?, colour: Int, style: PanelPaletteStyle, remembered: String?): PanelPaletteWrite? {
    val live = flatObject(liveJson) ?: return null
    val previous = flatObject(remembered)
    if (remembered != null && previous == null) return null
    val record = linkedMapOf<String,String>()
    val hex = "%06X".format(java.util.Locale.ROOT, colour and 0xffffff)
    for ((key,value) in paletteFields.zip(listOf(hex,hex,"preset",style.id))) {
        val old = if (previous?.containsKey(key) == true && equalScalar(live[key],previous[key])) previous["before."+key] else live[key]
        if (old != null) record["before."+key] = old
        val token = JSONObject.quote(value)
        live[key] = token
        record[key] = token
    }
    return PanelPaletteWrite(live.encode(), record.encode())
}
internal fun panelPaletteReadable(json: String?) = flatObject(json) != null
internal fun restorePanelPalette(liveJson: String?, remembered: String?): String? {
    val live = flatObject(liveJson) ?: return null
    val record = flatObject(remembered) ?: return null
    var changed = false
    for (key in paletteFields) {
        if (key !in record || !equalScalar(live[key],record[key])) continue
        val before = record["before."+key]
        if (equalScalar(live[key],before)) continue
        if (before == null) live.remove(key) else live[key] = before
        changed = true
    }
    return if (changed) live.encode() else null
}

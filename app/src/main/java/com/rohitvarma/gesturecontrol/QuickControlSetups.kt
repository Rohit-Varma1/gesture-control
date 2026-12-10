package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/** One saved setup of a panel: its look settings, and its colours as last seen on screen. */
internal data class PanelSetup(
    val id: Long,
    val name: String,
    val values: Map<String, Any?>,
    // The setup's lit colour and its body's colour, read off the panel as it was drawn
    // (`PanelSwatch`), for the dots under the card; null until it has been seen once.
    val lit: Int? = null,
    val body: Int? = null,
)

/**
 * Saved combinations of everything about how a panel looks, switched from the panel itself
 * (Quick Controls, 2026-10-25, then Quick Apps, 2026-10-26). Since 2026-11-04 a saved setup
 * changes only on Update ([updateActive]) or Save as new, in every panel: trying looks, Done,
 * closing and switching ([wear]) never write into it (it used to follow them, and a look being
 * tried replaced the setup it was tried on). A setup holds every setting for
 * which [isLookKey] is true; everything else (what is on the panel) is the same in every setup.
 * Stored in the main preferences (so a backup or QR code carries them) as JSON under [KEY].
 */
internal open class PanelSetups(
    val KEY: String,
    val KEY_ACTIVE: String,
    private val lookKey: (String) -> Boolean,
    private val name: (Map<String, Any?>) -> String,
    // Called after a setup was put back, to drop cached dials.
    private val restored: () -> Unit = {},
    /**
     * At most this many. The panels keep 10 (was 8; Rohit asked for 10, 2026-10-26), so their Saved tab and dots stay
     * one short row; the keyboard sheet's Saved list scrolls, so it holds more ([KeyboardSetups]).
     */
    val MAX: Int = 10,
) {

    /** Whether [key] is part of how the panel looks (and so of a setup). */
    fun isLookKey(key: String): Boolean = key != KEY && key != KEY_ACTIVE && lookKey(key)

    /** Every look setting as it is now. */
    fun snapshot(preferences: SharedPreferences): Map<String, Any?> =
        preferences.all.filterKeys(::isLookKey)

    /**
     * Puts [values] back exactly: look settings it does not hold are removed (so they read as
     * their defaults, as they did when it was saved), and the cached dials are read again.
     */
    fun restore(preferences: SharedPreferences, values: Map<String, Any?>) {
        val stale = preferences.all.keys.filter { isLookKey(it) && it !in values }
        preferences.edit {
            stale.forEach { remove(it) }
            values.forEach { (key, value) ->
                if (!isLookKey(key)) return@forEach
                when (value) {
                    is String -> putString(key, value)
                    is Int -> putInt(key, value)
                    is Long -> putLong(key, value)
                    is Float -> putFloat(key, value)
                    is Boolean -> putBoolean(key, value)
                    is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                    null -> remove(key)
                }
            }
        }
        restored()
    }

    open fun read(preferences: SharedPreferences): List<PanelSetup> {
        val text = runCatching { preferences.getString(KEY, null) }.getOrNull() ?: return emptyList()
        return runCatching {
            val array = JSONArray(text)
            (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                PanelSetup(
                    item.getLong("id"),
                    item.optString("name"),
                    // A setting that has since left the setups (Names under round keys, 2026-11-17) is
                    // dropped, or every setup saved with it would read as changed for good.
                    decode(item.getJSONObject("values")).filterKeys(::isLookKey),
                    lit = if (item.has("lit")) item.getInt("lit") else null,
                    body = if (item.has("body")) item.getInt("body") else null,
                )
            }
        }.getOrDefault(emptyList())
    }

    // A value of another type (a hand-edited or old backup) reads as none, never stopping the panel.
    fun active(preferences: SharedPreferences): Long = runCatching { preferences.getLong(KEY_ACTIVE, -1L) }.getOrDefault(-1L)

    private fun write(preferences: SharedPreferences, setups: List<PanelSetup>, active: Long) {
        val array = JSONArray()
        setups.forEach { setup ->
            val item = JSONObject().put("id", setup.id).put("name", setup.name).put("values", encode(setup.values))
            setup.lit?.let { item.put("lit", it) }
            setup.body?.let { item.put("body", it) }
            array.put(item)
        }
        preferences.edit {
            putString(KEY, array.toString())
            putLong(KEY_ACTIVE, active)
        }
    }

    /**
     * The setups, starting one from the panel as it is the first time they are asked for, so
     * there is always one (the active one) to come back to.
     */
    fun ensure(preferences: SharedPreferences): List<PanelSetup> {
        val setups = read(preferences)
        if (setups.isNotEmpty()) {
            if (setups.none { it.id == active(preferences) }) write(preferences, setups, setups.first().id)
            return setups
        }
        val first = make(preferences, id = 1L, others = emptyList())
        write(preferences, listOf(first), first.id)
        return listOf(first)
    }

    /** The active setup takes the panel's look as it is now (after a change in the strip or in Settings). */
    fun updateActive(preferences: SharedPreferences) {
        val setups = ensure(preferences)
        val active = active(preferences)
        write(preferences, setups.map { if (it.id == active) make(preferences, it.id, others = setups, keep = it) else it }, active)
    }

    /**
     * Puts on [id] as it was saved, without saving the look being left into the setup worn
     * before (the keyboard's setups: they change only when saved). False when there is no such setup.
     */
    fun wear(preferences: SharedPreferences, id: Long): Boolean {
        val target = ensure(preferences).firstOrNull { it.id == id } ?: return false
        restore(preferences, target.values)
        preferences.edit { putLong(KEY_ACTIVE, id) }
        return true
    }

    /** Whether the look worn now differs from what the active setup holds. */
    fun isModified(preferences: SharedPreferences): Boolean {
        val active = active(preferences)
        val setup = read(preferences).firstOrNull { it.id == active } ?: return false
        return setup.values != snapshot(preferences)
    }

    /** Saves the look as it is now as a new setup and makes it the active one; null when full. */
    fun saveNew(preferences: SharedPreferences): PanelSetup? {
        val setups = ensure(preferences)
        if (setups.size >= MAX) return null
        val setup = make(preferences, id = (setups.maxOf { it.id }) + 1, others = setups)
        write(preferences, setups + setup, setup.id)
        return setup
    }

    /**
     * Removes [id], never the last one. Deleting the setup worn now puts on its neighbour (the one
     * before it, or after it if it was first): the panel then wears what the active setup holds,
     * so the next save never writes this look over another setup (it did, before 0.37.77).
     * Returns whether the panel's look changed.
     */
    fun delete(preferences: SharedPreferences, id: Long): Boolean {
        val setups = ensure(preferences)
        val index = setups.indexOfFirst { it.id == id }
        if (setups.size <= 1 || index < 0) return false
        val left = setups.filter { it.id != id }
        if (active(preferences) != id) {
            write(preferences, left, active(preferences))
            return false
        }
        val next = left[(index - 1).coerceAtLeast(0)]
        write(preferences, left, next.id)
        restore(preferences, next.values)
        return true
    }

    /** The colours the active setup was just seen in on screen, for its dot. */
    /** Keeps [lit] and [body] for [id]'s dot; false (nothing kept) while a look is being tried on it. */
    fun noteSwatch(preferences: SharedPreferences, id: Long, lit: Int, body: Int): Boolean {
        // A look being tried is not the setup's: its colours would be the wrong ones on its dot.
        if (id == active(preferences) && isModified(preferences)) return false
        val setups = read(preferences)
        if (setups.none { it.id == id }) return false
        write(preferences, setups.map { if (it.id == id) it.copy(lit = lit, body = body) else it }, active(preferences))
        return true
    }

    private fun make(preferences: SharedPreferences, id: Long, others: List<PanelSetup>, keep: PanelSetup? = null): PanelSetup {
        val values = snapshot(preferences)
        // Its colours stay until it is seen again, unless its look changed.
        val same = keep != null && keep.values == values
        return PanelSetup(id, uniqueName(nameOf(values), others.filter { it.id != id }), values, lit = keep?.lit.takeIf { same }, body = keep?.body.takeIf { same })
    }

    /** [base], or "[base] 2", "[base] 3"… when another setup already has that name. */
    internal fun uniqueName(base: String, others: List<PanelSetup>): String {
        val taken = others.map { it.name }.toSet()
        if (base !in taken) return base
        var n = 2
        while ("$base $n" in taken) n++
        return "$base $n"
    }

    fun nameOf(values: Map<String, Any?>): String = name(values)

    private fun encode(values: Map<String, Any?>): JSONObject {
        val json = JSONObject()
        values.forEach { (key, value) ->
            val typed = when (value) {
                is String -> JSONObject().put("t", "s").put("v", value)
                is Int -> JSONObject().put("t", "i").put("v", value)
                is Long -> JSONObject().put("t", "l").put("v", value)
                is Float -> JSONObject().put("t", "f").put("v", value.toDouble())
                is Boolean -> JSONObject().put("t", "b").put("v", value)
                is Set<*> -> JSONObject().put("t", "ss").put("v", JSONArray(value.filterIsInstance<String>()))
                else -> null
            }
            if (typed != null) json.put(key, typed)
        }
        return json
    }

    private fun decode(json: JSONObject): Map<String, Any?> {
        val values = LinkedHashMap<String, Any?>()
        json.keys().forEach { key ->
            val typed = json.optJSONObject(key) ?: return@forEach
            values[key] = when (typed.optString("t")) {
                "s" -> typed.getString("v")
                "i" -> typed.getInt("v")
                "l" -> typed.getLong("v")
                "f" -> typed.getDouble("v").toFloat()
                "b" -> typed.getBoolean("v")
                "ss" -> typed.getJSONArray("v").let { array -> (0 until array.length()).map(array::getString).toSet() }
                else -> return@forEach
            }
        }
        return values
    }
}

/**
 * Quick Controls' setups (design drafts, "love it"):
 * the layout, the look with its own dials and colours, the colour style with its palettes, the
 * border with its dials and kinds, and the level and media backgrounds. Which switches show,
 * their order, the timeouts and the rows that are switched on are the panel's contents, not its
 * look. The slab materials' dials (`quick_material_...`) belong to Quick Apps' setups.
 */
internal object QuickControlSetups : PanelSetups(
    KEY = "quick_control_setups_v1",
    KEY_ACTIVE = "quick_control_setups_active",
    lookKey = { key ->
        when {
            key.startsWith("quick_control_setups") -> false
            key.startsWith("quick_control_") -> key !in QUICK_CONTROLS_CONTENT
            // A crafted look's own dials and colours ("quick_craft_<look>_..."): only Quick Controls has them.
            key.startsWith("quick_craft_") -> true
            else -> false
        }
    },
    name = { values ->
        val stored = values[QuickControlMaterialPreference.KEY] as? String
        val look = QuickControlCraft.fromStorage(stored)?.displayName
            ?: QuickControlMaterialPreference.fromStorage(stored)?.let { material ->
                QuickAppsInterior.entries.firstOrNull { it.material == material }?.displayName
            }
            ?: "Your glass"
        val layout = QuickControlLayout.fromPreference(values[GestureControlPreferences.KEY_QUICK_CONTROL_LAYOUT] as? String)
        "$look · ${layout.displayName}"
    },
    restored = { MaterialTuning.forgetCrafts() },
    // Rohit, 2026-11-15, had filled the ten ("why is it not allowing me to save new"). The Saved row scrolls; the dots show three.
    MAX = 30,
)

/** The programs every saved Quick Controls setup draws with, to compile ahead of a switch. */
internal fun QuickControlSetups.looks(preferences: SharedPreferences): List<MaterialLook> =
    read(preferences).mapNotNull { setup ->
        val stored = setup.values[QuickControlMaterialPreference.KEY] as? String
        val craft = QuickControlCraft.fromStorage(stored)
        val material = QuickControlMaterialPreference.fromStorage(stored).takeIf { craft == null }
        if (craft == null && material == null) return@mapNotNull null
        val border = QuickControlBorder.fromStorage(setup.values[QuickControlBorderPreference.KEY] as? String)
            ?.takeIf { QuickControlBorder.fits(craft) }
        val style = QuickControlColourStyle.fromStorage(setup.values[QuickControlColourStylePreference.KEY_STYLE] as? String)
        MaterialLook(material, craft, slim = material != null, border = border, round27 = if (craft != null && style.whiteInk) style.mode else 0)
    }.distinct()

// Quick Controls settings that are about what is on the panel, not how it looks.
private val QUICK_CONTROLS_CONTENT = setOf(
    GestureControlPreferences.KEY_QUICK_CONTROL_ITEMS,
    "quick_control_items_known",
    "quick_control_small_item_order",
    "quick_control_timeout_usual_ms",
    "quick_control_timeout_longer_ms",
    "quick_control_adb_row",
    "quick_control_refresh_rate_button",
    "quick_control_call_above_media",
    "quick_control_output_chip",
    "quick_control_panel",
    "quick_control_command",
    // How a finger moves the small level bars: the same in every setup.
    GestureControlPreferences.KEY_QUICK_CONTROL_SLIDE_DISTANCE,
    // Names under round keys: one switch for every look (Rohit, 2026-11-17: turning it on and
    // tapping Update in each setup was confusing). A setup saved with it no longer changes it.
    GestureControlPreferences.KEY_QUICK_CONTROL_KEY_NAMES,
    // The Ringer pill's style (Slide, Words, Long-press only, Knob): how the pill is worked, one choice for
    // every look. Rohit, 2026-11-26: with it kept per setup, each switch of look put back that setup's
    // style, so his Knob "keeps turning off" (all eleven of his setups held Slide).
    RingerPillStyle.KEY,
)

/**
 * Quick Apps' setups (2026-10-26): the interior with its own dials and colours, the glass, the
 * background and its dim style with their dials, the card effects and the icon size. The apps,
 * folders, shortcuts, their order, icon packs and the timeout are what is on the panel.
 */
internal object QuickAppsSetups : PanelSetups(
    KEY = "quick_apps_setups_v1",
    KEY_ACTIVE = "quick_apps_setups_active",
    lookKey = { key ->
        when {
            key.startsWith("quick_apps_setups") -> false
            key.startsWith("quick_apps_") -> key !in QUICK_APPS_CONTENT
            // A material's own dials and colours: Quick Apps' interiors (Quick Controls' slabs share them).
            key.startsWith("quick_material_") -> true
            else -> false
        }
    },
    name = { values ->
        QuickAppsInterior.fromPreference(values[KEY_QUICK_APPS_INTERIOR] as? String).displayName
    },
    restored = { MaterialTuning.forgetMaterials() },
    // Rohit, 2026-11-15, had filled the ten ("why is it not allowing me to save new"). The Saved row scrolls; the dots show three.
    MAX = 30,
)

/** The programs every saved Quick Apps setup draws with, to compile ahead of a switch. */
internal fun QuickAppsSetups.looks(preferences: SharedPreferences): List<MaterialLook> =
    read(preferences).mapNotNull { setup ->
        QuickAppsInterior.fromPreference(setup.values[KEY_QUICK_APPS_INTERIOR] as? String).material
            ?.let { MaterialLook(it, craft = null) }
    }.distinct()

private val QUICK_APPS_CONTENT = setOf(
    GestureControlPreferences.KEY_QUICK_APPS_NOW_PLAYING,
    GestureControlPreferences.KEY_QUICK_APPS_TIMEOUT,
    GestureControlPreferences.KEY_QUICK_APPS_SHOW_RECENTS,
    GestureControlPreferences.KEY_QUICK_APPS_ROWS,
    GestureControlPreferences.KEY_QUICK_APPS_FOLDER_TAP_OPENS_APP,
    "quick_apps_folder_id",
    "quick_apps_panel",
)

/**
 * Visual Recents' setups (2026-10-27, Rohit: "lets build visual recents look strip directly"):
 * the card look with its dials, the layout, the opening with its dials and speed, opening an app,
 * Clear all's place and sweep, the background with its blur and darkness, and the app menu's
 * look. Which apps show is Android's, so nothing of Visual Recents is content.
 */
internal object VisualRecentsSetups : PanelSetups(
    KEY = "visual_recents_setups_v1",
    KEY_ACTIVE = "visual_recents_setups_active",
    lookKey = { key ->
        when {
            key.startsWith("visual_recents_setups") -> false
            key.startsWith("visual_recents_") -> true
            key.startsWith("recent_app_actions") -> true
            else -> false
        }
    },
    // Card look and opening, the two things that tell setups apart at a glance; the layout only
    // when it is not Grid (2026-10-27: a setup that changed only its opening was named "Aura · Grid").
    name = { values ->
        val look = RecentsCardLook.fromPreference(values[GestureControlPreferences.KEY_RECENTS_CARD_LOOK] as? String)
        val layout = RecentsLayout.fromPreference(values[GestureControlPreferences.KEY_RECENTS_LAYOUT] as? String)
        val opening = RecentsMotion.fromPreference(values[GestureControlPreferences.KEY_RECENTS_MOTION] as? String)
        buildString {
            append(look.displayName).append(" · ").append(opening.displayName)
            if (layout != RecentsLayout.GRID) append(" · ").append(layout.displayName)
        }
    },
    MAX = 30,
)

/** How the setup dots under a panel are drawn (2026-10-26: Rohit marked all seven drafts Build). */
internal enum class SetupDotStyle(val storageValue: String, val displayName: String, val hint: String) {
    FROSTED("frosted", "Frosted pill", "Dots on a pill of frosted glass, the worn one a capsule of its colour."),
    BEADS("beads", "Glass beads", "Small glass beads; the worn one lights from inside and swells."),
    LIQUID("liquid", "Liquid", "One lit capsule that stretches from dot to dot as you switch."),
    HAIRLINE("hairline", "Hairline", "A fine line under the panel with a lit segment that glides."),
    SWATCHES("swatches", "Swatches", "A tiny panel in each setup's own colours; the worn one lifts."),
    RIM("rim", "Rim", "Dots set into the panel's bottom edge, the worn one glowing."),
    NAMES("names", "Names", "The setups' names as small chips."),
    ;

    companion object {
        /** Both panels' style, set in Settings; a panel's own (picked in its strip) wins. */
        const val KEY = "panel_setup_dot_style"
        const val QUICK_CONTROLS = "quick_controls"
        const val QUICK_APPS = "quick_apps"
        const val VISUAL_RECENTS = "visual_recents"

        fun panelKey(panel: String) = "${KEY}_$panel"

        private fun parse(value: String?) = value?.let { v -> entries.firstOrNull { it.storageValue == v } }

        fun read(preferences: SharedPreferences, panel: String? = null): SetupDotStyle =
            panel?.let { parse(preferences.getString(panelKey(it), null)) } ?: parse(preferences.getString(KEY, null)) ?: FROSTED

        /** From a panel's strip: that panel only. */
        fun choose(preferences: SharedPreferences, panel: String, style: SetupDotStyle) =
            preferences.edit { putString(panelKey(panel), style.storageValue) }

        /** From Settings: both panels. */
        fun chooseForBoth(preferences: SharedPreferences, style: SetupDotStyle) = preferences.edit {
            putString(KEY, style.storageValue)
            remove(panelKey(QUICK_CONTROLS))
            remove(panelKey(QUICK_APPS))
            remove(panelKey(VISUAL_RECENTS))
        }
    }
}

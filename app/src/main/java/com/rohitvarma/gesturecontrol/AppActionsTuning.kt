package com.rohitvarma.gesturecontrol

import android.content.SharedPreferences
import android.os.Build
import androidx.compose.animation.core.SpringSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.edit

/** The app menu looks the dials below apply to. */
internal val TunableAppActionsLooks = RecentAppActionsLook.entries.toSet()

/**
 * A dial for the app menu looks. [look] null means it applies to every look in
 * [TunableAppActionsLooks]; otherwise only to that one.
 */
internal enum class AppActionsParam(
    val key: String,
    val label: String,
    val hint: String,
    val min: Int,
    val max: Int,
    val default: Int,
    val look: RecentAppActionsLook? = null,
) {
    LENGTH("app_actions_length_percent", "Length", "How long opening and closing take", 50, 250, 100),
    BOUNCE("app_actions_bounce_percent", "Bounce", "Springy overshoot as things settle; 0 is none", 0, 200, 100),
    BLUR("app_actions_blur_percent", "Background blur", "How far the screen behind falls out of focus", 0, 200, 100),
    DARKNESS("app_actions_darkness_percent", "Darkness", "How much the screen behind dims", 0, 200, 100),
    GLOW("app_actions_glow_percent", "Glow", "Coloured light around the menu; 0 is none", 0, 200, 100),
    AURORA_FLOW("app_actions_aurora_flow_percent", "Flow", "How fast the curtains drift; 0 holds them still", 0, 200, 100, RecentAppActionsLook.AURORA),
    AURORA_HEIGHT("app_actions_aurora_height_percent", "Curtain height", "How high the aurora reaches above the ridge", 40, 160, 100, RecentAppActionsLook.AURORA),
    LAKE_MOON("app_actions_lake_moon_glow_percent", "Moon glow", "The moon's halo and its light on the water; 0 is none", 0, 200, 100, RecentAppActionsLook.NIGHT_LAKE),
    LAKE_SHIMMER("app_actions_lake_shimmer_percent", "Shimmer", "How much the lake ripples and the moonlight wavers; 0 is a still mirror", 0, 200, 100, RecentAppActionsLook.NIGHT_LAKE),
    FLIP_DEPTH("app_actions_flip_depth_percent", "Turn depth", "How much perspective the card shows as it turns; 0 turns it flat", 0, 200, 100, RecentAppActionsLook.CARD_FLIP),
    FLIP_TINT("app_actions_flip_tint_percent", "Glass tint", "How much of the app's colour tints the glass; 0 is none", 0, 200, 100, RecentAppActionsLook.CARD_FLIP),
    LIFT_POUR("app_actions_lift_pour_percent", "Pour", "How liquid the glass is as it pours out of the card; 0 simply grows the panel", 0, 200, 100, RecentAppActionsLook.LIFT),
    LIFT_SHADOW("app_actions_lift_shadow_percent", "Shadow", "How deep the lifted card's and the glass's shadows are; 0 is none", 0, 200, 100, RecentAppActionsLook.LIFT),
    DRAWER_TILT("app_actions_drawer_tilt_percent", "Tilt", "How far the card's face tilts back on its hinge; 0 keeps it flat", 0, 200, 100, RecentAppActionsLook.DRAWER),
    DRAWER_DEPTH("app_actions_drawer_depth_percent", "Drawer depth", "How deep the drawer's walls and pressed-in keys look; 0 is flat", 0, 200, 100, RecentAppActionsLook.DRAWER),
    LIQUID_CAPSULE_LIQUID("app_actions_liquid_capsule_liquid_percent", "Liquid", "How gooey the neck that pours the name into the capsule is; 0 is none", 0, 200, 100, RecentAppActionsLook.LIQUID_CAPSULE),
    LIQUID_CAPSULE_TINT("app_actions_liquid_capsule_tint_percent", "Glass tint", "How much of the app's colour is in the glass; 0 is clear", 0, 200, 100, RecentAppActionsLook.LIQUID_CAPSULE),
    FOLIO_HINGE("app_actions_folio_hinge_percent", "Hinge angle", "How deep the 3D book swing and V-fold angle are; 0 opens flat", 0, 180, 100, RecentAppActionsLook.GLASS_FOLIO),
    FOLIO_SPINE("app_actions_folio_spine_percent", "Spine glow", "Luminous light along the vertical glass hinge; 0 is none", 0, 200, 100, RecentAppActionsLook.GLASS_FOLIO),
    JEWELS_RIPPLE("app_actions_jewels_ripple_percent", "Optical ripple", "How strong the expanding glass swell ring is as the menu opens; 0 is none", 0, 200, 100, RecentAppActionsLook.FLOATING_JEWELS),
    JEWELS_DEPTH("app_actions_jewels_depth_percent", "Glass depth", "How glossy and caustic each floating liquid-glass cushion looks; 0 is flat smoked glass", 0, 200, 100, RecentAppActionsLook.FLOATING_JEWELS),
    CURL_RADIUS("app_actions_curl_radius_percent", "Roll size", "How thick the 3D rolling glass cylinder looks while unrolling; 0 opens flat", 0, 180, 100, RecentAppActionsLook.GLASS_CURL),
    CURL_EDGE_LIGHT("app_actions_curl_edge_light_percent", "Edge light", "App-tinted glow along the sheet's left rail and crest; 0 is none", 0, 200, 100, RecentAppActionsLook.GLASS_CURL),
    JADE_RICHNESS("app_actions_jade_richness_percent", "Jade depth", "How rich the emerald-jade tone is inside the glass tabs; 0 is dark glass", 0, 200, 100, RecentAppActionsLook.JADE_BOOKEND),
    JADE_SPINE("app_actions_jade_spine_percent", "Spine glow", "Luminous emerald highlight on the vertical spine; 0 is none", 0, 200, 100, RecentAppActionsLook.JADE_BOOKEND),
    ;

    fun appliesTo(selected: RecentAppActionsLook): Boolean =
        selected in TunableAppActionsLooks && (look == null || look == selected)
}

internal enum class AppActionsPreset(val displayName: String, val values: Map<AppActionsParam, Int>) {
    STANDARD("Standard", emptyMap()),
    CALM(
        "Calm",
        mapOf(
            AppActionsParam.LENGTH to 120,
            AppActionsParam.BOUNCE to 20,
            AppActionsParam.GLOW to 0,
            AppActionsParam.AURORA_FLOW to 50,
        ),
    ),
    ;

    fun value(param: AppActionsParam): Int = values[param] ?: param.default
}

@Stable
internal class AppActionsTuning(private val values: Map<AppActionsParam, Int> = emptyMap()) {
    fun percent(param: AppActionsParam): Int = values[param] ?: param.default
    fun fraction(param: AppActionsParam): Float = percent(param) / 100f

    private val length get() = fraction(AppActionsParam.LENGTH).coerceAtLeast(0.2f)

    /** A spring whose [damping] is the look's own at Bounce 100%, stretched by Length. */
    fun spring(damping: Float, stiffness: Float): SpringSpec<Float> {
        val bounce = fraction(AppActionsParam.BOUNCE)
        val tuned = if (bounce <= 1f) {
            1f + (damping - 1f) * bounce
        } else {
            damping - damping * 0.4f * (bounce - 1f)
        }
        return androidx.compose.animation.core.spring(tuned.coerceIn(0.25f, 1f), stiffness / (length * length))
    }

    /** Closing never bounces; it only follows Length. */
    fun settle(stiffness: Float): SpringSpec<Float> =
        androidx.compose.animation.core.spring(1f, stiffness / (length * length))

    fun millis(base: Int): Long = (base * length).toLong()

    companion object {
        fun read(preferences: SharedPreferences) = AppActionsTuning(
            AppActionsParam.entries.associateWith { param ->
                preferences.getInt(param.key, param.default).coerceIn(param.min, param.max)
            },
        )

        fun apply(preferences: SharedPreferences, preset: AppActionsPreset) {
            preferences.edit {
                AppActionsParam.entries.forEach { putInt(it.key, preset.value(it)) }
            }
        }
    }
}

internal val LocalAppActionsTuning = staticCompositionLocalOf { AppActionsTuning() }

/** The app menu dials, following any change made in Settings. */
@Composable
internal fun rememberAppActionsTuning(): AppActionsTuning {
    val context = LocalContext.current
    val preferences = remember(context) { GestureControlPreferences.preferences(context) }
    var tuning by remember(preferences) { mutableStateOf(AppActionsTuning.read(preferences)) }
    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { shared, key ->
            if (key != null && key.startsWith("app_actions_")) tuning = AppActionsTuning.read(shared)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return tuning
}

/** What the screen behind an app menu does: [floatValue] (0 to about 2) sinks it out of focus. */
@Stable
internal class ActionsBackdrop {
    var floatValue by mutableFloatStateOf(0f)
    /** Live blurred wallpaper/screen snapshot when available, used by optical-refraction menus (Floating Jewels). */
    var backdropPicture by mutableStateOf<android.graphics.Bitmap?>(null)
    /** Optional Android 13+ optical RenderEffect (e.g. Floating Jewels' expanding ripple) chained over the blur. */
    var opticalEffect by mutableStateOf<android.graphics.RenderEffect?>(null)
}

/** Recents (or Quick Apps) behind an app menu sinks back and falls out of focus. */
internal fun Modifier.recentsBackdropBlur(backdrop: ActionsBackdrop): Modifier = graphicsLayer {
    val amount = backdrop.floatValue
    val scale = 1f - 0.05f * amount.coerceAtMost(1.4f)
    scaleX = scale
    scaleY = scale
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return@graphicsLayer
    val blur = if (amount > 0.01f) {
        val radius = 22.dp.toPx() * amount
        android.graphics.RenderEffect.createBlurEffect(radius, radius, android.graphics.Shader.TileMode.DECAL)
    } else {
        null
    }
    val optical = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) backdrop.opticalEffect else null
    renderEffect = when {
        optical != null && blur != null -> android.graphics.RenderEffect.createChainEffect(optical, blur).asComposeRenderEffect()
        optical != null -> optical.asComposeRenderEffect()
        blur != null -> blur.asComposeRenderEffect()
        else -> null
    }
}

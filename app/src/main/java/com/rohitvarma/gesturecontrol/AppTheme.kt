package com.rohitvarma.gesturecontrol

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlin.math.roundToInt
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

internal enum class AppThemeMode(
    val storageValue: String,
    val displayName: String,
) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark"),
    ;

    companion object {
        fun fromPreference(value: String?): AppThemeMode = entries.firstOrNull {
            it.storageValue == value
        } ?: SYSTEM
    }
}

/** How the themes are grouped under Appearance. */
internal enum class ThemeFamily(val title: String, val hint: String) {
    COLOURED("Coloured", "The whole screen carries the colour"),
    GRADIENT("Gradients", "A painted sky behind every screen; cards turn to glass over it"),
    LIVING("Living", "Very slow light that drifts behind the screen; still in Battery Saver"),
    WALLPAPER("Your wallpaper", "The theme comes from your own screen"),
}

internal enum class AppThemePreset(
    val storageValue: String,
    val displayName: String,
    val description: String,
    val family: ThemeFamily,
    val primaryArgb: Long,
    val accentArgb: Long,
    val darkBackgroundArgb: Long,
    val darkSurfaceArgb: Long,
    val darkSurfaceHighArgb: Long,
    val backdrop: ThemeBackdrop = ThemeBackdrop.Solid,
    // Light mode's accent, for themes whose own accent is white and would vanish there.
    val lightPrimaryArgb: Long? = null,
) {
    DEEP_SEA(
        "deep_sea", "Deep Sea", "Teal water with a coral spark", ThemeFamily.COLOURED,
        0xFF5CE1E6, 0xFFFF8A6B, 0xFF06212B, 0xFF0C2F3B, 0xFF13404F,
    ),
    PLUM_VELVET(
        "plum_velvet", "Plum Velvet", "Velvet plum with a gold thread", ThemeFamily.COLOURED,
        0xFFE29BFF, 0xFFF6C667, 0xFF170A1F, 0xFF24112F, 0xFF331843,
    ),
    BORDEAUX(
        "bordeaux", "Bordeaux", "Wine red and champagne", ThemeFamily.COLOURED,
        0xFFFF7A93, 0xFFF2C49B, 0xFF1A070C, 0xFF2A0D15, 0xFF3B1520,
    ),
    MOSS(
        "moss", "Moss", "Forest-floor greens with amber light", ThemeFamily.COLOURED,
        0xFFA6D99B, 0xFFE9B872, 0xFF0C1510, 0xFF142219, 0xFF1D3024,
    ),
    ESPRESSO(
        "espresso", "Espresso", "Coffee browns, caramel and cream", ThemeFamily.COLOURED,
        0xFFE7B07A, 0xFFF3E3C3, 0xFF140E0B, 0xFF221913, 0xFF30241C,
    ),
    NORD(
        "nord", "Nord", "Soft polar blue-greys, lighter than black", ThemeFamily.COLOURED,
        0xFF88C0D0, 0xFFB48EAD, 0xFF242933, 0xFF2E3440, 0xFF3B4252,
    ),
    DUSK(
        "dusk", "Dusk", "Blue hour with a peach sunset", ThemeFamily.COLOURED,
        0xFFFFB38A, 0xFF9FB4FF, 0xFF1C2230, 0xFF262E3F, 0xFF323C52,
    ),
    SAKURA_NIGHT(
        "sakura_night", "Sakura Night", "Cherry-blossom pink and mint on night", ThemeFamily.COLOURED,
        0xFFFFB7D5, 0xFF9DE0D5, 0xFF1B0F17, 0xFF2A1723, 0xFF3A2031,
    ),
    GRAPHITE(
        "graphite", "Graphite", "Pure greys with white highlights", ThemeFamily.COLOURED,
        0xFFECEEF1, 0xFF9AA0A6, 0xFF121314, 0xFF1C1D1F, 0xFF28292C,
        lightPrimaryArgb = 0xFF2B2D31,
    ),
    TRUE_BLACK(
        "true_black", "True Black", "Pitch black for OLED, thin gold lines", ThemeFamily.COLOURED,
        0xFFFFFFFF, 0xFFFFD479, 0xFF000000, 0xFF0B0B0B, 0xFF161616,
        lightPrimaryArgb = 0xFF111111,
    ),
    TWILIGHT(
        "twilight", "Twilight", "Indigo sky sinking into rose", ThemeFamily.GRADIENT,
        0xFFFFB4D9, 0xFF9BA8FF, 0xFF120E2E, 0xFF22163F, 0xFF2C1A4F,
        backdrop = painted(
            glowA = 0xFF8B4FD6, glowB = 0xFFD0457F,
            vertical(0f to 0xFF120E2E, 0.52f to 0xFF2A1650, 1f to 0xFF5C2149),
        ),
    ),
    BLOOD_MOON(
        "blood_moon", "Blood Moon", "A red moon rising behind every screen", ThemeFamily.GRADIENT,
        0xFFFF6B7D, 0xFFFFC6A8, 0xFF0B0406, 0xFF1E080D, 0xFF2E0C14,
        backdrop = painted(
            glowA = 0xFFB81C2F, glowB = 0xFF5C0C18,
            glow(0.84f, 0.06f, 2.1f, 0.95f, 0f to 0xFFB81C2F, 0.24f to 0xFF5C0C18, 0.52f to 0xFF1A0609, 1f to 0xFF0B0406),
        ),
    ),
    NORTHERN_LIGHTS(
        "northern_lights", "Northern Lights", "Green and violet light across the top", ThemeFamily.GRADIENT,
        0xFF5EF2B8, 0xFFB79CFF, 0xFF06111A, 0xFF0C1E28, 0xFF0F2834,
        backdrop = painted(
            glowA = 0xFF1FD1A0, glowB = 0xFF7B5CFF,
            vertical(0f to 0xFF071A24, 1f to 0xFF050B14),
            glow(0.25f, 0f, 0.8f, 0.30f, 0f to 0x661FD1A0, 0.7f to 0x001FD1A0),
            glow(0.85f, 0.06f, 0.7f, 0.28f, 0f to 0x667B5CFF, 0.7f to 0x007B5CFF),
        ),
    ),
    EMBER(
        "ember", "Ember", "Warm glow rising from below", ThemeFamily.GRADIENT,
        0xFFFF9A4D, 0xFFFFD27A, 0xFF0B0706, 0xFF1A0E09, 0xFF2A140C,
        backdrop = painted(
            glowA = 0xFFFF6A1F, glowB = 0xFFFFD27A,
            vertical(0f to 0xFF0B0706, 0.55f to 0xFF1C0C07, 1f to 0xFF4A1607),
            glow(0.5f, 1.05f, 0.9f, 0.40f, 0f to 0x88FF6A1F, 0.7f to 0x00FF6A1F),
        ),
    ),
    OCEAN_DEPTH(
        "ocean_depth", "Ocean Depth", "Light from the surface, dark below", ThemeFamily.GRADIENT,
        0xFF7FE7F0, 0xFFFFE3A3, 0xFF050F1E, 0xFF0A2236, 0xFF0D3347,
        backdrop = painted(
            glowA = 0xFF1AA7C0, glowB = 0xFF0A2E45,
            vertical(0f to 0xFF0E5A6B, 0.38f to 0xFF0A2E45, 1f to 0xFF050F1E),
        ),
    ),
    IRIS(
        "iris", "Iris", "A soft mesh of iris blue and magenta", ThemeFamily.GRADIENT,
        0xFFE5D4FF, 0xFF7DD3FC, 0xFF0A0820, 0xFF141030, 0xFF1C1840,
        backdrop = painted(
            glowA = 0xFF4F46E5, glowB = 0xFFC026D3,
            glow(0.1f, 0.2f, 0.9f, 0.41f, 0f to 0x884F46E5, 1f to 0x004F46E5),
            glow(0.9f, 0.4f, 0.72f, 0.33f, 0f to 0x77C026D3, 1f to 0x00C026D3),
            glow(0.4f, 0.95f, 1.09f, 0.49f, 0f to 0x660EA5E9, 1f to 0x000EA5E9),
        ),
    ),
    AURORA_DRIFT(
        "aurora_drift", "Aurora Drift", "Aurora bands that slowly sway and breathe", ThemeFamily.LIVING,
        0xFF5EF2B8, 0xFFA993FF, 0xFF04080F, 0xFF0A1820, 0xFF0D2430,
        backdrop = ThemeBackdrop.Living(LivingKind.AURORA_DRIFT, Color(0xFF29E3A6), Color(0xFF8B6CFF)),
    ),
    LAVA_LAMP(
        "lava_lamp", "Lava Lamp", "Big warm blobs rising and sinking", ThemeFamily.LIVING,
        0xFFFF9566, 0xFFFFD27A, 0xFF0A0306, 0xFF1C0A0D, 0xFF2A0F12,
        backdrop = ThemeBackdrop.Living(LivingKind.LAVA_LAMP, Color(0xFFFF5E3A), Color(0xFFD6246E)),
    ),
    NEBULA(
        "nebula", "Nebula", "Coloured haze turning past still stars", ThemeFamily.LIVING,
        0xFFC9B5FF, 0xFFFF8FC7, 0xFF05040D, 0xFF100D22, 0xFF16122C,
        backdrop = ThemeBackdrop.Living(LivingKind.NEBULA, Color(0xFF6A3CFF), Color(0xFFFF4FA3)),
    ),
    CANDLELIGHT(
        "candlelight", "Candlelight", "A warm glow from the corner that slowly breathes", ThemeFamily.LIVING,
        0xFFFFC078, 0xFFFFF0D6, 0xFF0E0A08, 0xFF1C140E, 0xFF261A12,
        backdrop = ThemeBackdrop.Living(LivingKind.CANDLELIGHT, Color(0xFFFFB05A), Color(0xFFFF7A2A)),
    ),
    WALLPAPER_GLASS(
        "wallpaper_glass", "Wallpaper Glass", "Your wallpaper, blurred and darkened, behind every screen",
        ThemeFamily.WALLPAPER,
        // Used only when the wallpaper's colours can't be read.
        0xFF5CE1E6, 0xFFFF8A6B, 0xFF06212B, 0xFF0C2F3B, 0xFF13404F,
        backdrop = ThemeBackdrop.Wallpaper,
    ),
    ;

    companion object {
        val DEFAULT = DEEP_SEA

        // The presets before the 2026-10-05 overhaul, each to the new theme nearest it.
        private val RETIRED = mapOf(
            "smart" to WALLPAPER_GLASS,
            "ocean_glass" to DEEP_SEA,
            "aurora" to NORTHERN_LIGHTS,
            "midnight" to DUSK,
            "neon_berry" to SAKURA_NIGHT,
            "sunset" to EMBER,
            "citrus_pop" to EMBER,
            "forest" to MOSS,
            "emerald_luxe" to MOSS,
            "cyber_lime" to MOSS,
            "lavender_haze" to PLUM_VELVET,
            "ultraviolet" to PLUM_VELVET,
            "rose_gold" to BORDEAUX,
            "cherry_noir" to BORDEAUX,
            "miami_nights" to IRIS,
        )

        fun fromPreference(value: String?): AppThemePreset =
            entries.firstOrNull { it.storageValue == value } ?: RETIRED[value] ?: DEFAULT
    }
}

private fun vertical(vararg stops: Pair<Float, Long>) =
    BackdropLayer.Vertical(stops.map { (at, argb) -> BackdropStop(at, Color(argb)) })

private fun glow(x: Float, y: Float, rx: Float, ry: Float, vararg stops: Pair<Float, Long>) =
    BackdropLayer.Glow(x, y, rx, ry, stops.map { (at, argb) -> BackdropStop(at, Color(argb)) })

private fun painted(glowA: Long, glowB: Long, vararg layers: BackdropLayer) =
    ThemeBackdrop.Painted(layers.toList(), Color(glowA), Color(glowB))

/** The colours a preset paints with; Wallpaper Glass fills them in from the wallpaper. */
internal data class ThemeColors(
    val primary: Color,
    val accent: Color,
    val darkBackground: Color,
    val darkSurface: Color,
    val darkSurfaceHigh: Color,
    val lightBackground: Color,
    val lightSurface: Color,
    val lightSurfaceHigh: Color,
    // Light mode's accent when the theme names one (white accents would vanish there).
    val lightPrimary: Color? = null,
) {
    /**
     * The theme worn in [tint]'s colour: the accent becomes the tint, the second accent keeps its
     * place on the colour wheel relative to it, and the surfaces keep their own darkness and depth
     * in the tint's hue. Mixing the two colours instead turned a red theme over a green app brown.
     * Hues are not equally bright to the eye at one HSV brightness (green and cyan look three times
     * brighter than purple), so the accent is held to [MAX_TINT_LUMINANCE] and every surface to
     * the luminance it had: WhatsApp's green and Telegram's blue sit as deep as Teams' purple.
     */
    fun leaningToward(tint: Color): ThemeColors {
        val hue = hueOf(tint)
        val turn = hue - hueOf(primary)
        return copy(
            primary = tint.atMostLuminance(MAX_TINT_LUMINANCE),
            accent = accent.withHue(hueOf(accent) + turn).atMostLuminance(MAX_TINT_LUMINANCE),
            darkBackground = darkBackground.withHue(hue, MIN_DARK_TINT_SATURATION),
            darkSurface = darkSurface.withHue(hue, MIN_DARK_TINT_SATURATION),
            darkSurfaceHigh = darkSurfaceHigh.withHue(hue, MIN_DARK_TINT_SATURATION),
            lightSurfaceHigh = lightSurfaceHigh.withHue(hue, MIN_LIGHT_TINT_SATURATION),
            lightPrimary = lightPrimary?.withHue(hue),
        )
    }
}

// How much colour a tinted surface keeps at least, so a near-grey theme still shows the app's hue.
private const val MIN_DARK_TINT_SATURATION = 0.30f
private const val MIN_LIGHT_TINT_SATURATION = 0.08f

// The brightest a tinted accent may look: a little above Teams' purple and YouTube's red.
private const val MAX_TINT_LUMINANCE = 0.26f

private fun hueOf(color: Color): Float =
    FloatArray(3).also { android.graphics.Color.colorToHSV(color.toArgb(), it) }[0]

/**
 * This colour at [hue], with its saturation (at least [minSaturation]) and the same luminance it
 * had, so a dark surface stays exactly as dark to the eye in any hue.
 */
private fun Color.withHue(hue: Float, minSaturation: Float = 0f): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(toArgb(), hsv)
    hsv[0] = ((hue % 360f) + 360f) % 360f
    hsv[1] = maxOf(hsv[1], minSaturation)
    return hsvColor(hsv, alpha).withLuminance(luminance())
}

/** This colour, darkened in its own hue and saturation until it looks no brighter than [max]. */
private fun Color.atMostLuminance(max: Float): Color =
    if (luminance() <= max) this else withLuminance(max)

/** This colour's hue and saturation at the HSV brightness whose luminance is closest to [target]. */
private fun Color.withLuminance(target: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(toArgb(), hsv)
    var low = 0f
    var high = 1f
    repeat(LUMINANCE_STEPS) {
        hsv[2] = (low + high) / 2f
        if (hsvColor(hsv, alpha).luminance() < target) low = hsv[2] else high = hsv[2]
    }
    hsv[2] = (low + high) / 2f
    return hsvColor(hsv, alpha)
}

private const val LUMINANCE_STEPS = 14

private fun hsvColor(hsv: FloatArray, alpha: Float) =
    Color(android.graphics.Color.HSVToColor((alpha * 255).roundToInt(), hsv))

internal fun AppThemePreset.resolveColors(context: Context): ThemeColors {
    if (backdrop == ThemeBackdrop.Wallpaper) WallpaperTheme.colors(context)?.let { return it }
    val primary = Color(primaryArgb)
    return ThemeColors(
        primary = primary,
        accent = Color(accentArgb),
        darkBackground = Color(darkBackgroundArgb),
        darkSurface = Color(darkSurfaceArgb),
        darkSurfaceHigh = Color(darkSurfaceHighArgb),
        // Light mode: near-white surfaces carrying a breath of the theme's colour.
        lightBackground = blend(Color(0xFFF5F6F8), primary, 0.05f),
        lightSurface = blend(Color.White, primary, 0.025f),
        lightSurfaceHigh = blend(Color(0xFFE6E9ED), primary, 0.10f),
        lightPrimary = lightPrimaryArgb?.let(::Color),
    )
}

/**
 * Inside a floating panel that glows with the app beneath it: the untinted colours its glass
 * starts from, and how far it has warmed up toward the app's colour. Read only while drawing, so
 * the fade never rebuilds the panel.
 */
internal class PanelGlassFade(val from: ColorScheme, val progress: State<Float>)

internal val LocalPanelGlassFade = compositionLocalOf<PanelGlassFade?> { null }

/** The two colours a gradient or wallpaper theme's panels lean between; null for solid themes. */
internal val LocalPanelLean = compositionLocalOf<Pair<Color, Color>?> { null }

/**
 * A floating panel's card surface. Panels that glow with the app, and gradient and wallpaper
 * themes, get a soft glass gradient that drifts from one colour in one corner to another in the
 * opposite one; solid themes stay a flat surface.
 */
@Composable
internal fun Modifier.panelGlass(shape: Shape, alpha: Float): Modifier {
    val scheme = MaterialTheme.colorScheme
    val lean = LocalPanelLean.current
    val fade = LocalPanelGlassFade.current
        ?: return if (lean == null) {
            background(scheme.surfaceContainerHigh.copy(alpha = alpha), shape)
        } else {
            drawBehind {
                val base = scheme.surfaceContainerHigh
                drawOutline(
                    shape.createOutline(size, layoutDirection, this),
                    Brush.linearGradient(
                        listOf(
                            blend(base, lean.first, 0.30f).copy(alpha = alpha),
                            base.copy(alpha = alpha),
                            blend(base, lean.second, 0.24f).copy(alpha = alpha),
                        ),
                    ),
                )
            }
        }
    return drawBehind {
        val t = fade.progress.value
        val base = lerp(fade.from.surfaceContainerHigh, scheme.surfaceContainerHigh, t)
        val primary = lerp(fade.from.primary, scheme.primary, t)
        val secondary = lerp(fade.from.secondary, scheme.secondary, t)
        drawOutline(
            shape.createOutline(size, layoutDirection, this),
            Brush.linearGradient(
                listOf(
                    blend(base, primary, 0.22f).copy(alpha = alpha),
                    base.copy(alpha = alpha),
                    blend(base, secondary, 0.16f).copy(alpha = alpha),
                ),
            ),
        )
    }
}

internal data class AppThemeSelection(
    val preset: AppThemePreset,
    val mode: AppThemeMode,
    // Floating panels lean toward the colour of the app beneath them, in any theme.
    val appGlow: Boolean = false,
)

/**
 * The panel colour right now: the theme's accent, leaning toward the app underneath when panels
 * glow with the app. It is the panels' own primary (buttons, rims), and Quick Apps' coloured
 * backgrounds use it too, so everything coloured around a panel agrees.
 */
internal fun panelColour(context: Context, preferences: SharedPreferences): Int {
    val selection = AppThemePreferences.read(preferences)
    val colors = selection.preset.resolveColors(context)
    val dark = when (selection.mode) {
        AppThemeMode.SYSTEM -> (context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
    val tint = if (selection.appGlow) PanelTint.current(context) else null
    return (tint?.let(colors::leaningToward) ?: colors).colorScheme(dark, glass = false).primary.toArgb()
}

internal object AppThemePreferences {
    val default = AppThemeSelection(AppThemePreset.DEFAULT, AppThemeMode.SYSTEM)

    fun read(preferences: SharedPreferences): AppThemeSelection {
        val storedPreset = preferences.getString(GestureControlPreferences.KEY_APP_THEME_PRESET, null)
        return AppThemeSelection(
            preset = AppThemePreset.fromPreference(storedPreset),
            mode = AppThemeMode.fromPreference(
                preferences.getString(GestureControlPreferences.KEY_APP_THEME_MODE, null),
            ),
            // The glow was the retired Smart preset's; its users keep it until they switch it off.
            appGlow = preferences.getBoolean(
                GestureControlPreferences.KEY_APP_THEME_APP_GLOW,
                storedPreset == "smart",
            ),
        )
    }

    fun saveAppGlow(preferences: SharedPreferences, enabled: Boolean) {
        preferences.edit().putBoolean(GestureControlPreferences.KEY_APP_THEME_APP_GLOW, enabled).apply()
    }

    fun savePreset(preferences: SharedPreferences, preset: AppThemePreset) {
        preferences.edit().putString(
            GestureControlPreferences.KEY_APP_THEME_PRESET,
            preset.storageValue,
        ).apply()
    }

    fun saveMode(preferences: SharedPreferences, mode: AppThemeMode) {
        preferences.edit().putString(
            GestureControlPreferences.KEY_APP_THEME_MODE,
            mode.storageValue,
        ).apply()
    }
}

internal val LocalAppThemeSelection = compositionLocalOf { AppThemePreferences.default }

@Composable
internal fun GestureControlTheme(
    fillWindow: Boolean = true,
    // A floating panel: it can lean toward the colour of the app beneath it (Panels glow with the
    // app), and its card surfaces stay solid whatever the theme paints behind Settings.
    panel: Boolean = false,
    // A panel kept composed between opens passes a new key each open, so the app glow follows
    // the app it now opens over.
    panelOpenKey: Any? = null,
    // A panel whose card is a material: its body is dark whatever the theme, so its text and
    // icons take the dark scheme's light colours even in Light mode.
    forceDark: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val preferences = remember(context) { GestureControlPreferences.preferences(context) }
    var selection by remember(preferences) {
        mutableStateOf(AppThemePreferences.read(preferences))
    }

    DisposableEffect(preferences) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { sharedPreferences, key ->
            if (
                key == GestureControlPreferences.KEY_APP_THEME_PRESET ||
                key == GestureControlPreferences.KEY_APP_THEME_MODE ||
                key == GestureControlPreferences.KEY_APP_THEME_APP_GLOW
            ) {
                selection = AppThemePreferences.read(sharedPreferences)
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    val followsSystemDark = isSystemInDarkTheme()
    val dark = forceDark || when (selection.mode) {
        AppThemeMode.SYSTEM -> followsSystemDark
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK -> true
    }
    val glowPanel = panel && selection.appGlow
    val tint = remember(glowPanel, panelOpenKey) { if (glowPanel) PanelTint.current(context) else null }
    val colors = remember(selection.preset) { selection.preset.resolveColors(context) }
    val backdrop = selection.preset.backdrop
    // Settings' cards turn to glass over a painted or wallpaper background; panels keep theirs.
    val glassSurfaces = fillWindow && !panel && backdrop.isGlass
    val baseScheme = remember(colors, dark, glassSurfaces) { colors.colorScheme(dark, glassSurfaces) }
    val tintedScheme = remember(colors, dark, tint) {
        tint?.let { colors.leaningToward(it).colorScheme(dark, glass = false) }
    }
    // A panel's glass opens already in the colour of the app beneath it.
    val glassProgress = remember { Animatable(1f) }
    val glassFade = remember(glowPanel, baseScheme, glassProgress) {
        if (glowPanel) PanelGlassFade(baseScheme, glassProgress.asState()) else null
    }
    val panelLean = if (backdrop == ThemeBackdrop.Wallpaper) colors.primary to colors.accent else backdrop.lean
    var wallpaperBlurred by remember { mutableStateOf(false) }
    // A living theme's sky moves behind Settings only; panels keep a still lean.
    val backdropClock = rememberBackdropClock(running = fillWindow && !panel && backdrop is ThemeBackdrop.Living)
    if (fillWindow && !panel) {
        WallpaperWindow(
            enabled = backdrop == ThemeBackdrop.Wallpaper,
            background = if (dark) colors.darkBackground else colors.lightBackground,
            onBlurred = { wallpaperBlurred = it },
        )
    }
    // Screens blend to a newly picked preset; panels only live briefly and skip the extra work.
    val scheme = if (panel) tintedScheme ?: baseScheme else animatedColorScheme(baseScheme)

    DisposableEffect(context, view, dark) {
        context.findActivity()?.window?.let { window ->
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
        onDispose { }
    }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalAppThemeSelection provides selection,
        LocalPanelGlassFade provides glassFade,
        LocalPanelLean provides panelLean,
    ) {
        MaterialTheme(colorScheme = scheme) {
            if (fillWindow) {
                // The theme's background, painted once behind every screen; screens stay clear.
                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .themeBackdrop(
                            backdrop = backdrop,
                            dark = dark,
                            background = if (dark) colors.darkBackground else colors.lightBackground,
                            wallpaperBlurred = wallpaperBlurred,
                            seconds = { backdropClock.value },
                        ),
                    color = Color.Transparent,
                    contentColor = scheme.onBackground,
                ) {
                    content()
                }
            } else {
                content()
            }
        }
    }
}

/**
 * Blends to each new [target] instead of jumping, so a panel's glow fades in and switching
 * presets washes the whole screen over to the new colours.
 */
@Composable
private fun animatedColorScheme(target: ColorScheme): ColorScheme {
    var from by remember { mutableStateOf(target) }
    var to by remember { mutableStateOf(target) }
    val progress = remember { Animatable(1f) }
    LaunchedEffect(target) {
        if (target === to) return@LaunchedEffect
        from = lerp(from, to, progress.value)
        to = target
        progress.snapTo(0f)
        progress.animateTo(
            1f,
            tween(COLOR_BLEND_MILLIS, COLOR_BLEND_DELAY_MILLIS, FastOutSlowInEasing),
        )
    }
    return lerp(from, to, progress.value)
}

private const val COLOR_BLEND_MILLIS = 480
private const val COLOR_BLEND_DELAY_MILLIS = 0

private fun lerp(a: ColorScheme, b: ColorScheme, t: Float): ColorScheme = when {
    t >= 1f -> b
    t <= 0f -> a
    else -> b.copy(
        primary = lerp(a.primary, b.primary, t),
        onPrimary = lerp(a.onPrimary, b.onPrimary, t),
        primaryContainer = lerp(a.primaryContainer, b.primaryContainer, t),
        onPrimaryContainer = lerp(a.onPrimaryContainer, b.onPrimaryContainer, t),
        secondary = lerp(a.secondary, b.secondary, t),
        onSecondary = lerp(a.onSecondary, b.onSecondary, t),
        secondaryContainer = lerp(a.secondaryContainer, b.secondaryContainer, t),
        onSecondaryContainer = lerp(a.onSecondaryContainer, b.onSecondaryContainer, t),
        tertiary = lerp(a.tertiary, b.tertiary, t),
        onTertiary = lerp(a.onTertiary, b.onTertiary, t),
        tertiaryContainer = lerp(a.tertiaryContainer, b.tertiaryContainer, t),
        onTertiaryContainer = lerp(a.onTertiaryContainer, b.onTertiaryContainer, t),
        background = lerp(a.background, b.background, t),
        onBackground = lerp(a.onBackground, b.onBackground, t),
        surface = lerp(a.surface, b.surface, t),
        onSurface = lerp(a.onSurface, b.onSurface, t),
        surfaceVariant = lerp(a.surfaceVariant, b.surfaceVariant, t),
        onSurfaceVariant = lerp(a.onSurfaceVariant, b.onSurfaceVariant, t),
        surfaceContainer = lerp(a.surfaceContainer, b.surfaceContainer, t),
        surfaceContainerHigh = lerp(a.surfaceContainerHigh, b.surfaceContainerHigh, t),
        outline = lerp(a.outline, b.outline, t),
        outlineVariant = lerp(a.outlineVariant, b.outlineVariant, t),
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * The Material colours for this theme. [glass] makes the surfaces translucent, so a painted or
 * wallpaper background shows through Settings' cards.
 */
private fun ThemeColors.colorScheme(dark: Boolean, glass: Boolean): ColorScheme {
    val scheme = opaqueColorScheme(dark)
    if (!glass) return scheme
    return scheme.copy(
        surface = scheme.surface.copy(alpha = GLASS_SURFACE_ALPHA),
        surfaceVariant = scheme.surfaceVariant.copy(alpha = GLASS_HIGH_ALPHA),
        surfaceContainer = scheme.surfaceContainer.copy(alpha = GLASS_CONTAINER_ALPHA),
        surfaceContainerHigh = scheme.surfaceContainerHigh.copy(alpha = GLASS_HIGH_ALPHA),
    )
}

private const val GLASS_SURFACE_ALPHA = 0.50f
private const val GLASS_CONTAINER_ALPHA = 0.60f
private const val GLASS_HIGH_ALPHA = 0.72f

private fun ThemeColors.opaqueColorScheme(dark: Boolean) = if (dark) {
    val secondary = accent
    val tertiary = blend(primary, secondary, 0.5f)
    val background = darkBackground
    val surface = darkSurface
    val surfaceHigh = darkSurfaceHigh
    darkColorScheme(
        primary = primary,
        onPrimary = readableThemeContentColor(primary),
        primaryContainer = blend(surfaceHigh, primary, 0.34f),
        onPrimaryContainer = Color.White,
        secondary = secondary,
        onSecondary = readableThemeContentColor(secondary),
        secondaryContainer = blend(surfaceHigh, secondary, 0.24f),
        onSecondaryContainer = Color.White,
        tertiary = tertiary,
        onTertiary = readableThemeContentColor(tertiary),
        tertiaryContainer = blend(surfaceHigh, tertiary, 0.28f),
        onTertiaryContainer = Color.White,
        background = background,
        onBackground = Color(0xFFF2F5FA),
        surface = surface,
        onSurface = Color(0xFFF2F5FA),
        surfaceVariant = surfaceHigh,
        onSurfaceVariant = Color(0xFFB6C0CE),
        surfaceContainer = blend(surface, surfaceHigh, 0.46f),
        surfaceContainerHigh = surfaceHigh,
        outline = blend(surfaceHigh, Color.White, 0.26f),
        outlineVariant = blend(surfaceHigh, Color.White, 0.12f),
    )
} else {
    val previewPrimary = lightPrimary ?: primary
    val previewSecondary = accent
    val primary = lightPrimary ?: previewPrimary.darkenedForLightSurface()
    val secondary = previewSecondary.darkenedForLightSurface()
    val previewTertiary = blend(previewPrimary, previewSecondary, 0.5f)
    val tertiary = previewTertiary.darkenedForLightSurface()
    val background = lightBackground
    val surface = lightSurface
    val surfaceHigh = lightSurfaceHigh
    lightColorScheme(
        primary = primary,
        onPrimary = readableThemeContentColor(primary),
        primaryContainer = blend(surfaceHigh, previewPrimary, 0.22f),
        onPrimaryContainer = Color(0xFF10151C),
        secondary = secondary,
        onSecondary = readableThemeContentColor(secondary),
        secondaryContainer = blend(surfaceHigh, previewSecondary, 0.18f),
        onSecondaryContainer = Color(0xFF10151C),
        tertiary = tertiary,
        onTertiary = readableThemeContentColor(tertiary),
        tertiaryContainer = blend(surfaceHigh, previewTertiary, 0.20f),
        onTertiaryContainer = Color(0xFF10151C),
        background = background,
        onBackground = Color(0xFF151B24),
        surface = surface,
        onSurface = Color(0xFF151B24),
        surfaceVariant = surfaceHigh,
        onSurfaceVariant = Color(0xFF4F5B69),
        surfaceContainer = blend(surface, surfaceHigh, 0.52f),
        surfaceContainerHigh = surfaceHigh,
        outline = blend(surfaceHigh, Color.Black, 0.28f),
        outlineVariant = blend(surfaceHigh, Color.Black, 0.12f),
    )
}

private fun blend(start: Color, end: Color, fraction: Float): Color = Color(
    red = start.red + (end.red - start.red) * fraction,
    green = start.green + (end.green - start.green) * fraction,
    blue = start.blue + (end.blue - start.blue) * fraction,
    alpha = start.alpha + (end.alpha - start.alpha) * fraction,
)

private fun Color.darkenedForLightSurface(): Color {
    val amount = if (luminanceEstimate() > 0.55) 0.34f else 0.18f
    return blend(this, Color.Black, amount)
}

private fun Color.luminanceEstimate(): Double =
    0.2126 * red + 0.7152 * green + 0.0722 * blue

internal fun readableThemeContentColor(background: Color): Color =
    if (background.luminanceEstimate() > 0.58) Color(0xFF071116) else Color.White

@Composable
internal fun AppThemeScreen(
    preferences: SharedPreferences,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val selection = LocalAppThemeSelection.current
    // The living themes' tiles play their motion while this page is open.
    val tileClock = rememberBackdropClock(running = true)

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SettingsPageHeader(
                    title = "Appearance",
                    subtitle = "The colours of these settings screens and of every panel",
                    onBack = onBack,
                )
            }

            item { GestureThemePreview(selection.preset, tileClock) }

            item { ThemeSectionLabel("DISPLAY MODE") }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AppThemeMode.entries.forEach { mode ->
                        ThemeModeButton(
                            mode = mode,
                            selected = selection.mode == mode,
                            modifier = Modifier.weight(1f),
                            onClick = { AppThemePreferences.saveMode(preferences, mode) },
                        )
                    }
                }
            }

            item {
                AppGlowRow(
                    enabled = selection.appGlow,
                    onChange = { AppThemePreferences.saveAppGlow(preferences, it) },
                )
            }

            ThemeFamily.entries.forEach { family ->
                item(key = "family-" + family.name) {
                    Column(modifier = Modifier.padding(top = 6.dp)) {
                        ThemeSectionLabel(family.title.uppercase())
                        Text(
                            family.hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                items(
                    AppThemePreset.entries.filter { it.family == family },
                    key = { it.storageValue },
                ) { preset ->
                    ThemePresetCard(
                        preset = preset,
                        clock = tileClock,
                        selected = selection.preset == preset,
                        onClick = { AppThemePreferences.savePreset(preferences, preset) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemeSectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp).searchAnchor(text),
    )
}

/** Panels glow with the app you're in: the old Smart preset's glow, for any theme. */
@Composable
private fun AppGlowRow(enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onChange(!enabled) }
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(22.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp))
            .padding(horizontal = 17.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                "Panels glow with the app you're in",
                fontWeight = FontWeight.Bold,
                modifier = Modifier.searchAnchor("Panels glow with the app you're in"),
            )
            Text(
                "Off: panels use your theme's colour. On: they take the colour of the app you're in " +
                    "(green in WhatsApp, blue in Gmail). This colours the buttons and rims of Quick Apps, " +
                    "Quick Controls and Widgets, and Quick Apps' Glow, Tinted and Dusk backgrounds.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        androidx.compose.material3.Switch(checked = enabled, onCheckedChange = onChange)
    }
}

/** A theme's own background in a rounded box: its sky, or its colour, as it looks in dark mode. */
@Composable
private fun Modifier.themeTile(preset: AppThemePreset, colors: ThemeColors, clock: State<Float>): Modifier = drawBehind {
    drawRect(colors.darkBackground)
    when (val backdrop = preset.backdrop) {
        is ThemeBackdrop.Painted -> drawBackdropLayers(backdrop.layers(dark = true))
        is ThemeBackdrop.Living -> drawBackdropLayers(backdrop.layers(dark = true, seconds = clock.value))
        ThemeBackdrop.Wallpaper -> {
            // Stands in for the wallpaper: its two colours, softly.
            drawRect(
                Brush.linearGradient(
                    listOf(
                        colors.primary.copy(alpha = 0.55f),
                        colors.darkBackground,
                        colors.accent.copy(alpha = 0.45f),
                    ),
                ),
            )
        }
        ThemeBackdrop.Solid -> drawRect(
            Brush.linearGradient(listOf(colors.darkSurfaceHigh, colors.darkBackground)),
        )
    }
}

@Composable
private fun GestureThemePreview(preset: AppThemePreset, clock: State<Float>) {
    val context = LocalContext.current
    val colors = remember(preset) { preset.resolveColors(context) }
    val primary = colors.primary
    val accent = colors.accent
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .themeTile(preset, colors, clock)
            .border(1.dp, primary.copy(alpha = 0.55f), RoundedCornerShape(28.dp))
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    preset.displayName,
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(preset.description, color = Color.White.copy(alpha = 0.72f))
            }
            Surface(color = primary, shape = RoundedCornerShape(50)) {
                Text(
                    "ACTIVE",
                    color = readableThemeContentColor(primary),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PreviewAction("Back", primary, Modifier.weight(1f))
            PreviewAction("Quick apps", accent, Modifier.weight(1f))
            PreviewAction("Widgets", blend(primary, accent, 0.5f), Modifier.weight(1f))
        }
    }
}

@Composable
private fun PreviewAction(label: String, color: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .background(color.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
            .border(1.dp, color.copy(alpha = 0.38f), RoundedCornerShape(16.dp))
            .padding(horizontal = 8.dp, vertical = 11.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Text(
            label,
            color = Color.White.copy(alpha = 0.9f),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}

@Composable
private fun ThemeModeButton(
    mode: AppThemeMode,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainer,
                RoundedCornerShape(18.dp),
            )
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant,
                RoundedCornerShape(18.dp),
            )
            .padding(vertical = 13.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(mode.displayName, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun ThemePresetCard(
    preset: AppThemePreset,
    clock: State<Float>,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val colors = remember(preset) { preset.resolveColors(context) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(22.dp))
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant,
                RoundedCornerShape(22.dp),
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The theme's own background, with its two colours as dots on it.
        Box(
            modifier = Modifier
                .size(width = 54.dp, height = 54.dp)
                .clip(RoundedCornerShape(16.dp))
                .themeTile(preset, colors, clock)
                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.BottomEnd,
        ) {
            Row(
                modifier = Modifier.padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy((-5).dp),
            ) {
                ThemeColorDot(colors.primary, 16)
                ThemeColorDot(colors.accent, 16)
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 14.dp),
        ) {
            Text(preset.displayName, fontWeight = FontWeight.Bold)
            Text(
                preset.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (selected) {
            Text(
                "✓",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
            )
        }
    }
}

@Composable
private fun ThemeColorDot(color: Color, dotSize: Int) {
    Box(
        modifier = Modifier
            .size(dotSize.dp)
            .background(color, CircleShape)
            .border(1.dp, Color.White.copy(alpha = 0.34f), CircleShape),
    )
}

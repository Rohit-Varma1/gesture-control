package com.rohitvarma.gesturecontrol

import android.content.Context
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.History

import androidx.compose.material3.TextButton
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.core.content.edit
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** One searchable setting: where it lives and what else people might call it. */
internal data class SettingsSearchEntry(
    val title: String,
    val where: String,
    val destination: SettingsDestination,
    val keywords: String = "",
    // The on-screen title to scroll to and glow; null opens the page at the top.
    val anchor: String? = title,
    // Settings that live on each handle's own page; the search opens Right handle 1.
    val onHandlePage: Boolean = false,
)

internal const val FOLD_KEEP_HOME_TITLE = "Keep Home on the cover screen"

internal object SettingsSearchIndex {
    private const val HANDLE = "Edge handles › Each handle"

    val entries: List<SettingsSearchEntry> = listOf(
        // Pages
        page("Handle behavior", SettingsDestination.HANDLE_BEHAVIOR, "tap through keyboard shiiki edge capture"),
        page("Gesture tuning", SettingsDestination.GESTURE_TUNING, "distance angle haptic feedback arrow curve"),
        page("Gesture angles", SettingsDestination.GESTURE_ANGLES, "direction boundary diagonal straight degrees"),
        page("Gesture diagnostics", SettingsDestination.DIAGNOSTICS, "recent attempts log debug swipes"),
        page("App edge compatibility", SettingsDestination.APP_COMPATIBILITY, "per app profile scrollbar"),
        page("Quick panels", SettingsDestination.QUICK_PANELS, "quick controls quick apps widgets"),
        SettingsSearchEntry("Quick Controls", "Quick panels", SettingsDestination.QUICK_CONTROLS, "quick controls modules layout ringer adb order page", anchor = null),
        SettingsSearchEntry("Quick Controls look", "Quick panels", SettingsDestination.QUICK_CONTROLS_LOOK, "quick controls look material colour color style border tiles sliders page", anchor = null),
        SettingsSearchEntry("Quick Apps", "Quick panels", SettingsDestination.QUICK_APPS, "quick apps recent row folders now playing timeout page", anchor = null),
        SettingsSearchEntry("Quick Apps look", "Quick panels", SettingsDestination.QUICK_APPS_LOOK, "quick apps look icon style glass interior card effects background dim page", anchor = null),
        SettingsSearchEntry("Widgets", "Quick panels", SettingsDestination.WIDGETS_PANEL, "widgets panel page turn effects page", anchor = null),
        SettingsSearchEntry("Feel", "Quick panels", SettingsDestination.PANEL_FEEL, "tap vibration haptic panel animations speed page", anchor = null),
        page("Visual Recents", SettingsDestination.VISUAL_RECENTS, "recent apps task switcher blur"),
        page("One-hand cursor", SettingsDestination.CURSOR, "mouse pointer tracker reach"),
        page("Dock background", SettingsDestination.DOCK_BACKGROUND, "dock hotseat home screen wallpaper background liquid glass frost slab icon glow dusk obsidian launcher"),
        SettingsSearchEntry("Unlock animation", "Dock background", SettingsDestination.DOCK_BACKGROUND, "unlock lock screen animation impact plughole burst liquid glass wonderland fingerprint physics"),
        page("Appearance", SettingsDestination.APPEARANCE, "theme colour color dark light mode wallpaper glass gradient preset deep sea bordeaux twilight blood moon living aurora lava nebula candle"),
        page("Reliability", SettingsDestination.RELIABILITY, "watchdog accessibility recovery restart"),
        page("Backup", SettingsDestination.BACKUP, "export import restore transfer new phone move copy settings file qr code scan camera picture"),
        SettingsSearchEntry("Panels glow with the app you're in", "Appearance", SettingsDestination.APPEARANCE, "panel colour color app colour color tint follow app quick apps quick controls widgets glow"),
        // Home
        SettingsSearchEntry("Gesture Control on or off", "Home", SettingsDestination.MAIN, "power master enable disable", anchor = null),
        SettingsSearchEntry("Three-finger screenshot", "Home › Screen gestures", SettingsDestination.MAIN, "capture three fingers"),
        SettingsSearchEntry("Card after the screenshot", "Home › Screen gestures › Three-finger screenshot", SettingsDestination.MAIN, "screenshot card orb corner extend share delete ripple water silk cloth drift photo waves folds sway pace", anchor = "Three-finger screenshot"),
        SettingsSearchEntry("Long screenshots (test)", "Home › Screen gestures › Three-finger screenshot", SettingsDestination.MAIN, "scrolling scroll capture long screenshot chrome", anchor = "Three-finger screenshot"),
        SettingsSearchEntry("Apps that keep three fingers", "Home › Screen gestures", SettingsDestination.MAIN, "three finger skip exclude blacklist rustdesk remote desktop scroll"),
        SettingsSearchEntry("Only in selected apps", "Home › Screen gestures", SettingsDestination.MAIN, "line sideways swipe whitelist allowlist selected apps", anchor = "Line across the screen"),
        SettingsSearchEntry("Apps that keep sideways swipes", "Home › Screen gestures", SettingsDestination.MAIN, "line exclude skip blacklist", anchor = "Line across the screen"),
        SettingsSearchEntry("Coloured navigation pill", "Home › Screen gestures", SettingsDestination.MAIN, "pill navigation bar handle home bar colour color hue width thickness size good lock navstar"),
        SettingsSearchEntry("Hide the Pixel's own pill", "Home › Screen gestures", SettingsDestination.MAIN, "hide pill stock navigation bar handle shizuku"),
        SettingsSearchEntry("Pixel panel colours", "Home › Screen gestures", SettingsDestination.MAIN, "pixel panel quick settings shade tiles colour color hue palette theme good lock theme park shizuku"),
        SettingsSearchEntry("Screenshot delete button", "Home › Screen gestures", SettingsDestination.MAIN, "trash remove screenshot"),
        SettingsSearchEntry("Auto-rotate upside down", "Home › Panels & tools", SettingsDestination.MAIN, "rotation 180 flip reverse portrait upside down stand charging charger quick controls tile"),
        SettingsSearchEntry("Visual Recents on Pixel's Recents gesture (test)", "Home › Panels & tools", SettingsDestination.MAIN, "recents overview native pixel swipe up hold bottom bar hijack replace visual recents app switcher"),
        SettingsSearchEntry("Small screen: swipe down on the bottom bar", "Home › Panels & tools", SettingsDestination.MAIN, "one handed one-handed mode samsung shrink small screen reach corner mini bottom bar swipe down"),
        SettingsSearchEntry("Copy screenshots automatically", "Home › Screen gestures", SettingsDestination.MAIN, "clipboard copy paste screenshot image"),
        SettingsSearchEntry("Fullscreen landscape Home", "Home › Screen gestures", SettingsDestination.MAIN, "games video immersive swipe up"),
        SettingsSearchEntry("Double-tap Home to lock", "Home › Screen gestures", SettingsDestination.MAIN, "lock screen off launcher"),
        SettingsSearchEntry("Double tap on apps too (test)", "Home › Screen gestures", SettingsDestination.MAIN, "lock screen off launcher icon app double tap anywhere"),
        SettingsSearchEntry(FOLD_KEEP_HOME_TITLE, "Home › Screen gestures", SettingsDestination.MAIN, "samsung fold close folded cover continue home locks sleep"),
        page("Updates", SettingsDestination.UPDATES, "check for updates new version download install upgrade release latest apps alarmy clipboard refresh rohit news wallmuse glassy health status bar date"),
        SettingsSearchEntry("Update notifications", "Home › About", SettingsDestination.MAIN, "alert new version notify release"),
        // Handle behavior
        SettingsSearchEntry("Pass ordinary taps through", "Handle behavior", SettingsDestination.HANDLE_BEHAVIOR, "tap-through touch underneath"),
        SettingsSearchEntry("Edge keys press at touch", "Handle behavior", SettingsDestination.HANDLE_BEHAVIOR, "keyboard key press edge keys typing buzz bubble 0 1 q p delete"),
        SettingsSearchEntry("Keyboard light", "Handle behavior", SettingsDestination.HANDLE_BEHAVIOR, "gboard keyboard theme light glow seams bloom ripple trail rhythm typing"),
        SettingsSearchEntry("Hold a key for an emoji", "Handle behavior", SettingsDestination.HANDLE_BEHAVIOR, "gboard keyboard emoji smiley laugh long press hold 5 key"),
        SettingsSearchEntry("Keyboard theme", "Handle behavior", SettingsDestination.HANDLE_BEHAVIOR, "gboard keyboard theme backlit seams glass keys grey pill space bar enter key"),
        SettingsSearchEntry("Set up Gboard", "Handle behavior", SettingsDestination.HANDLE_BEHAVIOR, "gboard keyboard theme base picture brightness key borders setup new phone not showing hidden"),
        SettingsSearchEntry("Keyboard design", "Handle behavior", SettingsDestination.HANDLE_BEHAVIOR, "gboard keyboard theme design storm sea emerald ice ember evening valley accent keys sunset rows two-tone rims neon sign colour board northern lights storm nebula molten dichroic firefly forest synthwave night side keys background glow darkness brightness dark light"),
        SettingsSearchEntry("Try keyboard looks", "Handle behavior", SettingsDestination.HANDLE_BEHAVIOR, "try it on the keyboard keyboard looks gallery designs over the keyboard test type here"),
        SettingsSearchEntry("Key tick on edge keys", "Handle behavior", SettingsDestination.HANDLE_BEHAVIOR, "keyboard vibrate buzz edge keys tap"),
        SettingsSearchEntry("Keep handles in place while typing", "Handle behavior", SettingsDestination.HANDLE_BEHAVIOR, "keyboard typing zone gap close keyboard handles move"),
        SettingsSearchEntry("Fit to keyboard", "Handle behavior", SettingsDestination.HANDLE_BEHAVIOR, "typing lift handles ime"),
        SettingsSearchEntry("Keyboard edge swipe (prototype)", "Handle behavior", SettingsDestination.HANDLE_BEHAVIOR, "keyboard swipe back"),
        SettingsSearchEntry("Lowest handle hides keyboard", "Handle behavior", SettingsDestination.HANDLE_BEHAVIOR, "keyboard back dismiss"),
        SettingsSearchEntry("Full-length side edges", "Handle behavior", SettingsDestination.HANDLE_BEHAVIOR, "shiiki edge back system gesture"),
        // Gesture tuning
        SettingsSearchEntry("Short gestures", "Gesture tuning › Quick action", SettingsDestination.GESTURE_TUNING, "instant fire quick action"),
        SettingsSearchEntry("Long gestures", "Gesture tuning › Quick action", SettingsDestination.GESTURE_TUNING, "instant fire quick action mid swipe"),
        SettingsSearchEntry("Short inward swipe distance", "Gesture tuning › Distances", SettingsDestination.GESTURE_TUNING, "length dp sensitivity"),
        SettingsSearchEntry("Short along-edge swipe distance", "Gesture tuning › Distances", SettingsDestination.GESTURE_TUNING, "edge up down length dp"),
        SettingsSearchEntry("Shared Long upgrade distance", "Gesture tuning › Long", SettingsDestination.GESTURE_TUNING, "long distance dp"),
        SettingsSearchEntry("Shared Long confirmation time", "Gesture tuning › Long", SettingsDestination.GESTURE_TUNING, "hold delay milliseconds"),
        SettingsSearchEntry("Return-to-edge cancel zone", "Gesture tuning › Long", SettingsDestination.GESTURE_TUNING, "cancel abort undo"),
        SettingsSearchEntry("Haptic strength", "Gesture tuning", SettingsDestination.GESTURE_TUNING, "vibration buzz vibrate"),
        SettingsSearchEntry("Direction arrow", "Gesture tuning › Feedback", SettingsDestination.GESTURE_TUNING, "visual feedback show"),
        SettingsSearchEntry("Animation style", "Gesture tuning › Feedback", SettingsDestination.GESTURE_TUNING, "curved line lobe arrow style samsung"),
        SettingsSearchEntry("Lobe look", "Gesture tuning › Feedback › Inward and diagonal", SettingsDestination.GESTURE_TUNING, "classic ripple echo wave silk ghost crescent moon gummy jelly lava goo bubblegum bubble bloom flower petals aurora nebula prism cloth fabric flag lantern paper lamp pendulum orb sphere glass ball liquid chrome metal mercury drop obsidian black glass ember satin silk fabric sheen water balloon rubber slosh candle flame fire snow globe winter pines portal tunnel wormhole honey amber drip page peel paper fold lamplight lamp door light moonrise moon phase crescent harvest card deal cards fan ridgeline mountains dusk cloud sea sunrise peak tide sea water ocean aurora veil northern lights scene simulation lobe shape animation"),
        SettingsSearchEntry("Ripple amount", "Gesture tuning › Feedback › Inward and diagonal", SettingsDestination.GESTURE_TUNING, "ripple rings echo sonar strength"),
        SettingsSearchEntry("Lobe direction", "Gesture tuning › Feedback › Inward and diagonal", SettingsDestination.GESTURE_TUNING, "direction pointed nose point arrowhead chevron pressed flowing glow long reach arrow shape"),
        SettingsSearchEntry("Direction chevron", "Gesture tuning › Feedback › Inward and diagonal", SettingsDestination.GESTURE_TUNING, "direction chevron pressed flowing glow arrow obsidian satin"),
        SettingsSearchEntry("Lobe look tuning", "Gesture tuning › Feedback › Inward and diagonal", SettingsDestination.GESTURE_TUNING, "wave swell ripples foam silk layers ghost trail crescent ridges mist moon clouds peak tide caustics rays veil folds wobble glow drift reflections folds ripples studio lights colour bands tilt finish length fade presets"),
        SettingsSearchEntry("Up/down look", "Gesture tuning › Feedback › Up and down", SettingsDestination.GESTURE_TUNING, "edge band up down swipe comet pearls mercury ribbon glow neon aurora nebula prism liquid slinky spring coil tiles flip comb jelly plasma lightning koi fish manta ray sea sparkle plankton dragon pearl lava tube goo seahorses swallow bird sky clouds night train railway carriages spirit level bubble vial quicksilver silver metal column cable car gondola cabin drape velvet satin cloth frosted rail glass animation"),
        SettingsSearchEntry("Up/down arrow", "Gesture tuning › Feedback › Up and down", SettingsDestination.GESTURE_TUNING, "show hide arrow up down look edge band animation"),
        SettingsSearchEntry("Up/down look tuning", "Gesture tuning › Feedback › Up and down", SettingsDestination.GESTURE_TUNING, "up down band dials release effect glide flare flicker splash shoot presets"),
        SettingsSearchEntry("Lobe arrow", "Gesture tuning › Feedback › Inward and diagonal", SettingsDestination.GESTURE_TUNING, "show hide arrow lobe look inward diagonal animation"),
        SettingsSearchEntry("Finish length", "Gesture tuning › Feedback › Up and down", SettingsDestination.GESTURE_TUNING, "up down edge animation slow release linger short swipe"),
        SettingsSearchEntry("Same length every time", "Gesture tuning › Feedback › Up and down", SettingsDestination.GESTURE_TUNING, "up down band length fixed constant edge animation"),
        SettingsSearchEntry("Curve feel", "Gesture tuning › Feedback › Motion", SettingsDestination.GESTURE_TUNING, "smooth bouncy snappy balanced lobe physics bounce speed motion"),
        SettingsSearchEntry("Lobe size", "Gesture tuning › Feedback › Inward and diagonal", SettingsDestination.GESTURE_TUNING, "size lobe curve bigger smaller"),
        SettingsSearchEntry("Flick pop", "Gesture tuning › Feedback › Inward and diagonal", SettingsDestination.GESTURE_TUNING, "plump quick swipe lobe"),
        SettingsSearchEntry("Up/down band thickness", "Gesture tuning › Feedback › Up and down", SettingsDestination.GESTURE_TUNING, "thick thin band width edge slide down swipe up"),
        SettingsSearchEntry("Head start", "Gesture tuning › Feedback › Inward and diagonal", SettingsDestination.GESTURE_TUNING, "lobe bigger visible thumb covers animation size early"),
        SettingsSearchEntry("Feedback colors", "Gesture tuning › Feedback", SettingsDestination.GESTURE_TUNING, "colour arrow outline fill app lobe curve"),
        SettingsSearchEntry("Gesture path", "Gesture tuning › Feedback", SettingsDestination.GESTURE_TUNING, "finger trail debug"),
        // Quick panels
        SettingsSearchEntry("Quick control modules", "Quick panels › Quick Controls", SettingsDestination.QUICK_CONTROLS, "toggles wifi bluetooth hotspot controls flashlight torch battery vpn tailscale adguard pointer location developer screen timeout sleep stay awake never upside down 180 flip rotate"),
        SettingsSearchEntry("AdGuard Automation password", "Quick panels › Quick Controls", SettingsDestination.QUICK_CONTROLS, "vpn adguard automation password tile"),
        SettingsSearchEntry("Recent apps row", "Quick panels › Quick Apps", SettingsDestination.QUICK_APPS, "recents quick apps"),
        SettingsSearchEntry("Quick Apps icon style", "Quick panels › Quick Apps look", SettingsDestination.QUICK_APPS_LOOK, "icon pack icons themed monochrome material you nova delta theme"),
        SettingsSearchEntry("Quick Apps glass", "Quick panels › Quick Apps look", SettingsDestination.QUICK_APPS_LOOK, "frost frosted blur see-through transparent clear smoked solid rim edge glow look style"),
        SettingsSearchEntry("Quick Apps background", "Quick panels › Quick Apps look", SettingsDestination.QUICK_APPS_LOOK, "behind blur dim darken sharp wallpaper backdrop"),
        SettingsSearchEntry("Quick Apps icon size", "Quick panels › Quick Apps look", SettingsDestination.QUICK_APPS_LOOK, "icon size smaller bigger scale shrink reflection room"),
        SettingsSearchEntry("Open apps from a folder's icons", "Quick panels › Quick Apps", SettingsDestination.QUICK_APPS, "folder tap app directly open icon small mini quick apps"),
        SettingsSearchEntry("Quick Apps rows per page", "Quick panels › Quick Apps look", SettingsDestination.QUICK_APPS_LOOK, "rows per page grid columns how many apps more apps page count layout"),
        SettingsSearchEntry("Quick Apps interior", "Quick panels › Quick Apps look", SettingsDestination.QUICK_APPS_LOOK, "woven grid weave inlay inlaid carved surface folds book open folio leaves classic structure look panel sculpted spiral ribbon suspended core frame cantilever shelves tension corners cast lattice material bubble soap aurora gem mercury liquid metal silk satin liquid glass flowing stone malachite velvet cushion night cloud prism cut glass shadow box floating ice frost melt ink nebula space stars jade lamp glazed dish stoneware glaze bowl ceramic candy gloss lacquer paint clear icons ios apple liquid glass deep pool water"),
        SettingsSearchEntry("Quick Apps card effects", "Quick panels › Quick Apps look", SettingsDestination.QUICK_APPS_LOOK, "alive flat icon tiles glow depth shadow light sweep sheen contrast lifted carved wells pocket glass shelves block tiles keys layered sections raised sunken tray rim light thumb ripple liquid breathing colour touch floating jelly glass floor reflection coloured shadow night glass lantern living showpiece studio"),
        SettingsSearchEntry("Quick Apps dim style", "Quick panels › Quick Apps look", SettingsDestination.QUICK_APPS_LOOK, "dim vignette spotlight edge tinted glow cinema dusk darken halo panel colour color"),
        SettingsSearchEntry("Panel size", "Quick panels", SettingsDestination.QUICK_PANELS, "panel size smaller bigger huge big small native pixel size scale density quick controls quick apps oppo"),
        SettingsSearchEntry("Quick Controls layout", "Quick panels › Quick Controls", SettingsDestination.QUICK_CONTROLS, "wide tall width narrow panel size quick controls layout compact control centre bento gauges keypad numbers hairline drums modules harmony mixer apple huawei squares faders mixing desk segmented bars grouped paired partner switch end favourites favorites most used big keys"),
        SettingsSearchEntry("Ringer pill", "Quick panels › Quick Controls", SettingsDestination.QUICK_CONTROLS, "ringer sound vibrate silent slide words long press quick controls mode"),
        SettingsSearchEntry("Slide distance", "Quick panels › Quick Controls", SettingsDestination.QUICK_CONTROLS, "slide distance level bar numbers hairline brightness volume jump drag quick controls"),
        SettingsSearchEntry("Names under round keys", "Quick panels › Quick Controls", SettingsDestination.QUICK_CONTROLS, "labels names text under round keys discs icons beside pills quick controls compact"),
        SettingsSearchEntry("Now playing", "Quick panels › Quick Apps", SettingsDestination.QUICK_APPS, "music song media album art player"),
        SettingsSearchEntry("Audio output in Media", "Quick panels › Quick Controls", SettingsDestination.QUICK_CONTROLS, "speaker earbuds headphones cast sound output switch"),
        SettingsSearchEntry("ADB row", "Quick panels › Quick Controls", SettingsDestination.QUICK_CONTROLS, "adb wireless debugging address ip port copy quick controls"),
        SettingsSearchEntry("Refresh rate button", "Quick panels › Quick Controls", SettingsDestination.QUICK_CONTROLS, "refresh rate hz fps counter overlay show refresh rate developer gauge quick controls"),
        SettingsSearchEntry("Setup dots", "Quick panels › Quick Controls look", SettingsDestination.QUICK_CONTROLS_LOOK, "setup setups dots saved switch look looks frosted pill glass beads liquid hairline swatches rim names quick controls quick apps"),
        SettingsSearchEntry("Quick Controls material", "Quick panels › Quick Controls look", SettingsDestination.QUICK_CONTROLS_LOOK, "material card liquid glass velvet mercury bubble gem silk stone cloud prism shadow box ice ink nebula jade slim all glass melted frost lamps in jade upholstery floating glass crafted quick controls ios glass apple control center harmony glass huawei frosted"),
        SettingsSearchEntry("Quick Controls level backgrounds", "Quick panels › Quick Controls look", SettingsDestination.QUICK_CONTROLS_LOOK, "level background backgrounds brightness volume media tile tiles liquid sweep underglow signs sun rings wave coloured glass rim light strength pop quick controls"),
        SettingsSearchEntry("Quick Controls media backgrounds", "Quick panels › Quick Controls look", SettingsDestination.QUICK_CONTROLS_LOOK, "media background backgrounds player play keys stage light spotlight equaliser equalizer coloured glass key halos halo music strength quick controls"),
        SettingsSearchEntry("Quick Controls colour style", "Quick panels › Quick Controls look", SettingsDestination.QUICK_CONTROLS_LOOK, "colour color style palette palettes lively colourful by function gradient field fills groups three colour harmony wallpaper material you iridescent titanium pearl oil slick opal jewel sunset ocean orchard aurora lagoon peacock studio dusk citrus glacier spectrum garden nocturne spice emerald gold coral custom quick controls"),
        SettingsSearchEntry("Quick Controls border", "Quick panels › Quick Controls look", SettingsDestination.QUICK_CONTROLS_LOOK, "border edge frame rim outline chrome ember aurora lacquer brass eclipse liquid rim marble stone light pipe slab edge thickness glass cut crystal facet bezel dichroic width strength glow panel colour quick controls"),
        SettingsSearchEntry("Quick Controls tiles", "Quick panels › Quick Controls look", SettingsDestination.QUICK_CONTROLS_LOOK, "tile style soft tint lit ring big small classic toggle look quick controls"),
        SettingsSearchEntry("Names under tiles", "Quick panels › Quick Controls look", SettingsDestination.QUICK_CONTROLS_LOOK, "labels names text under icons quick controls"),
        SettingsSearchEntry("Fill from your fingertip", "Quick panels › Quick Controls look", SettingsDestination.QUICK_CONTROLS_LOOK, "fingertip fill ripple spread toggle animation quick controls"),
        SettingsSearchEntry("Quick Controls sliders", "Quick panels › Quick Controls look", SettingsDestination.QUICK_CONTROLS_LOOK, "slider style glass pill lit edge classic brightness volume quick controls"),
        SettingsSearchEntry("Close Quick Apps after inactivity", "Quick panels › Quick Apps", SettingsDestination.QUICK_APPS, "timeout idle auto close"),
        SettingsSearchEntry("Panel animations", "Quick panels › Feel", SettingsDestination.PANEL_FEEL, "animation speed motion fast slow widgets"),
        SettingsSearchEntry("Widgets panel", "Quick panels › Widgets", SettingsDestination.WIDGETS_PANEL, "widgets panel edit add move resize remove pages"),
        SettingsSearchEntry("Widgets panel size", "Quick panels › Widgets", SettingsDestination.WIDGETS_PANEL, "widgets size compact standard large"),
        SettingsSearchEntry("Widgets page turn", "Quick panels › Widgets", SettingsDestination.WIDGETS_PANEL, "page turn swipe pages depth cube cascade slide animation widgets"),
        SettingsSearchEntry("Widget effects", "Quick panels › Widgets", SettingsDestination.WIDGETS_PANEL, "glass tiles rim light edge glow frosted widgets"),
        SettingsSearchEntry("Refresh weather on opening", "Quick panels › Widgets", SettingsDestination.WIDGETS_PANEL, "pixel weather widget auto refresh update forecast"),
        SettingsSearchEntry("Tap vibration", "Quick panels › Feel", SettingsDestination.PANEL_FEEL, "haptic vibrate buzz tick click feedback strength"),
        SettingsSearchEntry("Edit Quick Apps", "Quick panels › Quick Apps", SettingsDestination.QUICK_APPS, "add remove pin apps shortcuts folders"),
        // Visual Recents
        SettingsSearchEntry("Background", "Visual Recents", SettingsDestination.VISUAL_RECENTS, "recents home wallpaper what's behind blur behind backdrop"),
        SettingsSearchEntry("Background blur", "Visual Recents", SettingsDestination.VISUAL_RECENTS, "blur recents"),
        SettingsSearchEntry("Background darkness", "Visual Recents", SettingsDestination.VISUAL_RECENTS, "dim darken recents"),
        SettingsSearchEntry("Battery Saver blur", "Visual Recents", SettingsDestination.VISUAL_RECENTS, "power saving"),
        SettingsSearchEntry("Visual Recents layout", "Visual Recents", SettingsDestination.VISUAL_RECENTS, "recents layout grid spotlight tall stack fan cards view"),
        SettingsSearchEntry("Opening an app", "Visual Recents", SettingsDestination.VISUAL_RECENTS, "recents launch open app tap card flight dive instant zoom grow lift fade speed"),
        SettingsSearchEntry("Card look", "Visual Recents", SettingsDestination.VISUAL_RECENTS, "recents cards glass slab frost bevel light bend darkness dark transparent classic"),
        SettingsSearchEntry("Clear all", "Visual Recents", SettingsDestination.VISUAL_RECENTS, "recents clear all close all remove every app sweep rise sideways gather button bottom top"),
        SettingsSearchEntry("Opening animation", "Visual Recents", SettingsDestination.VISUAL_RECENTS, "recents animation deal cascade flip warp drop vortex pendulum elastic physics open close speed strength soft standard dramatic shrink tilt back unfold pull back droplets flock develop glass swell lens liquid mosaic tiles slabs wobble bend lift thickness bounce shadows pace aurora northern lights rays folds afterglow fuji mountain lake mist ripples thaw ice melt current stream water"),
        SettingsSearchEntry("App actions look", "Visual Recents", SettingsDestination.VISUAL_RECENTS, "app info force stop split bubble menu sheet tiles glass lifted spotlight liquid orb ball jelly jellyfish origami paper fold lens quick apps long press length bounce blur darkness glow"),
        // One-hand cursor
        SettingsSearchEntry("Cursor icon", "One-hand cursor", SettingsDestination.CURSOR, "pointer arrow"),
        SettingsSearchEntry("Tracker color theme", "One-hand cursor", SettingsDestination.CURSOR, "colour trackpad"),
        SettingsSearchEntry(
            "Living cursor tuning", "One-hand cursor", SettingsDestination.CURSOR,
            "orb mercury glass arrow jellyfish lantern morph glide lean colour",
        ),
        SettingsSearchEntry("Cursor size", "One-hand cursor", SettingsDestination.CURSOR, "pointer big small"),
        SettingsSearchEntry("Tracker size", "One-hand cursor", SettingsDestination.CURSOR, "trackpad big small"),
        SettingsSearchEntry("Movement speed", "One-hand cursor", SettingsDestination.CURSOR, "sensitivity cursor speed"),
        SettingsSearchEntry("Stay open after click", "One-hand cursor", SettingsDestination.CURSOR, "tracker click"),
        SettingsSearchEntry("Flick tracker to dismiss", "One-hand cursor", SettingsDestination.CURSOR, "fling close"),
        SettingsSearchEntry("Edge actions", "One-hand cursor", SettingsDestination.CURSOR_EDGES, "cursor edge zone quick cursor corner glow"),
        SettingsSearchEntry("Start mid-swipe", "One-hand cursor", SettingsDestination.CURSOR, "seamless same swipe follow thumb without lifting"),
        SettingsSearchEntry("Rest to start", "One-hand cursor", SettingsDestination.CURSOR, "pause hold still long swipe other action"),
        SettingsSearchEntry("Rest time", "One-hand cursor", SettingsDestination.CURSOR, "pause hold still delay milliseconds"),
        SettingsSearchEntry("Hide after inactivity", "One-hand cursor", SettingsDestination.CURSOR, "timeout cursor idle"),
        // Each handle
        SettingsSearchEntry("Gesture actions", HANDLE, SettingsDestination.MAIN, "assign bind action swipe back home recents quick apps notification", onHandlePage = true),
        SettingsSearchEntry("Touch width", HANDLE, SettingsDestination.MAIN, "touch area hit width", onHandlePage = true),
        SettingsSearchEntry("Handle length", HANDLE, SettingsDestination.MAIN, "height size", onHandlePage = true),
        SettingsSearchEntry("Vertical position", HANDLE, SettingsDestination.MAIN, "move up down place", onHandlePage = true),
        SettingsSearchEntry("Visible thickness", HANDLE, SettingsDestination.MAIN, "width bar", onHandlePage = true),
        SettingsSearchEntry("Edge inset", HANDLE, SettingsDestination.MAIN, "offset margin", onHandlePage = true),
        SettingsSearchEntry("Handle opacity", HANDLE, SettingsDestination.MAIN, "transparent invisible alpha", onHandlePage = true),
        SettingsSearchEntry("Handle color", HANDLE, SettingsDestination.MAIN, "colour", onHandlePage = true),
        SettingsSearchEntry("Override gesture angles", HANDLE, SettingsDestination.MAIN, "custom angles per handle", onHandlePage = true),
    )

    private fun page(title: String, destination: SettingsDestination, keywords: String) =
        SettingsSearchEntry(title, "Settings page", destination, keywords, anchor = null)

    /**
     * Entries matching every word of [query], best first: titles that start with the query, then
     * titles containing it, then matches found only in the location or keywords.
     */
    fun search(query: String, limit: Int = 12, absentTitles: Set<String> = emptySet()): List<SettingsSearchEntry> {
        val words = normalize(query).split(' ').filter(String::isNotBlank)
        if (words.isEmpty()) return emptyList()
        val phrase = words.joinToString(" ")
        return entries
            .mapNotNull { entry ->
                // A switch this phone does not show (the Fold's, on a Pixel) must not be offered.
                if (entry.title in absentTitles) return@mapNotNull null
                val title = normalize(entry.title)
                val haystack = "$title ${normalize(entry.where)} ${normalize(entry.keywords)}"
                if (!words.all { haystack.contains(it) }) return@mapNotNull null
                val rank = when {
                    title.startsWith(phrase) -> 0
                    title.split(' ').any { it.startsWith(phrase) } -> 1
                    words.all { title.contains(it) } -> 2
                    else -> 3
                }
                entry to rank
            }
            .sortedWith(compareBy({ it.second }, { it.first.title.length }))
            .take(limit)
            .map { it.first }
    }

    private val titles: Set<String> by lazy { entries.map { normalize(it.title) }.toSet() }

    /** Whether [text] is, words and case aside, the name of a searchable setting. */
    fun isTitle(text: String): Boolean = normalize(text) in titles

    /**
     * The setting called [title], found at [where] when that is known. Several settings share a
     * name (each look's Darkness), so without [where] only a name held by one setting is found.
     */
    fun entryFor(title: String, where: String?): SettingsSearchEntry? {
        val named = entries.filter { normalize(it.title) == normalize(title) }
        if (where != null) named.firstOrNull { it.where == where }?.let { return it }
        return named.singleOrNull()
    }

    /** [text]'s words as the search compares them. */
    fun words(text: String): List<String> = normalize(text).split(' ').filter(String::isNotBlank)

    private fun normalize(text: String): String = text.lowercase()
        .replace("colour", "color")
        .map { if (it.isLetterOrDigit()) it else ' ' }
        .joinToString("")
        .replace(Regex(" +"), " ")
        .trim()
}

/** The setting the last search opened, glowed and scrolled to once its page shows it. */
internal object SettingsSearchTarget {
    var anchor by mutableStateOf<String?>(null)
}

/**
 * Marks the on-screen title of a searchable setting. When a search opens it, the page scrolls
 * it into view with some room around it and a soft glow pulses behind the title.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.searchAnchor(title: String): Modifier {
    if (SettingsSearchTarget.anchor != title) return this
    val requester = remember { BringIntoViewRequester() }
    val glow = remember { Animatable(0f) }
    var height by remember { mutableFloatStateOf(0f) }
    val color = MaterialTheme.colorScheme.primary
    // Asking for this much room above and below lands the setting near the middle of the screen.
    val room = LocalWindowInfo.current.containerSize.height * 0.3f
    LaunchedEffect(Unit) {
        // Let the page slide in first.
        delay(SEARCH_SCROLL_DELAY_MILLIS)
        runCatching { requester.bringIntoView(Rect(0f, -room, 1f, height + room)) }
        glow.animateTo(1f, tween(220))
        delay(700)
        glow.animateTo(0f, tween(900))
        if (SettingsSearchTarget.anchor == title) SettingsSearchTarget.anchor = null
    }
    return this
        .bringIntoViewRequester(requester)
        .onSizeChanged { height = it.height.toFloat() }
        .drawBehind {
            val alpha = glow.value
            if (alpha <= 0f) return@drawBehind
            val padX = 10.dp.toPx()
            val padY = 6.dp.toPx()
            drawRoundRect(
                color = color.copy(alpha = 0.24f * alpha),
                topLeft = Offset(-padX, -padY),
                size = Size(size.width + padX * 2, size.height + padY * 2),
                cornerRadius = CornerRadius(12.dp.toPx()),
            )
        }
}

private const val SEARCH_SCROLL_DELAY_MILLIS = 380L

/** The rounded search field at the top of the settings home. */
@Composable
internal fun SettingsSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onFocusChange: (Boolean) -> Unit = {},
    onSearch: () -> Unit = {},
) {
    val focus = LocalFocusManager.current
    // Kept as a TextFieldValue so a query set from outside (a recent search tapped) puts the
    // cursor after it, ready to type on, rather than before its first letter.
    var field by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
    if (field.text != query) field = TextFieldValue(query, TextRange(query.length))
    TextField(
        value = field,
        onValueChange = {
            field = it
            if (it.text != query) onQueryChange(it.text)
        },
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .onFocusChanged { onFocusChange(it.isFocused) },
        placeholder = { Text("Search settings") },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Clear search")
                }
            }
        } else {
            null
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            onSearch()
            focus.clearFocus()
        }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/** Matching settings, each showing where it lives; picking one opens it. */
@Composable
internal fun SettingsSearchResults(
    query: String,
    onOpen: (SettingsSearchEntry) -> Unit,
    suggestions: List<String> = emptyList(),
    onPickSuggestion: (String) -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val absentTitles = remember {
        if (foldKeepHomeSupported(
                android.os.Build.MANUFACTURER, android.os.Build.BRAND,
                context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_SENSOR_HINGE_ANGLE),
            )
        ) emptySet() else setOf(FOLD_KEEP_HOME_TITLE)
    }
    val results = remember(query) { SettingsSearchIndex.search(query, absentTitles = absentTitles) }
    if (suggestions.isNotEmpty()) {
        RecentSearchList(queries = suggestions, highlight = query, onPick = onPickSuggestion)
    }
    if (results.isEmpty()) {
        Text(
            "Nothing matches “${query.trim()}”",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp),
        )
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        results.forEachIndexed { index, entry ->
            if (index > 0) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    modifier = Modifier.padding(start = 18.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(entry) }
                    .padding(horizontal = 18.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        entry.title,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        entry.where,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Searches you ran before, newest first, remembered on this phone only. */
internal object SettingsSearchHistory {
    private const val FILE_NAME = "settings_search_history"
    private const val KEY_QUERIES = "queries"
    private const val KEY_OPENED_WHERE = "opened_where"
    const val MAX_ENTRIES = 8

    private fun preferences(context: Context) = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    fun load(context: Context): List<String> =
        preferences(context).getString(KEY_QUERIES, null)
            ?.split('\n')
            ?.filter(String::isNotBlank)
            .orEmpty()

    fun remove(context: Context, query: String): List<String> {
        val updated = load(context).filterNot { it.equals(query, ignoreCase = true) }
        save(context, updated)
        return updated
    }

    fun clear(context: Context): List<String> {
        save(context, emptyList())
        return emptyList()
    }

    /**
     * Puts the name of the setting a search opened first, so history reads "Delete on the card"
     * rather than the "del" typed to find it. Older entries that were only fragments of that name
     * (each word the start of one of its words, and not a setting's name themselves) go.
     */
    fun recordOpened(context: Context, entry: SettingsSearchEntry): List<String> {
        val updated = withOpened(load(context), entry.title)
        save(context, updated)
        // Where each opened name lives, so tapping it in history opens that very setting.
        val places = openedPlaces(context) + (entry.title.lowercase() to entry.where)
        val kept = updated.map { it.lowercase() }.toSet()
        preferences(context).edit {
            putString(
                KEY_OPENED_WHERE,
                places.filterKeys { it in kept }.entries.joinToString("\n") { "${it.key}\t${it.value}" },
            )
        }
        return updated
    }

    /** The setting a recent search names, to open it straight away; null means search it again. */
    fun entryFor(context: Context, query: String): SettingsSearchEntry? =
        SettingsSearchIndex.entryFor(query, openedPlaces(context)[query.trim().lowercase()])

    private fun openedPlaces(context: Context): Map<String, String> =
        preferences(context).getString(KEY_OPENED_WHERE, null)
            ?.split('\n')
            ?.mapNotNull { line -> line.split('\t', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }
            ?.toMap()
            .orEmpty()

    internal fun withOpened(history: List<String>, title: String): List<String> {
        val titleWords = SettingsSearchIndex.words(title)
        val kept = history.filterNot { old ->
            val oldWords = SettingsSearchIndex.words(old)
            oldWords.isNotEmpty() &&
                !SettingsSearchIndex.isTitle(old) &&
                oldWords.all { typed -> titleWords.any { it.startsWith(typed) } }
        }
        return withQuery(kept, title)
    }

    /** Puts [query] first, dropping an older copy of it (any case) and anything past the limit. */
    internal fun withQuery(history: List<String>, query: String): List<String> {
        val trimmed = query.trim().replace('\n', ' ')
        if (trimmed.isEmpty()) return history
        return (listOf(trimmed) + history.filterNot { it.equals(trimmed, ignoreCase = true) }).take(MAX_ENTRIES)
    }

    /** Past searches that contain what is typed so far, those starting with it first. */
    internal fun matching(history: List<String>, query: String, limit: Int = 3): List<String> {
        val typed = query.trim()
        if (typed.isEmpty()) return emptyList()
        return history
            .filter { it.contains(typed, ignoreCase = true) && !it.equals(typed, ignoreCase = true) }
            .sortedBy { if (it.startsWith(typed, ignoreCase = true)) 0 else 1 }
            .take(limit)
    }

    private fun save(context: Context, queries: List<String>) {
        preferences(context).edit { putString(KEY_QUERIES, queries.joinToString("\n")) }
    }
}

/** Recent searches under the empty search field; tap one to open that setting. */
@Composable
internal fun SettingsRecentSearches(
    queries: List<String>,
    onPick: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
) {
    if (queries.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Recent searches",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onClear) { Text("Clear") }
        }
        RecentSearchList(queries = queries, highlight = "", onPick = onPick, onRemove = onRemove)
    }
}

@Composable
private fun RecentSearchList(
    queries: List<String>,
    highlight: String,
    onPick: (String) -> Unit,
    onRemove: ((String) -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        queries.forEachIndexed { index, query ->
            if (index > 0) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    modifier = Modifier.padding(start = 52.dp),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onPick(query) }
                    .padding(start = 18.dp, end = if (onRemove != null) 4.dp else 18.dp)
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.History,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = highlighted(query, highlight),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 14.dp),
                )
                if (onRemove != null) {
                    IconButton(onClick = { onRemove(query) }) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Remove $query from recent searches",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                } else {
                    Icon(
                        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

/** [text] with the part matching [typed] in bold, like a search box hint. */
private fun highlighted(text: String, typed: String): AnnotatedString = buildAnnotatedString {
    val start = if (typed.isBlank()) -1 else text.indexOf(typed.trim(), ignoreCase = true)
    if (start < 0) {
        append(text)
        return@buildAnnotatedString
    }
    val end = start + typed.trim().length
    append(text.substring(0, start))
    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text.substring(start, end)) }
    append(text.substring(end))
}

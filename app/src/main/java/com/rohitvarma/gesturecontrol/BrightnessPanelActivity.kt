package com.rohitvarma.gesturecontrol

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.Handler
import android.provider.Settings
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import rikka.shizuku.Shizuku

class BrightnessPanelActivity : ComponentActivity() {
    companion object {
        const val EXTRA_QUICK_CONTROL_PANEL = "quick_control_panel"
        const val EXTRA_QUICK_APPS_PANEL = "quick_apps_panel"
        private const val AUTO_BRIGHTNESS_ADJUSTMENT = "screen_auto_brightness_adj"
        private const val SHIZUKU_PERMISSION_REQUEST = 42
    }

    private enum class PanelMode { BRIGHTNESS, QUICK_CONTROLS, QUICK_APPS }
    private enum class PrivilegedToggle { WIFI, BLUETOOTH, HOTSPOT, DND, BATTERY_SAVER }

    private val audioManager by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }
    private val notificationManager by lazy {
        getSystemService(NOTIFICATION_SERVICE) as NotificationManager
    }
    private val gesturePreferences by lazy { GestureControlPreferences.preferences(this) }
    private val quickAppsEditorLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        refreshQuickApps()
    }
    private var panelMode = PanelMode.BRIGHTNESS
    private var enabledQuickControls: Set<QuickControlItem> = QuickControlItem.defaults
    private val torch by lazy { TorchController(this) }
    private var orderedSmallQuickControls: List<QuickControlItem> =
        QuickControlItem.defaultSmallItemOrder
    private var quickApps by mutableStateOf<List<QuickApp>>(emptyList())
    private var canWriteSettings by mutableStateOf(false)
    private var automaticBrightness by mutableStateOf(false)
    private var brightnessLevel by mutableFloatStateOf(0.5f)
    private var mediaVolumeLevel by mutableFloatStateOf(0.5f)
    private var callVolumeLevel by mutableFloatStateOf(0.5f)
    private var ringerMode by mutableIntStateOf(AudioManager.RINGER_MODE_NORMAL)
    private var dndEnabled by mutableStateOf(false)
    private var dndChangeRunning = false
    private val dndObserver by lazy {
        DndStateObserver(this) { dndEnabled = it }
    }
    private var batterySaverEnabled by mutableStateOf(false)
    private val batterySaverObserver by lazy {
        BatterySaverObserver(this) { batterySaverEnabled = it }
    }
    private var rotationEnabled by mutableStateOf(true)
    private var wifiEnabled by mutableStateOf(false)
    private var bluetoothEnabled by mutableStateOf(false)
    private var hotspotEnabled by mutableStateOf(false)
    private var shizukuRunning by mutableStateOf(false)
    private var shizukuPermissionGranted by mutableStateOf(false)
    private var shizukuStatus by mutableStateOf("Checking Shiiki…")
    private val mainHandler = Handler(Looper.getMainLooper())
    private val helperBinding by lazy { ShizukuHelperBinding(privilegedServiceArgs, mainHandler) }
    private val helperConnection by lazy {
        helperBinding.connection(onStateChanged = ::onHelperStateChanged)
    }
    private val privilegedService: IPrivilegedControlService?
        get() = helperConnection.service
    private var pendingPrivilegedToggle: PrivilegedToggle? = null
    private val ringerFeedback by lazy { RingerModeFeedback(this) }
    private var pendingRingerMode: RingerModeFeedback.Change? = null
    private var shizukuListenersRegistered = false
    private var quickAppsPreferenceListenerRegistered = false

    private val quickAppsPreferenceListener =
        SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == GestureControlPreferences.KEY_QUICK_APP_PACKAGES) {
                runOnUiThread(::refreshQuickApps)
            }
        }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshShizukuState(bindWhenReady = true)
    }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        helperConnection.stop()
        shizukuStatus = "Shiiki stopped · protected controls use Android fallback"
    }
    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener {
            requestCode,
            grantResult,
        ->
        if (requestCode != SHIZUKU_PERMISSION_REQUEST) return@OnRequestPermissionResultListener
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            shizukuStatus = "Shiiki granted · connecting…"
            bindPrivilegedService()
        } else {
            pendingPrivilegedToggle = null
            pendingRingerMode = null
            shizukuStatus = "Shiiki permission denied · using Android fallback"
        }
    }
    private fun onHelperStateChanged(state: HelperConnection.State) {
        when (state) {
            HelperConnection.State.READY -> {
                shizukuStatus = "Shiiki ready"
                refreshPrivilegedStates()
                pendingPrivilegedToggle?.also {
                    pendingPrivilegedToggle = null
                    performPrivilegedToggle(it)
                }
                pendingRingerMode?.also {
                    pendingRingerMode = null
                    performPrivilegedRingerChange(it)
                }
            }
            HelperConnection.State.CONNECTING -> shizukuStatus = "Shiiki connecting…"
            HelperConnection.State.RETRYING -> shizukuStatus = "Shiiki reconnecting…"
            HelperConnection.State.IDLE -> Unit
        }
    }
    private val privilegedServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(packageName, PrivilegedControlService::class.java.name),
        )
            .daemon(false)
            .processNameSuffix("privileged_control")
            .debuggable(BuildConfig.DEBUG)
            .version(BuildConfig.VERSION_CODE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFinishOnTouchOutside(true)
        panelMode = when {
            intent.getBooleanExtra(EXTRA_QUICK_APPS_PANEL, false) -> PanelMode.QUICK_APPS
            intent.getBooleanExtra(EXTRA_QUICK_CONTROL_PANEL, false) -> PanelMode.QUICK_CONTROLS
            else -> PanelMode.BRIGHTNESS
        }
        val settings = GestureControlPreferences.read(this)
        enabledQuickControls = settings.quickControlItems
        orderedSmallQuickControls = settings.quickControlSmallItemOrder
        quickApps = loadQuickApps(settings.quickAppPackages)
        configureGlassWindow()
        refreshSystemState()
        setContent {
            GestureControlTheme(fillWindow = false) {
                when (panelMode) {
                    PanelMode.BRIGHTNESS -> BrightnessOnlyPanel()
                    PanelMode.QUICK_CONTROLS -> QuickControlPanel()
                    PanelMode.QUICK_APPS -> QuickAppsPanel()
                }
            }
        }
        window.decorView.post {
            // Keep this window translucent without OEM-dependent background blur.
            resizePanelWindow()
        }
        if (panelMode == PanelMode.QUICK_APPS) {
            gesturePreferences.registerOnSharedPreferenceChangeListener(
                quickAppsPreferenceListener,
            )
            quickAppsPreferenceListenerRegistered = true
        }
        if (panelMode == PanelMode.QUICK_CONTROLS) registerShizuku()
    }

    override fun onResume() {
        super.onResume()
        if (panelMode == PanelMode.QUICK_CONTROLS) {
            dndObserver.start()
            batterySaverObserver.start()
            torch.startListening()
        }
        refreshQuickApps()
        resizePanelWindow()
        refreshSystemState()
        if (panelMode == PanelMode.QUICK_CONTROLS) refreshShizukuState(bindWhenReady = true)
    }

    override fun onStop() {
        dndObserver.stop()
        batterySaverObserver.stop()
        torch.stopListening()
        pendingPrivilegedToggle = null
        ringerFeedback.cancel()
        pendingRingerMode = null
        super.onStop()
    }

    override fun onDestroy() {
        ringerFeedback.cancel()
        if (quickAppsPreferenceListenerRegistered) {
            gesturePreferences.unregisterOnSharedPreferenceChangeListener(
                quickAppsPreferenceListener,
            )
            quickAppsPreferenceListenerRegistered = false
        }
        if (shizukuListenersRegistered) {
            Shizuku.removeBinderReceivedListener(binderReceivedListener)
            Shizuku.removeBinderDeadListener(binderDeadListener)
            Shizuku.removeRequestPermissionResultListener(permissionResultListener)
            shizukuListenersRegistered = false
        }
        helperConnection.stop()
        super.onDestroy()
    }

    private fun registerShizuku() {
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
        shizukuListenersRegistered = true
        refreshShizukuState(bindWhenReady = true)
    }

    @Composable
    private fun QuickControlPanel() {
        PanelCard {
            if (QuickControlItem.BRIGHTNESS in enabledQuickControls) {
                GlassModule(blue = true) {
                    ControlSlider(
                        icon = Icons.Rounded.BrightnessHigh,
                        label = "Brightness",
                        value = brightnessLevel,
                        enabled = canWriteSettings,
                        onValueChange = { value ->
                            brightnessLevel = value
                            writeBrightness(value)
                        },
                    )
                }
            }

            if (QuickControlItem.MEDIA in enabledQuickControls) {
                val mediaPlaying by rememberMediaPlaybackActive(audioManager)
                GlassModule(blue = false) {
                    ControlSlider(
                        icon = Icons.Rounded.MusicNote,
                        label = "Media volume",
                        value = mediaVolumeLevel,
                        enabled = true,
                        onValueChange = { value ->
                            mediaVolumeLevel = value
                            writeMediaVolume(value)
                        },
                    )
                    ControlSlider(
                        icon = Icons.Rounded.Call,
                        label = "Call volume",
                        value = callVolumeLevel,
                        enabled = !audioManager.isVolumeFixed,
                        onValueChange = { value ->
                            callVolumeLevel = value
                            writeCallVolume(value)
                        },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        MediaButton(Icons.Rounded.SkipPrevious, "Previous") {
                            sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                        }
                        MediaButton(Icons.AutoMirrored.Rounded.VolumeDown, "Quieter") {
                            adjustMediaVolume(AudioManager.ADJUST_LOWER)
                        }
                        MediaButton(
                            icon = if (mediaPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            label = if (mediaPlaying) "Pause" else "Play",
                        ) {
                            sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                        }
                        MediaButton(Icons.AutoMirrored.Rounded.VolumeUp, "Louder") {
                            adjustMediaVolume(AudioManager.ADJUST_RAISE)
                        }
                        MediaButton(Icons.Rounded.SkipNext, "Next") {
                            sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
                        }
                    }
                }
            }

            val toggleItems = orderedSmallQuickControls.filter(enabledQuickControls::contains)
            toggleItems.chunked(4).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    rowItems.forEach { item -> QuickControlButton(item) }
                    repeat(4 - rowItems.size) { Spacer(Modifier.size(42.dp)) }
                }
            }

            if (enabledQuickControls.isEmpty()) {
                Text(
                    "No controls selected. Choose modules in Gesture Control settings.",
                    modifier = Modifier.padding(8.dp),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
            val needsWriteAccess = !canWriteSettings && enabledQuickControls.any {
                it == QuickControlItem.BRIGHTNESS ||
                    it == QuickControlItem.ROTATION ||
                    it == QuickControlItem.ADAPTIVE_BRIGHTNESS
            }
            if (needsWriteAccess) {
                OutlinedButton(onClick = ::openWriteSettingsAccess) {
                    Text("Allow brightness + rotation")
                }
            }
            val needsShiiki = enabledQuickControls.any {
                it == QuickControlItem.WIFI ||
                    it == QuickControlItem.BLUETOOTH ||
                    it == QuickControlItem.HOTSPOT ||
                    it == QuickControlItem.RINGER || it == QuickControlItem.DND ||
                    it == QuickControlItem.BATTERY_SAVER
            }
            if (needsShiiki && (!shizukuPermissionGranted || privilegedService == null)) {
                Text(
                    text = shizukuStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (needsShiiki && shizukuRunning && !shizukuPermissionGranted) {
                OutlinedButton(onClick = ::requestShizukuPermission) {
                    Text("Allow Shiiki controls")
                }
            }
        }
    }

    @Composable
    private fun QuickControlButton(item: QuickControlItem) {
        val colors = MaterialTheme.colorScheme
        when (item) {
            QuickControlItem.DND -> GlassIconButton(
                icon = Icons.Rounded.DoNotDisturbOn,
                label = "Do Not Disturb ${if (dndEnabled) "on" else "off"}",
                active = dndEnabled,
                onClick = { requestPrivilegedToggle(PrivilegedToggle.DND) },
            )
            QuickControlItem.RINGER -> {
                val (icon, label, color) = when (ringerMode) {
                    AudioManager.RINGER_MODE_VIBRATE -> Triple(
                        Icons.Rounded.Vibration,
                        "Vibrate · tap for silent",
                        colors.secondary,
                    )
                    AudioManager.RINGER_MODE_SILENT -> Triple(
                        Icons.AutoMirrored.Rounded.VolumeOff,
                        "Silent · tap for sound",
                        colors.outline,
                    )
                    else -> Triple(
                        Icons.AutoMirrored.Rounded.VolumeUp,
                        "Sound · tap for vibrate",
                        colors.primary,
                    )
                }
                GlassIconButton(icon, label, active = true, activeColor = color, onClick = ::cycleRingerMode)
            }
            QuickControlItem.WIFI -> GlassIconButton(
                Icons.Rounded.Wifi,
                "Wi-Fi ${if (wifiEnabled) "on" else "off"}",
                wifiEnabled,
            ) { requestPrivilegedToggle(PrivilegedToggle.WIFI) }
            QuickControlItem.BLUETOOTH -> GlassIconButton(
                Icons.Rounded.Bluetooth,
                "Bluetooth ${if (bluetoothEnabled) "on" else "off"}",
                bluetoothEnabled,
            ) { requestPrivilegedToggle(PrivilegedToggle.BLUETOOTH) }
            QuickControlItem.HOTSPOT -> GlassIconButton(
                Icons.Rounded.WifiTethering,
                "Mobile hotspot ${if (hotspotEnabled) "on" else "off"}",
                hotspotEnabled,
                activeColor = colors.secondary,
            ) { requestPrivilegedToggle(PrivilegedToggle.HOTSPOT) }
            QuickControlItem.ROTATION -> GlassIconButton(
                Icons.Rounded.ScreenRotation,
                "Auto-rotate ${if (rotationEnabled) "on" else "off"}",
                rotationEnabled,
                onClick = ::toggleRotation,
            )
            QuickControlItem.SCREENSHOT -> GlassIconButton(
                Icons.Rounded.Screenshot,
                "Screenshot",
                active = true,
                activeColor = colors.primary,
                onClick = ::takeScreenshot,
            )
            QuickControlItem.CAST -> GlassIconButton(
                Icons.Rounded.Cast,
                "Cast",
                active = true,
                activeColor = colors.tertiary,
                onClick = ::openCastControls,
            )
            QuickControlItem.ADAPTIVE_BRIGHTNESS -> GlassIconButton(
                Icons.Rounded.BrightnessAuto,
                "Adaptive brightness ${if (automaticBrightness) "on" else "off"}",
                automaticBrightness,
            ) { updateAutomaticBrightness(!automaticBrightness) }
            QuickControlItem.FLASHLIGHT -> if (torch.available) {
                GlassIconButton(
                    if (torch.on) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                    "Flashlight ${if (torch.on) "on" else "off"}",
                    torch.on,
                ) { torch.toggle() }
            }
            QuickControlItem.BATTERY_SAVER -> GlassIconButton(
                Icons.Rounded.BatterySaver,
                "Battery Saver ${if (batterySaverEnabled) "on" else "off"}",
                batterySaverEnabled,
                activeColor = Color(0xFFFF9F43),
            ) { requestPrivilegedToggle(PrivilegedToggle.BATTERY_SAVER) }
            // This older panel has no VPN or screen record tile; Quick Controls shows them.
            QuickControlItem.VPN, QuickControlItem.TAILSCALE, QuickControlItem.ADGUARD, QuickControlItem.POINTER, QuickControlItem.WATCH_DEBUG, QuickControlItem.SCREEN_TIMEOUT, QuickControlItem.SCREEN_RECORD, QuickControlItem.UPSIDE_DOWN, QuickControlItem.DOCK_LOOKS, QuickControlItem.KEYBOARD_LOOKS, QuickControlItem.PILL_LOOKS, QuickControlItem.UNLOCK_LOOKS, QuickControlItem.BRIGHTNESS, QuickControlItem.MEDIA, QuickControlItem.BATTERY -> Unit
        }
    }

    @Composable
    private fun QuickAppsPanel() {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
                    )
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.42f),
                        CircleShape,
                    )
                    .clickable(onClick = ::openQuickAppsEditor)
                    .semantics { contentDescription = "Edit Quick Apps" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Settings,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(25.dp),
                )
            }
            Spacer(Modifier.width(4.dp))
            PanelCard(modifier = Modifier.weight(1f)) {
                if (quickApps.isEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Apps,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp),
                        )
                        Text(
                            "Tap the settings button to choose Quick Apps",
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    val visibleRows = ((quickApps.size + 3) / 4).coerceIn(1, 4)
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(4),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((visibleRows * 58).dp)
                            .heightIn(max = 232.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(quickApps, key = { it.packageName }) { app ->
                            Box(
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(RoundedCornerShape(15.dp))
                                    .clickable { launchQuickApp(app.packageName) }
                                    .semantics { contentDescription = app.label },
                                contentAlignment = Alignment.Center,
                            ) {
                                Image(
                                    bitmap = app.icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(42.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun BrightnessOnlyPanel() {
        PanelCard {
            GlassModule(blue = true) {
                Text(
                    text = "Brightness",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                ControlSlider(
                    icon = Icons.Rounded.BrightnessHigh,
                    label = "Brightness",
                    value = brightnessLevel,
                    enabled = canWriteSettings,
                    onValueChange = { value ->
                        brightnessLevel = value
                        writeBrightness(value)
                    },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Adaptive brightness",
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(
                        checked = automaticBrightness,
                        enabled = canWriteSettings,
                        onCheckedChange = ::updateAutomaticBrightness,
                    )
                }
            }
            if (!canWriteSettings) {
                Button(onClick = ::openWriteSettingsAccess) { Text("Allow brightness control") }
            }
        }
    }

    @Composable
    private fun PanelCard(
        modifier: Modifier = Modifier,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        Card(
            modifier = modifier
                .fillMaxWidth()
                .padding(5.dp)
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.34f),
                    RoundedCornerShape(26.dp),
                ),
            shape = RoundedCornerShape(26.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f),
            ),
        ) {
            Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                content = content,
            )
        }
    }

    @Composable
    private fun GlassModule(blue: Boolean, content: @Composable ColumnScope.() -> Unit) {
        val tint = if (blue) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.secondary
        }
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, tint.copy(alpha = 0.28f), RoundedCornerShape(19.dp)),
            shape = RoundedCornerShape(19.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (blue) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.68f)
                } else {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.62f)
                },
            ),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                content = content,
            )
        }
    }

    @Composable
    private fun ControlSlider(
        icon: ImageVector,
        label: String,
        value: Float,
        enabled: Boolean,
        onValueChange: (Float) -> Unit,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(19.dp),
                )
            }
            Slider(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                valueRange = 0f..1f,
                modifier = Modifier
                    .weight(1f)
                    .semantics { contentDescription = label },
            )
        }
    }

    @Composable
    private fun MediaButton(icon: ImageVector, label: String, onClick: () -> Unit) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(20.dp),
            )
        }
    }

    @Composable
    private fun GlassIconButton(
        icon: ImageVector,
        label: String,
        active: Boolean,
        activeColor: Color? = null,
        onClick: () -> Unit,
    ) {
        val resolvedActiveColor = activeColor ?: MaterialTheme.colorScheme.primary
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(
                    if (active) {
                        resolvedActiveColor
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
                    },
                )
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.onSurface.copy(
                        alpha = if (active) 0.22f else 0.10f,
                    ),
                    CircleShape,
                )
                .clickable(onClick = onClick)
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (active) {
                    readableThemeContentColor(resolvedActiveColor)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(22.dp),
            )
        }
    }

    private fun refreshSystemState() {
        canWriteSettings = Settings.System.canWrite(this)
        automaticBrightness = Settings.System.getInt(
            contentResolver,
            Settings.System.SCREEN_BRIGHTNESS_MODE,
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
        ) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        brightnessLevel = if (automaticBrightness) {
            ((Settings.System.getFloat(contentResolver, AUTO_BRIGHTNESS_ADJUSTMENT, 0f) + 1f) / 2f)
                .coerceIn(0f, 1f)
        } else {
            (Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f)
                .coerceIn(0f, 1f)
        }
        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        mediaVolumeLevel = (
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume
            ).coerceIn(0f, 1f)
        callVolumeLevel = audioManager.normalizedStreamVolume(AudioManager.STREAM_VOICE_CALL)
        ringerMode = chosenRingerMode(this, audioManager)
        dndObserver.refresh()
        batterySaverObserver.refresh()
        rotationEnabled = Settings.System.getInt(
            contentResolver,
            Settings.System.ACCELEROMETER_ROTATION,
            1,
        ) == 1
        wifiEnabled = Settings.Global.getInt(contentResolver, "wifi_on", 0) == 1
        bluetoothEnabled = Settings.Global.getInt(contentResolver, "bluetooth_on", 0) == 1
    }

    private fun configureGlassWindow() {
        window.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
        window.attributes = window.attributes.apply { dimAmount = 0.14f }
    }

    private fun resizePanelWindow() {
        val screenWidth = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.currentWindowMetrics.bounds.width()
        } else {
            @Suppress("DEPRECATION")
            resources.displayMetrics.widthPixels
        }
        val widthFraction = if (panelMode == PanelMode.QUICK_APPS) 0.82f else 0.60f
        val maxWidthDp = if (panelMode == PanelMode.QUICK_APPS) 360 else 300
        window.setLayout(
            minOf((screenWidth * widthFraction).toInt(), dp(maxWidthDp)),
            WindowManager.LayoutParams.WRAP_CONTENT,
        )
    }

    private fun writeBrightness(value: Float) {
        if (!canWriteSettings) return
        runCatching {
            if (automaticBrightness) {
                Settings.System.putFloat(
                    contentResolver,
                    AUTO_BRIGHTNESS_ADJUSTMENT,
                    value.coerceIn(0f, 1f) * 2f - 1f,
                )
            } else {
                Settings.System.putInt(
                    contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    (value.coerceIn(0f, 1f) * 254f).toInt() + 1,
                )
            }
        }
    }

    private fun writeMediaVolume(value: Float) {
        val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        audioManager.setStreamVolume(
            AudioManager.STREAM_MUSIC,
            (value.coerceIn(0f, 1f) * maxVolume).toInt(),
            0,
        )
    }

    private fun writeCallVolume(value: Float) {
        audioManager.setNormalizedStreamVolume(
            streamType = AudioManager.STREAM_VOICE_CALL,
            level = value,
        )
    }

    private fun adjustMediaVolume(direction: Int) {
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
        refreshSystemState()
    }

    private fun sendMediaKey(keyCode: Int) {
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    private fun cycleRingerMode() {
        val target = when (ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
            AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        val change = ringerFeedback.begin(target)
        pendingRingerMode = change
        refreshShizukuState(bindWhenReady = false)
        when {
            shizukuRunning && !shizukuPermissionGranted -> requestShizukuPermission()
            shizukuRunning && privilegedService == null -> bindPrivilegedService()
            shizukuRunning -> {
                pendingRingerMode = null
                performPrivilegedRingerChange(change)
            }
            else -> {
                pendingRingerMode = null
                performLocalRingerChange(change)
            }
        }
    }

    private fun performLocalRingerChange(change: RingerModeFeedback.Change) {
        if (!ringerFeedback.isCurrent(change)) return
        val target = change.target
        val succeeded = runCatching {
            audioManager.ringerMode = target
            chosenRingerMode(this, audioManager) == target
        }.getOrDefault(false)
        if (succeeded) {
            ringerMode = target
            ringerFeedback.applied(change)
        } else if (!notificationManager.isNotificationPolicyAccessGranted) {
            runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
        }
    }

    private fun performPrivilegedRingerChange(change: RingerModeFeedback.Change) {
        if (!ringerFeedback.isCurrent(change)) return
        val target = change.target
        val service = privilegedService ?: return
        Thread {
            val succeeded = runCatching { service.setRingerMode(target) }.getOrDefault(false)
            runOnUiThread {
                if (isFinishing || isDestroyed || !ringerFeedback.isCurrent(change)) return@runOnUiThread
                if (succeeded) {
                    ringerMode = target
                    ringerFeedback.applied(change)
                    shizukuStatus = "Ringer changed via Shiiki"
                    window.decorView.postDelayed(::refreshSystemState, 350L)
                } else {
                    performLocalRingerChange(change)
                }
            }
        }.start()
    }

    private fun updateAutomaticBrightness(enabled: Boolean) {
        if (!canWriteSettings) {
            openWriteSettingsAccess()
            return
        }
        val succeeded = runCatching {
            Settings.System.putInt(
                contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                if (enabled) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
                else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL,
            )
        }.getOrDefault(false)
        if (succeeded) {
            automaticBrightness = enabled
            refreshSystemState()
        }
    }

    private fun toggleRotation() {
        if (!canWriteSettings) {
            openWriteSettingsAccess()
            return
        }
        val succeeded = runCatching {
            Settings.System.putInt(
                contentResolver,
                Settings.System.ACCELEROMETER_ROTATION,
                if (rotationEnabled) 0 else 1,
            )
        }.getOrDefault(false)
        if (succeeded) refreshSystemState()
    }

    private fun refreshShizukuState(bindWhenReady: Boolean) {
        shizukuRunning = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!shizukuRunning) {
            shizukuPermissionGranted = false
            helperConnection.stop()
            shizukuStatus = "Shiiki not running · tap a protected control for Android fallback"
            return
        }
        shizukuPermissionGranted = runCatching {
            !Shizuku.isPreV11() &&
                Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!shizukuPermissionGranted) {
            helperConnection.stop()
            shizukuStatus = "Shiiki permission needed for direct toggles"
            return
        }
        shizukuStatus = if (privilegedService != null) "Shiiki ready" else "Shiiki connecting…"
        if (bindWhenReady && privilegedService == null) bindPrivilegedService()
    }

    private fun requestShizukuPermission() {
        refreshShizukuState(bindWhenReady = false)
        if (!shizukuRunning) return
        if (shizukuPermissionGranted) {
            bindPrivilegedService()
            return
        }
        runCatching {
            if (Shizuku.shouldShowRequestPermissionRationale()) {
                shizukuStatus = "Allow Gesture Control inside Shiiki"
            } else {
                shizukuStatus = "Waiting for Shiiki permission…"
                Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST)
            }
        }.onFailure { shizukuStatus = "Could not request Shiiki permission" }
    }

    private fun bindPrivilegedService() {
        if (!shizukuPermissionGranted) return
        helperConnection.connect()
    }

    private fun requestPrivilegedToggle(toggle: PrivilegedToggle) {
        if (toggle == PrivilegedToggle.DND && dndChangeRunning) return
        pendingPrivilegedToggle = toggle
        refreshShizukuState(bindWhenReady = false)
        when {
            !shizukuRunning -> {
                pendingPrivilegedToggle = null
                openToggleFallback(toggle)
            }
            !shizukuPermissionGranted -> requestShizukuPermission()
            privilegedService == null -> bindPrivilegedService()
            else -> {
                pendingPrivilegedToggle = null
                performPrivilegedToggle(toggle)
            }
        }
    }

    private fun performPrivilegedToggle(toggle: PrivilegedToggle) {
        if (toggle == PrivilegedToggle.DND && dndChangeRunning) return
        val service = privilegedService ?: return
        if (toggle == PrivilegedToggle.DND) {
            dndObserver.refresh()
            dndChangeRunning = true
        }
        val targetEnabled = when (toggle) {
            PrivilegedToggle.WIFI -> !wifiEnabled
            PrivilegedToggle.BLUETOOTH -> !bluetoothEnabled
            PrivilegedToggle.DND -> !dndEnabled
            PrivilegedToggle.HOTSPOT -> !hotspotEnabled
            PrivilegedToggle.BATTERY_SAVER -> !batterySaverEnabled
        }
        shizukuStatus = "Changing ${toggle.displayName()}…"
        Thread {
            val succeeded = runCatching {
                when (toggle) {
                    PrivilegedToggle.WIFI -> service.setWifiEnabled(targetEnabled)
                    PrivilegedToggle.BLUETOOTH -> service.setBluetoothEnabled(targetEnabled)
                    PrivilegedToggle.DND -> service.setDoNotDisturbEnabled(targetEnabled)
                    PrivilegedToggle.HOTSPOT -> service.setHotspotEnabled(targetEnabled)
                    PrivilegedToggle.BATTERY_SAVER -> service.setBatterySaverEnabled(targetEnabled)
                }
            }.getOrDefault(false)
            runOnUiThread {
                if (toggle == PrivilegedToggle.DND) dndChangeRunning = false
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (succeeded) {
                    when (toggle) {
                        PrivilegedToggle.WIFI -> wifiEnabled = targetEnabled
                        PrivilegedToggle.BLUETOOTH -> bluetoothEnabled = targetEnabled
                        PrivilegedToggle.DND -> dndObserver.refresh()
                        PrivilegedToggle.HOTSPOT -> hotspotEnabled = targetEnabled
                        PrivilegedToggle.BATTERY_SAVER -> batterySaverObserver.refresh()
                    }
                    shizukuStatus = "${toggle.displayName()} ${if (targetEnabled) "on" else "off"}"
                    window.decorView.postDelayed(::refreshPrivilegedStates, 700L)
                } else {
                    shizukuStatus = "Could not change ${toggle.displayName()} directly"
                    if (toggle == PrivilegedToggle.DND || toggle == PrivilegedToggle.BATTERY_SAVER) {
                        openToggleFallback(toggle)
                    }
                }
            }
        }.start()
    }

    private fun refreshPrivilegedStates() {
        val service = privilegedService ?: return
        Thread {
            val states = runCatching {
                booleanArrayOf(
                    service.isWifiEnabled(),
                    service.isBluetoothEnabled(),
                    service.isHotspotEnabled(),
                )
            }.getOrNull()
            if (states != null) {
                runOnUiThread {
                    wifiEnabled = states[0]
                    bluetoothEnabled = states[1]
                    hotspotEnabled = states[2]
                    refreshSystemState()
                }
            }
        }.start()
    }

    private fun openToggleFallback(toggle: PrivilegedToggle) {
        when (toggle) {
            PrivilegedToggle.WIFI -> openInternetControls()
            PrivilegedToggle.BLUETOOTH -> openBluetoothControls()
            PrivilegedToggle.DND -> {
                runCatching { startActivity(Intent("android.settings.ZEN_MODE_SETTINGS")) }
                    .onFailure { runCatching { startActivity(Intent(Settings.ACTION_SOUND_SETTINGS)) } }
            }
            PrivilegedToggle.HOTSPOT -> openHotspotControls()
            PrivilegedToggle.BATTERY_SAVER -> runCatching { startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) }
        }
    }

    private fun PrivilegedToggle.displayName(): String = when (this) {
        PrivilegedToggle.WIFI -> "Wi-Fi"
        PrivilegedToggle.BLUETOOTH -> "Bluetooth"
        PrivilegedToggle.DND -> "Do Not Disturb"
        PrivilegedToggle.HOTSPOT -> "Mobile hotspot"
        PrivilegedToggle.BATTERY_SAVER -> "Battery Saver"
    }

    private fun openWriteSettingsAccess() {
        startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, "package:$packageName".toUri()))
    }

    private fun openInternetControls() {
        val action = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Settings.Panel.ACTION_INTERNET_CONNECTIVITY
        } else {
            Settings.ACTION_WIFI_SETTINGS
        }
        runCatching { startActivity(Intent(action)) }
    }

    private fun openBluetoothControls() {
        runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
    }

    private fun openHotspotControls() {
        runCatching { startActivity(Intent("android.settings.TETHER_SETTINGS")) }
            .recoverCatching { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
    }

    private fun openCastControls() {
        runCatching { startActivity(Intent(Settings.ACTION_CAST_SETTINGS)) }
    }

    private fun takeScreenshot() {
        sendBroadcast(
            Intent(GestureOverlayService.ACTION_QUICK_CONTROL_COMMAND)
                .setPackage(packageName)
                .putExtra(
                    GestureOverlayService.EXTRA_QUICK_CONTROL_COMMAND,
                    GestureOverlayService.COMMAND_SCREENSHOT,
                ),
        )
        finish()
    }

    private fun launchQuickApp(packageName: String) {
        packageManager.getLaunchIntentForPackage(packageName)?.also { launchIntent ->
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            runCatching { startActivity(launchIntent) }
        }
        finish()
    }

    private fun openQuickAppsEditor() {
        quickAppsEditorLauncher.launch(Intent(this, QuickAppPickerActivity::class.java))
    }

    private fun refreshQuickApps() {
        if (panelMode != PanelMode.QUICK_APPS) return
        quickApps = loadQuickApps(
            GestureControlPreferences.read(gesturePreferences).quickAppPackages,
        )
        resizePanelWindow()
    }

    @Suppress("DEPRECATION")
    private fun loadQuickApps(packageNames: List<String>): List<QuickApp> {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val launcherActivities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                launcherIntent,
                PackageManager.ResolveInfoFlags.of(0L),
            )
        } else {
            packageManager.queryIntentActivities(launcherIntent, 0)
        }
        val launcherByPackage = launcherActivities.associateBy { it.activityInfo.packageName }
        return packageNames.mapNotNull { packageName ->
            val launcherActivity = launcherByPackage[packageName] ?: return@mapNotNull null
            runCatching {
                QuickApp(
                    packageName = packageName,
                    label = launcherActivity.loadLabel(packageManager).toString().ifBlank {
                        packageName
                    },
                    icon = launcherActivity.loadIcon(packageManager)
                        .toBitmap(width = dp(52), height = dp(52))
                        .asImageBitmap(),
                )
            }.getOrNull()
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}

private data class QuickApp(
    val packageName: String,
    val label: String,
    val icon: ImageBitmap,
)

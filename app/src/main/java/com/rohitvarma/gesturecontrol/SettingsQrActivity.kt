package com.rohitvarma.gesturecontrol

import android.Manifest
import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.util.Size
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.common.BitMatrix
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings → Backup's QR screens: Show plays this phone's settings as an animated QR code (and
 * saves them as one picture); Scan reads one with the camera or from a saved picture and hands the
 * payload back to the Backup page, which asks before replacing anything, as a file import does.
 */
internal class SettingsQrActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scan = intent.getStringExtra(EXTRA_MODE) == MODE_SCAN
        // No forced full brightness: in the Oppo's camera it washed the dark squares out to grey.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()
        setContent {
            GestureControlTheme {
                if (scan) {
                    SettingsQrScanScreen(
                        onBack = ::finish,
                        onPayload = { payload ->
                            setResult(RESULT_OK, Intent().putExtra(EXTRA_PAYLOAD, payload))
                            finish()
                        },
                    )
                } else {
                    SettingsQrShowScreen(onBack = ::finish)
                }
            }
        }
    }

    companion object {
        const val EXTRA_PAYLOAD = "payload"
        private const val EXTRA_MODE = "mode"
        private const val MODE_SHOW = "show"
        private const val MODE_SCAN = "scan"

        fun showIntent(context: Context) =
            Intent(context, SettingsQrActivity::class.java).putExtra(EXTRA_MODE, MODE_SHOW)

        fun scanIntent(context: Context) =
            Intent(context, SettingsQrActivity::class.java).putExtra(EXTRA_MODE, MODE_SCAN)
    }
}

/** This phone's export, cut into frames, with what went into it. */
private class QrExport(
    val source: SettingsBackupSource,
    val frames: List<ByteArray>,
    val codes: List<ImageBitmap>,
    val settingCount: Int,
    val iconCount: Int,
    val payloadBytes: Int,
)

private const val FRAME_MILLIS = 200L
private const val QR_LOG_TAG = "GestureSettingsQr"

@Composable
private fun SettingsQrShowScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var export by remember { mutableStateOf<QrExport?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var shown by remember { mutableIntStateOf(0) }
    var saveMessage by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        runCatching { withContext(Dispatchers.Default) { prepareExport(context) } }
            .onSuccess { export = it }
            .onFailure { failure = it.message ?: "Couldn't make the QR code." }
    }
    LaunchedEffect(export) {
        val count = export?.codes?.size ?: return@LaunchedEffect
        while (true) {
            delay(FRAME_MILLIS)
            shown = (shown + 1) % count
        }
    }
    val pictureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png"),
    ) { uri ->
        val ready = export ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            saving = true
            saveMessage = withContext(Dispatchers.IO) {
                runCatching {
                    val output = context.contentResolver.openOutputStream(uri)
                        ?: throw SettingsBackupException("Couldn't open that file.")
                    output.use { settingsPicture(ready).compress(Bitmap.CompressFormat.PNG, 100, it) }
                }.fold({ "Saved." }, { "Couldn't save the picture: ${it.message}" })
            }
            saving = false
        }
    }

    SettingsPage(
        title = "Settings as QR code",
        subtitle = "Scan it on the other phone",
        onBack = onBack,
    ) {
        Text(
            "On the other phone, open Settings › Backup › Scan a QR code and point it at this " +
                "screen from about 20 cm. The code changes five times a second; keep it in view " +
                "until every part is in.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val ready = export
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            when {
                ready != null -> Image(
                    bitmap = ready.codes[shown.coerceIn(0, ready.codes.lastIndex)],
                    contentDescription = "QR code, part ${shown + 1} of ${ready.codes.size}",
                    filterQuality = FilterQuality.None,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(8.dp),
                )
                failure != null -> Text(
                    failure.orEmpty(),
                    color = Color.Black,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp),
                )
                else -> CircularProgressIndicator()
            }
        }
        if (ready != null) {
            Text(
                "Part ${shown + 1} of ${ready.codes.size}",
                style = MaterialTheme.typography.titleMedium,
            )
            QrPartsBar(total = ready.codes.size, lit = setOf(shown))
            Text(
                "${ready.settingCount} settings · ${ready.iconCount} shortcut " +
                    (if (ready.iconCount == 1) "icon" else "icons") +
                    " · ${"%.1f".format(Locale.US, ready.payloadBytes / 1024f)} KB",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                enabled = !saving,
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        scope.launch {
                            saving = true
                            saveMessage = withContext(Dispatchers.IO) {
                                runCatching { savePictureToGallery(context, ready) }
                                    .fold(
                                        { "Saved to Pictures › Gesture Control. On the other phone, Scan a QR code › Read a saved picture." },
                                        { "Couldn't save the picture: ${it.message}" },
                                    )
                            }
                            saving = false
                        }
                    } else {
                        pictureLauncher.launch(pictureFileName(ready.source))
                    }
                },
            ) { Text(if (saving) "Saving…" else "Save as picture") }
            saveMessage?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun SettingsQrScanScreen(onBack: () -> Unit, onPayload: (ByteArray) -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val collector = remember { SettingsQrCollector() }
    var received by remember { mutableStateOf(emptySet<Int>()) }
    var total by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var cameraAllowed by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var cameraRefused by remember { mutableStateOf(false) }
    var firstPartAt by remember { mutableStateOf(0L) }

    fun finishIfComplete() {
        val payload = collector.payload() ?: return
        busy = true
        scope.launch {
            val checked = withContext(Dispatchers.Default) { runCatching { SettingsQr.decodePayload(payload) } }
            if (checked.isSuccess) {
                onPayload(payload)
            } else {
                busy = false
                collector.reset()
                received = emptySet()
                total = 0
                message = (checked.exceptionOrNull() as? SettingsBackupException)?.message
                    ?: "That code didn't read right. Scanning again."
            }
        }
    }

    fun onFrame(frame: ByteArray) {
        if (busy) return
        when (collector.add(frame)) {
            SettingsQrCollector.Added.NOT_OURS -> message = "That isn't a Gesture Control code."
            SettingsQrCollector.Added.AGAIN -> Unit
            SettingsQrCollector.Added.NEW -> {
                val now = android.os.SystemClock.elapsedRealtime()
                if (collector.received.size == 1) firstPartAt = now
                android.util.Log.i(
                    QR_LOG_TAG,
                    "Part ${collector.received.size} of ${collector.total} ${now - firstPartAt} ms after the first",
                )
                message = null
                received = collector.received.toSet()
                total = collector.total
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                finishIfComplete()
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraAllowed = granted
        cameraRefused = !granted
    }
    val pictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        message = "Reading the picture…"
        scope.launch {
            val read = withContext(Dispatchers.Default) {
                runCatching {
                    val (luminance, width, height) = readLuminance(context, uri)
                    SettingsQr.readPicture(luminance, width, height, collector)
                }
            }
            busy = false
            received = collector.received.toSet()
            total = collector.total
            message = when {
                read.isFailure -> "Couldn't open that picture."
                collector.isComplete -> null
                total == 0 -> "No Gesture Control code in that picture."
                else -> "Found ${received.size} of $total parts in that picture."
            }
            finishIfComplete()
        }
    }
    LaunchedEffect(Unit) {
        if (!cameraAllowed) permissionLauncher.launch(Manifest.permission.CAMERA)
    }
    // Back from Android's app settings with the camera allowed there.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (!cameraAllowed &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        ) {
            cameraAllowed = true
            cameraRefused = false
        }
    }

    SettingsPage(
        title = "Scan a QR code",
        subtitle = "Settings from another phone",
        onBack = onBack,
    ) {
        Text(
            "On the other phone, open Settings › Backup › Show as QR code, then hold this phone " +
                "about 20 cm from its screen. Nothing changes until you confirm.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (cameraAllowed) {
                QrCamera(onFrame = ::onFrame, modifier = Modifier.fillMaxSize())
            } else {
                Text(
                    if (cameraRefused) {
                        "Gesture Control needs the camera to read the code. You can also read a saved picture."
                    } else {
                        "Waiting for the camera…"
                    },
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(24.dp),
                )
            }
            if (busy) CircularProgressIndicator()
        }
        Text(
            when {
                total == 0 -> "Point the camera at the code"
                received.size == total -> "Got every part"
                else -> "Got ${received.size} of $total parts"
            },
            style = MaterialTheme.typography.titleMedium,
        )
        if (total > 0) QrPartsBar(total = total, lit = received)
        message?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        if (cameraRefused) {
            Button(
                onClick = {
                    // Android asks again after one refusal; after a second it only lets the
                    // camera be allowed in the app's settings.
                    if ((context as? Activity)?.shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) == true) {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    } else {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                        )
                    }
                },
            ) { Text("Allow the camera") }
        }
        OutlinedButton(
            enabled = !busy,
            onClick = {
                pictureLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
        ) { Text("Read a saved picture") }
    }
}

/** One short segment per part: lit for the part on screen (Show) or the parts read (Scan). */
@Composable
private fun QrPartsBar(total: Int, lit: Set<Int>) {
    Row(
        modifier = Modifier.fillMaxWidth().height(6.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        repeat(total) { index ->
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .clip(RoundedCornerShape(3.dp))
                    .background(
                        if (index in lit) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
                        },
                    ),
            )
        }
    }
}

/**
 * The back camera, reading QR codes on its own thread. Frames arrive about 15 times a second on
 * the Oppo and a part stays on the other screen for [FRAME_MILLIS], so each part is seen a few
 * times.
 */
@androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
@Composable
private fun QrCamera(onFrame: (ByteArray) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }
    DisposableEffect(lifecycleOwner) {
        val executor = Executors.newSingleThreadExecutor()
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        val scanners = mutableListOf<BarcodeScanner>()
        var disposed = false
        providerFuture.addListener({
            if (disposed) return@addListener
            val cameraProvider = runCatching { providerFuture.get() }.getOrNull() ?: return@addListener
            provider = cameraProvider
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1920, 1080),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER,
                            ),
                        )
                        .build(),
                )
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            val scanner = BarcodeScanning.getClient(
                BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build(),
            )
            scanners += scanner
            // Closing the scanner cancels the frame it is reading, and Play services then hands
            // that to the listeners' executor, which is shut down by then: rejected there, it
            // crashed the app the moment a scan completed (Oppo, 2026-10-07). Run it in place.
            val listeners = Executor { command ->
                try {
                    executor.execute(command)
                } catch (_: RejectedExecutionException) {
                    command.run()
                }
            }
            var buffer = ByteArray(0)
            analysis.setAnalyzer(executor) { image ->
                val media = image.image
                if (media == null) {
                    image.close()
                    return@setAnalyzer
                }
                // ML Kit reads a phone screen through a camera; ZXing found no code at all in the
                // Oppo's frames. ZXing is the fallback when Play services can't give ML Kit's model.
                scanner.process(InputImage.fromMediaImage(media, image.imageInfo.rotationDegrees))
                    .addOnSuccessListener(listeners) { codes ->
                        codes.mapNotNull { it.rawBytes }.forEach { bytes ->
                            mainExecutor.execute { if (!disposed) onFrame(bytes) }
                        }
                    }
                    .addOnFailureListener(listeners) {
                        if (disposed) return@addOnFailureListener
                        // The frame is still open here; the complete listener closes it.
                        val plane = image.planes[0]
                        val needed = plane.rowStride * image.height
                        if (buffer.size != needed) buffer = ByteArray(needed)
                        val data = plane.buffer.apply { rewind() }
                        data.get(buffer, 0, minOf(data.remaining(), needed))
                        SettingsQr.readCameraFrame(buffer, plane.rowStride, image.width, image.height)?.let { bytes ->
                            mainExecutor.execute { if (!disposed) onFrame(bytes) }
                        }
                    }
                    .addOnCompleteListener(listeners) { image.close() }
            }
            runCatching {
                cameraProvider.unbindAll()
                val camera = cameraProvider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                // Expose and focus for the middle of the view, where the code is, not for the
                // whole (usually dark) scene, and a stop darker: metered on the scene, the white
                // card burned out and the dark squares came through as grey outlines that
                // neither ML Kit nor ZXing could read (the Oppo, 2026-10-07).
                val centre = SurfaceOrientedMeteringPointFactory(1f, 1f).createPoint(0.5f, 0.5f, 0.4f)
                camera.cameraControl.startFocusAndMetering(
                    FocusMeteringAction.Builder(centre, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                        .disableAutoCancel()
                        .build(),
                )
                val exposure = camera.cameraInfo.exposureState
                if (exposure.isExposureCompensationSupported) {
                    val step = exposure.exposureCompensationStep.toFloat()
                    val index = (-1f / step).toInt().coerceIn(exposure.exposureCompensationRange.lower, 0)
                    camera.cameraControl.setExposureCompensationIndex(index)
                }
            }.onFailure { android.util.Log.w(QR_LOG_TAG, "Couldn't start the camera", it) }
        }, mainExecutor)
        onDispose {
            disposed = true
            provider?.unbindAll()
            scanners.forEach(BarcodeScanner::close)
            executor.shutdown()
        }
    }
    AndroidView(factory = { previewView }, modifier = modifier)
}

private fun prepareExport(context: Context): QrExport {
    val values = GestureControlPreferences.preferences(context).all
    val settings = GestureControlPreferences.read(context)
    // Only icons a shortcut still uses: every 666 bytes is another part to scan.
    val used = (settings.quickAppShortcuts + settings.quickAppFolders.flatMap { it.shortcuts })
        .mapNotNull { it.iconFileName }
        .toSet()
    val icons = File(context.filesDir, QUICK_APP_SHORTCUT_ICON_DIRECTORY).listFiles()
        .orEmpty()
        .filter { it.isFile && it.name in used && SettingsBackup.isSafeFileName(it.name) }
        .associate { it.name to shrinkIcon(it.readBytes()) }
    val source = SettingsBackup.currentSource()
    val payload = SettingsQr.encodePayload(source, values, icons)
    val frames = SettingsQr.frames(payload)
    return QrExport(
        source = source,
        frames = frames,
        codes = frames.map { SettingsQr.encodeFrame(it).toBitmap().asImageBitmap() },
        settingCount = values.keys.count { it !in SettingsBackup.deviceLocalKeys },
        iconCount = icons.size,
        payloadBytes = payload.size,
    )
}

/**
 * Shortcut icons are stored at 168 px; Quick Apps draws them at 52 dp (137 px on the Pixel). At
 * [SettingsQr.ICON_EDGE_PX] as WebP they shrink from ~28 KB to ~3 KB, five parts fewer each. The
 * name keeps its .png: icons are read with BitmapFactory, which reads WebP too.
 */
private fun shrinkIcon(bytes: ByteArray): ByteArray {
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return bytes
    val edge = maxOf(bitmap.width, bitmap.height)
    val scaled = if (edge > SettingsQr.ICON_EDGE_PX) {
        val scale = SettingsQr.ICON_EDGE_PX.toFloat() / edge
        Bitmap.createScaledBitmap(
            bitmap,
            maxOf(1, (bitmap.width * scale).toInt()),
            maxOf(1, (bitmap.height * scale).toInt()),
            true,
        )
    } else {
        bitmap
    }
    val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Bitmap.CompressFormat.WEBP_LOSSY
    } else {
        @Suppress("DEPRECATION")
        Bitmap.CompressFormat.WEBP
    }
    val out = ByteArrayOutputStream()
    scaled.compress(format, 75, out)
    return out.toByteArray().takeIf { it.size < bytes.size } ?: bytes
}

private fun BitMatrix.toBitmap(): Bitmap {
    val pixels = IntArray(width * height) { index ->
        if (get(index % width, index / width)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
}

/** Every part side by side in one picture, captioned with where and when it came from. */
private fun settingsPicture(export: QrExport): Bitmap {
    val layout = SettingsQr.picturePixels(export.frames.map { SettingsQr.encodeFrame(it) })
    val bitmap = Bitmap.createBitmap(layout.pixels, layout.width, layout.height, Bitmap.Config.ARGB_8888)
        .copy(Bitmap.Config.ARGB_8888, true)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(40, 40, 40)
        textSize = layout.captionHeight * 0.26f
        textAlign = Paint.Align.CENTER
    }
    val day = SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(export.source.createdAtMillis))
    Canvas(bitmap).drawText(
        "Gesture Control settings · ${export.source.deviceName} · $day",
        layout.width / 2f,
        layout.captionHeight * 0.6f,
        paint,
    )
    return bitmap
}

private fun pictureFileName(source: SettingsBackupSource): String {
    val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(source.createdAtMillis))
    val device = source.deviceName.replace(Regex("[^A-Za-z0-9 ._-]"), "").trim().ifEmpty { "phone" }
    return "Gesture Control QR - $device - $day.png"
}

@androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
private fun savePictureToGallery(context: Context, export: QrExport) {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, pictureFileName(export.source))
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Gesture Control")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: throw SettingsBackupException("Android didn't make the file.")
    runCatching {
        resolver.openOutputStream(uri)?.use { settingsPicture(export).compress(Bitmap.CompressFormat.PNG, 100, it) }
            ?: throw SettingsBackupException("Couldn't open the file.")
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
    }.onFailure {
        resolver.delete(uri, null, null)
        throw it
    }
}

/** A picture's brightness, one byte a pixel; very large pictures are read at a reduced size. */
private fun readLuminance(context: Context, uri: Uri): Triple<ByteArray, Int, Int> {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 6000) sample *= 2
    val bitmap = context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: throw SettingsBackupException("Couldn't open that picture.")
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    bitmap.recycle()
    val luminance = ByteArray(pixels.size) { index ->
        val pixel = pixels[index]
        (((pixel shr 16 and 0xFF) * 299 + (pixel shr 8 and 0xFF) * 587 + (pixel and 0xFF) * 114) / 1000).toByte()
    }
    return Triple(luminance, width, height)
}

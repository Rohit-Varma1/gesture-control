package com.rohitvarma.gesturecontrol

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.view.inputmethod.InputMethodManager
import androidx.annotation.RequiresApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.graphics.createBitmap

/**
 * Setting Gboard up for the keyboard theme (2026-11-07). The theme draws only over Gboard's plain "GC keyboard base"
 * picture; on a new phone Gboard is still on its own theme and the theme looks wrong over it (it used to hide itself; since 2026-11-09 it never does). On the Oppo Find X9 it took
 * Rohit three rounds of instructions, and Gboard's brightness slider, left where it starts, darkened the picture from
 * 16,19,28 to 6,8,11, outside what the theme accepts. Settings now saves the picture, opens Gboard's settings, lists
 * the steps, and says what the theme's last look at the keyboard found.
 */
internal object KeyboardThemeSetup {
    /** What the theme last found, in a file of its own: it describes this phone's Gboard, so no backup carries it. */
    const val PREFS = "keyboard_theme_state"
    private const val KEY_VERDICT = "gboard_base"
    private const val KEY_SEEN = "gboard_seen"
    private const val PICTURE_NAME = "GC keyboard base.png"
    private const val PICTURE_DIR = "Pictures/Gboard themes/"
    private const val GBOARD = "com.google.android.inputmethod.latin"
    private const val TAG = "GestureKeyboardTheme"

    enum class Verdict(val value: String) {
        /** Gboard shows the base picture. */
        OK("ok"),
        /** Gboard shows the base picture, but darker: its brightness slider is not at the bright end. */
        DARKER("darker"),
        /** Gboard shows something else (its own theme, another picture). */
        OTHER("other"),
        /** No look at the keyboard yet. */
        UNKNOWN("unknown");

        companion object {
            fun of(value: String?) = entries.firstOrNull { it.value == value } ?: UNKNOWN
        }
    }

    /**
     * What Gboard's colour between the keys says, [seen] being its median over the theme's check points: the base
     * picture darkened evenly (every channel down by the same share) is the brightness slider; anything else is
     * another theme.
     */
    fun verdict(ok: Boolean, seen: IntArray?): Verdict {
        if (ok) return Verdict.OK
        if (seen == null) return Verdict.OTHER
        val base = KeyboardThemeArt.BASE
        val shares = FloatArray(3) { seen[it] / base[it].toFloat() }
        val even = shares.max() - shares.min() <= 0.2f
        val darker = (0..2).all { seen[it] <= base[it] - 3 } && even && shares.min() >= 0.1f
        return if (darker) Verdict.DARKER else Verdict.OTHER
    }

    fun read(state: SharedPreferences): Verdict = Verdict.of(state.getString(KEY_VERDICT, null))

    /** From the theme, after each look at the keyboard: kept only when it changes. */
    fun record(context: Context, verdict: Verdict, seen: IntArray?) {
        val state = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (read(state) == verdict) return
        state.edit { putString(KEY_VERDICT, verdict.value).putString(KEY_SEEN, seen?.joinToString(",")) }
    }

    /**
     * Saves the base picture (1080 x 918, one colour) to Pictures › Gboard themes, dated now so it is the newest photo
     * in Gboard's picture picker. Copies saved here before are replaced; one put there another way stays (it is not
     * this app's to remove), and Android names this one "GC keyboard base (1)".
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun savePicture(context: Context): Boolean = runCatching {
        val resolver = context.contentResolver
        val images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val mine = "${MediaStore.Images.Media.RELATIVE_PATH}=? AND ${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?"
        runCatching { resolver.delete(images, mine, arrayOf(PICTURE_DIR, "GC keyboard base%")) }
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, PICTURE_NAME)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, PICTURE_DIR)
            put(MediaStore.Images.Media.DATE_TAKEN, now)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(images, values) ?: error("no place for the picture")
        val base = KeyboardThemeArt.BASE
        val picture = createBitmap(1080, 918)
        picture.eraseColor(android.graphics.Color.rgb(base[0], base[1], base[2]))
        resolver.openOutputStream(uri).use { out -> check(out != null && picture.compress(Bitmap.CompressFormat.PNG, 100, out)) }
        picture.recycle()
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        Log.i(TAG, "Saved the keyboard base picture: $uri")
        true
    }.getOrElse { Log.w(TAG, "Could not save the keyboard base picture", it); false }

    /** Gboard's own settings (Theme is near the top there); Android's keyboard list if Gboard's cannot be opened. */
    fun openGboardSettings(context: Context): Boolean {
        val gboard = runCatching {
            context.getSystemService(InputMethodManager::class.java)?.inputMethodList?.firstOrNull { it.packageName == GBOARD }
        }.getOrNull()
        val intents = listOfNotNull(
            gboard?.settingsActivity?.let { Intent(Intent.ACTION_MAIN).setClassName(GBOARD, it) },
            context.packageManager.getLaunchIntentForPackage(GBOARD),
            Intent(Settings.ACTION_INPUT_METHOD_SETTINGS),
        )
        for (intent in intents) {
            if (runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return true
        }
        return false
    }
}

/**
 * Under the Keyboard theme switch: what the theme last found on Gboard, and how to set Gboard up (save the picture,
 * open Gboard's settings, four steps). Open by itself while the theme finds Gboard not ready.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@Composable
internal fun KeyboardThemeSetupRows() {
    val context = LocalContext.current
    val state = remember { context.getSharedPreferences(KeyboardThemeSetup.PREFS, Context.MODE_PRIVATE) }
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(state) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> version++ }
        state.registerOnSharedPreferenceChangeListener(listener)
        onDispose { state.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val verdict = remember(version) { KeyboardThemeSetup.read(state) }
    val notReady = verdict == KeyboardThemeSetup.Verdict.OTHER || verdict == KeyboardThemeSetup.Verdict.DARKER
    var open by rememberSaveable { mutableStateOf(false) }
    var saved by remember { mutableStateOf<Boolean?>(null) }
    val warning = MaterialTheme.colorScheme.error
    when (verdict) {
        KeyboardThemeSetup.Verdict.DARKER -> Text(
            "Gboard has the GC keyboard base picture but darker, so the theme will look wrong. In Gboard's Theme, pick " +
                "the picture again and drag the brightness all the way to the bright end.",
            style = MaterialTheme.typography.bodySmall,
            color = warning,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        KeyboardThemeSetup.Verdict.OTHER -> Text(
            "Gboard isn't showing the GC keyboard base picture, so the theme will look wrong over it. Set it up below.",
            style = MaterialTheme.typography.bodySmall,
            color = warning,
            modifier = Modifier.padding(bottom = 4.dp),
        )
        else -> Unit
    }
    Text(
        if (open || notReady) "Set up Gboard on this phone" else "Set up Gboard on this phone  ›",
        fontWeight = FontWeight.SemiBold,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { open = !open }
            .padding(vertical = 6.dp)
            .searchAnchor("Set up Gboard"),
    )
    if (!open && !notReady) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(
            "1. Tap Save picture below.",
            "2. Tap Open Gboard, then Theme, then + (your own picture).",
            "3. Pick GC keyboard base: the newest photo, or Albums › Gboard themes.",
            "4. Tap Next, drag the brightness all the way to the bright end, tap Done.",
            "5. Switch Key borders off and tap Apply.",
        ).forEach { step ->
            Text(step, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            FilledTonalButton(onClick = { saved = KeyboardThemeSetup.savePicture(context) }) { Text("Save picture") }
            OutlinedButton(onClick = { KeyboardThemeSetup.openGboardSettings(context) }) { Text("Open Gboard") }
        }
        when (saved) {
            true -> Text(
                "Saved to Pictures › Gboard themes.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            false -> Text("Could not save the picture.", style = MaterialTheme.typography.bodySmall, color = warning)
            null -> Unit
        }
    }
}

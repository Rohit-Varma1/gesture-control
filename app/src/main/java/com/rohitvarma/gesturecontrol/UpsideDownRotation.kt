package com.rohitvarma.gesturecontrol

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.database.ContentObserver
import android.graphics.PixelFormat
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.Surface
import android.view.View
import android.view.WindowManager
import androidx.core.content.ContextCompat
import java.io.PrintWriter
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Lets auto-rotate turn the screen upside down.
 *
 * Android's auto-rotate takes 0, 90 and 270 degrees; held upside down, the phone keeps the
 * rotation it had (`config_allowAllRotations` is false on the Pixel, as on most phones, and
 * nothing short of root changes it). The window manager, though, takes the orientation asked
 * for by the topmost window that asks for one, and an accessibility overlay lies above every
 * app: that is what the rotation apps on the Play Store do. So while auto-rotate is on and
 * Android's own orientation sensor says the phone is upside down, a 1 px window of ours asks
 * for reverse portrait and the display turns; as soon as the sensor says otherwise the window
 * goes and Android's own auto-rotate carries on. With auto-rotate off nothing is asked, so the
 * lock holds exactly as it does today. Only the pose Android ignores is answered.
 *
 * The pose comes from the device-orientation sensor (type 27, the one Android's own
 * `WindowOrientationListener` reads on the Pixel), which reports a settled rotation 0 to 3
 * with the system's own hysteresis; phones without it get the gravity sensor, or the
 * accelerometer, with a short settle of our own. Nothing is read while the screen is off.
 *
 * The request is held the whole time the phone is upside down: the home screen asks for no
 * sensor and would snap upright under it, and letting go for a moment to see what an app
 * wants (an earlier version did) let Android take the display to 0 mid-transition. An app that
 * only takes landscape is read from its manifest instead and left alone while it is in front.
 * An app that asks for landscape at run time (a video going full screen) stays portrait until
 * the phone is turned.
 *
 * Over adb, `dumpsys activity service .GestureOverlayService upside-down ask|release|status`
 * drives the window without the sensor, which is how it is checked on a phone lying still.
 */
internal class UpsideDownRotation(
    private val context: Context,
    private val windowManager: WindowManager,
    private val enabled: () -> Boolean,
    private val isHome: (String?) -> Boolean,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val resolver = context.contentResolver
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val deviceOrientation: Sensor? = sensors?.getDefaultSensor(TYPE_DEVICE_ORIENTATION)
    private val gravity: Sensor? = sensors?.getDefaultSensor(Sensor.TYPE_GRAVITY)
        ?: sensors?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var view: View? = null
    private var params: WindowManager.LayoutParams? = null

    /** The window is on screen and asks for reverse portrait. */
    private var asking = false
    /** The sensor says the phone is upside down. */
    private var upsideDown = false
    /** Forced from the dump hook: the sensor is ignored until released. */
    private var forced = false
    private var armed = false
    private var screenOn = true
    private var lastPose = "none"
    private var foreground: String? = null
    /** The activity in front only takes landscape, by its manifest; it is left alone. */
    private var landscapeInFront = false
    private val manifestWantsLandscape = HashMap<ComponentName, Boolean?>()
    private var askedAt = 0L
    private var destroyed = false

    // The gravity fallback's settle: a pose counts once it has held for a moment.
    private var band = Band.NONE

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type == TYPE_DEVICE_ORIENTATION) {
                val rotation = event.values[0].toInt()
                if (rotation !in 0..3) return
                lastPose = "rotation $rotation"
                handler.removeCallbacks(settle)
                setUpsideDown(rotation == Surface.ROTATION_180, "Android's orientation sensor says $rotation")
            } else {
                onGravity(event.values[0], event.values[1], event.values[2])
            }
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }

    private val autoRotateObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            // Auto-rotate turned off by anyone: upside down no longer owns it being on.
            if (!UpsideDownSwitch.autoRotateOn(context)) {
                GestureControlPreferences.preferences(context).edit()
                    .remove(UpsideDownSwitch.KEY_TURNED_AUTO_ROTATE_ON).apply()
            }
            sync()
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            screenOn = intent?.action != Intent.ACTION_SCREEN_OFF
            sync()
        }
    }

    init {
        resolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION), false, autoRotateObserver,
        )
        ContextCompat.registerReceiver(
            context,
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        screenOn = context.getSystemService(PowerManager::class.java)?.isInteractive != false
        sync()
    }

    private fun autoRotateOn(): Boolean =
        Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 1

    /** Reads the settings and the phone's state again and listens, or stops, accordingly. */
    fun sync() {
        if (destroyed) return
        val on = enabled()
        val autoRotate = autoRotateOn()
        val wanted = on && autoRotate && screenOn
        if (wanted != armed) {
            armed = wanted
            if (armed) {
                val sensor = deviceOrientation ?: gravity
                if (sensor == null) {
                    Log.w(TAG, "No orientation sensor: upside-down rotation cannot work")
                } else {
                    sensors?.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
                }
            } else {
                sensors?.unregisterListener(listener)
                band = Band.NONE
                handler.removeCallbacks(settle)
            }
            Log.i(
                TAG,
                "Listening=$armed (switch=$on autoRotate=$autoRotate screenOn=$screenOn sensor=" +
                    "${(deviceOrientation ?: gravity)?.name})",
            )
        }
        // A screen going off keeps the pose and the request: the phone usually stays where it
        // is, and the lock screen then comes up the right way round at once. Auto-rotate off
        // or the switch off let go at once: the phone is then exactly as it was before.
        if (!on || !autoRotate) {
            forced = false
            if (upsideDown || asking) {
                upsideDown = false
                letGo("auto-rotate off or switch off")
            }
        }
    }

    /** The app in front changed. */
    fun onForegroundChanged(packageName: String?) {
        if (packageName == foreground) return
        foreground = packageName
        landscapeInFront = false
        apply("$packageName in front")
    }

    /**
     * A window came up: if it is an activity of the app in front whose manifest only takes
     * landscape, the request is let go while it is in front, so it gets its landscape as it
     * would from Android. Dialogs and other apps' windows are ignored.
     */
    fun onWindowState(packageName: String?, className: String?, foregroundPackage: String?) {
        if (packageName == null || className == null || packageName != foregroundPackage) return
        if (foreground != foregroundPackage) {
            foreground = foregroundPackage
            landscapeInFront = false
        }
        val component = ComponentName(packageName, className)
        val wants = manifestWantsLandscape.getOrPut(component) {
            runCatching { context.packageManager.getActivityInfo(component, 0) }.getOrNull()?.let {
                it.screenOrientation in LANDSCAPE_KINDS
            }
        } ?: return
        if (wants == landscapeInFront) return
        landscapeInFront = wants
        apply(if (wants) "$className only takes landscape" else "$className takes portrait")
    }

    private fun setUpsideDown(value: Boolean, why: String) {
        if (upsideDown == value) return
        upsideDown = value
        Log.i(TAG, (if (value) "Upside down" else "No longer upside down") + " ($why, display=${rotation()}, front=$foreground)")
        apply(why)
    }

    /** Asks or lets go from the state as it now is. */
    private fun apply(why: String) {
        when {
            forced -> ask(why)
            !upsideDown || !armed -> letGo(why)
            landscapeInFront -> letGo("$foreground only takes landscape")
            else -> ask(why)
        }
    }

    // The gravity or accelerometer fallback. The angle is read as OrientationEventListener reads
    // it: 0 upright, 180 upside down. Near flat the direction means nothing and changes nothing.
    private fun onGravity(x: Float, y: Float, z: Float) {
        val horizontal = hypot(x, y)
        if (horizontal < FLAT_G * SensorManager.GRAVITY_EARTH) {
            lastPose = "flat"
            return
        }
        var degrees = (90 - Math.toDegrees(atan2(y.toDouble(), -x.toDouble()))).toInt()
        degrees = ((degrees % 360) + 360) % 360
        lastPose = "$degrees°"
        val off = abs(degrees - 180)
        val next = when {
            off <= ENTER_DEGREES -> Band.NEAR
            off >= LEAVE_DEGREES -> Band.FAR
            else -> Band.BETWEEN
        }
        if (next == band) return
        band = next
        handler.removeCallbacks(settle)
        when {
            next == Band.NEAR && !upsideDown -> handler.postDelayed(settle, SETTLE_MILLIS)
            next == Band.FAR && upsideDown -> handler.postDelayed(settle, LEAVE_SETTLE_MILLIS)
        }
    }

    private val settle = Runnable {
        when {
            band == Band.NEAR && !upsideDown -> setUpsideDown(true, "pose $lastPose")
            band == Band.FAR && upsideDown -> setUpsideDown(false, "pose $lastPose")
        }
    }

    private enum class Band { NONE, NEAR, BETWEEN, FAR }

    private fun ask(why: String) {
        if (destroyed) return
        val before = rotation()
        if (view == null) {
            val created = View(context)
            val layout = WindowManager.LayoutParams(
                1,
                1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                title = "Gesture upside down"
                screenOrientation = ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
            }
            if (runCatching { windowManager.addView(created, layout) }.onFailure {
                    Log.w(TAG, "Could not add the window", it)
                }.isFailure
            ) {
                return
            }
            view = created
            params = layout
        } else if (asking) {
            return
        }
        asking = true
        askedAt = SystemClock.uptimeMillis()
        Log.i(TAG, "Asking for upside down ($why): display=$before")
        if (before != Surface.ROTATION_180) {
            handler.removeCallbacks(checkTurned)
            handler.removeCallbacks(checkTurnedLate)
            handler.postDelayed(checkTurned, CHECK_MILLIS)
        }
    }

    /**
     * Never a silent miss: if Android ignored the window, the log says so. A rotation is deferred
     * while an app transition plays, so a late look comes before the warning.
     */
    private val checkTurned = Runnable {
        if (!asking) return@Runnable
        val rotation = rotation()
        if (rotation == Surface.ROTATION_180) {
            Log.i(TAG, "Display is at 180 ${SystemClock.uptimeMillis() - askedAt} ms after asking")
        } else {
            Log.i(TAG, "Display still $rotation $CHECK_MILLIS ms after asking; looking again")
            handler.postDelayed(checkTurnedLate, LATE_CHECK_MILLIS - CHECK_MILLIS)
        }
    }

    private val checkTurnedLate = Runnable {
        if (!asking) return@Runnable
        val rotation = rotation()
        if (rotation == Surface.ROTATION_180) {
            Log.i(TAG, "Display is at 180 ${SystemClock.uptimeMillis() - askedAt} ms after asking")
        } else {
            Log.w(TAG, "Android did not turn the display (still $rotation) $LATE_CHECK_MILLIS ms after asking: the window's request was ignored")
        }
    }

    private fun letGo(why: String) {
        handler.removeCallbacks(checkTurned)
        handler.removeCallbacks(checkTurnedLate)
        val existing = view ?: return
        val display = rotation()
        runCatching { windowManager.removeView(existing) }
        view = null
        params = null
        asking = false
        Log.i(TAG, "Let go ($why): display was $display")
    }

    @Suppress("DEPRECATION")
    private fun rotation(): Int = runCatching { windowManager.defaultDisplay.rotation }.getOrDefault(-1)

    /** `dumpsys activity service ... upside-down ask|release|status`, for checks over adb. */
    fun handleDumpCommand(command: String?, writer: PrintWriter) {
        when (command) {
            "ask" -> {
                forced = true
                apply("dump")
                writer.println("Asked (forced until 'release'); display was ${rotation()}")
            }
            "release" -> {
                forced = false
                apply("dump release")
                writer.println("Released; display=${rotation()}")
            }
            else -> writer.println(status())
        }
    }

    fun status(): String =
        "UpsideDown listening=$armed asking=$asking upsideDown=$upsideDown forced=$forced " +
            "pose=$lastPose sensor=${(deviceOrientation ?: gravity)?.name} display=${rotation()} " +
            "front=$foreground landscapeInFront=$landscapeInFront"

    fun destroy() {
        destroyed = true
        forced = false
        letGo("destroyed")
        sensors?.unregisterListener(listener)
        runCatching { resolver.unregisterContentObserver(autoRotateObserver) }
        runCatching { context.unregisterReceiver(screenReceiver) }
        handler.removeCallbacksAndMessages(null)
    }

    private companion object {
        const val TAG = "GestureUpsideDown"
        /** `Sensor.TYPE_DEVICE_ORIENTATION`, hidden: values[0] is the settled Surface rotation. */
        const val TYPE_DEVICE_ORIENTATION = 27
        val LANDSCAPE_KINDS = setOf(
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE,
            ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE,
        )
        /** Within this of 180° counts as upside down (gravity fallback). */
        const val ENTER_DEGREES = 35
        /** Past this from 180° the pose has clearly left; between the two nothing changes. */
        const val LEAVE_DEGREES = 55
        /** Below this share of g held sideways the phone lies flat and the direction is noise. */
        const val FLAT_G = 0.35f
        const val SETTLE_MILLIS = 400L
        const val LEAVE_SETTLE_MILLIS = 500L
        const val CHECK_MILLIS = 1500L
        const val LATE_CHECK_MILLIS = 3500L
    }
}

/**
 * Turning "Auto-rotate upside down" on and off, from the Quick Controls tile and from Settings.
 * It does nothing while auto-rotate is off, so turning it on turns auto-rotate on too (Rohit,
 * 2026-10-25: "if it's on or user turns it on, auto rotate also gets turned on"). He keeps
 * auto-rotate off, so turning it off puts auto-rotate back off, but only when turning it on was
 * what switched auto-rotate on, and auto-rotate has not been turned off since.
 */
internal object UpsideDownSwitch {
    /** Set while auto-rotate is on only because upside down turned it on. Describes this phone. */
    const val KEY_TURNED_AUTO_ROTATE_ON = "upside_down_turned_auto_rotate_on"

    enum class Result { DONE, NEEDS_WRITE_SETTINGS, BLOCKED }

    fun settingOn(context: Context): Boolean =
        GestureControlPreferences.preferences(context)
            .getBoolean(GestureControlPreferences.KEY_UPSIDE_DOWN_ROTATION_ENABLED, false)

    fun autoRotateOn(context: Context): Boolean =
        Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 1

    /** What the tile shows: upside down is on and can act, auto-rotate being on. */
    fun working(context: Context): Boolean = settingOn(context) && autoRotateOn(context)

    /**
     * Turns upside down [on] or off, with auto-rotate as above. When auto-rotate has to change and
     * this app may not write system settings, nothing changes and the caller asks for that access.
     */
    fun set(context: Context, on: Boolean): Result {
        val preferences = GestureControlPreferences.preferences(context)
        val rotating = autoRotateOn(context)
        val turnedOn = preferences.getBoolean(KEY_TURNED_AUTO_ROTATE_ON, false)
        val rotationTarget = rotationTarget(on, rotating, turnedOn)
        if (rotationTarget != null) {
            if (!Settings.System.canWrite(context)) return Result.NEEDS_WRITE_SETTINGS
            val written = runCatching {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.ACCELEROMETER_ROTATION,
                    if (rotationTarget) 1 else 0,
                )
            }.getOrDefault(false)
            if (!written) return Result.BLOCKED
        }
        preferences.edit()
            .putBoolean(GestureControlPreferences.KEY_UPSIDE_DOWN_ROTATION_ENABLED, on)
            .putBoolean(KEY_TURNED_AUTO_ROTATE_ON, if (on) turnedOn || rotationTarget == true else false)
            .apply()
        Log.i(TAG, "Upside down ${if (on) "on" else "off"}; auto-rotate ${when (rotationTarget) { true -> "turned on"; false -> "turned back off"; null -> "left ${if (rotating) "on" else "off"}" }}")
        return Result.DONE
    }

    /**
     * What auto-rotate must become when upside down is turned [on] or off, given whether it is
     * [rotating] now and whether upside down [turnedOn] it: true on, false off, null leave it.
     */
    internal fun rotationTarget(on: Boolean, rotating: Boolean, turnedOn: Boolean): Boolean? = when {
        on && !rotating -> true
        !on && rotating && turnedOn -> false
        else -> null
    }

    private const val TAG = "GestureUpsideDown"
}

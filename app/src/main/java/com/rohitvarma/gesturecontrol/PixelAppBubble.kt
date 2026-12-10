package com.rohitvarma.gesturecontrol

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Person
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Build
import androidx.core.content.ContextCompat

internal object PixelAppBubbleLauncher {
    const val CHANNEL_ID = "visual_recents_app_bubbles"
    private const val ANDROID_17_API_LEVEL = 37
    private const val SHORTCUT_PREFIX = "visual_recent_bubble:"
    private const val NOTIFICATION_ID_PREFIX = 0x62000000

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Gesture Control app bubbles",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Apps opened as floating bubbles from Gesture Control"
                setAllowBubbles(true)
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
    }

    fun show(
        context: Context,
        packageName: String,
        className: String,
        label: String,
        icon: Bitmap,
    ): Boolean = runCatching {
        if (
            Build.VERSION.SDK_INT < ANDROID_17_API_LEVEL ||
            packageName.isBlank() ||
            className.isBlank() ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }

        val notificationManager = context.getSystemService(NotificationManager::class.java)
        if (
            !notificationManager.areNotificationsEnabled() ||
            !notificationManager.areBubblesEnabled() ||
            notificationManager.bubblePreference != NotificationManager.BUBBLE_PREFERENCE_ALL ||
            notificationManager.getNotificationChannel(CHANNEL_ID)?.canBubble() != true
        ) {
            return false
        }

        val shortcutManager = context.getSystemService(ShortcutManager::class.java)
        val shortcutId = shortcutId(packageName)
        val appPerson = Person.Builder()
            .setName(label)
            .setKey(packageName)
            .setImportant(true)
            .build()
        val targetIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = ComponentName(packageName, className)
        }
        val shortcut = ShortcutInfo.Builder(context, shortcutId)
            .setShortLabel(label.take(40))
            .setLongLabel("Open $label as an app bubble".take(80))
            .setIcon(Icon.createWithAdaptiveBitmap(icon))
            .setActivity(ComponentName(context, MainActivity::class.java))
            .setCategories(setOf(ShortcutInfo.SHORTCUT_CATEGORY_CONVERSATION))
            .setIntent(targetIntent)
            .setLongLived(true)
            .setPerson(appPerson)
            .build()
        shortcutManager.pushDynamicShortcut(shortcut)

        val user = Person.Builder()
            .setName("You")
            .setKey("gesture_control_user")
            .build()
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle(label)
            .setContentText("Opened from Gesture Control")
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setShortcutId(shortcutId)
            .setStyle(
                Notification.MessagingStyle(user)
                    .setConversationTitle(label)
                    .addMessage("Opened from Gesture Control", System.currentTimeMillis(), appPerson),
            )
            .setBubbleMetadata(
                Notification.BubbleMetadata.Builder(shortcutId)
                    .setDesiredHeight(640)
                    .setAutoExpandBubble(true)
                    .setSuppressNotification(true)
                    .build(),
            )
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .build()

        notificationManager.notify(
            notificationId(packageName),
            notification,
        )
        true
    }.getOrDefault(false)

    internal fun shortcutId(packageName: String): String = SHORTCUT_PREFIX + packageName

    internal fun notificationId(packageName: String): Int =
        NOTIFICATION_ID_PREFIX or (packageName.hashCode() and 0x00ffffff)
}

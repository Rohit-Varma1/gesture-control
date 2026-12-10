package com.rohitvarma.gesturecontrol

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Opens `gesturecontrol://updates` (the ntfy release ping, and the Shiiki helper after Gesture
 * Control updated itself) on the Updates page of the existing settings screen, rather than a
 * second copy of it inside the app that sent the link. It only ever shows that page.
 */
class UpdatesLinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_OPEN_UPDATES, true)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP,
                ),
        )
        finish()
    }
}

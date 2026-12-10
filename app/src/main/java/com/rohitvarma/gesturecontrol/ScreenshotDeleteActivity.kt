package com.rohitvarma.gesturecontrol

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast

/** Transparent bridge to MediaStore, which suppresses confirmation with MANAGE_MEDIA access. */
class ScreenshotDeleteActivity : Activity() {
    private var targetUri: Uri? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT < 30) { finishAndRemoveTask(); return }
        targetUri = savedInstanceState?.getString("target_uri")?.let(Uri::parse)
        if (savedInstanceState != null) return
        val uri = pendingUri.also { pendingUri = null }
        if (uri == null) { finishAndRemoveTask(); return }
        targetUri = uri
        Log.i("GestureScreenshotDelete", "trash request id=${uri.lastPathSegment}")
        runCatching {
            val request = MediaStore.createTrashRequest(contentResolver, listOf(uri), true)
            startIntentSenderForResult(request.intentSender, REQUEST_TRASH, null, 0, 0, 0)
        }.onFailure {
            Log.w("GestureScreenshotDelete", "Trash request failed", it)
            Toast.makeText(this, "Could not delete screenshot", Toast.LENGTH_SHORT).show()
            finishAndRemoveTask()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("target_uri", targetUri?.toString())
        super.onSaveInstanceState(outState)
    }

    @Deprecated("Activity result bridge")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_TRASH) {
            // Success needs no notice: the screenshot toolbar closing is the confirmation.
            Log.i("GestureScreenshotDelete", "trash result=$resultCode id=${targetUri?.lastPathSegment}")
            finishAndRemoveTask()
        }
    }

    companion object {
        internal var pendingUri: Uri? = null
        private const val REQUEST_TRASH = 731
    }
}

package com.example.system

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle

/**
 * Transparent trampoline that asks for the screen-capture grant. With the PROJECT_MEDIA app-op allowed through
 * Shizuku the system returns the result immediately, so the user never sees a prompt.
 */
class RecordPermissionActivity : Activity() {
    private val requestCode = 4242

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        runCatching { startActivityForResult(mpm.createScreenCaptureIntent(), requestCode) }.onFailure {
            ScreenRecorderService.publishMessage("Could not request screen capture")
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == this.requestCode && resultCode == RESULT_OK && data != null) {
            val start = Intent(this, ScreenRecorderService::class.java)
                .setAction(ScreenRecorderService.ACTION_START)
                .putExtra(ScreenRecorderService.EXTRA_CODE, resultCode)
                .putExtra(ScreenRecorderService.EXTRA_DATA, data)
            startForegroundService(start)
        } else {
            ScreenRecorderService.publishMessage("Screen capture was not allowed")
        }
        finish()
    }
}

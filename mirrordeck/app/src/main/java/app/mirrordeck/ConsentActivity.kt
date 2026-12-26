package app.mirrordeck

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle

/** Invisible activity that shows the system's screen-capture dialog and hands the answer on. */
class ConsentActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Mirror.capturing) {
            finish()
            return
        }
        if (savedInstanceState != null) return
        val manager = getSystemService(MediaProjectionManager::class.java)
        // Whole screen only: with a single app shared, car taps would land in the wrong place.
        val ask = if (Build.VERSION.SDK_INT >= 34)
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        else manager.createScreenCaptureIntent()
        @Suppress("DEPRECATION")
        startActivityForResult(ask, 1)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        Diary.note("consent ${if (resultCode == RESULT_OK) "given" else "refused"}")
        if (resultCode != RESULT_OK) TestPreview.wanted = false
        if (resultCode == RESULT_OK && data != null) {
            MirrorService.start(this, data)
            Prefs(this).launchPackage?.let(packageManager::getLaunchIntentForPackage)?.let(::startActivity)
        }
        finish()
    }
}

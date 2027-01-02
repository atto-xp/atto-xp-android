package org.attoxp.android

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.MenuItem
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.FrameLayout
import kotlin.system.exitProcess

/** Shows the app. One that is an Atto process belongs to AttoXPProcess, and this only shows its screens. */
class MainActivity : Activity() {
    private companion object {
        const val UI_OK = 0
        const val SMOKE_RUNNING = 0
        const val SMOKE_PASS = 1
        const val TAG = "AttoXP"

        /** The screen the runtime draws on. It runs one app at a time. */
        var current: MainActivity? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var screen: AttoXPScreen
    private var started = false
    private var firstFrameDrawn = false

    override fun onCreate(savedInstanceState: Bundle?) {
        if (AttoXPNative.isProcess()) setTheme(android.R.style.Theme_Material_Light_DarkActionBar)
        super.onCreate(savedInstanceState)
        val content: View = if (AttoXPNative.isProcess()) FrameLayout(this) else {
            screen = AttoXPScreen(this, "", false, { firstFrameDrawn && it.view.isShown }, ::postDrain)
            screen.view
        }
        setContentView(content)
        content.viewTreeObserver.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
            override fun onDraw() {
                if (firstFrameDrawn) return
                firstFrameDrawn = true
                val listener = this
                // A draw listener may not remove itself during the draw pass.
                handler.post { content.viewTreeObserver.removeOnDrawListener(listener) }
            }
        })
        if (AttoXPNative.isProcess()) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            AttoXPProcess.attach(this, content as FrameLayout)
            return
        }
        // Android often creates a new screen before it destroys the old one.
        current?.retire()
        val status = AttoXPNative.start(screen)
        started = status == UI_OK
        if (started) current = this
        val smoke = intent.getBooleanExtra("axp_smoke", false)
        if (!started) {
            Log.e(TAG, "AXP_SMOKE FAIL start status=$status")
            if (smoke) exitProcess(1)
        } else if (intent.getBooleanExtra("axp_lifecycle_stress", false)) {
            // Emulator-only adversarial scenario: enqueue drain callbacks,
            // retire the JNI app before they execute, then finish the Activity.
            handler.post {
                repeat(128) { postDrain() }
                AttoXPNative.stop()
                started = false
                finish()
            }
        } else if (smoke) {
            AttoXPNative.smokeBegin()
            handler.post(::smokeTick)
        }
    }

    /** Stops this screen's app. Does nothing if another screen has already taken over. */
    private fun retire() {
        // The UI turn is terminal before any pending Handler tasks can run.
        val hadSession = started
        started = false
        handler.removeCallbacksAndMessages(null)
        if (hadSession) AttoXPNative.stop()
        if (current === this) current = null
    }

    /** For AttoXPProcess: whether there is something to see and touch. */
    val isReady get() = firstFrameDrawn && hasWindowFocus()

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (AttoXPNative.isProcess() && AttoXPProcess.goBack()) return
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        item.itemId == android.R.id.home && AttoXPProcess.goBack() || super.onOptionsItemSelected(item)

    override fun onDestroy() {
        if (AttoXPNative.isProcess()) AttoXPProcess.detach(this)
        retire()
        if (intent.getBooleanExtra("axp_lifecycle_stress", false)) {
            Log.i(TAG, "ATTOXP_ANDROID_ACTIVITY_TEARDOWN_CONFIRMED")
        }
        super.onDestroy()
    }

    private fun smokeTick() {
        if (!started) return
        val status = AttoXPNative.smokeTick()
        if (status == SMOKE_RUNNING) {
            handler.postDelayed(::smokeTick, 20)
            return
        }
        Log.i(TAG, AttoXPNative.smokeReport("android"))
        // Leaves the final screen up long enough for `adb exec-out screencap`.
        handler.postDelayed({ exitProcess(if (status == SMOKE_PASS) 0 else 1) }, 8000)
    }

    fun postDrain() {
        handler.post {
            // The global JNI pointer may be destroyed by a preceding
            // onDestroy event; never touch it after scene teardown.
            if (started) AttoXPNative.drain()
        }
    }
}

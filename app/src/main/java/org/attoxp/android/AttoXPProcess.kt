package org.attoxp.android

import android.content.MutableContextWrapper
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.system.exitProcess

/**
 * An app that is an Atto process. It lives as long as the Android process and not as long as
 * an activity, because Android may destroy an activity and make a new one at any time. The
 * screens and what the user has typed stay, and the new activity shows them.
 *
 * The app may have several screens: each one it opens covers the others, and Back closes it.
 * Back on the last one leaves the app, as Android does it, and its process goes on.
 */
internal object AttoXPProcess {
    private const val TAG = "AttoXP"
    private const val UI_OK = 0
    private val handler = Handler(Looper.getMainLooper())
    private val screens = ArrayList<AttoXPScreen>() // the open ones; the last one is on top
    private var activity: MainActivity? = null
    private var frame: FrameLayout? = null
    private var running = false
    private var smoke = 0

    /** The context of every widget. It leads to the activity that there is now. */
    private lateinit var context: MutableContextWrapper

    fun attach(activity: MainActivity, frame: FrameLayout) {
        this.activity = activity
        this.frame = frame
        if (running) {
            context.baseContext = activity
            show()
            return
        }
        context = MutableContextWrapper(activity)
        running = true
        smoke = if (activity.intent.getBooleanExtra("axp_smoke", false)) activity.intent.getIntExtra("axp_smoke_start", 1) else 0
        val folder = activity.filesDir.path.toByteArray(Charsets.UTF_8)
        val status = AttoXPNative.processStart(this, folder, smoke)
        if (status != UI_OK) {
            running = false
            Log.e(TAG, "AXP_SMOKE FAIL start status=$status")
            activity.finish()
        } else if (smoke > 0) {
            handler.post(::smokeTick)
        }
    }

    fun detach(activity: MainActivity) {
        if (this.activity !== activity) return // a new one has taken over
        frame?.removeAllViews()
        this.activity = null
        frame = null
        context.baseContext = activity.applicationContext
    }

    /** False if this is the last screen. */
    fun goBack(): Boolean {
        if (screens.size < 2) return false
        AttoXPNative.processClose(screens.last())
        return true
    }

    private fun show() {
        val frame = frame ?: return
        val top = screens.lastOrNull()
        activity?.title = top?.title ?: ""
        activity?.actionBar?.setDisplayHomeAsUpEnabled(screens.size > 1)
        if (top != null && top.view.parent === frame) return
        frame.removeAllViews()
        if (top == null) return
        (top.view.parent as? ViewGroup)?.removeView(top.view)
        top.smokeUncovered()
        frame.addView(top.view)
    }

    private fun isReady(screen: AttoXPScreen): Boolean {
        val top = screens.lastOrNull() ?: return false
        return activity?.isReady == true && top.view.isLaidOut && !top.view.isLayoutRequested && screen in screens
    }

    private fun smokeTick() {
        if (!running) return
        handler.postDelayed(::smokeTick, 20)
        AttoXPNative.processSmokeTick()
    }

    /* ---- Called from attoxp_jni_process.c ---- */

    @Suppress("unused")
    fun openScreen(title: ByteArray): AttoXPScreen {
        val screen = AttoXPScreen(context, String(title, Charsets.UTF_8), true, ::isReady) { }
        screens.add(screen)
        show()
        return screen
    }

    @Suppress("unused")
    fun focusScreen(screen: AttoXPScreen) {
        if (screens.remove(screen)) screens.add(screen)
        show()
    }

    @Suppress("unused")
    fun closeScreen(screen: AttoXPScreen) {
        screen.app = 0
        screens.remove(screen)
        show()
    }

    /** For the test. The first screen has no Back: there it is as if Android took it away. */
    @Suppress("unused")
    fun smokeBack(screen: AttoXPScreen) {
        if (screen !== screens.lastOrNull() || !goBack()) AttoXPNative.processClose(screen)
    }

    /** The app ended by itself, or failed. The next start of the activity starts it again. */
    @Suppress("unused")
    fun ended(code: Int, report: String?) {
        running = false
        handler.removeCallbacksAndMessages(null)
        if (report != null) {
            Log.i(TAG, report)
            handler.postDelayed({ exitProcess(0) }, 8000)
            return
        }
        if (code != 0) Log.e(TAG, "the app ended with exit code $code")
        activity?.finishAndRemoveTask()
    }
}

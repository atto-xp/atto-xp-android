package org.attoxp.android

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.system.exitProcess

/** Android Views adapter: AttoXP nodes as real LinearLayout, TextView and Button. */
class MainActivity : Activity() {
    private companion object {
        const val KIND_COLUMN = 1
        const val KIND_ROW = 2
        const val KIND_TEXT = 3
        const val KIND_BUTTON = 4
        const val UI_OK = 0
        const val UI_UNSUPPORTED = 111
        const val SMOKE_RUNNING = 0
        const val SMOKE_PASS = 1
        const val MAX_NODES = 128
        const val TAG = "AttoXP"
    }

    private val handler = Handler(Looper.getMainLooper())
    private val views = arrayOfNulls<View>(MAX_NODES + 1)
    private lateinit var root: FrameLayout
    private var started = false
    private var firstFrameDrawn = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = FrameLayout(this)
        setContentView(root)
        root.viewTreeObserver.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
            override fun onDraw() {
                if (firstFrameDrawn) return
                firstFrameDrawn = true
                val listener = this
                // A draw listener may not remove itself during the draw pass.
                handler.post { root.viewTreeObserver.removeOnDrawListener(listener) }
            }
        })
        val status = AttoXPNative.start(this)
        started = status == UI_OK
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

    override fun onDestroy() {
        // The UI turn is terminal before any pending Handler tasks can run.
        val hadSession = started
        started = false
        handler.removeCallbacksAndMessages(null)
        if (hadSession) AttoXPNative.stop()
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

    /* ---- Called from attoxp_jni.c ---- */

    @Suppress("unused")
    fun postDrain() {
        handler.post {
            // The global JNI pointer may be destroyed by a preceding
            // onDestroy event; never touch it after scene teardown.
            if (started) AttoXPNative.drain()
        }
    }

    @Suppress("unused")
    fun createNode(id: Int, kind: Int, parent: Int, text: ByteArray, hi: Long, lo: Long, generation: Long): Int {
        // JNI inputs are untrusted integers. Admit the node and its parent
        // before constructing widgets or indexing either native node array.
        if (!AttoXPNodeAdmission.validCreate(id, parent, views.size, views.getOrNull(id) != null)) {
            return UI_UNSUPPORTED
        }
        val container = if (parent == 0) null else
            (views[parent] as? LinearLayout ?: return UI_UNSUPPORTED)
        val string = String(text, Charsets.UTF_8)
        val view: View = when (kind) {
            KIND_COLUMN -> LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            KIND_ROW -> LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            KIND_TEXT -> TextView(this).apply {
                setText(string)
                textSize = 18f
            }
            KIND_BUTTON -> Button(this).apply {
                setText(string)
                isAllCaps = false
                setOnClickListener { AttoXPNative.press(hi, lo, generation) }
            }
            else -> return UI_UNSUPPORTED
        }
        if (parent == 0) {
            val margin = (24 * resources.displayMetrics.density).toInt()
            val params = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            params.setMargins(margin, margin * 2, margin, margin)
            root.addView(view, params)
        } else {
            val params = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            val gap = (6 * resources.displayMetrics.density).toInt()
            params.setMargins(0, gap, gap, gap)
            // The parent type was checked before any view construction.
            container!!.addView(view, params)
        }
        // Do not publish a partially attached or rejected node.
        views[id] = view
        return UI_OK
    }

    @Suppress("unused")
    fun setText(id: Int, text: ByteArray): Int {
        if (!AttoXPNodeAdmission.validId(id, views.size)) return UI_UNSUPPORTED
        val view = views[id] as? TextView ?: return UI_UNSUPPORTED // Button is a TextView.
        view.text = String(text, Charsets.UTF_8)
        return UI_OK
    }

    @Suppress("unused")
    fun removeNode(id: Int): Int {
        if (!AttoXPNodeAdmission.validId(id, views.size)) return UI_UNSUPPORTED
        val view = views[id] ?: return UI_UNSUPPORTED
        (view.parent as? ViewGroup)?.removeView(view)
        views[id] = null
        return UI_OK
    }

    @Suppress("unused")
    fun quarantined(why: Int) {
        root.removeAllViews()
        root.addView(TextView(this).apply { text = "This app stopped (error $why)." })
    }

    @Suppress("unused")
    fun smokeReady(): Boolean = firstFrameDrawn && root.isShown

    @Suppress("unused")
    fun smokePress(id: Int): Boolean {
        val button = views.getOrNull(id) as? Button ?: return false
        if (!button.isShown) return false
        return button.performClick()
    }

    @Suppress("unused")
    fun smokeRead(id: Int): ByteArray? {
        val view = views.getOrNull(id) as? TextView ?: return null
        if (!view.isShown) return null
        return view.text.toString().toByteArray(Charsets.UTF_8)
    }
}

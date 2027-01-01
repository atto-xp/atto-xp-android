package org.attoxp.android

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.system.exitProcess

/** Android Views adapter: AttoXP nodes as real LinearLayout, TextView, Button, Switch, SeekBar and EditText. */
class MainActivity : Activity() {
    private companion object {
        const val KIND_COLUMN = 1
        const val KIND_ROW = 2
        const val KIND_TEXT = 3
        const val KIND_BUTTON = 4
        const val KIND_SWITCH = 5
        const val KIND_SLIDER = 6
        const val KIND_FIELD = 7
        const val UI_OK = 0
        const val UI_BAD_ARGUMENT = 101
        const val UI_UNSUPPORTED = 111
        const val SMOKE_RUNNING = 0
        const val SMOKE_PASS = 1
        const val MAX_NODES = 128
        const val TAG = "AttoXP"

        /** The screen the runtime draws on. It runs one app at a time. */
        var current: MainActivity? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private val views = arrayOfNulls<View>(MAX_NODES + 1)
    private lateinit var root: AttoXPRoot

    /**
     * A removed field that the user is typing in. If the same commit creates it again,
     * this view is used again: a new one would lose the cursor and unfinished input.
     */
    private var parked: AttoXPField? = null
    private var started = false
    private var firstFrameDrawn = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        root = AttoXPRoot(this)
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
        // Android often creates a new screen before it destroys the old one.
        current?.retire()
        val status = AttoXPNative.start(this)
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

    override fun onDestroy() {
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

    /** Every press goes through here, so a button never acts on old text. */
    private fun finishTyping() {
        views.forEach { if (it is AttoXPField && it.isFocused) it.finish() }
    }

    private fun press(hi: Long, lo: Long, generation: Long) {
        finishTyping()
        AttoXPNative.press(hi, lo, generation)
    }

    private fun discardParked() {
        val field = parked ?: return
        parked = null
        field.hideKeyboard()
        root.discard(field)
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
            KIND_COLUMN -> AttoXPGroup(this).apply { orientation = LinearLayout.VERTICAL }
            KIND_ROW -> AttoXPGroup(this).apply { orientation = LinearLayout.HORIZONTAL }
            KIND_TEXT -> TextView(this).apply {
                setText(string)
                textSize = 18f
            }
            KIND_BUTTON -> Button(this).apply {
                setText(string)
                isAllCaps = false
                setOnClickListener { press(hi, lo, generation) }
            }
            KIND_SWITCH -> AttoXPSwitch(this) { press(hi, lo, generation) }.apply {
                if (!show(string)) return UI_BAD_ARGUMENT
            }
            KIND_SLIDER -> AttoXPSlider(this) {
                finishTyping()
                AttoXPNative.pressSlider(hi, lo, generation, it)
            }.apply {
                if (!show(text)) return UI_BAD_ARGUMENT
            }
            KIND_FIELD -> {
                val number = AttoXPNative.field(hi, lo, generation)
                val field = parked?.takeIf { it.number == number } ?: AttoXPField(this, number)
                field.token = longArrayOf(hi, lo, generation)
                if (!field.show(text)) return UI_BAD_ARGUMENT
                field
            }
            else -> return UI_UNSUPPORTED
        }
        val reused = view === parked
        if (reused) parked = null
        if (parent == 0) {
            val margin = (24 * resources.displayMetrics.density).toInt()
            val params = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            params.setMargins(margin, margin * 2, margin, margin)
            if (reused) root.adopt(view, params) else root.addView(view, params)
        } else {
            // A SeekBar or an empty EditText has no useful width of its own.
            val width = if (view is AttoXPSlider || view is AttoXPField) (240 * resources.displayMetrics.density).toInt()
                else ViewGroup.LayoutParams.WRAP_CONTENT
            val params = LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT)
            val gap = (6 * resources.displayMetrics.density).toInt()
            params.setMargins(0, gap, gap, gap)
            // The parent type was checked before any view construction.
            if (reused && container is AttoXPGroup) container.adopt(view, params) else
                container!!.addView(view, params)
        }
        // Do not publish a partially attached or rejected node.
        views[id] = view
        return UI_OK
    }

    @Suppress("unused")
    fun setText(id: Int, text: ByteArray): Int {
        if (!AttoXPNodeAdmission.validId(id, views.size)) return UI_UNSUPPORTED
        val string = String(text, Charsets.UTF_8)
        when (val view = views[id]) {
            is AttoXPSwitch -> if (!view.show(string)) return UI_BAD_ARGUMENT
            is AttoXPSlider -> if (!view.show(text)) return UI_BAD_ARGUMENT
            is AttoXPField -> if (!view.show(text)) return UI_BAD_ARGUMENT
            is TextView -> view.text = string // Button is a TextView, and so is Switch.
            else -> return UI_UNSUPPORTED
        }
        return UI_OK
    }

    @Suppress("unused")
    fun removeNode(id: Int): Int {
        if (!AttoXPNodeAdmission.validId(id, views.size)) return UI_UNSUPPORTED
        val view = views[id] ?: return UI_UNSUPPORTED
        val container = view.parent as? ViewGroup
        if (view is AttoXPField && view.isFocused && container is AttoXPGroup) {
            container.release(view)
            parked = view
        } else {
            container?.removeView(view)
        }
        views[id] = null
        return UI_OK
    }

    @Suppress("unused")
    fun committed() {
        discardParked()
        views.forEach { if (it is AttoXPField) it.reportAgain() }
    }

    @Suppress("unused")
    fun quarantined(why: Int) {
        discardParked()
        root.removeAllViews()
        root.addView(TextView(this).apply { text = "This app stopped (error $why)." })
    }

    @Suppress("unused")
    fun smokeReady(): Boolean = firstFrameDrawn && root.isShown

    @Suppress("unused")
    fun smokePress(id: Int): Boolean {
        (views.getOrNull(id) as? AttoXPField)?.let { return it.isShown && it.smokeEnter() }
        val button = views.getOrNull(id) as? Button ?: return false // Switch is a Button.
        if (!button.isShown) return false
        // A Switch has no click listener, so its performClick returns false.
        return button.performClick() || button is AttoXPSwitch
    }

    /** One step up or down is an arrow key; anything else is a real touch drag. */
    @Suppress("unused")
    fun smokePick(id: Int, value: Long): Boolean {
        val slider = views.getOrNull(id) as? AttoXPSlider ?: return false
        if (!slider.isShown) return false
        when (value - slider.guestValue) {
            1L -> return slider.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
            -1L -> return slider.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        }
        val from = slider.paddingLeft.toFloat()
        val track = slider.width - slider.paddingLeft - slider.paddingRight
        val to = from + track * (slider.progress + (value - slider.guestValue)) / slider.max
        val start = SystemClock.uptimeMillis()
        fun touch(action: Int, x: Float) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, slider.height / 2f, 0)
            slider.dispatchTouchEvent(event)
            event.recycle()
        }
        // First a drag to the middle that Android interrupts: the slider goes back. If it
        // reported the middle value, the guest would take it and the pinned trace would differ.
        touch(MotionEvent.ACTION_DOWN, from)
        touch(MotionEvent.ACTION_MOVE, from + track / 2f)
        touch(MotionEvent.ACTION_CANCEL, from + track / 2f)
        if (slider.picked != slider.guestValue) return false
        touch(MotionEvent.ACTION_DOWN, from)
        touch(MotionEvent.ACTION_MOVE, to)
        val reached = slider.picked == value // letting go puts the slider back
        touch(MotionEvent.ACTION_UP, to)
        return reached
    }

    @Suppress("unused")
    fun smokeType(id: Int, text: ByteArray): Boolean {
        val field = views.getOrNull(id) as? AttoXPField ?: return false
        return field.isShown && field.smokeType(String(text, Charsets.UTF_8))
    }

    @Suppress("unused")
    fun smokeRead(id: Int): ByteArray? {
        val view = views.getOrNull(id) ?: return null
        if (!view.isShown) return null
        val shown = when (view) {
            is AttoXPSwitch -> if (view.isChecked) "1" else "0"
            is AttoXPSlider -> view.shownText()
            is TextView -> view.text.toString()
            else -> return null
        }
        return shown.toByteArray(Charsets.UTF_8)
    }
}

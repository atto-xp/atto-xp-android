package org.attoxp.android

import android.content.Context
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * One screen: AttoXP nodes as real LinearLayout, TextView, Button, Switch, SeekBar and
 * EditText. An app that is an Atto process has one or more of these ([scrolls] is true
 * then). Any other app has exactly one. attoxp_jni.c calls the functions below.
 */
internal class AttoXPScreen(
    private val context: Context,
    val title: String,
    private val scrolls: Boolean,
    private val ready: (AttoXPScreen) -> Boolean,
    private val drainSoon: () -> Unit,
) {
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
        const val MAX_NODES = 128
    }

    /** The axp_app of this screen. 0 means the only one, or none after the screen was closed. */
    var app = 0L
    private val views = arrayOfNulls<View>(MAX_NODES + 1)
    private val root = AttoXPRoot(context)
    val view: ViewGroup = if (!scrolls) root else ScrollView(context).apply {
        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    /**
     * A removed field that the user is typing in. If the same commit creates it again,
     * this view is used again: a new one would lose the cursor and unfinished input.
     */
    private var parked: AttoXPField? = null

    /** Every press goes through here, so a button never acts on old text. */
    private fun finishTyping() {
        views.forEach { if (it is AttoXPField && it.isFocused) it.finish() }
    }

    private fun press(hi: Long, lo: Long, generation: Long) {
        finishTyping()
        AttoXPNative.press(app, hi, lo, generation)
    }

    private fun discardParked() {
        val field = parked ?: return
        parked = null
        field.hideKeyboard()
        root.discard(field)
    }

    /** Another screen covered this one and has gone, so the field lost the focus. */
    fun smokeUncovered() {
        views.forEach { if (it is AttoXPField) it.smokeStartsOver = true }
    }

    /* ---- Called from attoxp_jni.c ---- */

    @Suppress("unused")
    fun postDrain() = drainSoon()

    @Suppress("unused")
    fun opened(app: Long) {
        this.app = app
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
            KIND_COLUMN -> AttoXPGroup(context).apply { orientation = LinearLayout.VERTICAL }
            KIND_ROW -> AttoXPGroup(context).apply { orientation = LinearLayout.HORIZONTAL }
            KIND_TEXT -> TextView(context).apply {
                setText(string)
                textSize = 18f
            }
            KIND_BUTTON -> Button(context).apply {
                setText(string)
                isAllCaps = false
                setOnClickListener { press(hi, lo, generation) }
            }
            KIND_SWITCH -> AttoXPSwitch(context) { press(hi, lo, generation) }.apply {
                if (!show(string)) return UI_BAD_ARGUMENT
            }
            KIND_SLIDER -> AttoXPSlider(context) {
                finishTyping()
                AttoXPNative.pressSlider(app, hi, lo, generation, it)
            }.apply {
                if (!show(text)) return UI_BAD_ARGUMENT
            }
            KIND_FIELD -> {
                val number = AttoXPNative.field(app, hi, lo, generation)
                val field = parked?.takeIf { it.number == number } ?: AttoXPField(context, this, number)
                field.token = longArrayOf(hi, lo, generation)
                if (!field.show(text)) return UI_BAD_ARGUMENT
                field
            }
            else -> return UI_UNSUPPORTED
        }
        val reused = view === parked
        if (reused) parked = null
        if (parent == 0) {
            val margin = (24 * context.resources.displayMetrics.density).toInt()
            val params = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            params.setMargins(margin, if (scrolls) margin / 2 else margin * 2, margin, margin)
            if (reused) root.adopt(view, params) else root.addView(view, params)
        } else {
            // A SeekBar or an empty EditText has no useful width of its own.
            val width = if (view is AttoXPSlider || view is AttoXPField) (240 * context.resources.displayMetrics.density).toInt()
                else ViewGroup.LayoutParams.WRAP_CONTENT
            val params = LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT)
            val gap = (6 * context.resources.displayMetrics.density).toInt()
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
        root.addView(TextView(context).apply { text = "This app stopped (error $why)." })
    }

    @Suppress("unused")
    fun smokeReady(): Boolean = ready(this)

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
        // A screen under another one is not shown, and goes on changing.
        if (!view.isShown && !scrolls) return null
        val shown = when (view) {
            is AttoXPSwitch -> if (view.isChecked) "1" else "0"
            is AttoXPSlider -> view.shownText()
            is TextView -> view.text.toString()
            else -> return null
        }
        return shown.toByteArray(Charsets.UTF_8)
    }
}

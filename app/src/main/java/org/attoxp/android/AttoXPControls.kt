package org.attoxp.android

import android.content.Context
import android.view.MotionEvent
import android.widget.SeekBar
import android.widget.Switch

/**
 * A tap or drag flips a Switch by itself. [guestIsOn] is what the guest last
 * said, so the switch goes back to it until the guest answers.
 */
internal class AttoXPSwitch(context: Context, private val press: () -> Unit) : Switch(context) {
    private var guestIsOn = false

    init {
        // Also called for our own changes, but those always match guestIsOn.
        setOnCheckedChangeListener { _, on ->
            if (on != guestIsOn) {
                isChecked = guestIsOn
                press()
            }
        }
    }

    fun show(text: String): Boolean {
        if (text != "0" && text != "1") return false
        guestIsOn = text == "1"
        isChecked = guestIsOn
        return true
    }
}

/** Runs from 0 to max - min, because a SeekBar holds an Int and the guest a Long. */
internal class AttoXPSlider(context: Context, private val press: (Long) -> Unit) : SeekBar(context) {
    private var guest = longArrayOf(0, 0, 1) // value, min, max
    private var dragging = false
    private var cancelled = false

    val guestValue get() = guest[0]
    val picked get() = guest[1] + progress

    init {
        setOnSeekBarChangeListener(object : OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar: SeekBar) {
                dragging = true
            }

            override fun onStopTrackingTouch(bar: SeekBar) {
                dragging = false
                if (cancelled) showGuestValue() else report()
            }

            // Arrow keys and TalkBack change the value without a drag.
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser && !dragging) report()
            }
        })
    }

    fun show(text: ByteArray): Boolean {
        guest = AttoXPNative.parseSlider(text) ?: return false
        max = (guest[2] - guest[1]).toInt() // at most AXP_UI_MAX_SLIDER_STEPS
        // setMax picks a step of 5% on a long slider, which would skip values.
        keyProgressIncrement = 1
        // Leave the thumb under the finger; letting go puts it back.
        if (!dragging) showGuestValue()
        return true
    }

    /** SeekBar ends an interrupted drag like a finished one, so tell them apart here. */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        cancelled = event.actionMasked == MotionEvent.ACTION_CANCEL
        return super.onTouchEvent(event)
    }

    /** The text form the guest uses, with the value the widget shows. */
    fun shownText() = "$picked ${guest[1]} ${guest[2]}"

    private fun showGuestValue() {
        progress = (guest[0] - guest[1]).toInt()
    }

    /** The guest decides whether the slider moves, so put it back first. */
    private fun report() {
        val value = picked
        showGuestValue()
        if (value != guest[0]) press(value)
    }
}

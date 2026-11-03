package org.attoxp.android

import android.content.Context
import android.os.Looper
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** Real Android Views counter component. This is Kotlin native UI code,
 * not an AttoLang guest. Mutations are refused off the main Looper. */
class AttoXPCounterView(context: Context) : LinearLayout(context) {
    var count: Int = 0
        private set
    private val label = TextView(context)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        label.textSize = 30f
        label.gravity = Gravity.CENTER
        label.contentDescription = "Counter: 0"
        addView(label, LayoutParams(LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT))

        val controls = LinearLayout(context)
        controls.orientation = HORIZONTAL
        val decrement = Button(context)
        decrement.text = "−"
        decrement.contentDescription = "Decrement counter"
        decrement.setOnClickListener { applyDelta(-1) }
        controls.addView(decrement)

        val increment = Button(context)
        increment.text = "+"
        increment.contentDescription = "Increment counter"
        increment.setOnClickListener { applyDelta(1) }
        controls.addView(increment)

        val reset = Button(context)
        reset.text = "Reset"
        reset.contentDescription = "Reset counter"
        reset.setOnClickListener {
            if (onMainLooper()) {
                count = 0
                refresh()
            }
        }
        controls.addView(reset)
        addView(controls)
        refresh()
    }

    private fun onMainLooper() = Looper.myLooper() == Looper.getMainLooper()

    /** Host UI-thread action. Actor data must first be checked by the
     * fenced native runtime adapter; this method does not grant capability. */
    fun applyDelta(delta: Int): Boolean {
        if (!onMainLooper()) return false
        val next = count.toLong() + delta.toLong()
        if (next < -1000000L || next > 1000000L) return false
        count = next.toInt()
        refresh()
        return true
    }

    private fun refresh() {
        label.text = count.toString()
        label.contentDescription = "Counter: $count"
    }
}

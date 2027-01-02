package org.attoxp.android

import android.content.Context
import android.graphics.Rect
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import java.text.BreakIterator

/**
 * A column or row. Removing a focused view clears its focus and ends its input
 * connection. [release] and [adopt] move a field without it ever leaving the
 * window, so the user can go on typing. Both must run in the same UI turn.
 */
internal class AttoXPGroup(context: Context) : LinearLayout(context) {
    fun release(field: View) {
        detachViewFromParent(field)
        // Only forgets the path to the field; the field itself stays focused.
        clearChildFocus(field)
    }

    fun adopt(field: View, params: ViewGroup.LayoutParams) {
        attachViewToParent(field, -1, params)
        field.requestLayout()
        requestLayout()
        invalidate()
    }
}

/** Holds the scene's root node. */
internal class AttoXPRoot(context: Context) : FrameLayout(context) {
    fun adopt(field: View, params: ViewGroup.LayoutParams) {
        attachViewToParent(field, -1, params)
        field.requestLayout()
        requestLayout()
        invalidate()
    }

    /** Removes a released field for good, with the normal focus and window cleanup. */
    fun discard(field: View) {
        adopt(field, LayoutParams(0, 0))
        removeView(field)
    }
}

/**
 * One line of text. The user's typing stays as it is; only a new revision from the
 * guest replaces it. [number] names the field, also when its node is rebuilt.
 */
internal class AttoXPField(context: Context, private val screen: AttoXPScreen, val number: Long) : EditText(context) {
    private companion object {
        const val MAX_BYTES = 256 // AXP_UI_MAX_FIELD_BYTES
        const val UI_BAD_ARGUMENT = 101 // AXP_UI_BAD_ARGUMENT
        const val UI_QUOTA = 107 // AXP_UI_QUOTA
    }

    var token = LongArray(3)
    private var revision = -1L
    private var unsent = false
    private var ownChange = false

    init {
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT
        imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        isSaveEnabled = false // the runtime keeps the text
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(text: Editable) {
                if (!ownChange) report()
            }
        })
        setOnEditorActionListener { _, _, event ->
            // The soft keyboard sends no event. A real Enter key sends down and up.
            if (event == null || event.action == KeyEvent.ACTION_DOWN) {
                finish()
                AttoXPNative.press(screen.app, token[0], token[1], token[2])
            }
            event != null // otherwise Android closes the keyboard
        }
    }

    fun show(bytes: ByteArray): Boolean {
        val parts = AttoXPNative.parseField(bytes) ?: return false
        hint = String(bytes, 0, parts[0].toInt(), Charsets.UTF_8) // TalkBack reads it too
        if (parts[1] != revision) {
            revision = parts[1]
            val start = parts[2].toInt()
            change {
                setText(String(bytes, start, bytes.size - start, Charsets.UTF_8))
                setSelection(text.length)
            }
            unsent = false
        }
        return true
    }

    /**
     * Sends the whole text. While an input method is composing, text the runtime
     * refuses waits until the word is finished.
     */
    private fun report() {
        if (!isComposing()) tidy()
        val bytes = text.toString().toByteArray(Charsets.UTF_8)
        val result = AttoXPNative.edit(screen.app, token[0], token[1], token[2], revision, bytes)
        unsent = result == UI_QUOTA || result == UI_BAD_ARGUMENT // the second if it is too long
    }

    /**
     * Android calls this after everything a keyboard does. Ending a word changes no
     * text, so [TextWatcher] stays silent, and this is the only sign of it.
     */
    override fun onEndBatchEdit() {
        super.onEndBatchEdit()
        if (unsent && !ownChange && !isComposing()) report()
    }

    fun reportAgain() {
        if (unsent) report()
    }

    /** For a press, which must see the text the user sees. */
    fun finish() {
        if (isComposing()) {
            clearComposingText()
            // Otherwise the keyboard sends the whole word again with the next letter.
            keyboard().restartInput(this)
        }
        report()
    }

    fun hideKeyboard() {
        keyboard().hideSoftInputFromWindow(windowToken, 0)
    }

    private fun keyboard() = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    private fun isComposing() = BaseInputConnection.getComposingSpanStart(text) >= 0

    private inline fun change(block: () -> Unit) {
        ownChange = true
        try {
            block()
        } finally {
            ownChange = false
        }
    }

    /**
     * Pasted line breaks and control characters become spaces, and text that is too
     * long is cut after a whole character.
     */
    private fun tidy() = change {
        val typed: Editable = text
        for (i in typed.indices) {
            val c = typed[i]
            if (c.isISOControl() || c == '\u2028' || c == '\u2029') typed.replace(i, i + 1, " ")
        }
        val whole = typed.toString()
        if (whole.toByteArray(Charsets.UTF_8).size > MAX_BYTES) {
            val breaks = BreakIterator.getCharacterInstance()
            breaks.setText(whole)
            var end = breaks.last()
            while (whole.substring(0, end).toByteArray(Charsets.UTF_8).size > MAX_BYTES) end = breaks.previous()
            typed.delete(end, typed.length)
        }
    }

    /* ---- Smoke test ---- */

    private var interrupted = false
    private var leftUnfinished = false
    var smokeStartsOver = false

    override fun onFocusChanged(focused: Boolean, direction: Int, previous: Rect?) {
        super.onFocusChanged(focused, direction, previous)
        if (!focused) interrupted = true
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        interrupted = true
    }

    /**
     * Goes on typing like an input method, without touching the focus or the cursor.
     * A character that isn't ASCII stays unfinished until the next call, so a field
     * that was rebuilt in between must still be composing. Typing what is already
     * there only ends the word, as a keyboard does when the user taps elsewhere.
     */
    fun smokeType(wanted: String): Boolean {
        if (text.isEmpty() || smokeStartsOver) {
            smokeStartsOver = false
            if (!requestFocus()) return false
            keyboard().showSoftInput(this, 0)
            interrupted = false
            leftUnfinished = false
        }
        if (!isFocused || interrupted || isComposing() != leftUnfinished) return false
        val input = super.onCreateInputConnection(EditorInfo()) ?: return false
        val onlyEndsWord = leftUnfinished && text.toString() == wanted
        input.finishComposingText()
        if (onlyEndsWord) {
            leftUnfinished = false
            return !isComposing()
        }
        repeat(300) {
            if (!wanted.startsWith(text.toString())) input.deleteSurroundingTextInCodePoints(1, 0)
        }
        for (character in wanted.substring(minOf(text.length, wanted.length))) {
            input.finishComposingText()
            if (character.code < 128) input.commitText(character.toString(), 1)
            else input.setComposingText(character.toString(), 1)
        }
        leftUnfinished = isComposing()
        return text.toString() == wanted
    }

    /** While a word is unfinished, a keyboard's Enter only ends it, and the next one is the action. */
    fun smokeEnter(): Boolean {
        if (isComposing()) {
            val input = super.onCreateInputConnection(EditorInfo()) ?: return false
            leftUnfinished = false
            return input.finishComposingText()
        }
        onEditorAction(EditorInfo.IME_ACTION_DONE)
        return true
    }
}

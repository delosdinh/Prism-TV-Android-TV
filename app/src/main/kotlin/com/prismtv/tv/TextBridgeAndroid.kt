package com.prismtv.tv

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import androidx.compose.runtime.snapshotFlow
import com.prismtv.tv.keyboard.KeyboardModel
import com.prismtv.tv.keyboard.TextAsk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * An Android text box behind Prism TV's keyboard, so that text can also come from outside it: the Google Home
 * app's remote, a phone, a keyboard plugged into the box. Android hands such text only to a text box that has the
 * focus, and Prism TV draws its own keyboard: it had none.
 *
 * The box is invisible. Its text and the open keyboard's are kept the same both ways; Done or Enter sent from a
 * phone is the blue key. While Prism TV's own keys are on screen ([ownKeys]) the remote's arrows, OK and Back go to
 * Prism TV before any keyboard app can take them, and Android's keyboard is not asked to show.
 */
internal class TextBridge(private val activity: MainActivity, private val graph: AppGraph) {
    /** Prism TV's own keys are on screen: Android's keyboard is not asked to show. */
    var ownKeys = true

    private val imm = activity.getSystemService(InputMethodManager::class.java)
    private val box = Box(activity)

    /** The box's text is being set from Prism TV's keyboard (not typed from outside). */
    private var syncing = false

    private data class Typing(val keys: KeyboardModel, val ask: TextAsk?, val text: String)

    fun start(scope: CoroutineScope) {
        activity.addContentView(box, FrameLayout.LayoutParams(1, 1))
        scope.launch {
            snapshotFlow { graph.typing?.let { Typing(it, it.ask, it.text) } }.collect { show(it) }
        }
    }

    private fun show(t: Typing?) {
        if (t == null) {
            if (box.isFocusable) {
                imm?.hideSoftInputFromWindow(box.windowToken, 0)
                // not focusable first, or Android hands the focus straight back to the only text box
                box.isFocusable = false
                box.isFocusableInTouchMode = false
                box.clearFocus()
            }
            put("")
            return
        }
        if (box.text.toString() != t.text) put(t.text)
        if (!box.isFocusable) {
            box.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN or
                (if (t.ask?.doneLabel == "Search") EditorInfo.IME_ACTION_SEARCH else EditorInfo.IME_ACTION_DONE)
            box.showSoftInputOnFocus = !ownKeys
            box.isFocusable = true
            box.isFocusableInTouchMode = true
            box.requestFocus()
            if (!ownKeys) imm?.showSoftInput(box, 0)
        }
    }

    private fun put(text: String) {
        syncing = true
        try {
            box.setText(text)
            box.setSelection(text.length)
        } finally {
            syncing = false
        }
    }

    @SuppressLint("AppCompatCustomView")
    private inner class Box(context: Context) : EditText(context) {
        init {
            alpha = 0f
            isFocusable = false
            isFocusableInTouchMode = false
            isCursorVisible = false
            setBackgroundColor(Color.TRANSPARENT)
            setTextColor(Color.TRANSPARENT)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    if (!syncing) graph.typing?.replace(s?.toString().orEmpty())
                }
            })
            setOnEditorActionListener { _, _, _ ->
                graph.typing?.submit()
                true
            }
        }

        /** Before any keyboard app sees a key: the remote's keys go to Prism TV while its own keys are on screen. */
        override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean {
            if (ownKeys && activity.isNavKey(event.keyCode)) return activity.dispatchKeyEvent(event)
            return super.dispatchKeyEventPreIme(event)
        }
    }
}

package com.prismtv.tv

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import androidx.compose.runtime.snapshotFlow
import com.prismtv.tv.keyboard.KeyboardModel
import com.prismtv.tv.keyboard.TextAsk
import com.prismtv.tv.keyboard.Words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * An Android text box behind Prism TV's keyboard, so that text can also come from outside it: the Google Home
 * app's remote, a phone, a keyboard plugged into the box. Android hands such text only to a text box that has the
 * focus, and Prism TV draws its own keyboard: it had none.
 *
 * The box is invisible. Its text and the open keyboard's are kept the same both ways; Done, Search or Enter from
 * Android's keyboard or a phone is the blue key. Android's keyboard (Trung's pick, [KeyboardModel.system]) is shown
 * for it and takes the remote's keys first, except Back, which goes to Prism TV (one Back puts both away). Where
 * Prism TV's own keys are on screen instead, the remote's arrows, OK and Back go to Prism TV before any keyboard app
 * can take them, and Android's keyboard is not asked to show.
 */
internal class TextBridge(private val activity: MainActivity, private val graph: AppGraph) {
    /** Prism TV's own keys are on screen: Android's keyboard is not asked to show. */
    private var ownKeys = true

    private val imm = activity.getSystemService(InputMethodManager::class.java)
    private val box = Box(activity)

    /** The box's text is being set from Prism TV's keyboard (not typed from outside). */
    private var syncing = false

    private var shownFor = -1

    /** Counts the asks for Android's keyboard; a newer one (or putting it away) cancels the tries of an older one. */
    private var asks = 0

    private companion object {
        const val TAG = "PrismKeyboard"
    }

    private data class Typing(val keys: KeyboardModel, val ask: TextAsk?, val text: String, val system: Boolean, val again: Int)

    fun start(scope: CoroutineScope) {
        // Android's keyboard everywhere, Prism TV's own keys only on a box with no keyboard app
        graph.systemKeyboard = imm?.enabledInputMethodList?.isNotEmpty() == true
        activity.addContentView(box, FrameLayout.LayoutParams(1, 1))
        scope.launch {
            snapshotFlow { graph.typing?.let { Typing(it, it.ask, it.text, it.system, it.showAgain) } }.collect { show(it) }
        }
    }

    private fun show(t: Typing?) {
        if (t == null) {
            if (box.isFocusable) {
                asks++
                box.windowInsetsController?.hide(WindowInsets.Type.ime())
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
        ownKeys = !t.system
        // what kind of text, so the keyboard app helps as it should: a search is corrected and completed, a name gets
        // suggestions, a link or a key is taken letter for letter, a password is never suggested. (It said "no
        // suggestions" for everything until 15 Dec 2026, so the launcher's keyboard showed none: Trung's photo of
        // Music's search, "auto complete or suggestion not working".) A password asked for straight after a user
        // name: the same box, told it holds a password now.
        val wanted = InputType.TYPE_CLASS_TEXT or when (t.ask?.words ?: Words.SEARCH) {
            Words.SECRET -> InputType.TYPE_TEXT_VARIATION_PASSWORD
            Words.PLAIN -> InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            Words.SEARCH -> InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            Words.TEXT -> InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        if (box.isFocusable && box.inputType != wanted) {
            box.inputType = wanted
            imm?.restartInput(box)
        }
        if (!box.isFocusable) {
            box.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN or
                (if (t.ask?.doneLabel == "Search") EditorInfo.IME_ACTION_SEARCH else EditorInfo.IME_ACTION_DONE)
            box.inputType = wanted
            box.showSoftInputOnFocus = !ownKeys
            box.isFocusable = true
            box.isFocusableInTouchMode = true
            box.requestFocus()
            shownFor = -1
        }
        if (!ownKeys && shownFor != t.again) {
            shownFor = t.again
            askForKeyboard()
        }
    }

    /** The window has the focus again (after another app, or Android's own screens): the keyboard comes back. */
    fun windowFocused() {
        if (!ownKeys && box.isFocusable) askForKeyboard()
    }

    /**
     * Asks Android for its keyboard once the box has the keyboard app's attention (the focus is handed over in the
     * next moments; newer Android ignores an ask that comes before), and again a few times until it shows.
     */
    private fun askForKeyboard() {
        val ask = ++asks
        fun attempt(left: Int) {
            if (ask != asks || ownKeys || !box.hasFocus()) return
            if (box.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true) return
            box.windowInsetsController?.show(WindowInsets.Type.ime())
            imm?.showSoftInput(box, 0)
            if (left > 0) box.postDelayed({ attempt(left - 1) }, 350)
        }
        box.post { attempt(3) }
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
            setOnEditorActionListener { _, action, _ ->
                Log.w(TAG, "the keyboard app sent its action $action: the blue key")
                graph.typing?.submit()
                true
            }
        }

        /**
         * Before any keyboard app sees a key: Back always goes to Prism TV (it puts the keyboard away, or leaves);
         * the other keys too while Prism TV's own keys are on screen.
         */
        override fun dispatchKeyEventPreIme(event: KeyEvent): Boolean {
            val mine = if (ownKeys) activity.isNavKey(event.keyCode) else event.keyCode == KeyEvent.KEYCODE_BACK
            if (mine && !ownKeys && event.action == KeyEvent.ACTION_DOWN) Log.w(TAG, "Back with Android's keyboard up")
            if (mine) return activity.dispatchKeyEvent(event)
            return super.dispatchKeyEventPreIme(event)
        }
    }
}

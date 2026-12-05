package android.view.inputmethod

import android.os.IBinder
import android.view.View

/**
 * `android.view.inputmethod.*`: the editor information a ported text field sets and
 * the soft-keyboard controller it calls. Windows has a real keyboard and an IME the
 * Compose text field already talks to, so the controller only records what was asked
 * of it (`hideSoftInputFromWindow` is what a ported screen calls after submitting).
 */
class EditorInfo {

    var inputType: Int = 0
    var imeOptions: Int = 0
    var packageName: String = "com.openminis.app"
    var privateImeOptions: String? = null
    var actionId: Int = 0
    var actionLabel: CharSequence? = null
    var fieldId: Int = 0
    var hintText: CharSequence? = null
    var label: CharSequence? = null
    var initialSelStart: Int = 0
    var initialSelEnd: Int = 0
    var initialCapsMode: Int = 0

    companion object {
        const val IME_NULL = 0x00000000
        const val IME_ACTION_UNSPECIFIED = 0x00000000
        const val IME_ACTION_NONE = 0x00000001
        const val IME_ACTION_GO = 0x00000002
        const val IME_ACTION_SEARCH = 0x00000003
        const val IME_ACTION_SEND = 0x00000004
        const val IME_ACTION_NEXT = 0x00000005
        const val IME_ACTION_DONE = 0x00000006
        const val IME_ACTION_PREVIOUS = 0x00000007
        const val IME_FLAG_NO_EXTRACT_UI = 0x10000000
        const val IME_FLAG_NO_FULLSCREEN = 0x20000000
        const val IME_FLAG_NO_ENTER_ACTION = 0x40000000
        const val IME_FLAG_NO_PERSONALIZED_LEARNING = 0x1000000
        const val IME_MASK_ACTION = 0x000000ff
    }
}

open class InputMethodManager {

    private var lastHidden: IBinder? = null

    open fun hideSoftInputFromWindow(windowToken: IBinder?, flags: Int): Boolean {
        lastHidden = windowToken
        return true
    }

    open fun showSoftInput(view: View?, flags: Int): Boolean = true
    open fun showSoftInput(view: View?, flags: Int, resultReceiver: Any?): Boolean = true
    open fun toggleSoftInput(showFlags: Int, hideFlags: Int) {}
    open fun isActive(): Boolean = false
    open fun isAcceptingText(): Boolean = false
    open fun isFullscreenMode(): Boolean = false
    open fun restartInput(view: View?) {}
    open fun updateSelection(view: View?, selStart: Int, selEnd: Int, candidatesStart: Int, candidatesEnd: Int) {}
    open fun hideSoftInputFromWindow(windowToken: IBinder?, flags: Int, resultReceiver: Any?): Boolean =
        hideSoftInputFromWindow(windowToken, flags)

    open fun getInputMethodList(): List<Any> = emptyList()

    companion object {
        const val SHOW_IMPLICIT = 0x0001
        const val SHOW_FORCED = 0x0002
        const val HIDE_IMPLICIT_ONLY = 0x0001
        const val HIDE_NOT_ALWAYS = 0x0002
        const val RESULT_UNCHANGED_SHOWN = 0
        const val RESULT_UNCHANGED_HIDDEN = 1
        const val RESULT_SHOWN = 2
        const val RESULT_HIDDEN = 3
    }
}

/** `InputConnection`: no editable view exists on the desktop, so nothing is editable. */
interface InputConnection {
    fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean
    fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean
    fun finishComposingText(): Boolean
    fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean
    fun sendKeyEvent(event: android.view.KeyEvent?): Boolean
    fun getTextBeforeCursor(n: Int, flags: Int): CharSequence?
    fun getTextAfterCursor(n: Int, flags: Int): CharSequence?
    fun getSelectedText(flags: Int): CharSequence?
    fun getCursorCapsMode(reqModes: Int): Int
    fun performEditorAction(editorAction: Int): Boolean
    fun closeConnection()

    companion object {
        const val GET_TEXT_WITH_STYLES = 0x0001
        const val GET_EXTRACTED_TEXT_MONITOR = 0x0001
    }
}

open class BaseInputConnection(targetView: View?, fullEditor: Boolean) : InputConnection {

    private val text = StringBuilder()

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        this.text.append(text ?: "")
        return true
    }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean = true
    override fun finishComposingText(): Boolean = true
    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean = true
    override fun sendKeyEvent(event: android.view.KeyEvent?): Boolean = false
    override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence =
        text.toString().takeLast(n.coerceAtLeast(0))

    override fun getTextAfterCursor(n: Int, flags: Int): CharSequence = ""
    override fun getSelectedText(flags: Int): CharSequence = ""
    override fun getCursorCapsMode(reqModes: Int): Int = 0
    override fun performEditorAction(editorAction: Int): Boolean = false
    override fun closeConnection() {}
}

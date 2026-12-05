package android.app

import android.content.Context
import android.content.Intent
import android.view.Window

/**
 * `android.app.Activity` on the desktop.
 *
 * The Compose window is not an Activity, so nothing constructs one: ported code
 * reaches it only through `context as? Activity` (window flags, recreate, the
 * permission launchers' result paths). Making every one of those calls a
 * well-behaved no-op keeps the screens compiling and running — the same behaviour
 * they get on an Android build where the cast fails, except that
 * [getWindow] returns an object instead of nul.
 */
open class Activity : Context() {

    private var windowRef: Window = Window()

    /**
     * `intent` / `window` are properties, not `getIntent()`/`getWindow()` functions:
     * a val + function pair would clash on the JVM, and upstream only ever reads
     * them as properties (`(view.context as? Activity)?.window`).
     */
    var intent: Intent = Intent()

    val window: Window get() = windowRef

    var isFinishingState: Boolean = false
        private set

    var isDestroyedState: Boolean = false
        private set

    private var resultCode: Int = RESULT_CANCELED
    private var resultData: Intent? = null

    open fun setContentView(view: android.view.View?) {}
    open fun setContentView(layoutResId: Int) {}
    open fun addContentView(view: android.view.View?, params: android.view.ViewGroup.LayoutParams?) {}

    open fun runOnUiThread(action: Runnable) { action.run() }

    open fun recreate() {}

    /** Subclasses in the port (OAuthRedirectActivity) override the lifecycle hook. */
    open fun onCreate(savedInstanceState: android.os.Bundle?) {}

    /** `Activity.isChangingConfigurations`, read as a property by ChatScreen. */
    @get:JvmName("isChangingConfigurationsFlag")
    open val isChangingConfigurations: Boolean get() = false

    open fun finish() { isFinishingState = true }
    open fun isFinishing(): Boolean = isFinishingState
    open fun isDestroyed(): Boolean = isDestroyedState

    open fun onBackPressed() {}

    open fun startActivityForResult(intent: Intent, requestCode: Int) {}
    open fun startActivityForResult(intent: Intent, requestCode: Int, options: android.os.Bundle?) {}
    open fun setResult(resultCode: Int) { this.resultCode = resultCode }
    open fun setResult(resultCode: Int, data: Intent?) { this.resultCode = resultCode; this.resultData = data }
    open fun getResultCode(): Int = resultCode
    open fun getResultData(): Intent? = resultData

    open fun requestPermissions(permissions: Array<String>, requestCode: Int) {}
    open fun shouldShowRequestPermissionRationale(permission: String): Boolean = false

    open fun setRequestedOrientation(orientation: Int) {}
    open fun getRequestedOrientation(): Int = -1

    val windowManager: android.view.WindowManager get() = android.view.WindowManager()

    open fun onConfigurationChanged(newConfig: android.content.res.Configuration) {}
    open fun onNewIntent(intent: Intent) {}
    open fun onResume() {}
    open fun onPause() {}
    open fun onStart() {}
    open fun onStop() {}
    open fun onDestroy() {}

    open fun overridePendingTransition(enterAnim: Int, exitAnim: Int) {}

    companion object {
        const val RESULT_OK = -1
        const val RESULT_CANCELED = 0
        const val RESULT_FIRST_USER = 1
    }
}

/**
 * `android.app.Application`. The desktop entry point
 * (`com.openminis.desktop.MainKt`) drives the process, so this class only needs to
 * exist for the places upstream names it — lifecycle callback registration and
 * `Application.onCreate` overrides.
 */
open class Application : Context() {

    private val lifecycleCallbacks =
        mutableListOf<ActivityLifecycleCallbacks>()

    open fun onCreate() {}

    open fun onTerminate() {}

    open fun onLowMemory() {}

    open fun onTrimMemory(level: Int) {}

    open fun registerActivityLifecycleCallbacks(callbacks: ActivityLifecycleCallbacks) {
        lifecycleCallbacks += callbacks
    }

    open fun unregisterActivityLifecycleCallbacks(callbacks: ActivityLifecycleCallbacks) {
        lifecycleCallbacks -= callbacks
    }

    interface ActivityLifecycleCallbacks {
        fun onActivityCreated(activity: Activity, savedInstanceState: android.os.Bundle?) {}
        fun onActivityStarted(activity: Activity) {}
        fun onActivityResumed(activity: Activity) {}
        fun onActivityPaused(activity: Activity) {}
        fun onActivityStopped(activity: Activity) {}
        fun onActivitySaveInstanceState(activity: Activity, outState: android.os.Bundle) {}
        fun onActivityDestroyed(activity: Activity) {}
    }
}

/**
 * `android.app.Service`. Nothing binds a service on Windows — the agent runs on a
 * coroutine scope owned by the window — but the foreground-service code upstream
 * subclasses it, so the lifecycle hooks stay present and inert.
 */
open class Service : Context() {

    open fun onCreate() {}
    open fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY
    open fun onBind(intent: Intent?): android.os.IBinder? = null
    open fun onUnbind(intent: Intent?): Boolean = false
    open fun onDestroy() {}
    open fun onTaskRemoved(rootIntent: Intent?) {}

    open fun startForeground(id: Int, notification: Notification) {}
    open fun startForeground(id: Int, notification: Notification, serviceType: Int) {}
    open fun stopForeground(removeNotification: Boolean) {}
    open fun stopSelf() {}
    open fun stopSelf(startId: Int) {}

    companion object {
        const val START_STICKY = 1
        const val START_NOT_STICKY = 2
        const val START_REDELIVER_INTENT = 3
        const val START_STICKY_COMPATIBILITY = 0
        const val STOP_FOREGROUND_LEAVE = 0
    }
}

/**
 * `android.app.AlertDialog`: a builder plus a dialog object. The Windows port uses
 * Compose dialogs; this exists so the one upstream screen that constructs a
 * framework dialog still compiles (and shows its text through [AlertDialogListener]).
 */
open class AlertDialog protected constructor(private val context: Context) {

    var title: CharSequence? = null
    var message: CharSequence? = null
    var isShowingState: Boolean = false
        private set

    private var positive: Pair<CharSequence?, (() -> Unit)?>? = null
    private var negative: Pair<CharSequence?, (() -> Unit)?>? = null
    private var neutral: Pair<CharSequence?, (() -> Unit)?>? = null

    private var onShow: ((AlertDialog) -> Unit)? = null

    open fun show() {
        isShowingState = true
        val listener = AlertDialogListener.handler
        if (listener != null) runCatching { listener(this) } else println("[dialog] ${title ?: ""} — ${message ?: ""}")
    }

    open fun dismiss() { isShowingState = false }
    open fun cancel() { isShowingState = false }
    open fun isShowing(): Boolean = isShowingState
    open fun setCancelable(cancelable: Boolean) {}
    open fun setCanceledOnTouchOutside(cancelable: Boolean) {}
    open fun setOnDismissListener(listener: Any?) {}
    open fun setOnCancelListener(listener: Any?) {}
    open fun setOnShowListener(listener: Any?) {}

    /** The dialog's window; the ported screens only tint its background. */
    open val window: android.view.Window? get() = windowValueForDialog

    private val windowValueForDialog: android.view.Window by lazy { android.view.Window() }

    open fun getButton(which: Int): CharSequence? = when (which) {
        BUTTON_POSITIVE -> positive?.first
        BUTTON_NEGATIVE -> negative?.first
        else -> neutral?.first
    }

    open fun performClick(which: Int) {
        val action = when (which) {
            BUTTON_POSITIVE -> positive?.second
            BUTTON_NEGATIVE -> negative?.second
            else -> neutral?.second
        }
        dismiss()
        action?.invoke()
    }

    fun context(): Context = context

    class Builder(private val context: Context) {
        private val dialog = AlertDialog(context)

        fun setTitle(title: CharSequence?): Builder = apply { dialog.title = title }
        fun setTitle(resId: Int): Builder = apply { dialog.title = context.getString(resId) }
        fun setMessage(message: CharSequence?): Builder = apply { dialog.message = message }
        fun setMessage(resId: Int): Builder = apply { dialog.message = context.getString(resId) }
        fun setIcon(resId: Int): Builder = this
        fun setCancelable(cancelable: Boolean): Builder = this

        fun setPositiveButton(text: CharSequence?, listener: ((Any?, Int) -> Unit)?): Builder =
            apply { dialog.positive = text to listener?.let { l -> { l(dialog, BUTTON_POSITIVE) } } }

        fun setNegativeButton(text: CharSequence?, listener: ((Any?, Int) -> Unit)?): Builder =
            apply { dialog.negative = text to listener?.let { l -> { l(dialog, BUTTON_NEGATIVE) } } }

        fun setNeutralButton(text: CharSequence?, listener: ((Any?, Int) -> Unit)?): Builder =
            apply { dialog.neutral = text to listener?.let { l -> { l(dialog, BUTTON_NEUTRAL) } } }

        fun setPositiveButton(resId: Int, listener: ((Any?, Int) -> Unit)?): Builder =
            setPositiveButton(context.getString(resId), listener)

        fun setNegativeButton(resId: Int, listener: ((Any?, Int) -> Unit)?): Builder =
            setNegativeButton(context.getString(resId), listener)

        fun setNeutralButton(resId: Int, listener: ((Any?, Int) -> Unit)?): Builder =
            setNeutralButton(context.getString(resId), listener)

        fun setView(view: android.view.View?): Builder = this
        fun setOnCancelListener(listener: Any?) = this

        fun setOnShowListener(listener: Any?) = this

        fun setOnDismissListener(listener: Any?) = this

        fun create(): AlertDialog = dialog
        fun show(): AlertDialog = dialog.also { it.show() }
    }

    companion object {
        const val BUTTON_POSITIVE = -1
        const val BUTTON_NEGATIVE = -2
        const val BUTTON_NEUTRAL = -3
    }
}

/**
 * Where shown framework dialogs go. Left null, they print to the console; the
 * desktop shell can install a handler that raises a Compose dialog instead.
 */
object AlertDialogListener {
    var handler: ((AlertDialog) -> Unit)? = null
}

/**
 * `android.app.Presentation` — a secondary-display window. Windows has displays but
 * the port never presents on them, so this is inert.
 */
open class Presentation(context: Context, display: android.view.Display?) : AlertDialog(context) {
    open fun getDisplay(): android.view.Display? = null
}

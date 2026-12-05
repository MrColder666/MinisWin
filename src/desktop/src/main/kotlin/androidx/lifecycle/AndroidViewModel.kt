package androidx.lifecycle

import android.app.Application

/**
 * `androidx.lifecycle.AndroidViewModel` host-side counterpart.
 *
 * Android's artifact carries this class; the Compose Multiplatform
 * `lifecycle-viewmodel` does not (there is no `Application` on iOS/desktop).
 * The ported ViewModels (`BackupViewModel`, `RcloneDestinationsViewModel`)
 * extend it and call `getApplication()` to reach `Context`-level services,
 * which the desktop app backs with its own [android.app.Application] shim.
 */
open class AndroidViewModel(private val application: Application) : ViewModel() {

    @Suppress("UNCHECKED_CAST")
    fun <T : Application> getApplication(): T = application as T
}

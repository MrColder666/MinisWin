package com.openminis.app

import android.content.Context
import com.openminis.app.browser.BrowserTabPool
import com.openminis.app.data.MountedFoldersStore
import com.openminis.app.data.repository.BackgroundSettingsRepository
import com.openminis.app.data.repository.ChatRepository
import com.openminis.app.data.repository.MCPRepository
import com.openminis.app.data.repository.MemoryRepository
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.data.repository.SkillRepository
import com.openminis.app.sandbox.PRootKernel
import java.io.File

/**
 * The application object, for a build that has no `Application`.
 *
 * Upstream `MinisApp` is an Android `Application`: `onCreate` opens the Room
 * databases and assigns the repositories, and every screen reaches them through
 * `context.applicationContext as MinisApp`. A Compose Desktop process has no
 * Application and a single `DesktopContext`, so this object exists to keep the
 * ported call sites compiling and to hold the process-wide state that genuinely
 * is process-wide:
 *
 *  - the application-scoped [sharedBrowserTabPool] that shell-invoked
 *    `minis-browser-use` runs use, separate from each chat's own pool;
 *  - the repositories, created on first use from the same Room databases and
 *    directories the rest of the app uses (nothing is lazily faked — a failure
 *    surfaces as the exception the caller would get on Android).
 *
 * It is an [android.app.Application] (our shim subclass) for the same reason the
 * ported code casts a `Context` to it — `context.applicationContext as MinisApp` —
 * and because `DesktopVmFactory` hands it to ViewModels with an `Application`
 * constructor. `android.app.Application` extends the `Context` shim, so every
 * existing `as MinisApp` / `as Context` cast keeps working; there is no separate
 * Application instance, this object is the one Application-like context.
 */
object MinisApp : android.app.Application() {

    private const val TAG = "MinisApp"

    /**
     * True from the start: Windows has no half-built `Application` phase (no
     * safe-mode early return from `onCreate`), and every repository below is
     * created on demand. Callers that gate on this — a scheduled task deciding
     * whether the app layer is usable — must not skip work on a healthy desktop.
     */
    @Volatile
    var subsystemsInitialized: Boolean = true

    fun subsystemsReady(): Boolean = subsystemsInitialized

    /** The one Application-like context: this object plays that role. */
    override val applicationContext: Context get() = this

    private val chats by lazy { com.openminis.app.data.db.AppDatabase.getInstance(this) }
    private val providers by lazy { com.openminis.app.data.db.ProviderDatabase.getInstance(this) }

    val chatRepository: ChatRepository by lazy { ChatRepository(chats.chatDao()) }

    /** Environment-variable metadata + encrypted values (upstream `MinisApp` field). */
    val envVarRepository: com.openminis.app.data.repository.EnvVarRepository by lazy {
        com.openminis.app.data.repository.EnvVarRepository(this)
    }

    val providerRepository: ProviderRepository by lazy { ProviderRepository(this) }

    val skillRepository: SkillRepository by lazy { SkillRepository(this) }

    val mcpRepository: MCPRepository by lazy { MCPRepository(this) }

    /** Same directory the sandbox maps `/var/minis/memory` onto. */
    val memoryRepository: MemoryRepository by lazy { MemoryRepository(File(filesDir, "memory")) }

    val backgroundSettingsRepository: BackgroundSettingsRepository by lazy { BackgroundSettingsRepository(this) }

    val mountedFoldersStore: MountedFoldersStore by lazy { MountedFoldersStore(this) }

    /** Null when a repository could not be built (upstream: not initialized yet). */
    val chatRepositoryOrNull: ChatRepository?
        get() = if (subsystemsInitialized) runCatching { chatRepository }.getOrNull() else null

    val providerRepositoryOrNull: ProviderRepository?
        get() = if (subsystemsInitialized) runCatching { providerRepository }.getOrNull() else null

    /**
     * Browser pool for shell-invoked `minis-browser-use`: its own tabs, so a
     * CLI-driven page never collides with the chat the user is looking at.
     */
    val sharedBrowserTabPool: BrowserTabPool by lazy {
        BrowserTabPool(this).also { it.setSession("minis-browser-use") }
    }

    init {
        // The sandbox resolves user-mounted folders (and their read-only flag)
        // through PRootKernel; they must be the same instance the UI edits.
        runCatching { PRootKernel.mountedFoldersStore = mountedFoldersStore }
            .onFailure { android.util.Log.w(TAG, "mounted folders unavailable: ${it.message}") }
        // Persisted pause badges: loaded once, wherever the app object is first touched.
        runCatching { com.openminis.app.service.SessionBadgeStore.init(this) }
            .onFailure { android.util.Log.w(TAG, "badge store unavailable: ${it.message}") }
        // Tool permission levels: upstream loads its SharedPreferences in
        // Application.onCreate. Without this the Permissions screen started from the
        // registry defaults every run, so a NOT_ALLOWED tool quietly became BYPASS.
        runCatching { com.openminis.app.offload.OffloadPermissionManager.init(this) }
            .onFailure { android.util.Log.e(TAG, "offload permissions unavailable: ${it.message}") }

        // ---------------------------------------------------------- scheduled tasks
        // Upstream's Application.onCreate arms the persisted tasks and starts the
        // in-app timer, and its manifest is what delivers an AlarmManager fire to
        // ScheduledTaskAlarmReceiver. The desktop has neither, so both halves are done
        // here — off the main thread (the task store is on disk, and startup must not
        // wait for it) and logged with the number of tasks actually re-armed.
        runCatching { com.openminis.app.scheduled.AlarmDispatch.start(this) }
            .onFailure { android.util.Log.e(TAG, "scheduled tasks unavailable: ${it.message}") }
    }
}

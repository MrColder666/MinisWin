package com.openminis.desktop.platform

import android.content.Context
import com.openminis.app.MinisApp
import java.io.File

/**
 * The single Context instance the desktop build hands to upstream code that
 * expects one (preferences, file paths, string resources). There is no
 * Activity here, so it is a process-wide object.
 *
 * `applicationContext` returns the app-level [MinisApp] object, because
 * upstream code casts it (`context.applicationContext as MinisApp`) to reach
 * the repositories and the mounted-folders store.
 */
class DesktopContext : Context() {
    override val filesDir: File = AppPaths.root.toFile().also { it.mkdirs() }
    override val cacheDir: File = File(AppPaths.root.toFile(), "cache").also { it.mkdirs() }
    override val applicationContext: Context get() = MinisApp
}

val AppContext: Context = DesktopContext()

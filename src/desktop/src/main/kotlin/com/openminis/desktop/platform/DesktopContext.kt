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
 *
 * Since v0.8.3 the directories are **getters**, not `val`s: `main()` can move
 * the whole tree to `%TEMP%\Minis` when `%LOCALAPPDATA%` turns out to be
 * unwritable ([AppPaths.adoptFallbackRoot]), and a directory captured at
 * construction time would keep pointing at the root that just failed its probe
 * (this Context is created before the probe runs, and it is what AppLogger and
 * the dock's shells derive their paths from).
 */
class DesktopContext : Context() {
    override val filesDir: File get() = AppPaths.root.resolve("files").toFile().also { it.mkdirs() }
    override val cacheDir: File get() = AppPaths.root.resolve("cache").toFile().also { it.mkdirs() }
    override val applicationContext: Context get() = MinisApp
}

val AppContext: Context = DesktopContext()

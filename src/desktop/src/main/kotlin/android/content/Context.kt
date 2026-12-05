package android.content

import java.io.File

/**
 * `android.content.Context` on the desktop.
 *
 * Upstream passes Context around for file paths, preferences and string
 * resources. The desktop build has no Activity, so this class carries the
 * process-wide state directly; [com.openminis.desktop.platform.DesktopContext]
 * is the single instance the app uses.
 */
open class Context {

    open val applicationContext: Context get() = this
    open val packageName: String = "com.openminis.app"
    open val packageManager: android.content.pm.PackageManager = android.content.pm.PackageManager()
    open val contentResolver: ContentResolver = ContentResolver()

    open val filesDir: File = root().resolve("files").toFile()
    open val cacheDir: File = root().resolve("cache").toFile()
    open val noBackupFilesDir: File = root().resolve("no_backup").toFile()
    open val externalCacheDir: File? = root().resolve("external_cache").toFile()

    private val prefs = HashMap<String, SharedPreferences>()

    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        prefs.getOrPut(name) { FileSharedPreferences(root().resolve("prefs/$name.json").toFile()) }

    open fun getString(resId: Int): String = com.openminis.app.R.strings[resId] ?: ""

    open fun getString(resId: Int, vararg formatArgs: Any?): String =
        runCatching { String.format(getString(resId), *formatArgs) }.getOrDefault(getString(resId))

    open fun getDatabasePath(name: String): File = root().resolve("db/$name").toFile().also { it.parentFile?.mkdirs() }
    open fun getDir(name: String, mode: Int): File = root().resolve("app_$name").toFile().also { it.mkdirs() }
    open fun getFilesDir(): File = filesDir
    open fun getCacheDir(): File = cacheDir

    open fun deleteDatabase(name: String): Boolean = getDatabasePath(name).delete()
    open fun deleteFile(name: String): Boolean = filesDir.resolve(name).delete()
    open fun fileList(): Array<String> = filesDir.list() ?: emptyArray()

    open fun openFileInput(name: String) = filesDir.resolve(name).inputStream()
    open fun openFileOutput(name: String, mode: Int) = filesDir.resolve(name).outputStream()

    open fun startActivity(intent: Intent) {}
    open fun checkSelfPermission(permission: String): Int = 0
    open fun getSystemService(name: String): Any? = null
    open fun getColor(resId: Int): Int = 0xFF000000.toInt()

    companion object {
        const val MODE_PRIVATE = 0
        const val MODE_APPEND = 1
        const val MODE_MULTI_PROCESS = 4
        const val MODE_WORLD_READABLE = 2
        const val MODE_WORLD_WRITEABLE = 1

        /** %LOCALAPPDATA%\Minis, or ~/.minis off Windows. */
        fun root(): java.nio.file.Path =
            java.nio.file.Paths.get(
                System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"),
                "Minis",
            ).also { runCatching { java.nio.file.Files.createDirectories(it) } }
    }
}

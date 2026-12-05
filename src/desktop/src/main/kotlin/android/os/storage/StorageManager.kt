package android.os.storage

import java.io.File

/**
 * `android.os.storage.StorageManager`: the volumes Windows shows in Explorer.
 * Upstream asks whether removable storage exists before offering "write to SD card";
 * `File.listRoots()` answers that honestly on Windows (D:\\ and friends).
 */
open class StorageManager {

    open fun getStorageVolumes(): List<StorageVolume> =
        File.listRoots()?.mapNotNull { root -> runCatching { StorageVolume(root) }.getOrNull() } ?: emptyList()

    open fun getPrimaryStorageVolume(): StorageVolume? = getStorageVolumes().firstOrNull()

    open fun getStorageVolume(file: File): StorageVolume? = getStorageVolumes().firstOrNull()

    companion object {
        const val UUID_DEFAULT = "primary"
        const val ACTION_MANAGE_STORAGE = "android.os.storage.action.MANAGE_STORAGE"
    }
}

/** `StorageVolume`: a mounted root. */
class StorageVolume internal constructor(private val root: File) {

    fun getDirectory(): File = root
    fun getDescription(context: android.content.Context?): String = root.path
    fun getUuid(): String? = null
    fun getState(): String = "mounted"
    fun isRemovable(): Boolean = false
    fun isPrimary(): Boolean = true
    fun isEmulated(): Boolean = false
    fun getMediaStoreVolumeName(): String? = "external_primary"
    override fun toString(): String = "StorageVolume(${root.path})"
}

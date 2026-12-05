package android.os.storage

import java.io.File

/**
 * `android.os.storage.StorageManager`: the volumes Windows shows in Explorer.
 * Upstream asks whether removable storage exists before offering "write to SD card";
 * `File.listRoots()` answers that honestly on Windows (D:\\ and friends).
 */
open class StorageManager {

    open val storageVolumes: List<StorageVolume> get() =
        File.listRoots()?.mapNotNull { root -> runCatching { StorageVolume(root) }.getOrNull() } ?: emptyList()

    open val primaryStorageVolume: StorageVolume? get() = storageVolumes.firstOrNull()

    open fun getStorageVolume(file: File): StorageVolume? = storageVolumes.firstOrNull()

    companion object {
        const val UUID_DEFAULT = "primary"
        const val ACTION_MANAGE_STORAGE = "android.os.storage.action.MANAGE_STORAGE"
    }
}

/** `StorageVolume`: a mounted root. */
class StorageVolume internal constructor(private val root: File) {

    val directory: File get() = root
    fun getDescription(context: android.content.Context?): String = root.path
    val uuid: String? get() = null
    val state: String get() = "mounted"
    val isRemovable: Boolean get() = false
    val isPrimary: Boolean get() = true
    fun isEmulated(): Boolean = false
    fun getMediaStoreVolumeName(): String? = "external_primary"
    override fun toString(): String = "StorageVolume(${root.path})"
}

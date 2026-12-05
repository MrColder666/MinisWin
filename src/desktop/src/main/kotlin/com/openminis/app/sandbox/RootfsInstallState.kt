package com.openminis.app.sandbox

/**
 * Install phases the rootfs screen binds to (`RootfsManagementViewModel`
 * switches on every case). Same shape as the Android build so the ported UI is
 * unchanged.
 *
 * On Windows the "extract" phases never run: the sandbox root is a directory
 * tree, not a downloadable Alpine tarball. The type stays because the screen
 * renders progress from it.
 */
sealed class RootfsInstallState {
    object Idle : RootfsInstallState()
    object Preparing : RootfsInstallState()
    /** progress in 0f..1f. */
    data class Extracting(val progress: Float) : RootfsInstallState()
    object Finalizing : RootfsInstallState()
    object Installed : RootfsInstallState()
    data class Failed(val error: String) : RootfsInstallState()
}

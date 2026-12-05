package com.openminis.app.offload

/**
 * Endpoints the Shizuku-protocol setup screens link to.
 *
 * Upstream's backend also owns a binder connection to the manager app
 * (`Shizuku` / AXManager / Sui) and runs privileged commands through it. That
 * is Android binder IPC; there is nothing on Windows to connect to, so only the
 * user-facing links are kept — the screens still render, and tapping one opens
 * the project page for a device that could actually install it.
 */
object ShizukuBackend {
    const val SHIZUKU_GITHUB_URL = "https://github.com/RikkaApps/Shizuku/releases"
    const val AXMANAGER_GITHUB_URL = "https://github.com/fahrez182/AxManager/releases"
    const val SUI_GITHUB_URL = "https://github.com/RikkaApps/Sui"
}

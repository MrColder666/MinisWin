package com.openminis.app

/**
 * The Android build generates BuildConfig; the desktop build declares it here
 * with the same fields upstream reads.
 */
object BuildConfig {
    const val APPLICATION_ID = "com.openminis.app"
    const val BUILD_TYPE = "release"
    const val DEBUG = false
    const val DEV_TOOLS = false
    /**
     * `major*10000 + minor*100 + patch` of [VERSION_NAME] — the same encoding
     * the updater derives from a release tag (Windows releases carry no build
     * counter). Keep the two in sync when bumping the version: the update
     * badge and "skip this version" in `UpdateStateStore` compare these
     * integers, while the update itself is decided by [VERSION_NAME].
     */
    const val VERSION_CODE = 804
    const val VERSION_NAME = "0.8.4"
    const val RELEASE_REPO = "MrColder666/MinisWin"
    const val UPDATE_CHANNEL = "stable"
    const val SELF_UPDATE = true
    const val AUTO_UPDATE_CHECK = true
    const val IN_APP_INSTALL = true
    const val ANTHROPIC_OAUTH_IDENTIFIER_PROMPT = ""
}

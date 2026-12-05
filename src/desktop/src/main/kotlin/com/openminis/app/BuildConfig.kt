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
    const val VERSION_CODE = 1
    const val VERSION_NAME = "0.2.0"
    const val RELEASE_REPO = "MrColder666/MinisWin"
    const val UPDATE_CHANNEL = "stable"
    const val SELF_UPDATE = true
    const val AUTO_UPDATE_CHECK = true
    const val IN_APP_INSTALL = true
    const val ANTHROPIC_OAUTH_IDENTIFIER_PROMPT = ""
}

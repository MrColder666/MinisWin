package com.openminis.app.sandbox.offload

import com.openminis.app.sandbox.NativeOffloadResult

/**
 * Shared answer for every offload CLI the desktop cannot serve.
 *
 * The offload handlers exist so the Android build's guest-side tools
 * (`android-calendar`, `minis-model-use`, `android-shizuku-cli`, …) can call
 * back into the app. On Windows there is no guest and no Android framework
 * behind those names, so a handler answers this instead of inventing data:
 * a non-zero exit code, and a message the model can read and act on.
 */
internal fun desktopUnsupported(tool: String, detail: String): NativeOffloadResult = NativeOffloadResult(
    exitCode = 126,
    output = "$tool: not supported on desktop — $detail\n",
)

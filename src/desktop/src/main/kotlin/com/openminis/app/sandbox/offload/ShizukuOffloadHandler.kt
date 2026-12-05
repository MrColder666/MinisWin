package com.openminis.app.sandbox.offload

import android.content.Context
import com.openminis.app.sandbox.NativeOffloadHandler
import com.openminis.app.sandbox.NativeOffloadRequest
import com.openminis.app.sandbox.NativeOffloadResult

/**
 * `android-shizuku-cli` — privileged Android APIs through the Shizuku protocol.
 *
 * Shizuku is an Android binder service; Windows has no equivalent (elevation is
 * a UAC prompt, not a per-app shell). The handler therefore answers the same
 * "not supported" result the CLI would produce if no manager were installed,
 * rather than running anything in the host shell behind the user's back.
 */
class ShizukuOffloadHandler(private val context: Context) : NativeOffloadHandler {

    override fun handle(request: NativeOffloadRequest): NativeOffloadResult =
        desktopUnsupported("android-shizuku-cli", "Shizuku/AXManager/Sui are Android-only; there is no privileged shell to reach")
}

package com.openminis.app.sandbox.offload

import android.content.Context
import com.openminis.app.data.repository.ProviderRepository
import com.openminis.app.sandbox.NativeOffloadHandler
import com.openminis.app.sandbox.NativeOffloadRequest
import com.openminis.app.sandbox.NativeOffloadResult

/**
 * `minis-model-use` — call a pre-configured model from inside the shell.
 *
 * Upstream this is a guest CLI that reaches the app's providers through the
 * offload socket. Windows has no guest to shell out from, and the in-app
 * `minis-model-use` CLI is not part of this build, so the handler refuses with
 * a message that says where models CAN be used (the chat UI) instead of
 * pretending a call happened.
 */
class ModelUseOffloadHandler(
    private val context: Context,
    private val providerRepository: ProviderRepository,
) : NativeOffloadHandler {

    override fun handle(request: NativeOffloadRequest): NativeOffloadResult = desktopUnsupported(
        "minis-model-use",
        "the offline CLI path needs the Android offload socket; run models from the chat UI",
    )
}

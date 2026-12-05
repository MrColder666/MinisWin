package com.openminis.app.sandbox.offload

import com.openminis.app.data.repository.ChatRepository
import com.openminis.app.sandbox.NativeOffloadHandler
import com.openminis.app.sandbox.NativeOffloadRequest
import com.openminis.app.sandbox.NativeOffloadResult

/**
 * `minis-sessions-cli` — read/search chats from inside the shell.
 *
 * Same story as [ModelUseOffloadHandler]: the CLI lives in the Android guest and
 * talks to this process over the offload socket, which Windows does not have.
 * The repository is still taken (and kept) so a future desktop CLI can be wired
 * here without changing call sites.
 */
class SessionsOffloadHandler(
    private val repo: ChatRepository,
    private val isRunning: (String) -> Boolean = { com.openminis.app.service.SessionActivityTracker.isActive(it) },
    private val hasLiveJob: (String) -> Boolean = { false },
    private val titleRegenerator: (suspend (String) -> Boolean)? = null,
) : NativeOffloadHandler {

    override fun handle(request: NativeOffloadRequest): NativeOffloadResult = desktopUnsupported(
        "minis-sessions-cli",
        "the CLI runs inside the Android guest shell; browse chats in the app instead",
    )
}

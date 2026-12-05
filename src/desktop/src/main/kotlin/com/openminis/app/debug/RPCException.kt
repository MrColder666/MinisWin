package com.openminis.app.debug

/**
 * JSON-RPC error type of the debug surface. Upstream declares it inside
 * `DebugRPCHandler.kt` (not part of the desktop port, it needs the Android
 * WebSocket server); the ported `HeadlessChatRunner` and the chat-share debug
 * hooks throw it, so the desktop build gets the same class in the same package.
 */
class RPCException(val code: Int, message: String) : Exception(message)

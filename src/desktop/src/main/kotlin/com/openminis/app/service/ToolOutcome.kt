package com.openminis.app.service

/**
 * T-overlay-glyph-typed-outcome: typed outcome of a completed tool call.
 *
 * Copied from upstream `service/ToolOutcome.kt` because `ChatViewModel` maps a
 * finished `ToolBlockStatus` onto it and hands it to
 * [SessionActivityTracker.clearToolRunning]. The Android overlay that consumed
 * it is gone on desktop, but the value still types the last outcome the tracker
 * publishes, so the constant names must match exactly.
 *
 * - [Success]   – the tool returned a result the agent loop accepted.
 * - [Error]     – the tool threw, or was marked failed by the chat loop.
 * - [Timeout]   – the tool exceeded its watchdog timeout.
 * - [Cancelled] – the user cancelled mid-stream (Stop button, etc.).
 * - [Unknown]   – default for legacy callers / paths that don't supply one.
 */
enum class ToolOutcome {
    Success,
    Error,
    Timeout,
    Cancelled,
    Unknown,
}

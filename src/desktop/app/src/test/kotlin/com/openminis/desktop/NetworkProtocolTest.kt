// Copyright (C) OpenMinis contributors. Licensed under the GNU GPL v3 (see LICENSE).
package com.openminis.desktop

import com.openminis.desktop.net.DesktopHttp
import okhttp3.OkHttpClient
import okhttp3.Protocol
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Regression guard for the Windows streaming blocker: some middleboxes accept
 * an HTTP/2 connection, deliver the SSE response headers, then reset the stream
 * at a fixed ~3 s. The same turn over HTTP/1.1 completes, so every provider
 * client must be pinned to 1.1 unless the user turns the switch off.
 */
class NetworkProtocolTest {

    private fun withSetting(force: Boolean, body: (OkHttpClient) -> Unit) {
        val saved = DesktopHttp.settings
        try {
            DesktopHttp.update(saved.copy(forceHttp11 = force))
            body(DesktopHttp.harden(OkHttpClient()))
        } finally {
            DesktopHttp.update(saved)
        }
    }

    @Test
    fun pinsProviderClientsToHttp11ByDefault() = withSetting(force = true) { client ->
        assertEquals(listOf(Protocol.HTTP_1_1), client.protocols)
    }

    @Test
    fun keepsHttp2WhenTheSwitchIsOff() = withSetting(force = false) { client ->
        assertTrue(client.protocols.contains(Protocol.HTTP_2), "protocols=${client.protocols}")
    }
}

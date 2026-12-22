/*
 * Copyright (C) 2026 The OmniBoard Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.patrickgold.florisboard.ime.phone

import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HotspotTest {
    @Test
    fun `only a wifi access point counts as the hotspot`() {
        assertTrue(hasWifiHotspot(listOf("swlan0")))
        assertTrue(hasWifiHotspot(listOf("rndis0", "ap_br_swlan0")))
        assertFalse(hasWifiHotspot(emptyList()))
        assertFalse(hasWifiHotspot(listOf("rndis0", "ncm0", "bt-pan", "p2p-wlan0-3")))
    }

    @Test
    fun `a press in progress wins over the last report`() {
        assertEquals(HotspotState.UNKNOWN, hotspotStateOf(reported = null, target = null))
        assertEquals(HotspotState.TURNING_ON, hotspotStateOf(reported = false, target = true))
        assertEquals(HotspotState.TURNING_OFF, hotspotStateOf(reported = true, target = false))
        assertEquals(HotspotState.ON, hotspotStateOf(reported = true, target = null))
        assertEquals(HotspotState.OFF, hotspotStateOf(reported = false, target = null))
    }

    @Test
    fun `helper output is success only with its own marker`() {
        assertNull(HotspotShell.failureIn("WARNING: linker noise\nHOTSPOT_OK\n"))
        assertEquals("tethering error 14", HotspotShell.failureIn("HOTSPOT_ERROR tethering error 14\n"))
        assertEquals("no answer from the shell helper", HotspotShell.failureIn("Killed"))
    }

    @Test
    fun `helper command names the entry point app_process will load`() {
        assertEquals(
            "CLASSPATH='/data/app/x/base.apk' app_process / dev.patrickgold.florisboard.ime.phone.HotspotShell on",
            HotspotShell.command("/data/app/x/base.apk", "on"),
        )
        HotspotShell::class.java.getMethod("main", Array<String>::class.java)
    }

    @Test
    fun `a refused port is told apart from an unanswered prompt`() {
        assertEquals(
            PhoneShellResult.LoopbackOff,
            PhoneShell.classifyConnectFailure(IOException("connect", ConnectException("refused"))),
        )
        assertEquals(
            PhoneShellResult.NotAuthorized,
            PhoneShell.classifyConnectFailure(IOException("handshake", SocketTimeoutException())),
        )
    }
}

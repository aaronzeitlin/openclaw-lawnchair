package com.zeitlinfamily.openclawlauncher.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FullAppButtonTest {
    @Test fun opensWebOriginWithoutGatewayDetails() {
        assertEquals("https://chat.example/", fullAppOrigin(" WSS://chat.example/ws?key=private#thread "))
        assertEquals("https://home.example/", fullAppOrigin("https://home.example/api/websocket"))
        assertEquals("https://home.example/", fullAppOrigin("home.example"))
    }

    @Test fun preservesExplicitLocalTransportAndPort() {
        assertEquals("http://home.local:8123/", fullAppOrigin("http://home.local:8123"))
        assertEquals("http://[::1]:1234/", fullAppOrigin("ws://[::1]:1234/ws"))
        assertEquals("https://lab.local:8123/", fullAppOrigin("lab.local:8123"))
    }

    @Test fun rejectsInvalidEndpointsAndEmbeddedCredentials() {
        listOf("", "//elsewhere", "intent://app", "file:///tmp", "javascript:alert(1)",
            "https://user:secret@host", "https://", "wss://host:99999", "host:0",
            "https://one\\@two", "bad host").forEach { assertNull(it, fullAppOrigin(it)) }
    }
}

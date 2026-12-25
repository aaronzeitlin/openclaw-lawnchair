package com.zeitlinfamily.openclawlauncher.data.homeassistant

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeAssistantAuthManagerTest {

    @Test
    fun buildsSameOriginIndieAuthAuthorizeUrl() {
        val manager = HomeAssistantAuthManager()
        val url = manager.buildAuthorizeUrl("https://home.zeitlinfamily.com/")
        assertTrue(url.startsWith("https://home.zeitlinfamily.com/auth/authorize?"))
        assertTrue(url.contains("client_id=https%3A%2F%2Fhome.zeitlinfamily.com%2F"))
        assertTrue(url.contains("redirect_uri=https%3A%2F%2Fhome.zeitlinfamily.com%2F%3Fauth_callback%3D1"))
    }

    @Test
    fun exchangesCodeAndRefreshesToken() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"access_token":"ha-access-1","refresh_token":"ha-refresh-1","expires_in":1800}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"access_token":"ha-access-2","expires_in":1800}""")
        )
        server.start()
        try {
            val manager = HomeAssistantAuthManager()
            val baseUrl = server.url("/").toString()

            val exchanged = manager.exchangeCodeForTokens(baseUrl, "auth-code-123").getOrThrow()
            assertEquals("ha-access-1", exchanged.accessToken)
            assertEquals("ha-refresh-1", exchanged.refreshToken)

            val refreshed = manager.refreshAccessToken(baseUrl, "ha-refresh-1").getOrThrow()
            assertEquals("ha-access-2", refreshed.accessToken)

            val req1 = server.takeRequest()
            assertEquals("/auth/token", req1.path)
            assertTrue(req1.body.readUtf8().contains("grant_type=authorization_code"))
            val req2 = server.takeRequest()
            assertTrue(req2.body.readUtf8().contains("grant_type=refresh_token"))
        } finally {
            server.shutdown()
        }
    }
}

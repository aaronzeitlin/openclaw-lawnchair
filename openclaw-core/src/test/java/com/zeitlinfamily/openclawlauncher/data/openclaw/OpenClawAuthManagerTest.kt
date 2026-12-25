package com.zeitlinfamily.openclawlauncher.data.openclaw

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenClawAuthManagerTest {

    @Test
    fun createsPkceAuthorizeUrlWithS256Challenge() {
        val manager = OpenClawAuthManager()
        val req = manager.createPkceRequest("https://auth.zeitlinfamily.com/", "launcher-client-id")
        assertTrue(req.authorizeUrl.startsWith("https://auth.zeitlinfamily.com/authorize?"))
        assertTrue(req.authorizeUrl.contains("client_id=launcher-client-id"))
        assertTrue(req.authorizeUrl.contains("code_challenge_method=S256"))
        assertTrue(req.authorizeUrl.contains("redirect_uri=openclawlauncher%3A%2F%2Fclaw-auth"))
        assertTrue(req.codeVerifier.length >= 43)
    }

    @Test
    fun exchangesPkceCodeAndRefreshesIdToken() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"id_token":"jwt-id-1","refresh_token":"pocket-ref-1","expires_in":3600}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"id_token":"jwt-id-2","expires_in":3600}""")
        )
        server.start()
        try {
            val manager = OpenClawAuthManager()
            val issuer = server.url("/").toString().trimEnd('/')
            val pkce = manager.createPkceRequest(issuer, "launcher-client")

            val tokens = manager.exchangeCodeForTokens(
                issuerUrl = issuer,
                clientId = "launcher-client",
                code = "code-abc",
                returnedState = pkce.state
            ).getOrThrow()
            assertEquals("jwt-id-1", tokens.idToken)
            assertEquals("pocket-ref-1", tokens.refreshToken)

            val refreshed = manager.refreshTokens(issuer, "launcher-client", "pocket-ref-1").getOrThrow()
            assertEquals("jwt-id-2", refreshed.idToken)

            val req1 = server.takeRequest()
            assertEquals("/api/oidc/token", req1.path)
            val body1 = req1.body.readUtf8()
            assertTrue(body1.contains("grant_type=authorization_code"))
            assertTrue(body1.contains("code_verifier=${pkce.codeVerifier}"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun exchangesPkceWithPersistedVerifierAcrossFreshManagerInstance() = runBlocking {
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"id_token":"jwt-restarted","refresh_token":"ref-restarted","expires_in":3600}""")
        )
        server.start()
        try {
            val issuer = server.url("/").toString().trimEnd('/')
            val initial = OpenClawAuthManager()
            val pkce = initial.createPkceRequest(issuer, "launcher-client")

            // Simulate Android process death: fresh OpenClawAuthManager with no in-memory state
            val restarted = OpenClawAuthManager()
            val tokens = restarted.exchangeCodeForTokens(
                issuerUrl = issuer,
                clientId = "launcher-client",
                code = "code-xyz",
                returnedState = pkce.state,
                explicitVerifier = pkce.codeVerifier,
                expectedState = pkce.state
            ).getOrThrow()

            assertEquals("jwt-restarted", tokens.idToken)
            assertEquals("ref-restarted", tokens.refreshToken)

            // State mismatch must fail closed
            val mismatch = restarted.exchangeCodeForTokens(
                issuerUrl = issuer,
                clientId = "launcher-client",
                code = "code-xyz",
                returnedState = "wrong-state",
                explicitVerifier = pkce.codeVerifier,
                expectedState = pkce.state
            )
            assertTrue(mismatch.isFailure)

            // Blank expected state must also fail closed
            val blankState = restarted.exchangeCodeForTokens(
                issuerUrl = issuer,
                clientId = "launcher-client",
                code = "code-xyz",
                returnedState = pkce.state,
                explicitVerifier = pkce.codeVerifier,
                expectedState = ""
            )
            assertTrue(blankState.isFailure)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun oauth2ProxyCookieParserRejectsCsrfAndAcceptsSessionCookies() {
        assertTrue(com.zeitlinfamily.openclawlauncher.ui.hasValidOAuth2ProxySessionCookie("_oauth2_proxy=abc123"))
        assertTrue(com.zeitlinfamily.openclawlauncher.ui.hasValidOAuth2ProxySessionCookie("foo=bar; _oauth2_proxy_0=chunk1"))
        assertTrue(!com.zeitlinfamily.openclawlauncher.ui.hasValidOAuth2ProxySessionCookie("_oauth2_proxy_csrf=nonce123"))
        assertTrue(!com.zeitlinfamily.openclawlauncher.ui.hasValidOAuth2ProxySessionCookie("_oauth2_proxy="))
    }
}

package com.zeitlinfamily.openclawlauncher.data.update

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class AppUpdateManagerTest {
    @Test fun temporaryOutageRecoversButPermanentFailuresDoNotLoop() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val manager = AppUpdateManager()
            val url = server.url("/update.json").toString()
            server.enqueue(MockResponse().setResponseCode(530))
            server.enqueue(MockResponse().setBody("""{"versionCode":7,"versionName":"7","apkUrl":"https://example.com/a"}"""))
            assertEquals(7, manager.checkForUpdate(url, 6).getOrThrow()?.versionCode)
            server.enqueue(MockResponse().setResponseCode(530))
            server.enqueue(MockResponse().setResponseCode(530))
            val failure = manager.checkForUpdate(url, 6).exceptionOrNull()
            assertTrue(failure is FeedUnavailable && failure.message.orEmpty().contains("server unavailable"))
            server.enqueue(MockResponse().setResponseCode(403))
            server.enqueue(MockResponse().setResponseCode(503).setHeader("Retry-After", "90"))
            assertTrue(manager.checkForUpdate(url, 6).exceptionOrNull() is IllegalStateException)
            assertFalse((manager.checkForUpdate(url, 6).exceptionOrNull() as FeedUnavailable).retryNow)
            assertEquals(6, server.requestCount)
        }
    }


    @Test
    fun detectsNewerVersionAndIgnoresSameOrOlder() = runBlocking {
        val server = MockWebServer()
        val manifestBody = """
            {"versionCode":6,"versionName":"0.6.0","apkUrl":"https://example.com/app.apk","sha256":"abc","notes":"Test"}
        """.trimIndent()
        server.enqueue(MockResponse().setResponseCode(200).setBody(manifestBody))
        server.enqueue(MockResponse().setResponseCode(200).setBody(manifestBody))
        server.start()
        try {
            val manager = AppUpdateManager()
            val url = server.url("/update.json").toString()

            val available = manager.checkForUpdate(url, currentVersionCode = 5).getOrThrow()
            assertNotNull(available)
            assertEquals("0.6.0", available?.versionName)

            val upToDate = manager.checkForUpdate(url, currentVersionCode = 6).getOrThrow()
            assertNull(upToDate)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun downloadsAndVerifiesSha256AndRejectsTamperedApk() = runBlocking {
        val payload = "fake-apk-bytes-for-testing".toByteArray()
        val expectedSha = MessageDigest.getInstance("SHA-256")
            .digest(payload)
            .joinToString("") { "%02x".format(it) }

        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody(String(payload)))
        server.enqueue(MockResponse().setResponseCode(200).setBody(String(payload)))
        server.start()
        val tmpDir: File = Files.createTempDirectory("openclaw-update-test").toFile()
        try {
            val manager = AppUpdateManager()
            val apkUrl = server.url("/openclaw-launcher-debug.apk").toString()

            val goodManifest = UpdateManifest(6, "0.6.0", apkUrl, expectedSha)
            val downloaded = manager.downloadUpdate(goodManifest, tmpDir).getOrThrow()
            assertTrue(downloaded.exists())
            assertEquals(payload.size.toLong(), downloaded.length())

            val badManifest = UpdateManifest(6, "0.6.0", apkUrl, "0000000000000000")
            val failed = manager.downloadUpdate(badManifest, tmpDir)
            assertTrue(failed.isFailure)
        } finally {
            tmpDir.deleteRecursively()
            server.shutdown()
        }
    }

    @Test
    fun rejectsAndDeletesApkWhenSignatureVerificationFails() = runBlocking {
        val payload = "signed-apk-bytes".toByteArray()
        val expectedSha = MessageDigest.getInstance("SHA-256")
            .digest(payload)
            .joinToString("") { "%02x".format(it) }

        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody(String(payload)))
        server.enqueue(MockResponse().setResponseCode(200).setBody(String(payload)))
        server.start()
        val tmpDir: File = Files.createTempDirectory("openclaw-sig-test").toFile()
        try {
            val apkUrl = server.url("/openclaw-launcher-debug.apk").toString()
            val manifest = UpdateManifest(7, "0.7.0", apkUrl, expectedSha)

            val rejectingManager = AppUpdateManager(signatureVerifier = { false })
            val failed = rejectingManager.downloadUpdate(manifest, tmpDir)
            assertTrue(failed.isFailure)
            assertEquals(
                OtaSignatureVerifier.SIGNATURE_MISMATCH_MESSAGE,
                failed.exceptionOrNull()?.message
            )
            val expectedTarget = File(File(tmpDir, "updates"), "openclaw-launcher-7.apk")
            assertFalse(expectedTarget.exists())

            val acceptingManager = AppUpdateManager(signatureVerifier = { true })
            val ok = acceptingManager.downloadUpdate(manifest, tmpDir).getOrThrow()
            assertTrue(ok.exists())
        } finally {
            tmpDir.deleteRecursively()
            server.shutdown()
        }
    }
}

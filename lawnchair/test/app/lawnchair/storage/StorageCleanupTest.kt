package app.lawnchair.storage

import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StorageCleanupTest {
    @get:Rule
    val cache = TemporaryFolder()

    @Test
    fun warningOnlyForLowStorage() {
        assertFalse(lowStorage(0, 0))
        assertFalse(lowStorage(-1, 100))
        assertFalse(lowStorage(93_100_000_000L, 256_000_000_000L))
        assertTrue(lowStorage(4_999_999_999L, 256_000_000_000L))
        assertFalse(lowStorage(5_000_000_000L, 256_000_000_000L))
        assertFalse(lowStorage(5, 100))
        assertTrue(lowStorage(4, 100))
    }

    @Test
    fun scanIsReadOnlyAndCleanupPreservesUpcomingUpdatesAndTerminal() = runBlocking {
        val updates = cache.newFolder("updates")
        val terminal = cache.newFolder("terminal-ssh").resolve("profile").apply { writeText("keep") }
        val old = updates.resolve("openclaw-launcher-168.apk").apply { writeText("old") }
        val part = updates.resolve("openclaw-launcher-169.apk.part").apply { writeText("half") }
        val kept = listOf("openclaw-launcher-170.apk", "openclaw-launcher-170.apk.part", "other.apk", "openclaw-launcher-1.apk.bak")
            .map { updates.resolve(it).apply { writeText("keep") } }
        val link = Files.createSymbolicLink(updates.resolve("openclaw-launcher-167.apk").toPath(), terminal.toPath())
        var images = 10L
        val cleanup = StorageCleanup(cache.root, 169, { images }, { images = 0 })
        assertEquals(CleanupResult(17), cleanup.inspect())
        assertTrue(old.exists() && part.exists())
        assertEquals(10L, images)
        assertEquals(CleanupResult(17), cleanup.clear())
        assertFalse(old.exists() || part.exists())
        assertEquals(CleanupResult(0), cleanup.clear())
        assertTrue(Files.isSymbolicLink(link))
        (kept + terminal).forEach { assertEquals("keep", it.readText()) }
    }

    @Test
    fun skipsLinkedDirectoriesAndReportsCacheFailure() = runBlocking {
        val other = cache.newFolder("elsewhere")
        val kept = other.resolve("openclaw-launcher-168.apk").apply { writeText("keep") }
        Files.createSymbolicLink(cache.root.resolve("updates").toPath(), other.toPath())
        val cleanup = StorageCleanup(cache.root, 169, { 42L }, { error("busy") })
        assertEquals(CleanupResult(0, failed = true), cleanup.clear())
        assertEquals("keep", kept.readText())
    }
}

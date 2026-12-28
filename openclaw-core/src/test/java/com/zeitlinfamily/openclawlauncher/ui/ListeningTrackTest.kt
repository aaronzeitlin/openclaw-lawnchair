package com.zeitlinfamily.openclawlauncher.ui

import org.junit.Assert.*
import org.junit.Test

class ListeningTrackTest {
    private val song = ListeningTrack("Track", "Artist", 120000, true, 5, 5000, 1000, 1.5f)

    @Test fun shareUsesOnlyVerifiedTrackPathsOrEncodedSearch() {
        val id = "01AbCdefghijklmnopqrst"
        assertTrue(song.copy(mediaId = "spotify:track:$id").shareText().endsWith("https://open.spotify.com/track/$id"))
        assertTrue(song.copy(title = "A/B?", mediaId = "https://elsewhere").shareText()
            .endsWith("https://open.spotify.com/search/A%2FB%3F%20%E2%80%94%20Artist"))
    }

    @Test fun spotifyOnlyWhenNotificationAndControllerAgree() {
        val spotify = "com.spotify.music"
        assertTrue(SpotifyPanel.matches(spotify, spotify))
        assertFalse(SpotifyPanel.matches(spotify, null))
        assertFalse(SpotifyPanel.matches("another.app", spotify))
        assertFalse(SpotifyPanel.matches(spotify, "another.app"))
        assertFalse(SpotifyPanel.matches("com.spotify.music.debug", "com.spotify.music.debug"))
    }

    @Test fun cardTitleBridgesMissingMetadataAndYieldsToTheLiveTrack() {
        assertEquals("Card", trackTitle(null, StringBuilder("Card")))
        assertEquals("Card", trackTitle(" ", "Card"))
        assertEquals("New song", trackTitle(StringBuilder("New song"), "Card"))
        assertNull(trackTitle(null, " "))
        assertNull(trackTitle(null, null))
    }

    @Test fun progressionUsesMonotonicPlaybackSpeedAndStopsAtEndOrPause() {
        assertEquals(6500L, song.progress(2000))
        assertEquals(5000L, song.progress(800))
        assertEquals(120000L, song.progress(999999))
        assertEquals(5000L, song.copy(playing = false).progress(7000))
        assertEquals(5000L, song.copy(updated = 0).progress(7000))
        assertEquals(0L, song.copy(duration = -1).progress(7000))
    }

    @Test fun controlsRespectSessionCapabilities() {
        assertTrue(song.supports(1L or 8L))
        assertFalse(song.supports(2L))
        assertTrue(song.supports(4L))
    }

    @Test fun editableRequestIncludesOnlyBoundedQuotedMetadata() {
        val text = song.copy(title = "A\nB", artist = "XYZ".repeat(500)).draft()
        assertTrue(text.startsWith("Five more like \"A\\nB\" by \"XYZ"))
        assertTrue(text.length < 500)
        assertEquals(2, text.lines().size)
        assertFalse(song.copy(artist = "").draft().contains(" by "))
    }
}

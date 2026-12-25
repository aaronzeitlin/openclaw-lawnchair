package com.zeitlinfamily.openclawlauncher.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OtaSignatureVerifierTest {

    private val certA = "mock-signing-cert-alpha-v1".toByteArray()
    private val certB = "mock-signing-cert-beta-v2".toByteArray()
    private val certC = "mock-signing-cert-gamma-v3".toByteArray()
    private val certD = "mock-signing-cert-delta-v4".toByteArray()

    @Test
    fun matchingSingleCertificatePasses() {
        assertTrue(OtaSignatureVerifier.verifyCertBytes(listOf(certA), listOf(certA)))
    }

    @Test
    fun mismatchedCertificateFails() {
        assertFalse(OtaSignatureVerifier.verifyCertBytes(listOf(certA), listOf(certB)))
    }

    @Test
    fun emptyCertificateListsFail() {
        assertFalse(OtaSignatureVerifier.verifyCertBytes(emptyList(), listOf(certA)))
        assertFalse(OtaSignatureVerifier.verifyCertBytes(listOf(certA), emptyList()))
        assertFalse(OtaSignatureVerifier.verifyCertBytes(emptyList(), emptyList()))
        assertFalse(OtaSignatureVerifier.hasMatchingSigner(emptySet(), setOf("abcd")))
        assertFalse(OtaSignatureVerifier.hasMatchingSigner(setOf("abcd"), emptySet()))
        assertFalse(OtaSignatureVerifier.hasMatchingSigner(emptySet(), emptySet()))
    }

    @Test
    fun emptyByteArrayAndBlankDigestsFail() {
        assertFalse(OtaSignatureVerifier.verifyCertBytes(listOf(ByteArray(0)), listOf(ByteArray(0))))
        assertFalse(OtaSignatureVerifier.hasMatchingSigner(setOf("  ", ""), setOf("  ", "")))
    }

    @Test
    fun digestComparisonIsCaseInsensitive() {
        val digestA = OtaSignatureVerifier.sha256Hex(certA)
        assertEquals(64, digestA.length)
        assertTrue(
            OtaSignatureVerifier.hasMatchingSigner(
                installedDigests = setOf(digestA.uppercase()),
                candidateDigests = setOf(digestA.lowercase())
            )
        )
    }

    @Test
    fun multiSignerAndKeyRotationMatchingWorks() {
        // Installed has rotated lineage [A, B], candidate signed with B -> pass
        assertTrue(OtaSignatureVerifier.verifyCertBytes(listOf(certA, certB), listOf(certB)))
        // Installed has [A], candidate has dual-signed [A, C] -> pass
        assertTrue(OtaSignatureVerifier.verifyCertBytes(listOf(certA), listOf(certA, certC)))
        // Installed has [A, B], candidate has completely disjoint [C, D] -> fail
        assertFalse(OtaSignatureVerifier.verifyCertBytes(listOf(certA, certB), listOf(certC, certD)))
    }
}

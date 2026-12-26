package com.zeitlinfamily.openclawlauncher.data.tmux

import com.jcraft.jsch.HostKeyRepository
import com.zeitlinfamily.openclawlauncher.preferences.SecretStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TofuHostKeyRepositoryTest {

    private class FakeSecretStore : SecretStore {
        val data = mutableMapOf<String, String>()
        override fun get(key: String): String = data[key].orEmpty()
        override fun put(key: String, value: String) {
            data[key] = value
        }
        override fun remove(key: String) {
            data.remove(key)
        }
    }

    @Test
    fun trustsFirstKeyVerifiesSubsequentAndRejectsMismatch() {
        val store = FakeSecretStore()
        var trustedHost: String? = null
        var mismatchHost: String? = null
        val repo = TofuHostKeyRepository(
            store = store,
            onFirstTrust = { host, _ -> trustedHost = host },
            onKeyMismatch = { host, _, _ -> mismatchHost = host }
        )

        val keyV1 = "ssh-ed25519-key-bytes-v1".toByteArray()
        val keyV2 = "ssh-ed25519-key-bytes-v2".toByteArray()

        // First connection: TOFU trust
        assertEquals(HostKeyRepository.OK, repo.check("nacho-idea", keyV1))
        assertEquals("nacho-idea", trustedHost)

        // Second connection with same key: OK
        assertEquals(HostKeyRepository.OK, repo.check("NACHO-IDEA", keyV1))
        assertEquals(null, mismatchHost)

        // Connection with changed key: CHANGED (MITM protection)
        assertEquals(HostKeyRepository.CHANGED, repo.check("nacho-idea", keyV2))
        assertEquals("nacho-idea", mismatchHost)

        // Explicit reset allows trusting the new key
        repo.clearHost("nacho-idea")
        assertEquals(HostKeyRepository.OK, repo.check("nacho-idea", keyV2))
        assertTrue(TofuHostKeyRepository.sha256Fingerprint(keyV2).startsWith("SHA256:"))
    }

    @Test
    fun requiresTheApprovedFingerprintBeforePinning() {
        val store = FakeSecretStore()
        val original = "original".toByteArray()
        val other = "other".toByteArray()
        var approvedFingerprint: String? = null
        val repo = TofuHostKeyRepository(
            store = store,
            allowFirstTrust = { _, fingerprint -> fingerprint == approvedFingerprint }
        )

        assertEquals(HostKeyRepository.NOT_INCLUDED, repo.check("nacho-idea", original))
        approvedFingerprint = TofuHostKeyRepository.sha256Fingerprint(original)
        assertEquals(HostKeyRepository.NOT_INCLUDED, repo.check("nacho-idea", other))
        assertTrue(store.data.isEmpty())
        assertEquals(HostKeyRepository.OK, repo.check("nacho-idea", original))
        assertEquals(HostKeyRepository.CHANGED, repo.check("nacho-idea", other))
    }

    @Test
    fun failsClosedWhenPinnedKeyCannotBeDecrypted() {
        val corruptedStore = object : SecretStore {
            override fun get(key: String): String = ""
            override fun put(key: String, value: String) = Unit
            override fun remove(key: String) = Unit
            override fun contains(key: String): Boolean = true
        }
        var mismatchTriggered = false
        val repo = TofuHostKeyRepository(
            store = corruptedStore,
            onKeyMismatch = { _, _, _ -> mismatchTriggered = true }
        )

        assertEquals(HostKeyRepository.CHANGED, repo.check("nacho-idea", "new-key".toByteArray()))
        assertTrue(mismatchTriggered)
    }
}

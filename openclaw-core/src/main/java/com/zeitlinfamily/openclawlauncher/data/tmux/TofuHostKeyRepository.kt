package com.zeitlinfamily.openclawlauncher.data.tmux

import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.UserInfo
import com.zeitlinfamily.openclawlauncher.preferences.SecretStore
import java.security.MessageDigest
import java.util.Base64

/**
 * Trust-On-First-Use (TOFU) SSH [HostKeyRepository] backed by [SecretStore].
 *
 * - First connection to a host pins its public key and allows the connection.
 * - Subsequent connections verify exact key match; a changed key returns [HostKeyRepository.CHANGED]
 *   so JSch aborts the connection and protects against MITM attacks.
 * - Hosts can be explicitly reset via [clearHost] when a server is intentionally reprovisioned.
 */
class TofuHostKeyRepository(
    private val store: SecretStore,
    private val onFirstTrust: (host: String, fingerprint: String) -> Unit = { _, _ -> },
    private val onKeyMismatch: (host: String, expectedFp: String, actualFp: String) -> Unit = { _, _, _ -> },
    private val allowFirstTrust: (host: String, fingerprint: String) -> Boolean = { _, _ -> true }
) : HostKeyRepository {

    override fun check(host: String, key: ByteArray): Int {
        val normalizedHost = host.trim().lowercase()
        val encodedKey = Base64.getEncoder().encodeToString(key)
        val actualFp = sha256Fingerprint(key)
        val storageKey = storageKeyFor(normalizedHost)
        val stored = store.get(storageKey)

        if (stored.isBlank()) {
            // Fail closed if a pinned entry exists in storage but failed to decrypt
            if (store.contains(storageKey)) {
                onKeyMismatch(normalizedHost, "unreadable (keystore error)", actualFp)
                return HostKeyRepository.CHANGED
            }
            if (!allowFirstTrust(normalizedHost, actualFp)) return HostKeyRepository.NOT_INCLUDED
            store.put(storageKey, encodedKey)
            onFirstTrust(normalizedHost, actualFp)
            return HostKeyRepository.OK
        }

        if (stored == encodedKey) {
            return HostKeyRepository.OK
        }

        val expectedFp = runCatching {
            sha256Fingerprint(Base64.getDecoder().decode(stored))
        }.getOrDefault("unknown")
        onKeyMismatch(normalizedHost, expectedFp, actualFp)
        return HostKeyRepository.CHANGED
    }

    override fun add(hostkey: HostKey, ui: UserInfo?) {
        val normalizedHost = hostkey.host.trim().lowercase()
        store.put(storageKeyFor(normalizedHost), hostkey.key)
    }

    override fun remove(host: String, type: String?) {
        clearHost(host)
    }

    override fun remove(host: String, type: String?, key: ByteArray?) {
        clearHost(host)
    }

    fun clearHost(host: String) {
        val normalizedHost = host.trim().lowercase()
        store.remove(storageKeyFor(normalizedHost))
    }

    override fun getKnownHostsRepositoryID(): String = "openclaw-tofu-known-hosts"

    override fun getHostKey(): Array<HostKey> = emptyArray()

    override fun getHostKey(host: String, type: String?): Array<HostKey> = emptyArray()

    companion object {
        private const val KEY_PREFIX = "ssh_host_key_"

        fun storageKeyFor(host: String): String =
            KEY_PREFIX + host.trim().lowercase().replace(Regex("[^a-z0-9._:-]"), "_")

        fun sha256Fingerprint(key: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(key)
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
        }
    }
}

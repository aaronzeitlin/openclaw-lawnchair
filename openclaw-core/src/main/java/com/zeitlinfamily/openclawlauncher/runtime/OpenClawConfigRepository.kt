package com.zeitlinfamily.openclawlauncher.runtime

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.zeitlinfamily.openclawlauncher.core.BuildConfig
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAuthManager
import com.zeitlinfamily.openclawlauncher.data.openclaw.OpenClawAuthMode
import com.zeitlinfamily.openclawlauncher.data.tmux.SshDestination
import com.zeitlinfamily.openclawlauncher.data.tmux.deskDestination
import com.zeitlinfamily.openclawlauncher.data.update.AppUpdateManager
import com.zeitlinfamily.openclawlauncher.preferences.KeystoreSecretStore
import com.zeitlinfamily.openclawlauncher.preferences.SecretStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Uses the exact DataStore file name ("openclaw_launcher_settings") and preference/secret keys
 * from OpenClaw Launcher v0.15.0 so in-place upgrades preserve all credentials and settings.
 */
private val Context.openClawDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "openclaw_launcher_settings"
)

@Immutable
data class OpenClawConfig(
    val openClawUrl: String = "wss://claw.zeitlinfamily.com",
    val openClawAuthMode: OpenClawAuthMode = OpenClawAuthMode.OIDC_BEARER,
    val openClawCredential: String = "",
    val openClawOidcIssuer: String = OpenClawAuthManager.DEFAULT_ISSUER_URL,
    val openClawOidcClientId: String = BuildConfig.DEFAULT_OPENCLAW_OIDC_CLIENT_ID,
    val openClawRefreshToken: String = "",
    val openClawTokenExpiresAtMs: Long = 0L,
    val defaultAgentId: String = "owner",
    val homeAssistantUrl: String = "https://home.zeitlinfamily.com",
    val homeAssistantToken: String = "",
    val homeAssistantRefreshToken: String = "",
    val homeAssistantTokenExpiresAtMs: Long = 0L,
    val pinnedEntityIds: List<String> = DEFAULT_PINNED_ENTITIES,
    val sshHost: String = "nacho-idea",
    val sshAlias: String = "",
    val lastSshCommand: String = "",
    val sshUser: String = "az",
    val sshPassword: String = "",
    val sshPrivateKey: String = "",
    val updateFeedUrl: String = AppUpdateManager.DEFAULT_UPDATE_URL,
    val demoMode: Boolean = true
) {
    companion object {
        val DEFAULT_PINNED_ENTITIES: List<String> = listOf(
            "light.living_room",
            "light.landscape",
            "light.back_patio_string_lights",
            "lock.front_door",
            "vacuum.roborock_qrevo_curv",
            "media_player.living_room_tv"
        )
    }
}

@Immutable
data class OpenClawConfigPatch(
    val openClawUrl: String? = null,
    val openClawAuthMode: OpenClawAuthMode? = null,
    val openClawCredential: String? = null,
    val openClawOidcIssuer: String? = null,
    val openClawOidcClientId: String? = null,
    val defaultAgentId: String? = null,
    val homeAssistantUrl: String? = null,
    val homeAssistantToken: String? = null,
    val sshHost: String? = null,
    val sshAlias: String? = null,
    val lastSshCommand: String? = null,
    val sshUser: String? = null,
    val sshPassword: String? = null,
    val sshPrivateKey: String? = null,
    val updateFeedUrl: String? = null,
    val demoMode: Boolean? = null
)

internal fun OpenClawConfigPatch.changesGateway(current: OpenClawConfig): Boolean =
    (openClawUrl != null && openClawUrl.trim() != current.openClawUrl) ||
        (openClawAuthMode != null && openClawAuthMode != current.openClawAuthMode) ||
        (openClawOidcIssuer != null &&
            openClawOidcIssuer.trim().ifBlank { OpenClawAuthManager.DEFAULT_ISSUER_URL } != current.openClawOidcIssuer) ||
        (openClawOidcClientId != null && openClawOidcClientId.trim() != current.openClawOidcClientId)

internal fun OpenClawConfigPatch.changesHome(current: OpenClawConfig): Boolean =
    homeAssistantUrl != null && homeAssistantUrl.trim() != current.homeAssistantUrl

class OpenClawConfigRepository(
    private val context: Context,
    private val secrets: SecretStore = KeystoreSecretStore(context.applicationContext)
) {
    internal object Keys {
        val OPENCLAW_URL = stringPreferencesKey("openclaw_url")
        val OPENCLAW_AUTH_MODE = stringPreferencesKey("openclaw_auth_mode")
        val OPENCLAW_CREDENTIAL_LEGACY = stringPreferencesKey("openclaw_credential")
        val OPENCLAW_REFRESH_LEGACY = stringPreferencesKey("openclaw_refresh_token")
        val OPENCLAW_TOKEN_EXPIRES_AT = longPreferencesKey("openclaw_token_expires_at")
        val OPENCLAW_OIDC_ISSUER = stringPreferencesKey("openclaw_oidc_issuer")
        val OPENCLAW_OIDC_CLIENT_ID = stringPreferencesKey("openclaw_oidc_client_id")
        val DEFAULT_AGENT_ID = stringPreferencesKey("default_agent_id")
        val HA_URL = stringPreferencesKey("ha_url")
        val HA_TOKEN_LEGACY = stringPreferencesKey("ha_token")
        val HA_REFRESH_LEGACY = stringPreferencesKey("ha_refresh_token")
        val HA_TOKEN_EXPIRES_AT = longPreferencesKey("ha_token_expires_at")
        val PINNED_ENTITIES = stringSetPreferencesKey("pinned_entities")
        val PINNED_ENTITIES_ORDERED = stringPreferencesKey("pinned_entities_ordered")
        val SSH_HOST = stringPreferencesKey("ssh_host")
        val SSH_ALIAS = stringPreferencesKey("ssh_alias")
        val LAST_SSH_COMMAND = stringPreferencesKey("last_ssh_command")
        val SSH_USER = stringPreferencesKey("ssh_user")
        val UPDATE_FEED_URL = stringPreferencesKey("update_feed_url")
        val DEMO_MODE = booleanPreferencesKey("demo_mode")
    }

    internal object SecretKeys {
        const val OPENCLAW_CREDENTIAL = "openclaw_credential"
        const val OPENCLAW_REFRESH = "openclaw_refresh_token"
        const val HA_TOKEN = "ha_token"
        const val HA_REFRESH = "ha_refresh_token"
        const val SSH_PASSWORD = "ssh_password"
        const val SSH_PRIVATE_KEY = "ssh_private_key"
        const val PENDING_PKCE_SESSION = "pending_pkce_session"
    }

    @Serializable
    data class PendingPkceSession(
        val verifier: String,
        val state: String,
        val issuerUrl: String,
        val clientId: String,
        val gatewayUrl: String = ""
    )

    private val pkceJson = Json { ignoreUnknownKeys = true }

    private val appContext = context.applicationContext
    private val secretRevision = MutableStateFlow(0)

    val configFlow: Flow<OpenClawConfig> = combine(
        appContext.openClawDataStore.data,
        secretRevision
    ) { prefs, _ -> readConfig(prefs) }

    // The runtime's initial UI state is provisional. Wait for DataStore, even on a cold Home launch.
    internal suspend fun savedDeskDestination(): SshDestination? {
        val prefs = appContext.openClawDataStore.data.first()
        val defaults = OpenClawConfig()
        return deskDestination(prefs[Keys.SSH_USER] ?: defaults.sshUser, prefs[Keys.SSH_HOST] ?: defaults.sshHost)
    }

    private fun readConfig(prefs: Preferences): OpenClawConfig {
        val authMode = prefs[Keys.OPENCLAW_AUTH_MODE]
            ?.let { raw -> runCatching { OpenClawAuthMode.valueOf(raw) }.getOrNull() }
            ?: OpenClawAuthMode.OIDC_BEARER

        val defaults = OpenClawConfig()
        return OpenClawConfig(
            openClawUrl = prefs[Keys.OPENCLAW_URL] ?: defaults.openClawUrl,
            openClawAuthMode = authMode,
            openClawCredential = secrets.get(SecretKeys.OPENCLAW_CREDENTIAL)
                .ifBlank { prefs[Keys.OPENCLAW_CREDENTIAL_LEGACY].orEmpty() },
            openClawOidcIssuer = prefs[Keys.OPENCLAW_OIDC_ISSUER] ?: defaults.openClawOidcIssuer,
            openClawOidcClientId = prefs[Keys.OPENCLAW_OIDC_CLIENT_ID]
                ?.takeIf { it.isNotBlank() }
                ?: defaults.openClawOidcClientId,
            openClawRefreshToken = secrets.get(SecretKeys.OPENCLAW_REFRESH)
                .ifBlank { prefs[Keys.OPENCLAW_REFRESH_LEGACY].orEmpty() },
            openClawTokenExpiresAtMs = prefs[Keys.OPENCLAW_TOKEN_EXPIRES_AT] ?: 0L,
            defaultAgentId = prefs[Keys.DEFAULT_AGENT_ID] ?: defaults.defaultAgentId,
            homeAssistantUrl = prefs[Keys.HA_URL] ?: defaults.homeAssistantUrl,
            homeAssistantToken = secrets.get(SecretKeys.HA_TOKEN)
                .ifBlank { prefs[Keys.HA_TOKEN_LEGACY].orEmpty() },
            homeAssistantRefreshToken = secrets.get(SecretKeys.HA_REFRESH)
                .ifBlank { prefs[Keys.HA_REFRESH_LEGACY].orEmpty() },
            homeAssistantTokenExpiresAtMs = prefs[Keys.HA_TOKEN_EXPIRES_AT] ?: 0L,
            pinnedEntityIds = prefs[Keys.PINNED_ENTITIES_ORDERED]
                ?.let { deserializePinnedEntities(it) }
                ?: prefs[Keys.PINNED_ENTITIES]?.toList()?.sorted()
                ?: defaults.pinnedEntityIds,
            sshHost = prefs[Keys.SSH_HOST] ?: defaults.sshHost,
            sshAlias = prefs[Keys.SSH_ALIAS].orEmpty(),
            lastSshCommand = prefs[Keys.LAST_SSH_COMMAND].orEmpty(),
            sshUser = prefs[Keys.SSH_USER] ?: defaults.sshUser,
            sshPassword = secrets.get(SecretKeys.SSH_PASSWORD),
            sshPrivateKey = secrets.get(SecretKeys.SSH_PRIVATE_KEY),
            updateFeedUrl = prefs[Keys.UPDATE_FEED_URL] ?: defaults.updateFeedUrl,
            demoMode = prefs[Keys.DEMO_MODE] ?: true
        )
    }

    suspend fun saveConfig(config: OpenClawConfig) {
        applyPatch(
            OpenClawConfigPatch(
                openClawUrl = config.openClawUrl,
                openClawAuthMode = config.openClawAuthMode,
                openClawCredential = config.openClawCredential,
                openClawOidcIssuer = config.openClawOidcIssuer,
                openClawOidcClientId = config.openClawOidcClientId,
                defaultAgentId = config.defaultAgentId,
                homeAssistantUrl = config.homeAssistantUrl,
                homeAssistantToken = config.homeAssistantToken,
                sshHost = config.sshHost,
                sshAlias = config.sshAlias,
                lastSshCommand = config.lastSshCommand,
                sshUser = config.sshUser,
                sshPassword = config.sshPassword,
                sshPrivateKey = config.sshPrivateKey,
                updateFeedUrl = config.updateFeedUrl,
                demoMode = config.demoMode
            )
        )
    }

    suspend fun applyPatch(patch: OpenClawConfigPatch) {
        var secretsChanged = false
        patch.sshPassword?.let {
            secrets.put(SecretKeys.SSH_PASSWORD, it)
            secretsChanged = true
        }
        patch.sshPrivateKey?.let {
            secrets.put(SecretKeys.SSH_PRIVATE_KEY, it)
            secretsChanged = true
        }

        appContext.openClawDataStore.edit { prefs ->
            val current = readConfig(prefs)
            val gatewayChanged = patch.changesGateway(current)
            val homeChanged = patch.changesHome(current)
            // A form can contain credentials from before a token rotation. Require a
            // separate sign-in after changing destinations, even for a nonempty form.
            val clawCredential = patch.openClawCredential?.trim()?.takeUnless {
                gatewayChanged || it == current.openClawCredential
            }
            val haCredential = patch.homeAssistantToken?.trim()?.takeUnless {
                homeChanged || it == current.homeAssistantToken
            }
            patch.openClawUrl?.let { prefs[Keys.OPENCLAW_URL] = it.trim() }
            patch.openClawAuthMode?.let { prefs[Keys.OPENCLAW_AUTH_MODE] = it.name }
            if (gatewayChanged || clawCredential != null) {
                secrets.put(SecretKeys.OPENCLAW_CREDENTIAL, clawCredential.orEmpty())
                secrets.put(SecretKeys.OPENCLAW_REFRESH, "")
                prefs.remove(Keys.OPENCLAW_CREDENTIAL_LEGACY)
                prefs.remove(Keys.OPENCLAW_REFRESH_LEGACY)
                prefs.remove(Keys.OPENCLAW_TOKEN_EXPIRES_AT)
                secretsChanged = true
            }
            patch.openClawOidcIssuer?.let {
                prefs[Keys.OPENCLAW_OIDC_ISSUER] = it.trim().ifBlank { OpenClawAuthManager.DEFAULT_ISSUER_URL }
            }
            patch.openClawOidcClientId?.let { prefs[Keys.OPENCLAW_OIDC_CLIENT_ID] = it.trim() }
            patch.defaultAgentId?.let { prefs[Keys.DEFAULT_AGENT_ID] = it.trim().ifBlank { "owner" } }
            patch.homeAssistantUrl?.let { prefs[Keys.HA_URL] = it.trim() }
            if (homeChanged || haCredential != null) {
                secrets.put(SecretKeys.HA_TOKEN, haCredential.orEmpty())
                secrets.put(SecretKeys.HA_REFRESH, "")
                prefs.remove(Keys.HA_TOKEN_LEGACY)
                prefs.remove(Keys.HA_REFRESH_LEGACY)
                prefs.remove(Keys.HA_TOKEN_EXPIRES_AT)
                secretsChanged = true
            }
            patch.sshHost?.let { prefs[Keys.SSH_HOST] = it.trim().ifBlank { "nacho-idea" } }
            patch.sshAlias?.let { prefs[Keys.SSH_ALIAS] = it.trim() }
            patch.lastSshCommand?.let { prefs[Keys.LAST_SSH_COMMAND] = it.trim() }
            patch.sshUser?.let { prefs[Keys.SSH_USER] = it.trim().ifBlank { "az" } }
            patch.updateFeedUrl?.let { prefs[Keys.UPDATE_FEED_URL] = it.trim() }
            patch.demoMode?.let { prefs[Keys.DEMO_MODE] = it }
        }

        if (secretsChanged) {
            secretRevision.value++
        }
    }

    suspend fun saveOpenClawOidcTokens(
        idToken: String,
        refreshToken: String?,
        expiresAtMs: Long,
        issuerUrl: String,
        clientId: String,
        gatewayUrl: String,
        refreshing: OpenClawConfig? = null
    ): Boolean {
        var saved = false
        appContext.openClawDataStore.edit { prefs ->
            val current = readConfig(prefs)
            if (current.openClawUrl != gatewayUrl || current.openClawOidcIssuer != issuerUrl ||
                current.openClawOidcClientId != clientId
            ) return@edit
            if (refreshing != null && (current.demoMode || current.openClawAuthMode != OpenClawAuthMode.OIDC_BEARER ||
                    current.openClawRefreshToken != refreshing.openClawRefreshToken ||
                    current.openClawCredential != refreshing.openClawCredential)
            ) return@edit
            secrets.put(SecretKeys.OPENCLAW_CREDENTIAL, idToken)
            secrets.put(SecretKeys.OPENCLAW_REFRESH, refreshToken?.takeIf { it.isNotBlank() } ?: refreshing?.openClawRefreshToken.orEmpty())
            prefs[Keys.OPENCLAW_AUTH_MODE] = OpenClawAuthMode.OIDC_BEARER.name
            prefs.remove(Keys.OPENCLAW_CREDENTIAL_LEGACY)
            prefs.remove(Keys.OPENCLAW_REFRESH_LEGACY)
            prefs[Keys.OPENCLAW_TOKEN_EXPIRES_AT] = expiresAtMs
            prefs[Keys.DEMO_MODE] = false
            saved = true
        }
        if (saved) secretRevision.value++
        return saved
    }

    suspend fun saveHomeAssistantOAuthTokens(
        accessToken: String,
        refreshToken: String?,
        expiresAtMs: Long,
        homeUrl: String,
        refreshing: OpenClawConfig? = null
    ): Boolean {
        var saved = false
        appContext.openClawDataStore.edit { prefs ->
            val current = readConfig(prefs)
            if (current.homeAssistantUrl != homeUrl) return@edit
            if (refreshing != null && (current.demoMode ||
                    current.homeAssistantRefreshToken != refreshing.homeAssistantRefreshToken ||
                    current.homeAssistantToken != refreshing.homeAssistantToken)
            ) return@edit
            secrets.put(SecretKeys.HA_TOKEN, accessToken)
            secrets.put(SecretKeys.HA_REFRESH, refreshToken?.takeIf { it.isNotBlank() } ?: refreshing?.homeAssistantRefreshToken.orEmpty())
            prefs.remove(Keys.HA_TOKEN_LEGACY)
            prefs.remove(Keys.HA_REFRESH_LEGACY)
            prefs[Keys.HA_TOKEN_EXPIRES_AT] = expiresAtMs
            prefs[Keys.DEMO_MODE] = false
            saved = true
        }
        if (saved) secretRevision.value++
        return saved
    }

    suspend fun saveOpenClawCookie(cookie: String, gatewayUrl: String): Boolean {
        var saved = false
        appContext.openClawDataStore.edit { prefs ->
            if (readConfig(prefs).openClawUrl != gatewayUrl) return@edit
            secrets.put(SecretKeys.OPENCLAW_CREDENTIAL, cookie)
            secrets.put(SecretKeys.OPENCLAW_REFRESH, "")
            prefs[Keys.OPENCLAW_AUTH_MODE] = OpenClawAuthMode.COOKIE.name
            prefs.remove(Keys.OPENCLAW_CREDENTIAL_LEGACY)
            prefs.remove(Keys.OPENCLAW_REFRESH_LEGACY)
            prefs.remove(Keys.OPENCLAW_TOKEN_EXPIRES_AT)
            prefs[Keys.DEMO_MODE] = false
            saved = true
        }
        if (saved) secretRevision.value++
        return saved
    }

    fun savePendingPkceSync(session: PendingPkceSession) {
        secrets.put(SecretKeys.PENDING_PKCE_SESSION, pkceJson.encodeToString(session))
    }

    fun peekPendingPkce(): PendingPkceSession? {
        val raw = secrets.get(SecretKeys.PENDING_PKCE_SESSION)
        if (raw.isBlank()) return null
        return runCatching { pkceJson.decodeFromString<PendingPkceSession>(raw) }.getOrNull()
    }

    fun clearPendingPkce() {
        secrets.put(SecretKeys.PENDING_PKCE_SESSION, "")
    }

    suspend fun clearOpenClawAuth() {
        appContext.openClawDataStore.edit { prefs ->
            secrets.put(SecretKeys.OPENCLAW_CREDENTIAL, "")
            secrets.put(SecretKeys.OPENCLAW_REFRESH, "")
            secrets.put(SecretKeys.PENDING_PKCE_SESSION, "")
            prefs.remove(Keys.OPENCLAW_CREDENTIAL_LEGACY)
            prefs.remove(Keys.OPENCLAW_REFRESH_LEGACY)
            prefs.remove(Keys.OPENCLAW_TOKEN_EXPIRES_AT)
        }
        secretRevision.value++
    }

    suspend fun clearHomeAssistantAuth() {
        appContext.openClawDataStore.edit { prefs ->
            secrets.put(SecretKeys.HA_TOKEN, "")
            secrets.put(SecretKeys.HA_REFRESH, "")
            prefs.remove(Keys.HA_TOKEN_LEGACY)
            prefs.remove(Keys.HA_REFRESH_LEGACY)
            prefs.remove(Keys.HA_TOKEN_EXPIRES_AT)
        }
        secretRevision.value++
    }

    suspend fun togglePinnedEntity(entityId: String) {
        appContext.openClawDataStore.edit { prefs ->
            val current = prefs[Keys.PINNED_ENTITIES_ORDERED]
                ?.let { deserializePinnedEntities(it) }
                ?: prefs[Keys.PINNED_ENTITIES]?.toList()?.sorted()
                ?: OpenClawConfig.DEFAULT_PINNED_ENTITIES
            val updated = togglePinnedEntityInList(current, entityId)
            prefs[Keys.PINNED_ENTITIES_ORDERED] = serializePinnedEntities(updated)
            prefs.remove(Keys.PINNED_ENTITIES)
        }
    }

    companion object {
        const val MAX_PINNED_ENTITIES = 8

        fun serializePinnedEntities(items: List<String>): String =
            items.asSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(",")

        fun deserializePinnedEntities(raw: String?): List<String> =
            raw?.split(',')
                ?.asSequence()
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.distinct()
                ?.toList()
                ?: emptyList()

        fun togglePinnedEntityInList(
            current: List<String>,
            entityId: String,
            maxPinned: Int = MAX_PINNED_ENTITIES
        ): List<String> {
            val clean = entityId.trim()
            if (clean.isEmpty()) return current
            return if (clean in current) {
                current.filterNot { it == clean }
            } else if (current.size >= maxPinned) {
                current
            } else {
                current + clean
            }
        }
    }
}

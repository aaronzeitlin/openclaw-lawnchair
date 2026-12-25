package com.zeitlinfamily.openclawlauncher.ui

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.zeitlinfamily.openclawlauncher.data.homeassistant.HomeAssistantAuthManager
import com.zeitlinfamily.openclawlauncher.ui.theme.LauncherColors

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun OpenClawSignInOverlay(
    openClawUrl: String,
    onSignedIn: (cookie: String) -> Unit,
    onDismiss: () -> Unit
) {
    val httpsOrigin = remember(openClawUrl) {
        HomeAssistantAuthManager.normalizeHttpBaseUrl(openClawUrl)
    }
    val expectedOriginUri = remember(httpsOrigin) { android.net.Uri.parse(httpsOrigin) }
    var captured by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }

    fun tryCaptureCookie(url: String? = null, force: Boolean = false) {
        if (captured) return
        val cm = CookieManager.getInstance()
        cm.flush()
        val cookie = cm.getCookie(httpsOrigin).orEmpty()
        val hasSessionCookie = hasValidOAuth2ProxySessionCookie(cookie)
        val parsed = url?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() }
        val landedOnApp = parsed != null &&
            sameOrigin(parsed, expectedOriginUri) &&
            !(parsed.path.orEmpty().startsWith("/oauth2/", ignoreCase = true))
        if ((hasSessionCookie && (landedOnApp || force)) || (force && cookie.isNotBlank())) {
            captured = true
            onSignedIn(cookie)
        }
    }

    Surface(
        color = LauncherColors.SolidObsidian,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sign in to OpenClaw",
                        style = MaterialTheme.typography.titleMedium,
                        color = LauncherColors.TextPrimary
                    )
                    Text(
                        text = httpsOrigin,
                        style = MaterialTheme.typography.labelMedium,
                        color = LauncherColors.OpenClawCyan
                    )
                }
                TextButton(onClick = { tryCaptureCookie(force = true) }) {
                    Text("Use Session", color = LauncherColors.OpenClawCyan)
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = LauncherColors.TextSecondary
                    )
                }
            }

            if (isLoading) {
                LinearProgressIndicator(
                    color = LauncherColors.OpenClawCyan,
                    trackColor = LauncherColors.Surface,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                factory = { context ->
                    WebView(context).apply {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) {
                            WebSettingsCompat.setWebAuthenticationSupport(
                                settings,
                                WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP
                            )
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val scheme = request?.url?.scheme?.lowercase()
                                return scheme != "http" && scheme != "https"
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                isLoading = true
                                tryCaptureCookie(url = url, force = false)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                isLoading = false
                                tryCaptureCookie(url = url, force = false)
                            }
                        }
                        loadUrl("$httpsOrigin/")
                    }
                }
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HomeAssistantSignInOverlay(
    authorizeUrl: String,
    onAuthCode: (code: String) -> Unit,
    onDismiss: () -> Unit
) {
    val expectedRedirectUri = remember(authorizeUrl) {
        runCatching {
            val authUri = android.net.Uri.parse(authorizeUrl)
            authUri.getQueryParameter("redirect_uri")?.let { android.net.Uri.parse(it) } ?: authUri
        }.getOrNull()
    }
    val expectedState = remember(authorizeUrl) {
        runCatching { android.net.Uri.parse(authorizeUrl).getQueryParameter("state") }.getOrNull()
    }
    var handled by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }

    fun maybeCaptureCode(uri: android.net.Uri?): Boolean {
        if (handled || uri == null) return false
        if (expectedRedirectUri != null && !sameOrigin(uri, expectedRedirectUri)) return false
        if (uri.getQueryParameter("auth_callback") != "1") return false
        if (!expectedState.isNullOrBlank() && uri.getQueryParameter("state") != expectedState) return false
        val code = uri.getQueryParameter("code")
        if (!code.isNullOrBlank()) {
            handled = true
            onAuthCode(code)
            return true
        }
        return false
    }

    Surface(
        color = LauncherColors.SolidObsidian,
        modifier = Modifier.fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sign in to Home Assistant",
                        style = MaterialTheme.typography.titleMedium,
                        color = LauncherColors.TextPrimary
                    )
                    Text(
                        text = "OAuth2 — automatic token refresh",
                        style = MaterialTheme.typography.labelMedium,
                        color = LauncherColors.HomeEmerald
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = LauncherColors.TextSecondary
                    )
                }
            }

            if (isLoading) {
                LinearProgressIndicator(
                    color = LauncherColors.HomeEmerald,
                    trackColor = LauncherColors.Surface,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                factory = { context ->
                    WebView(context).apply {
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) {
                            WebSettingsCompat.setWebAuthenticationSupport(
                                settings,
                                WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_APP
                            )
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val target = request?.url ?: return true
                                if (maybeCaptureCode(target)) return true
                                val scheme = target.scheme?.lowercase()
                                return scheme != "http" && scheme != "https"
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                super.onPageStarted(view, url, favicon)
                                isLoading = true
                                if (url != null && maybeCaptureCode(android.net.Uri.parse(url))) {
                                    view?.stopLoading()
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                isLoading = false
                                if (url != null) {
                                    maybeCaptureCode(android.net.Uri.parse(url))
                                }
                            }
                        }
                        loadUrl(authorizeUrl)
                    }
                }
            )
        }
    }
}

private fun sameOrigin(a: android.net.Uri, b: android.net.Uri): Boolean {
    val schemeA = a.scheme?.lowercase() ?: return false
    val schemeB = b.scheme?.lowercase() ?: return false
    val hostA = a.host?.lowercase() ?: return false
    val hostB = b.host?.lowercase() ?: return false
    if (schemeA != schemeB || hostA != hostB) return false
    val portA = if (a.port != -1) a.port else if (schemeA == "https") 443 else 80
    val portB = if (b.port != -1) b.port else if (schemeB == "https") 443 else 80
    return portA == portB
}

private val OAuth2ProxySessionCookieRegex = Regex("^_oauth2_proxy(_\\d+)?$", RegexOption.IGNORE_CASE)

internal fun hasValidOAuth2ProxySessionCookie(cookieHeader: String): Boolean {
    if (cookieHeader.isBlank()) return false
    return cookieHeader.split(';').any { part ->
        val eq = part.indexOf('=')
        if (eq <= 0) return@any false
        val name = part.substring(0, eq).trim()
        val value = part.substring(eq + 1).trim()
        value.isNotEmpty() && OAuth2ProxySessionCookieRegex.matches(name)
    }
}

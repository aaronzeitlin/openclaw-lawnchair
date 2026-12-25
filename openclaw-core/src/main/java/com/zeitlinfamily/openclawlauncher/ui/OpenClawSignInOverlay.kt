package com.zeitlinfamily.openclawlauncher.ui

import android.annotation.SuppressLint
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
    var captured by remember { mutableStateOf(false) }

    fun tryCaptureCookie(force: Boolean = false) {
        if (captured) return
        val cm = CookieManager.getInstance()
        cm.flush()
        val cookie = cm.getCookie(httpsOrigin).orEmpty()
        val hasOAuthCookie = cookie.contains("_oauth2_proxy=", ignoreCase = true)
        if (hasOAuthCookie || (force && cookie.isNotBlank())) {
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
                            ): Boolean = false

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
                                if (url != null && url.startsWith(httpsOrigin, ignoreCase = true)) {
                                    tryCaptureCookie(force = false)
                                }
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
    var handled by remember { mutableStateOf(false) }

    fun maybeCaptureCode(uri: android.net.Uri?): Boolean {
        if (handled || uri == null) return false
        val code = uri.getQueryParameter("code")
        if (uri.getQueryParameter("auth_callback") == "1" && !code.isNullOrBlank()) {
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
                            ): Boolean = maybeCaptureCode(request?.url)

                            override fun onPageFinished(view: WebView?, url: String?) {
                                super.onPageFinished(view, url)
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

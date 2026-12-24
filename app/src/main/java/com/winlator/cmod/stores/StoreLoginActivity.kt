package com.winlator.cmod.stores

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import com.winlator.cmod.R
import com.winlator.cmod.steam.ImmersiveSteamActivity
import com.winlator.cmod.ui.theme.WinZTheme
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class StoreLoginActivity : ImmersiveSteamActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = LudashiStore.find(intent.getStringExtra("store")) ?: run { finish(); return }
        if (!store.enabled(this) || StoreSessions.paused) { finish(); return }
        StoreSessions.fresh(store)
        setContent {
            WinZTheme {
                when (store) {
                    LudashiStore.ITCH -> ItchKeySignIn()
                    LudashiStore.EPIC -> EpicOAuthSignIn()
                }
            }
        }
    }

    @Composable
    private fun ItchKeySignIn() {
        var token by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf("") }
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(uiStr(R.string.store_sign_in, "itch.io"), style = MaterialTheme.typography.headlineMedium)
            Text(uiStr(R.string.store_itch_key_help))
            OutlinedButton(onClick = { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ItchApi.KEYS))) }) {
                Text(uiStr(R.string.store_itch_open_keys))
            }
            OutlinedTextField(
                token, { token = it },
                enabled = !busy,
                label = { Text(uiStr(R.string.store_itch_key)) },
                visualTransformation = PasswordVisualTransformation(),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button(enabled = token.isNotBlank() && !busy, onClick = {
                busy = true; error = ""
                lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) { runCatching { ItchApi.signIn(applicationContext, token) } }
                    busy = false
                    result.onSuccess { token = ""; setResult(Activity.RESULT_OK); finish() }
                        .onFailure { error = it.message.orEmpty() }
                }
            }) { Text(uiStr(R.string.store_sign_in, "itch.io")) }
            TextButton(enabled = !busy, onClick = { finish() }) { Text(uiStr(R.string.cancel)) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Composable
    private fun EpicOAuthSignIn() {
        var manualMode by remember { mutableStateOf(false) }
        var manualCode by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf("") }
        var exchanged by remember { mutableStateOf(false) }

        fun submitCode(raw: String) {
            if (exchanged || busy) return
            val parsed = EgsAuth.parseAuthorizationCode(raw) ?: return
            exchanged = true
            busy = true
            error = ""
            lifecycleScope.launch {
                val result = withContext(Dispatchers.IO) { runCatching { EgsAuth.signInWithCode(applicationContext, parsed) } }
                busy = false
                result.onSuccess {
                    setResult(Activity.RESULT_OK)
                    finish()
                }.onFailure {
                    exchanged = false
                    error = it.message ?: "Epic Games sign-in failed"
                }
            }
        }

        Column(Modifier.fillMaxSize()) {
            Surface(tonalElevation = 2.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        uiStr(R.string.store_sign_in, LudashiStore.EPIC.title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(enabled = !busy, onClick = { manualMode = !manualMode }) {
                        Text(uiStr(if (manualMode) R.string.egs_use_webview else R.string.egs_manual_code_toggle))
                    }
                    TextButton(enabled = !busy, onClick = { finish() }) {
                        Text(uiStr(R.string.cancel))
                    }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error.isNotBlank()) {
                Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            }

            if (manualMode) {
                Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(uiStr(R.string.egs_login_help), style = MaterialTheme.typography.bodyMedium)
                    OutlinedButton(onClick = { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(EgsAuth.LOGIN_URL))) }) {
                        Text(uiStr(R.string.egs_open_browser))
                    }
                    OutlinedTextField(
                        value = manualCode,
                        onValueChange = { manualCode = it },
                        enabled = !busy,
                        label = { Text(uiStr(R.string.egs_paste_code)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        enabled = manualCode.isNotBlank() && !busy,
                        onClick = { submitCode(manualCode) }
                    ) {
                        Text(uiStr(R.string.store_sign_in, LudashiStore.EPIC.title))
                    }
                }
            } else {
                AndroidView(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    val url = request.url.toString()
                                    if (request.isForMainFrame) {
                                        EgsAuth.parseAuthorizationCode(url)?.let {
                                            submitCode(it)
                                            return true
                                        }
                                    }
                                    return false
                                }

                                override fun onPageFinished(view: WebView, url: String?) {
                                    super.onPageFinished(view, url)
                                    if (url != null && url.contains(EgsAuth.REDIRECT_PATH)) {
                                        view.evaluateJavascript("(document.body && document.body.innerText) || ''") { raw ->
                                            val unescaped = raw
                                                ?.trim()
                                                ?.removeSurrounding("\"")
                                                ?.replace("\\\"", "\"")
                                                ?.replace("\\n", "\n")
                                                ?.replace("\\\\", "\\")
                                                .orEmpty()
                                            EgsAuth.parseAuthorizationCode(unescaped)?.let { submitCode(it) }
                                        }
                                    }
                                }
                            }
                            loadUrl(EgsAuth.LOGIN_URL)
                        }
                    },
                    onRelease = { view ->
                        view.stopLoading()
                        view.destroy()
                    }
                )
            }
        }
    }
}

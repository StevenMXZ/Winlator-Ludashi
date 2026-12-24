package com.winlator.cmod.stores

import android.content.Context
import android.util.Base64
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import java.time.Instant

/**
 * OAuth2 session and token lifecycle for Epic Games Store.
 */
internal object EgsAuth {
    private const val STORE_CLIENT_ID = "34a02cf8f4414e29b15921876da36f9a"
    private const val STORE_CLIENT_SECRET = "daafbccc737745039dffe53d94fc76cf"
    private const val TOKEN_ENDPOINT = "https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/token"
    private const val EXCHANGE_ENDPOINT = "https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/exchange"
    private const val VERIFY_ENDPOINT = "https://account-public-service-prod03.ol.epicgames.com/account/api/oauth/verify"

    const val REDIRECT_PATH = "/id/api/redirect"
    const val REDIRECT_URL = "https://www.epicgames.com/id/api/redirect?clientId=$STORE_CLIENT_ID&responseType=code"
    const val LOGIN_URL = "https://www.epicgames.com/id/login?redirectUrl=https%3A%2F%2Fwww.epicgames.com%2Fid%2Fapi%2Fredirect%3FclientId%3D$STORE_CLIENT_ID%26responseType%3Dcode"
    const val AGENT = "UELauncher/16.12.1-36818661+++Portal+Release-Live Windows/10.0.19045.1.256.64bit"

    private val refreshLock = Any()

    private fun basicHeader(): String {
        val raw = "$STORE_CLIENT_ID:$STORE_CLIENT_SECRET".toByteArray(Charsets.UTF_8)
        return "Basic " + Base64.encodeToString(raw, Base64.NO_WRAP)
    }

    fun parseAuthorizationCode(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("{")) {
            val json = runCatching { JSONObject(trimmed) }.getOrNull()
            val code = json?.optString("authorizationCode")?.takeIf { it.isNotBlank() }
            if (code != null) return code
        }
        val jsonMatch = Regex("\"authorizationCode\"\\s*:\\s*\"([A-Za-z0-9_-]{8,128})\"").find(trimmed)
        if (jsonMatch != null) return jsonMatch.groupValues[1]
        val queryMatch = Regex("[?&]code=([A-Za-z0-9_-]{8,128})").find(trimmed)
        if (queryMatch != null) return queryMatch.groupValues[1]
        if (Regex("^[A-Za-z0-9_-]{16,128}$").matches(trimmed)) return trimmed
        return null
    }

    fun signInWithCode(context: Context, rawInput: String): JSONObject {
        val code = parseAuthorizationCode(rawInput) ?: error("Invalid Epic Games authorization code")
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("token_type", "eg1")
            .build()
        val payload = postToken(context, form)
        persistSession(context, payload)
        return payload
    }

    fun accessToken(context: Context, forceRefresh: Boolean = false): String {
        synchronized(refreshLock) {
            val saved = StoreVault.load(context, LudashiStore.EPIC) ?: error("Sign in to Epic Games first")
            val token = saved.optString("access_token")
            val expiresAt = saved.optLong("expires_at", 0L)
            if (!forceRefresh && token.isNotBlank() && expiresAt > System.currentTimeMillis() + 120_000L) {
                return token
            }
            val refresh = saved.optString("refresh_token").takeIf { it.isNotBlank() }
                ?: error("Epic Games session expired. Please sign in again.")
            val form = FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", refresh)
                .add("token_type", "eg1")
                .build()
            val refreshed = try {
                postToken(context, form)
            } catch (e: Exception) {
                if (token.isNotBlank() && expiresAt > System.currentTimeMillis()) return token
                throw IllegalStateException("Epic Games session expired. Please sign in again.", e)
            }
            persistSession(context, refreshed, saved)
            return refreshed.getString("access_token")
        }
    }

    fun accountId(context: Context): String =
        StoreVault.load(context, LudashiStore.EPIC)?.optString("account").orEmpty()

    fun displayName(context: Context): String =
        StoreVault.load(context, LudashiStore.EPIC)?.optString("username").orEmpty()

    fun requestExchangeCode(context: Context): String {
        val token = accessToken(context)
        val req = Request.Builder()
            .url(EXCHANGE_ENDPOINT)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", AGENT)
            .get()
            .build()
        val json = StoreNetwork.request(context, LudashiStore.EPIC, req) { resp ->
            JSONObject(resp.body?.string() ?: error("Empty exchange response"))
        }
        return json.optString("code").takeIf { it.isNotBlank() }
            ?: error("Could not obtain Epic exchange code")
    }

    /**
     * Requests a short-lived exchange code on a background thread using a dedicated short-timeout
     * client so it safely succeeds even when called from XServerDisplayActivity on the main thread
     * after StoreSessions.pauseForGame().
     */
    fun requestExchangeCodeForLaunch(context: Context): String {
        val app = context.applicationContext
        val exec = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
            Thread(r, "egs-launch-auth").apply { isDaemon = true }
        }
        return try {
            exec.submit(java.util.concurrent.Callable {
                val saved = StoreVault.load(app, LudashiStore.EPIC) ?: return@Callable ""
                val client = okhttp3.OkHttpClient.Builder()
                    .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                    .build()
                var token = saved.optString("access_token")
                val expiresAt = saved.optLong("expires_at", 0L)
                if (token.isBlank() || expiresAt <= System.currentTimeMillis() + 120_000L) {
                    val refresh = saved.optString("refresh_token")
                    if (refresh.isNotBlank()) {
                        val form = FormBody.Builder()
                            .add("grant_type", "refresh_token")
                            .add("refresh_token", refresh)
                            .add("token_type", "eg1")
                            .build()
                        val refreshReq = Request.Builder()
                            .url(TOKEN_ENDPOINT)
                            .header("Authorization", basicHeader())
                            .header("User-Agent", AGENT)
                            .post(form)
                            .build()
                        client.newCall(refreshReq).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val payload = JSONObject(resp.body?.string() ?: "{}")
                                if (payload.has("access_token")) {
                                    persistSession(app, payload, saved)
                                    token = payload.getString("access_token")
                                }
                            }
                        }
                    }
                }
                if (token.isBlank()) return@Callable ""
                val req = Request.Builder()
                    .url(EXCHANGE_ENDPOINT)
                    .header("Authorization", "Bearer $token")
                    .header("User-Agent", AGENT)
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        android.util.Log.w("EgsAuth", "Exchange code HTTP ${resp.code}")
                        return@Callable ""
                    }
                    JSONObject(resp.body?.string() ?: "{}").optString("code")
                }
            }).get(7, java.util.concurrent.TimeUnit.SECONDS)
        } catch (e: Exception) {
            android.util.Log.w("EgsAuth", "Could not fetch Epic exchange code for launch", e)
            ""
        } finally {
            exec.shutdownNow()
        }
    }

    fun verifySession(context: Context): Boolean = runCatching {
        val token = accessToken(context)
        val req = Request.Builder()
            .url(VERIFY_ENDPOINT)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", AGENT)
            .get()
            .build()
        StoreNetwork.request(context, LudashiStore.EPIC, req) { it.isSuccessful }
    }.getOrDefault(false)

    private fun postToken(context: Context, form: FormBody): JSONObject {
        val req = Request.Builder()
            .url(TOKEN_ENDPOINT)
            .header("Authorization", basicHeader())
            .header("User-Agent", AGENT)
            .post(form)
            .build()
        return StoreNetwork.request(context, LudashiStore.EPIC, req) { resp ->
            JSONObject(resp.body?.string() ?: error("Empty Epic OAuth response"))
        }
    }

    private fun persistSession(context: Context, payload: JSONObject, previous: JSONObject? = null) {
        val access = payload.getString("access_token")
        val refresh = payload.optString("refresh_token").ifBlank { previous?.optString("refresh_token").orEmpty() }
        val account = payload.optString("account_id").ifBlank { previous?.optString("account").orEmpty() }
        val user = payload.optString("displayName").ifBlank { previous?.optString("username").orEmpty() }
        val expiresAt = parseExpiry(payload)
        val record = JSONObject()
            .put("access_token", access)
            .put("refresh_token", refresh)
            .put("account", account)
            .put("username", user)
            .put("expires_at", expiresAt)
        StoreVault.save(context, LudashiStore.EPIC, record)
    }

    private fun parseExpiry(payload: JSONObject): Long {
        val iso = payload.optString("expires_at")
        if (iso.isNotBlank()) {
            runCatching { return Instant.parse(iso).toEpochMilli() }
        }
        val seconds = payload.optLong("expires_in", 3600L)
        return System.currentTimeMillis() + seconds * 1000L
    }
}

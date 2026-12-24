package com.winlator.cmod.stores

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.input.gamepadFocusRing
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

internal data class EgsFriend(
    val accountId: String,
    val displayName: String,
    val alias: String = "",
    val status: String = ""
)

/**
 * Epic Games friends list fetcher (works both in the Store Hub and in-game sidebar).
 */
internal object EgsFriends {
    private const val FRIENDS_BASE = "https://friends-public-service-prod.ol.epicgames.com/friends/api/v1"
    private const val ACCOUNT_LOOKUP = "https://account-public-service-prod03.ol.epicgames.com/account/api/public/account"

    val friends = MutableStateFlow<List<EgsFriend>>(emptyList())
    val loading = MutableStateFlow(false)
    val error = MutableStateFlow("")

    private val directClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    fun refresh(context: Context) {
        val app = context.applicationContext
        if (!LudashiStore.EPIC.enabled(app)) return
        loading.value = true
        error.value = ""
        try {
            val saved = StoreVault.load(app, LudashiStore.EPIC)
            val accountId = saved?.optString("account").orEmpty()
            val token = saved?.optString("access_token").orEmpty()
            if (accountId.isBlank() || token.isBlank()) {
                friends.value = emptyList()
                error.value = "Sign in to Epic Games to view friends."
                return
            }

            val summaryReq = Request.Builder()
                .url("$FRIENDS_BASE/${Uri.encode(accountId)}/summary?displayNames=true")
                .header("Authorization", "Bearer $token")
                .header("User-Agent", EgsAuth.AGENT)
                .get()
                .build()

            val summaryJson = directClient.newCall(summaryReq).execute().use { resp ->
                if (!resp.isSuccessful) error("Epic friends HTTP ${resp.code}")
                JSONObject(resp.body?.string() ?: "{}")
            }

            val rawList = summaryJson.optJSONArray("friends") ?: JSONArray()
            val ids = mutableListOf<String>()
            val aliases = mutableMapOf<String, String>()
            for (i in 0 until rawList.length()) {
                val entry = rawList.optJSONObject(i) ?: continue
                val id = entry.optString("accountId")
                if (id.isNotBlank()) {
                    ids.add(id)
                    val alias = entry.optString("alias")
                    if (alias.isNotBlank()) aliases[id] = alias
                }
            }

            val names = mutableMapOf<String, String>()
            ids.chunked(50).forEach { chunk ->
                runCatching {
                    val query = chunk.joinToString("&") { "accountId=${Uri.encode(it)}" }
                    val req = Request.Builder()
                        .url("$ACCOUNT_LOOKUP?$query")
                        .header("Authorization", "Bearer $token")
                        .header("User-Agent", EgsAuth.AGENT)
                        .get()
                        .build()
                    directClient.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val arr = JSONArray(resp.body?.string() ?: "[]")
                            for (i in 0 until arr.length()) {
                                val obj = arr.optJSONObject(i) ?: continue
                                val id = obj.optString("id")
                                val dn = obj.optString("displayName")
                                if (id.isNotBlank() && dn.isNotBlank()) names[id] = dn
                            }
                        }
                    }
                }
            }

            val result = ids.map { id ->
                val display = names[id].orEmpty().ifBlank { aliases[id].orEmpty().ifBlank { id.take(10) } }
                EgsFriend(accountId = id, displayName = display, alias = aliases[id].orEmpty())
            }.sortedBy { it.displayName.lowercase(Locale.ROOT) }

            friends.value = result
        } catch (e: Exception) {
            error.value = e.message ?: "Could not load Epic friends"
        } finally {
            loading.value = false
        }
    }
}

@Composable
fun EpicFriendsScreen(embedded: Boolean = false, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val list by EgsFriends.friends.collectAsState()
    val isLoading by EgsFriends.loading.collectAsState()
    val err by EgsFriends.error.collectAsState()

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { EgsFriends.refresh(context) }
    }

    Column(modifier.fillMaxSize().padding(horizontal = if (embedded) 4.dp else 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                "Epic Games · ${uiStr(R.string.steam_friends)}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            IconButton(
                enabled = !isLoading,
                onClick = { scope.launch(Dispatchers.IO) { EgsFriends.refresh(context) } },
                modifier = Modifier.gamepadFocusRing(10.dp)
            ) {
                Icon(Icons.Outlined.Refresh, uiStr(R.string.steam_ui_refresh))
            }
        }
        if (isLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (err.isNotBlank()) {
            Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 4.dp))
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (list.isEmpty() && !isLoading && err.isBlank()) {
                item {
                    Text(
                        uiStr(R.string.steam_friends_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }
            items(list, key = { it.accountId }) { friend ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            Modifier
                                .size(34.dp)
                                .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Outlined.Person, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(18.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                friend.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (friend.alias.isNotBlank() && friend.alias != friend.displayName) {
                                Text(
                                    friend.alias,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

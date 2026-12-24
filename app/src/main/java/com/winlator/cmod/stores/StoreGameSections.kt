package com.winlator.cmod.stores

import android.content.Context
import android.os.Environment
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.steam.StoreGlideImage
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Shared SteamOS-style game details section (Overview / DLCs / Screenshots / Saves / Achievements)
 * used below the fold in Epic & GOG Big Picture hubs and inside StoreDetailActivity.
 */
@Composable
fun StoreGameSectionsPanel(
    storeId: String,
    gameId: String,
    title: String,
    record: JSONObject,
    installed: Boolean,
    modifier: Modifier = Modifier,
    onOpenLocalSaves: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isEpic = storeId == LudashiStore.EPIC.id
    val gameObj = remember(record) { record.optJSONObject("game") }
    val meta = remember(gameObj, record) { gameObj?.optJSONObject("metadata") ?: record }
    val namespace = remember(meta) { meta.optString("namespace") }
    val cloudFolder = remember(meta) { meta.optString("cloudSaveFolder") }
    val info = remember(meta, record) {
        record.optJSONObject("information")
            ?: meta.optJSONObject("information")
            ?: JSONObject()
    }
    val description = remember(info) { info.optString("description").trim() }
    val developer = remember(info) { info.optString("developer").trim() }
    val releaseDate = remember(info) {
        val raw = info.optString("releaseDate").ifBlank { info.optString("release_date") }.trim()
        val match = Regex("\\d{4}-\\d{2}-\\d{2}").find(raw)
        match?.value.orEmpty()
    }

    val tabs = remember(isEpic) {
        buildList {
            add("overview" to "Info")
            add("news" to uiStr(R.string.steam_store_news))
            add("dlcs" to uiStr(R.string.steam_store_dlc))
            add("prints" to uiStr(R.string.steam_store_media))
            add("saves" to uiStr(R.string.ui_saves))
            if (isEpic) add("achievements" to uiStr(R.string.egs_achievements_title))
        }
    }
    var selectedTab by remember(storeId, gameId) { mutableStateOf("overview") }

    val screenshots by produceState<List<File>>(emptyList(), title, gameId) {
        value = withContext(Dispatchers.IO) { findLocalScreenshots(title) }
    }
    val storeArtUrls = remember(meta, gameObj) {
        listOfNotNull(
            meta.optString("heroImage").takeIf { it.isNotBlank() },
            gameObj?.optString("image")?.takeIf { it.isNotBlank() }
        ).distinct()
    }
    val dlcs = remember(meta, record) { extractDlcs(meta, record) }

    val epicFriends by EgsFriends.friends.collectAsState()
    LaunchedEffect(isEpic, selectedTab) {
        if (selectedTab == "news" && isEpic && epicFriends.isEmpty() && LudashiStore.EPIC.enabled(context)) {
            withContext(Dispatchers.IO) { runCatching { EgsFriends.refresh(context) } }
        }
    }

    val gameNews by produceState<org.json.JSONArray?>(null, title, selectedTab) {
        if (selectedTab != "news") return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val appId = com.winlator.cmod.steam.SteamStoreMetadata.findSteamAppIdByTitle(title)
                if (appId != null) com.winlator.cmod.steam.SteamStoreMetadata.fetchNews(appId)
                else fetchEpicBlogNews(title)
            }.getOrDefault(org.json.JSONArray())
        }
    }

    var achievements by remember(namespace) { mutableStateOf<List<EgsAchievementItem>?>(null) }
    var loadingAch by remember(namespace) { mutableStateOf(false) }
    var cloudBusy by remember(gameId) { mutableStateOf(false) }

    LaunchedEffect(selectedTab, namespace) {
        if (selectedTab == "achievements" && isEpic && namespace.isNotBlank() && achievements == null) {
            loadingAch = true
            achievements = withContext(Dispatchers.IO) { EgsAchievements.load(context, namespace) }
            loadingAch = false
        }
    }

    Column(
        modifier = modifier.fillMaxWidth().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(tabs) { (key, label) ->
                val active = selectedTab == key
                FilterChip(
                    selected = active,
                    onClick = { selectedTab = key },
                    label = { Text(label, style = MaterialTheme.typography.labelMedium) }
                )
            }
        }

        when (selectedTab) {
            "news" -> {
                if (isEpic && epicFriends.isNotEmpty()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.40f)
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                "Epic ${uiStr(R.string.steam_friends)} (${epicFriends.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(epicFriends.take(12), key = { it.accountId }) { friend ->
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.65f)
                                    ) {
                                        Row(
                                            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(Icons.Outlined.Person, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                            Text(friend.displayName, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                val list = gameNews
                if (list == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else if (list.length() == 0) {
                    Text(
                        uiStr(R.string.steam_store_no_news),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (i in 0 until list.length().coerceAtMost(8)) {
                            val item = list.optJSONObject(i) ?: continue
                            val headline = item.optString("title").trim()
                            val author = item.optString("author").ifBlank { item.optString("feedlabel") }.trim()
                            val ts = item.optLong("date", 0L)
                            val isPatch = com.winlator.cmod.steam.SteamStoreMetadata.isPatchOrUpdate(item)
                            val body = item.optString("contents")
                                .replace(Regex("<[^>]+>"), " ")
                                .replace(Regex("\\[[^\\]]+\\]"), " ")
                                .replace(Regex("\\s+"), " ")
                                .trim()
                            val url = item.optString("url")
                            Surface(
                                onClick = {
                                    if (url.startsWith("http")) {
                                        runCatching {
                                            context.startActivity(
                                                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                                            )
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            ) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (isPatch) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                                            ) {
                                                Text(
                                                    "Patch / Update",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        if (ts > 0L) {
                                            Text(
                                                java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(ts * 1000L)),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (author.isNotBlank()) {
                                            Text(
                                                "· $author",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Text(
                                        headline.ifBlank { uiStr(R.string.steam_store_news) },
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (body.isNotBlank()) {
                                        Text(body, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            "overview" -> {
                if (developer.isNotBlank() || releaseDate.isNotBlank()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (developer.isNotBlank()) {
                            Text(
                                "${uiStr(R.string.steam_ui_developer)}: $developer",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (releaseDate.isNotBlank()) {
                            Text(
                                releaseDate,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (description.isNotBlank()) {
                    Text(
                        description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.88f),
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        uiStr(R.string.store_no_game_info),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            "dlcs" -> {
                if (dlcs.isEmpty()) {
                    Text(
                        "No DLCs or add-ons listed for this title.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        dlcs.forEach { dlc ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Outlined.Extension, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                    Text(dlc, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }

            "prints" -> {
                if (screenshots.isEmpty() && storeArtUrls.isEmpty()) {
                    Text(
                        "No screenshots captured for this game yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(screenshots, key = { it.path }) { file ->
                            StoreGlideImage(
                                model = file,
                                fallbackRes = if (isEpic) R.drawable.ic_epic else R.drawable.ic_gog,
                                overrideWidth = 480,
                                overrideHeight = 270,
                                modifier = Modifier.size(180.dp, 102.dp).clip(RoundedCornerShape(10.dp))
                            )
                        }
                        items(storeArtUrls, key = { it }) { url ->
                            StoreGlideImage(
                                model = url,
                                fallbackRes = if (isEpic) R.drawable.ic_epic else R.drawable.ic_gog,
                                overrideWidth = 480,
                                overrideHeight = 270,
                                modifier = Modifier.size(180.dp, 102.dp).clip(RoundedCornerShape(10.dp))
                            )
                        }
                    }
                }
            }

            "saves" -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isEpic && cloudFolder.isNotBlank()) {
                        Text(
                            "${uiStr(R.string.egs_cloud_saves_title)} · $cloudFolder",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (cloudBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (installed) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    enabled = !cloudBusy,
                                    onClick = {
                                        cloudBusy = true
                                        scope.launch {
                                            val res = withContext(Dispatchers.IO) { runCatching { EgsCloudSaves.downloadSaves(context, record) } }
                                            cloudBusy = false
                                            val msg = res.fold(
                                                onSuccess = { n -> if (n > 0) context.getString(R.string.egs_cloud_downloaded, n) else context.getString(R.string.egs_cloud_none) },
                                                onFailure = { it.message ?: "Cloud save download failed" }
                                            )
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.CloudDownload, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(uiStr(R.string.egs_cloud_download), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    enabled = !cloudBusy,
                                    onClick = {
                                        cloudBusy = true
                                        scope.launch {
                                            val res = withContext(Dispatchers.IO) { runCatching { EgsCloudSaves.uploadSaves(context, record) } }
                                            cloudBusy = false
                                            val msg = res.fold(
                                                onSuccess = { n -> if (n > 0) context.getString(R.string.egs_cloud_uploaded, n) else context.getString(R.string.egs_cloud_no_local) },
                                                onFailure = { it.message ?: "Cloud save upload failed" }
                                            )
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Outlined.CloudUpload, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(uiStr(R.string.egs_cloud_upload), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        } else {
                            Text(
                                "Install the game to sync Epic Cloud Saves.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (onOpenLocalSaves != null && installed) {
                        OutlinedButton(onClick = onOpenLocalSaves, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Outlined.Backup, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Manage Local Saves")
                        }
                    } else {
                        Text(
                            if (installed) "Local saves are stored inside the game's container."
                            else "Install the game to manage saves.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            "achievements" -> {
                if (loadingAch) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    val list = achievements.orEmpty()
                    if (list.isEmpty()) {
                        Text(
                            uiStr(R.string.egs_achievements_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        val unlocked = list.count { it.unlocked }
                        Text(
                            uiStr(R.string.egs_achievements_progress, unlocked, list.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        LinearProgressIndicator(
                            progress = { (unlocked.toFloat() / list.size).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            list.take(12).forEach { ach ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (ach.unlocked) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                    },
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Icon(
                                            if (ach.unlocked) Icons.Outlined.EmojiEvents else Icons.Outlined.Lock,
                                            null,
                                            tint = if (ach.unlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(ach.title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (ach.description.isNotBlank()) {
                                                Text(ach.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        if (ach.xp > 0) {
                                            Text("${ach.xp} XP", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun extractDlcs(meta: JSONObject, record: JSONObject): List<String> {
    val result = mutableListOf<String>()
    val arrays = listOfNotNull(
        meta.optJSONArray("dlcs"),
        record.optJSONArray("dlcs"),
        record.optJSONObject("information")?.optJSONArray("dlcs")
    )
    for (arr in arrays) {
        for (i in 0 until arr.length()) {
            val item = arr.opt(i)
            val name = when (item) {
                is JSONObject -> item.optString("title").ifBlank { item.optString("name") }
                is String -> item
                else -> ""
            }
            if (name.isNotBlank()) result.add(name)
        }
    }
    return result.distinct()
}

private fun findLocalScreenshots(gameTitle: String): List<File> {
    val cleanKey = gameTitle.lowercase().replace(Regex("[^a-z0-9]+"), "")
    val dirs = listOf(
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Winlator"),
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Ludashi"),
        File(Environment.getExternalStorageDirectory(), "Winlator/screenshots")
    )
    val files = mutableListOf<File>()
    for (dir in dirs) {
        if (!dir.isDirectory) continue
        dir.listFiles().orEmpty()
            .filter { it.isFile && it.extension.lowercase() in listOf("png", "jpg", "jpeg", "webp") }
            .filter { cleanKey.length < 3 || it.nameWithoutExtension.lowercase().replace(Regex("[^a-z0-9]+"), "").contains(cleanKey.take(10)) }
            .forEach { files.add(it) }
    }
    return files.sortedByDescending { it.lastModified() }.take(12)
}

private fun fetchEpicBlogNews(gameTitle: String): org.json.JSONArray {
    val result = org.json.JSONArray()
    val norm = gameTitle.lowercase().replace(Regex("[^a-z0-9]+"), "")
    if (norm.length < 3) return result
    val conn = java.net.URL("https://store-content.ak.epicgames.com/api/en-US/content/blog?limit=25").openConnection() as java.net.HttpURLConnection
    conn.connectTimeout = 7000
    conn.readTimeout = 9000
    return try {
        if (conn.responseCode != 200) return result
        val arr = org.json.JSONArray(conn.inputStream.bufferedReader().use { it.readText().take(500000) })
        for (i in 0 until arr.length()) {
            val post = arr.optJSONObject(i) ?: continue
            val t = post.optString("title")
            val body = post.optString("short")
            val haystack = (t + " " + body).lowercase().replace(Regex("[^a-z0-9]+"), "")
            if (!haystack.contains(norm.take(12))) continue
            val slug = post.optString("slug").trimStart('/')
            val url = if (slug.isNotBlank()) "https://store.epicgames.com/en-US/news/$slug" else ""
            val dateStr = post.optString("date")
            val epochSec = runCatching { java.time.Instant.parse(dateStr).epochSecond }.getOrDefault(0L)
            result.put(
                JSONObject()
                    .put("title", t)
                    .put("author", post.optString("author").ifBlank { "Epic Games" })
                    .put("feedlabel", "Epic Games News")
                    .put("date", epochSec)
                    .put("contents", body)
                    .put("url", url)
            )
        }
        result
    } catch (_: Exception) {
        result
    } finally {
        conn.disconnect()
    }
}


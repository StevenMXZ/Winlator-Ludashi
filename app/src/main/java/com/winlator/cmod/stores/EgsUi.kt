package com.winlator.cmod.stores

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.winlator.cmod.R
import com.winlator.cmod.steam.*
import com.winlator.cmod.ui.input.gamepadFocusRing
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

fun epicHubTabs(): List<StoreHubTab> = listOf(
    StoreHubTab(0, uiStr(R.string.steam_store_library), Icons.Outlined.SportsEsports),
    StoreHubTab(3, uiStr(R.string.steam_friends), Icons.Outlined.People),
    StoreHubTab(2, uiStr(R.string.gog_installed), Icons.Outlined.CheckCircle),
    StoreHubTab(1, uiStr(R.string.steam_ui_downloads), Icons.Outlined.Download)
)

@Composable
fun EpicHubContent(
    tab: Int,
    query: String,
    onToggleSearch: () -> Unit,
    bigPictureOrGrid: Boolean,
    sectionPills: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val store = LudashiStore.EPIC
    val enabled = store.enabled(context)
    val state by StoreSessions.state(store).collectAsStateWithLifecycle()
    var user by remember { mutableStateOf("") }
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp

    val login = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            StoreSessions.run(context.applicationContext, store) {
                StoreSessions.loginFinished(context.applicationContext, store)
            }
        }
    }

    LaunchedEffect(enabled) {
        if (enabled) StoreSessions.open(context.applicationContext, store)
    }

    LaunchedEffect(state.signedIn) {
        user = withContext(Dispatchers.IO) {
            StoreVault.load(context.applicationContext, store)?.optString("username").orEmpty()
        }
    }

    if (!enabled) {
        SteamOsDisabledStoreCard(
            store = UnifiedStoreKind.EPIC,
            onEnable = {
                store.setEnabled(context.applicationContext, true)
                login.launch(Intent(context, StoreLoginActivity::class.java).putExtra("store", store.id))
            },
            onSettings = {
                context.startActivity(Intent(context, StoreSettingsScreen::class.java).putExtra("store", store.id))
            },
            modifier = modifier
        )
        return
    }

    val games = remember(state.games, state.installed) { StoreSessions.allGames(state) }
    val visible = remember(games, state.installed, tab, query) {
        games.filter { it.title.contains(query, true) && (tab != 2 || it.key in state.installed) }
            .sortedWith(compareByDescending<StoreGame> { it.key in state.installed }.thenBy { it.title.lowercase() })
    }

    fun toHubGame(game: StoreGame): StoreHubGame {
        val installed = game.key in state.installed
        val isDownloading = state.activeGame?.id == game.id
        val transfer = state.transfers[game.key]
        val art = File(context.cacheDir, "${store.id}-art/${game.key}.jpg").takeIf { it.isFile }
        val hero = game.metadata.optString("heroImage").takeIf { it.isNotBlank() }
        val status = when {
            isDownloading -> {
                val pct = if (state.total > 0) ((state.done * 100) / state.total).toInt().coerceIn(0, 100) else -1
                if (pct >= 0) "${state.stage.ifBlank { "Downloading" }} $pct%" else state.stage.ifBlank { "Downloading…" }
            }
            installed -> uiStr(R.string.gog_installed)
            transfer != null && transfer.optString("status") != "completed" -> {
                val done = transfer.optLong("done", 0L)
                val total = transfer.optLong("total", 0L)
                val pct = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else -1
                if (pct >= 0) "${uiStr(R.string.store_download_paused)} $pct%" else uiStr(R.string.store_download_paused)
            }
            else -> uiStr(R.string.gog_not_installed)
        }
        return StoreHubGame(
            key = game.id,
            title = game.title,
            subtitle = status,
            imageModel = hero ?: art ?: game.image,
            fallbackIcon = store.icon,
            installed = installed,
            badge = if (installed || isDownloading) status else null,
            positiveBadge = installed || isDownloading,
            coverModel = art ?: game.image
        )
    }

    Column(modifier.fillMaxSize()) {
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.error.isNotBlank()) Text(state.error, Modifier.padding(14.dp), color = MaterialTheme.colorScheme.error)
        if (!state.signedIn) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                shape = RoundedCornerShape(14.dp),
                color = SteamOsPalette.Surface.copy(alpha = 0.90f),
                border = BorderStroke(1.dp, SteamOsPalette.BlueFocus.copy(alpha = 0.3f))
            ) {
                Row(
                    Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(uiStr(R.string.store_sign_in, store.title), fontWeight = FontWeight.SemiBold)
                        Text(uiStr(R.string.store_library_subtitle, store.title), style = MaterialTheme.typography.bodySmall, color = SteamOsPalette.TextSecondary)
                    }
                    Button(
                        enabled = !state.loading,
                        onClick = { login.launch(Intent(context, StoreLoginActivity::class.java).putExtra("store", store.id)) },
                        modifier = Modifier.gamepadFocusRing(12.dp)
                    ) {
                        Text(uiStr(R.string.store_sign_in, store.title))
                    }
                }
            }
        }

        if (tab == 3) {
            EpicFriendsScreen(embedded = true, modifier = Modifier.weight(1f))
        } else if (tab == 1) {
            val active = state.activeGame
            val history = remember(state.transfers, active) {
                state.transfers.entries.filter { it.key != active?.key }.sortedByDescending { it.value.optLong("updated") }
            }
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "storage-space") { StoreStorageSpaceCard() }
                if (active != null) item(key = active.key) { StoreTransferPanel(store, state) }
                items(history.size, key = { history[it].key }) { index ->
                    StoreTransferPanel(store, state, transfer = history[index].value)
                }
                if (history.isEmpty() && active == null) {
                    item { Text(uiStr(R.string.store_no_downloads), color = SteamOsPalette.TextSecondary) }
                }
            }
        } else {
            val hubGames = remember(visible, state.revision, state.activeGame, state.done, state.total, state.stage, state.transfers) {
                visible.map(::toHubGame)
            }
            if (landscape && bigPictureOrGrid && hubGames.isNotEmpty()) {
                val prefs = remember { context.getSharedPreferences("ludashi-store-games", 0) }
                SteamOsBigPictureBrowser(
                    games = hubGames,
                    storeTitle = store.title,
                    storeIcon = store.icon,
                    onOpenGame = { hub ->
                        if (hub.installed) StoreDetailActivity.open(context, store.id, hub.key)
                        else StoreSheets.game(context, store.id, hub.key)
                    },
                    onSearchToggle = onToggleSearch,
                    onRequestArt = { hub ->
                        visible.find { it.id == hub.key }?.let { StoreSessions.requestArt(context.applicationContext, it.uri) }
                    },
                    topContent = if (user.isNotBlank()) {
                        {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                            ) {
                                Text(
                                    user,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                        }
                    } else null,
                    inlineActions = { hub ->
                        val gameKey = remember(hub.key) { storeHash(hub.key).take(32) }
                        val favKey = "${store.id}-$gameKey-favorite"
                        var favorite by remember(favKey) { mutableStateOf(prefs.getBoolean(favKey, false)) }
                        val isDownloadingThis = state.activeGame?.id == hub.key
                        if (isDownloadingThis) {
                            val pct = if (state.total > 0) ((state.done * 100) / state.total).toInt().coerceIn(0, 100) else 0
                            FilledTonalButton(
                                onClick = { StoreSessions.cancel(store) },
                                modifier = Modifier.height(38.dp).gamepadFocusRing(11.dp),
                                shape = RoundedCornerShape(11.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp)
                            ) {
                                Icon(Icons.Outlined.Pause, null, Modifier.size(17.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("${uiStr(R.string.steam_ui_pause)} ($pct%)", style = MaterialTheme.typography.labelMedium)
                            }
                        } else {
                            Button(
                                onClick = {
                                    if (hub.installed) StoreDetailActivity.open(context, store.id, hub.key)
                                    else StoreSheets.game(context, store.id, hub.key)
                                },
                                modifier = Modifier.height(38.dp).gamepadFocusRing(11.dp),
                                shape = RoundedCornerShape(11.dp),
                                colors = if (hub.installed) ButtonDefaults.buttonColors(
                                    containerColor = SteamOsPalette.Green,
                                    contentColor = Color(0xFF061A0E)
                                ) else ButtonDefaults.buttonColors(),
                                contentPadding = PaddingValues(horizontal = 14.dp)
                            ) {
                                Icon(if (hub.installed) Icons.Outlined.PlayArrow else Icons.Outlined.Download, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    uiStr(if (hub.installed) R.string.steam_ui_view_game else R.string.steam_ui_download),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        FilledTonalIconButton(
                            onClick = {
                                favorite = !favorite
                                prefs.edit().putBoolean(favKey, favorite).apply()
                            },
                            modifier = Modifier.size(38.dp).gamepadFocusRing(11.dp)
                        ) {
                            Icon(
                                if (favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = uiStr(if (favorite) R.string.steam_ui_unfavorite else R.string.steam_ui_favorite),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        OutlinedButton(
                            onClick = { StoreSheets.game(context, store.id, hub.key) },
                            modifier = Modifier.height(38.dp).gamepadFocusRing(11.dp),
                            shape = RoundedCornerShape(11.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Icon(Icons.Outlined.Info, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(uiStr(R.string.store_details_action), style = MaterialTheme.typography.labelMedium)
                        }
                    },
                    bottomSection = sectionPills,
                    belowFoldContent = { hub ->
                        val gameKey = storeHash(hub.key).take(32)
                        val rec = state.installed[gameKey]
                            ?: visible.find { it.id == hub.key }?.let { JSONObject().put("game", it.json()) }
                            ?: JSONObject()
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        ) {
                            StoreGameSectionsPanel(
                                storeId = store.id,
                                gameId = hub.key,
                                title = hub.title,
                                record = rec,
                                installed = hub.installed
                            )
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            } else {
                LazyVerticalGrid(
                    columns = if (landscape || bigPictureOrGrid) GridCells.Adaptive(168.dp) else GridCells.Fixed(1),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(visible, key = { it.id }) { game ->
                        LaunchedEffect(game.id) { StoreSessions.requestArt(context.applicationContext, game.uri) }
                        val hub = remember(game, state.revision) { toHubGame(game) }
                        fun open() {
                            if (hub.installed) StoreDetailActivity.open(context, store.id, game.id)
                            else StoreSheets.game(context, store.id, game.id)
                        }
                        if (landscape || bigPictureOrGrid) {
                            SteamOsArtworkCard(game = hub, onClick = ::open)
                        } else {
                            SteamOsListRowCard(game = hub, onClick = ::open)
                        }
                    }
                    if (visible.isEmpty() && !state.loading) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(uiStr(R.string.store_empty), color = SteamOsPalette.TextSecondary, modifier = Modifier.padding(12.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun EpicExtrasSection(
    record: JSONObject,
    installed: Boolean,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val gameObj = remember(record) { record.optJSONObject("game") }
    val meta = remember(gameObj) { gameObj?.optJSONObject("metadata") ?: JSONObject() }
    val namespace = remember(meta) { meta.optString("namespace") }
    val cloudFolder = remember(meta) { meta.optString("cloudSaveFolder") }
    val description = remember(meta) { meta.optJSONObject("information")?.optString("description").orEmpty() }

    var showAchievements by remember(namespace) { mutableStateOf(false) }
    var loadingAch by remember(namespace) { mutableStateOf(false) }
    var achievements by remember(namespace) { mutableStateOf<List<EgsAchievementItem>?>(null) }
    var cloudBusy by remember(namespace) { mutableStateOf(false) }

    if (description.isNotBlank()) {
        Text(
            description,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis
        )
    }

    if (installed && cloudFolder.isNotBlank()) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.CloudSync, null, modifier = Modifier.size(18.dp))
                    Text(uiStr(R.string.egs_cloud_saves_title), style = MaterialTheme.typography.titleSmall)
                }
                if (cloudBusy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !cloudBusy,
                        onClick = {
                            cloudBusy = true
                            scope.launch {
                                val res = withContext(Dispatchers.IO) { runCatching { EgsCloudSaves.downloadSaves(context, record) } }
                                cloudBusy = false
                                res.onSuccess { count ->
                                    onMessage(if (count > 0) context.getString(R.string.egs_cloud_downloaded, count) else context.getString(R.string.egs_cloud_none))
                                }.onFailure { onMessage(it.message ?: "Cloud save download failed") }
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
                                res.onSuccess { count ->
                                    onMessage(if (count > 0) context.getString(R.string.egs_cloud_uploaded, count) else context.getString(R.string.egs_cloud_no_local))
                                }.onFailure { onMessage(it.message ?: "Cloud save upload failed") }
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Outlined.CloudUpload, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(uiStr(R.string.egs_cloud_upload), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    if (namespace.isNotBlank()) {
        OutlinedButton(
            onClick = {
                showAchievements = true
                if (achievements == null && !loadingAch) {
                    loadingAch = true
                    scope.launch {
                        val loaded = withContext(Dispatchers.IO) { EgsAchievements.load(context, namespace) }
                        achievements = loaded
                        loadingAch = false
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Outlined.EmojiEvents, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            val unlocked = achievements?.count { it.unlocked }
            val total = achievements?.size
            Text(
                if (unlocked != null && total != null && total > 0) {
                    "${uiStr(R.string.egs_achievements_title)} ($unlocked / $total)"
                } else {
                    uiStr(R.string.egs_achievements_title)
                }
            )
        }
    }

    if (showAchievements) {
        val list = achievements.orEmpty()
        val unlockedCount = list.count { it.unlocked }
        AlertDialog(
            onDismissRequest = { showAchievements = false },
            title = {
                Column {
                    Text(uiStr(R.string.egs_achievements_title))
                    if (list.isNotEmpty()) {
                        Text(
                            uiStr(R.string.egs_achievements_progress, unlockedCount, list.size),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            text = {
                if (loadingAch) {
                    Box(Modifier.fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (list.isEmpty()) {
                    Text(uiStr(R.string.egs_achievements_empty), style = MaterialTheme.typography.bodyMedium)
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 360.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(list.size, key = { list[it].id }) { idx ->
                            val ach = list[idx]
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (ach.unlocked) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        if (ach.unlocked) Icons.Outlined.EmojiEvents else Icons.Outlined.Lock,
                                        null,
                                        tint = if (ach.unlocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(ach.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                        if (ach.description.isNotBlank()) {
                                            Text(ach.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            },
            confirmButton = {
                TextButton(onClick = { showAchievements = false }) { Text(uiStr(R.string.ui_close)) }
            }
        )
    }
}

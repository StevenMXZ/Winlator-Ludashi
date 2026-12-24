package com.winlator.cmod.stores

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bumptech.glide.Glide
import com.winlator.cmod.R
import com.winlator.cmod.steam.*
import com.winlator.cmod.ui.input.gamepadFocusRing
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

class StoreActivity : ImmersiveSteamActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = LudashiStore.find(intent.getStringExtra("store")) ?: LudashiStore.ITCH
        if (store.enabled(this)) {
            StoreSessions.resumeForLibrary()
            StoreSessions.open(applicationContext, store)
        }
        val initialTab = if (store == LudashiStore.EPIC) {
            intent.getIntExtra("tab", 0).coerceIn(0, 2)
        } else {
            when (intent.getIntExtra("tab", -1)) { 0 -> 1; 1 -> 2; 2 -> 3; else -> 0 }
        }
        val initialStore = when (store) {
            LudashiStore.ITCH -> UnifiedStoreKind.ITCH
            LudashiStore.EPIC -> UnifiedStoreKind.EPIC
        }
        val initialGame = intent.getStringExtra("game")
        setContent {
            StoreTheme {
                LaunchedEffect(initialGame) {
                    initialGame?.let { StoreDetailActivity.open(this@StoreActivity, store.id, it) }
                }
                SteamOsStoreHubScreen(
                    initialStore = initialStore,
                    initialTab = initialTab,
                    onBack = { finish() },
                    onOpenSteamGame = { id ->
                        startActivity(Intent(this@StoreActivity, SteamActivity::class.java).putExtra("steam_app_id", id))
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        StoreSessions.resumeForLibrary()
        LudashiStore.find(intent.getStringExtra("store"))?.let {
            if (it.enabled(this)) StoreSessions.open(applicationContext, it)
        }
    }
}

fun itchHubTabs(): List<StoreHubTab> = listOf(
    StoreHubTab(0, uiStr(R.string.store_discover), Icons.Outlined.Explore),
    StoreHubTab(1, uiStr(R.string.steam_store_library), Icons.Outlined.SportsEsports),
    StoreHubTab(3, uiStr(R.string.gog_installed), Icons.Outlined.DownloadDone),
    StoreHubTab(2, uiStr(R.string.steam_ui_downloads), Icons.Outlined.Download)
)

@Composable
fun ItchHubContent(
    tab: Int,
    query: String,
    onToggleSearch: () -> Unit,
    bigPictureOrGrid: Boolean,
    sectionPills: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val store = LudashiStore.ITCH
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
            store = UnifiedStoreKind.ITCH,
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
        games.filter { it.title.contains(query, true) && (tab != 3 || it.key in state.installed) }
            .sortedWith(compareByDescending<StoreGame> { it.key in state.installed }.thenBy { it.title.lowercase() })
    }

    fun toHubGame(game: StoreGame): StoreHubGame {
        val installed = game.key in state.installed
        val art = File(context.cacheDir, "${store.id}-art/${game.key}.jpg").takeIf { it.isFile }
        val status = uiStr(if (installed) R.string.gog_installed else R.string.gog_not_installed)
        return StoreHubGame(
            key = game.id,
            title = game.title,
            subtitle = status,
            imageModel = art ?: game.image,
            fallbackIcon = store.icon,
            installed = installed,
            badge = if (installed) status else null,
            positiveBadge = installed
        )
    }

    Column(modifier.fillMaxSize()) {
        if (tab == 0) {
            ItchCatalogScreen(
                modifier = Modifier.weight(1f),
                searchQuery = query,
                bigPictureMode = bigPictureOrGrid,
                onToggleSearch = onToggleSearch,
                sectionPills = sectionPills
            )
        } else {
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
            if (tab == 2) {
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
                val hubGames = remember(visible, state.revision) { visible.map(::toHubGame) }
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
}

@Composable
internal fun StoreTransferPanel(
    store: LudashiStore,
    state: StoreSnapshot,
    modifier: Modifier = Modifier,
    transfer: JSONObject? = null
) {
    val context = LocalContext.current
    val effectiveTransfer = transfer ?: if (!state.busy) state.incompleteTransfers().firstOrNull() else null
    if (!state.busy && effectiveTransfer == null) {
        Text(uiStr(R.string.store_no_downloads), modifier)
        return
    }
    val game = remember(effectiveTransfer, state.activeGame) { state.gameForTransfer(effectiveTransfer) }
    val active = game != null && state.activeGame?.id == game.id
    val scope = rememberCoroutineScope()
    var confirmDelete by remember(game?.id) { mutableStateOf(false) }
    var deleting by remember(game?.id) { mutableStateOf(false) }
    val statusCode = effectiveTransfer?.optString("status").orEmpty()
    val incomplete = !active && effectiveTransfer != null && statusCode != "completed" && statusCode != "cancelled"
    val label = if (active) state.stage else uiStr(
        when (statusCode) {
            "completed" -> R.string.store_download_complete
            "failed" -> R.string.store_download_failed
            "cancelled" -> R.string.gog_download_cancelled
            else -> R.string.store_download_paused
        }
    )
    val done = if (active) state.done else effectiveTransfer?.optLong("done") ?: 0L
    val total = if (active) state.total else effectiveTransfer?.optLong("total") ?: 0L
    val progressColor = when {
        active -> MaterialTheme.colorScheme.primary
        statusCode == "failed" -> MaterialTheme.colorScheme.error
        statusCode == "completed" -> Color(0xFF34D399)
        else -> Color(0xFFFBBF24)
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SteamOsPalette.Surface.copy(alpha = 0.90f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f))
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val cachedArt = remember(store.id, game?.key, state.revision) {
                    game?.key?.let { key -> File(context.cacheDir, "${store.id}-art/$key.jpg").takeIf { it.isFile } }
                }
                AndroidView(
                    factory = { android.widget.ImageView(it).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP } },
                    update = {
                        val model: Any? = cachedArt ?: game?.image?.takeIf { s -> s.isNotBlank() }
                        val tag = cachedArt?.absolutePath ?: game?.image.orEmpty()
                        if (it.tag != tag) {
                            it.tag = tag
                            Glide.with(it).load(model).error(store.icon).into(it)
                        }
                    },
                    onRelease = { Glide.with(it.context.applicationContext).clear(it) },
                    modifier = Modifier.size(48.dp)
                )
                Column(Modifier.weight(1f)) {
                    Text(game?.title ?: store.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text("${store.title} · $label", style = MaterialTheme.typography.bodySmall, color = SteamOsPalette.TextSecondary, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                if (active) TextButton(onClick = { StoreSessions.cancel(store) }) { Text(uiStr(R.string.steam_ui_pause)) }
            }
            if (active || (incomplete && total > 0)) {
                if (total > 0) LinearProgressIndicator(
                    progress = { (done.toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = progressColor
                ) else if (active) LinearProgressIndicator(Modifier.fillMaxWidth(), color = progressColor)
            }
            if (active && state.speed > 0) StoreTransferStatistics(done, total, state.speed)
            if (total > 0) Text("${done / 1048576} / ${total / 1048576} MiB", style = MaterialTheme.typography.bodySmall, color = SteamOsPalette.TextSecondary)
            if (incomplete && game != null && effectiveTransfer != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = !state.busy && !deleting && state.signedIn && !StoreSessions.paused,
                        onClick = {
                            context.startForegroundService(
                                Intent(context, StoreDownloadService::class.java)
                                    .putExtra("store", store.id)
                                    .putExtra("game", game.json().toString())
                                    .putExtra("container", effectiveTransfer.optInt("container"))
                                    .putExtra("upload", effectiveTransfer.optString("upload"))
                            )
                        },
                        modifier = Modifier.gamepadFocusRing(12.dp)
                    ) {
                        Text(uiStr(if (statusCode == "failed") R.string.store_retry_download else R.string.steam_ui_resume))
                    }
                    OutlinedButton(
                        enabled = !state.busy && !deleting,
                        onClick = { confirmDelete = true },
                        modifier = Modifier.gamepadFocusRing(12.dp)
                    ) {
                        Text(uiStr(R.string.steam_download_cancel_delete))
                    }
                }
            }
            if (!active && effectiveTransfer?.optString("error").orEmpty().isNotBlank()) {
                Text(effectiveTransfer!!.optString("error"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (confirmDelete && incomplete && game != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(uiStr(R.string.steam_download_cancel_delete)) },
            text = { Text(uiStr(R.string.steam_download_cancel_confirm)) },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(uiStr(R.string.cancel)) } },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    deleting = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { runCatching { StoreTransfers.delete(context, game) } }
                        deleting = false
                        result.onFailure { android.widget.Toast.makeText(context, it.message.orEmpty(), android.widget.Toast.LENGTH_LONG).show() }
                    }
                }) { Text(uiStr(R.string.steam_download_cancel_delete)) }
            }
        )
    }
}

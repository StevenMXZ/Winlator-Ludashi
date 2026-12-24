package com.winlator.cmod.gog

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.winlator.cmod.R
import com.winlator.cmod.steam.*
import com.winlator.cmod.ui.input.gamepadFocusRing
import com.winlator.cmod.ui.uiStr
import java.io.File

class GogActivity : ImmersiveSteamActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (GogSettings.enabled(this)) {
            GogLibrary.open(applicationContext)
        }
        val initialTab = intent.getIntExtra("gog_tab", 0).coerceIn(0, 2)
        val initialGame = intent.getStringExtra("game")
        setContent {
            StoreTheme {
                LaunchedEffect(initialGame) {
                    initialGame?.let { com.winlator.cmod.stores.StoreDetailActivity.open(this@GogActivity, "gog", it) }
                }
                SteamOsStoreHubScreen(
                    initialStore = UnifiedStoreKind.GOG,
                    initialTab = initialTab,
                    onBack = { finish() },
                    onOpenSteamGame = { id ->
                        startActivity(Intent(this@GogActivity, SteamActivity::class.java).putExtra("steam_app_id", id))
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        com.winlator.cmod.stores.StoreSessions.resumeForLibrary()
        if (GogSettings.enabled(this)) GogLibrary.open(applicationContext)
    }
}

fun gogHubTabs(): List<StoreHubTab> = listOf(
    StoreHubTab(0, uiStr(R.string.gog_games), Icons.Outlined.SportsEsports),
    StoreHubTab(2, uiStr(R.string.gog_installed), Icons.Outlined.DownloadDone),
    StoreHubTab(1, uiStr(R.string.steam_ui_downloads), Icons.Outlined.Download)
)

@Composable
fun GogHubContent(
    tab: Int,
    query: String,
    onToggleSearch: () -> Unit,
    bigPictureOrGrid: Boolean,
    sectionPills: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val enabled = GogSettings.enabled(context)
    val state by GogLibrary.state.collectAsStateWithLifecycle()
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp

    val login = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringExtra("code")?.let { GogLibrary.signIn(context.applicationContext, it) }
        }
    }

    LaunchedEffect(enabled) {
        if (enabled) GogLibrary.open(context.applicationContext)
    }

    if (!enabled) {
        SteamOsDisabledStoreCard(
            store = UnifiedStoreKind.GOG,
            onEnable = {
                runCatching { GogSettings.setEnabled(context.applicationContext, true) }
                login.launch(Intent(context, GogLoginActivity::class.java))
            },
            onSettings = {
                context.startActivity(Intent(context, GogSettingsActivity::class.java))
            },
            modifier = modifier
        )
        return
    }

    val games = remember(state.games, state.installed) {
        (state.games + state.installed.values.mapNotNull { runCatching { GogGame.parse(it) }.getOrNull() }).distinctBy { it.id }
    }
    val visible = remember(games, query, tab, state.installed) {
        games.filter { it.title.contains(query, true) && (tab != 2 || it.id in state.installed) }
            .sortedWith(compareByDescending<GogGame> { it.id in state.installed }.thenBy { it.title.lowercase() })
    }

    fun toHubGame(game: GogGame): StoreHubGame {
        val installed = game.id in state.installed
        val cachedArt = File(context.cacheDir, "gog-art/${game.id}.jpg").takeIf { it.isFile }
        val cachedCover = File(context.cacheDir, "gog-art/${game.id}-cover-v2.jpg").takeIf { it.isFile }
        val status = uiStr(if (installed) R.string.gog_installed else R.string.gog_not_installed)
        return StoreHubGame(
            key = game.id,
            title = game.title,
            subtitle = status,
            imageModel = cachedArt ?: game.image,
            coverModel = cachedCover ?: cachedArt ?: game.image,
            fallbackIcon = R.drawable.ic_gog,
            installed = installed,
            badge = if (installed) status else null,
            positiveBadge = installed
        )
    }

    fun openGame(id: String) {
        if (id in state.installed) {
            com.winlator.cmod.stores.StoreDetailActivity.open(context, "gog", id)
        } else {
            com.winlator.cmod.stores.StoreSheets.game(context, "gog", id)
        }
    }

    Column(modifier.fillMaxSize()) {
        if (state.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            if (state.stage.isNotBlank()) {
                Text(state.stage, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelSmall)
            }
        }
        if (state.error.isNotBlank()) {
            Text(state.error, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
        }
        if (!state.signedIn && tab != 2) {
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
                        Text(uiStr(R.string.gog_sign_in), fontWeight = FontWeight.SemiBold)
                        Text(uiStr(R.string.gog_library_subtitle), style = MaterialTheme.typography.bodySmall, color = SteamOsPalette.TextSecondary)
                    }
                    Button(
                        enabled = !state.loading,
                        onClick = { login.launch(Intent(context, GogLoginActivity::class.java)) },
                        modifier = Modifier.gamepadFocusRing(12.dp)
                    ) {
                        Icon(Icons.Outlined.Login, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(uiStr(R.string.gog_sign_in))
                    }
                }
            }
        }
        if (tab == 1) {
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "storage-space") { com.winlator.cmod.stores.StoreStorageSpaceCard() }
                val history = state.transfers.values.sortedByDescending { it.optLong("updated") }
                items(history, key = { it.optString("id") }) { transfer -> GogDownloadPanel(state, transfer) }
                if (history.isEmpty()) {
                    item { Text(uiStr(R.string.gog_no_downloads), color = SteamOsPalette.TextSecondary) }
                }
            }
        } else {
            val hubGames = remember(visible, state.revision) { visible.map(::toHubGame) }
            if (landscape && bigPictureOrGrid && hubGames.isNotEmpty()) {
                val prefs = remember { context.getSharedPreferences("gog-settings", 0) }
                SteamOsBigPictureBrowser(
                    games = hubGames,
                    storeTitle = "GOG",
                    storeIcon = R.drawable.ic_gog,
                    onOpenGame = { openGame(it.key) },
                    onSearchToggle = onToggleSearch,
                    onRequestArt = { GogLibrary.requestArt(context.applicationContext, "gog://${it.key}") },
                    inlineActions = { game ->
                        var favorite by remember(game.key) { mutableStateOf(prefs.getBoolean("favorite-${game.key}", false)) }
                        Button(
                            onClick = { openGame(game.key) },
                            modifier = Modifier.height(38.dp).gamepadFocusRing(11.dp),
                            shape = RoundedCornerShape(11.dp),
                            colors = if (game.installed) ButtonDefaults.buttonColors(
                                containerColor = SteamOsPalette.Green,
                                contentColor = androidx.compose.ui.graphics.Color(0xFF061A0E)
                            ) else ButtonDefaults.buttonColors(),
                            contentPadding = PaddingValues(horizontal = 14.dp)
                        ) {
                            Icon(if (game.installed) Icons.Outlined.PlayArrow else Icons.Outlined.Download, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                uiStr(if (game.installed) R.string.steam_ui_view_game else R.string.steam_ui_download),
                                fontWeight = FontWeight.Bold
                            )
                        }
                        FilledTonalIconButton(
                            onClick = {
                                favorite = !favorite
                                prefs.edit().putBoolean("favorite-${game.key}", favorite).apply()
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
                            onClick = { com.winlator.cmod.stores.StoreSheets.game(context, "gog", game.key) },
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
                    belowFoldContent = { game ->
                        val rec = state.installed[game.key]
                            ?: state.games.find { it.id == game.key }?.json()
                            ?: org.json.JSONObject().put("id", game.key).put("title", game.title)
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        ) {
                            com.winlator.cmod.stores.StoreGameSectionsPanel(
                                storeId = "gog",
                                gameId = game.key,
                                title = game.title,
                                record = rec,
                                installed = game.installed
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
                        LaunchedEffect(game.id) { GogLibrary.requestArt(context.applicationContext, "gog://${game.id}") }
                        val hub = remember(game, state.revision) { toHubGame(game) }
                        if (landscape || bigPictureOrGrid) {
                            SteamOsArtworkCard(game = hub, onClick = { openGame(game.id) })
                        } else {
                            SteamOsListRowCard(game = hub, onClick = { openGame(game.id) })
                        }
                    }
                    if (visible.isEmpty() && !state.loading) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(uiStr(R.string.gog_empty_library), color = SteamOsPalette.TextSecondary, modifier = Modifier.padding(12.dp))
                        }
                    }
                }
            }
        }
    }
}

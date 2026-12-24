package com.winlator.cmod.stores

import android.app.Activity
import android.content.Intent
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bumptech.glide.Glide
import com.winlator.cmod.R
import com.winlator.cmod.steam.ImmersiveSteamActivity
import com.winlator.cmod.ui.theme.WinZTheme
import com.winlator.cmod.ui.uiStr
import org.json.JSONObject
import java.io.File
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

class StoreActivity : ImmersiveSteamActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = LudashiStore.find(intent.getStringExtra("store")) ?: run { finish(); return }
        if (!store.enabled(this)) { startActivity(Intent(this, StoreSettingsScreen::class.java).putExtra("store", store.id)); finish(); return }
        StoreSessions.resumeForLibrary(); StoreSessions.open(applicationContext, store)
        setContent { WinZTheme { Screen(store) } }
    }
    override fun onResume() {
        super.onResume()
        StoreSessions.resumeForLibrary()
        LudashiStore.find(intent.getStringExtra("store"))?.let {
            if (!it.enabled(this)) finish() else StoreSessions.open(applicationContext, it)
        }
    }
    @Composable private fun Screen(store: LudashiStore) {
        val state by StoreSessions.state(store).collectAsStateWithLifecycle()
        var tab by rememberSaveable { mutableIntStateOf(when (intent.getIntExtra("tab", -1)) { 0 -> 1; 1 -> 2; 2 -> 3; else -> 0 }) }
        var query by rememberSaveable { mutableStateOf("") }
        var grid by rememberSaveable { mutableStateOf(true) }
        var menu by remember { mutableStateOf(false) }
        var user by remember { mutableStateOf("") }
        LaunchedEffect(state.signedIn) {
            user = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { StoreVault.load(applicationContext, store)?.optString("username").orEmpty() }
        }
        LaunchedEffect(Unit) { intent.getStringExtra("game")?.let { StoreDetailActivity.open(this@StoreActivity, store.id, it) } }
        val login = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) StoreSessions.run(applicationContext, store) { StoreSessions.loginFinished(applicationContext, store) }
        }
        val games = remember(state.games, state.installed) { StoreSessions.allGames(state) }
        val visible = remember(games, state.installed, tab, query) {
            games.filter { it.title.contains(query, true) && (tab != 3 || it.key in state.installed) }
                .sortedWith(compareByDescending<StoreGame> { it.key in state.installed }.thenBy { it.title.lowercase() })
        }
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { finish() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, uiStr(R.string.steam_ui_back)) }
                Icon(androidx.compose.ui.res.painterResource(store.icon), null, Modifier.size(40.dp), tint = androidx.compose.ui.graphics.Color.Unspecified)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(store.title, style = MaterialTheme.typography.headlineLarge)
                    Text(user.ifBlank { uiStr(R.string.store_library_subtitle, store.title) }, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(enabled = !state.loading && !StoreSessions.paused, onClick = {
                    if (tab == 0) ItchCatalog.open(applicationContext, force = true) else if (state.signedIn && !state.busy) StoreSessions.refresh(applicationContext, store)
                }) { Icon(Icons.Outlined.Refresh, uiStr(R.string.steam_ui_refresh_info)) }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, uiStr(R.string.ui_more_options)) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text(uiStr(R.string.gog_store_settings)) }, onClick = { menu = false; startActivity(Intent(this@StoreActivity, StoreSettingsScreen::class.java).putExtra("store", store.id)) })
                        DropdownMenuItem(text = { Text(uiStr(R.string.store_sign_in, store.title)) }, enabled = !state.busy && !state.loading,
                            onClick = { menu = false; login.launch(Intent(this@StoreActivity, StoreLoginActivity::class.java).putExtra("store", store.id)) })
                        if (state.signedIn) DropdownMenuItem(text = { Text(uiStr(R.string.store_sign_out, store.title)) }, enabled = !state.busy && !state.loading,
                            onClick = { menu = false; StoreSessions.signOut(applicationContext, store) })
                    }
                }
            }
            androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val tabs = listOf(R.string.store_discover, R.string.steam_store_library, R.string.steam_ui_downloads, R.string.gog_installed)
                items(tabs.size) { i -> FilterChip(tab == i, { tab = i }, label = { Text(uiStr(tabs[i])) }) }
            }
            if (tab == 0) ItchCatalogScreen(Modifier.weight(1f))
            else {
                if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (state.error.isNotBlank()) Text(state.error, Modifier.padding(14.dp), color = MaterialTheme.colorScheme.error)
                if (!state.signedIn) FilledTonalButton(enabled = !state.loading, onClick = { login.launch(Intent(this@StoreActivity, StoreLoginActivity::class.java).putExtra("store", store.id)) }, modifier = Modifier.padding(14.dp)) { Text(uiStr(R.string.store_sign_in, store.title)) }
                if (tab == 2) {
                    val active = state.activeGame
                    val history = remember(state.transfers, active) {
                        state.transfers.entries.filter { it.key != active?.key }.sortedByDescending { it.value.optLong("updated") }
                    }
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (active != null) item(key = active.key) { StoreTransferPanel(store, state) }
                        items(history.size, key = { history[it].key }) { index -> StoreTransferPanel(store, state, transfer = history[index].value) }
                        if (history.isEmpty() && active == null) item { Text(uiStr(R.string.store_no_downloads)) }
                    }
                }
                else {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(query, { query = it }, label = { Text(uiStr(R.string.gog_search)) }, singleLine = true, modifier = Modifier.weight(1f))
                        IconButton(onClick = { grid = !grid }) { Icon(if (grid) Icons.Outlined.ViewList else Icons.Outlined.GridView, uiStr(R.string.steam_ui_layout)) }
                    }
                    LazyVerticalGrid(if (grid) GridCells.Adaptive(160.dp) else GridCells.Fixed(1), Modifier.weight(1f), contentPadding = PaddingValues(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(visible, key = { it.id }) { game ->
                            LaunchedEffect(game.id) { StoreSessions.requestArt(applicationContext, game.uri) }
                            val art = remember(game.key, state.revision) { File(cacheDir, "${store.id}-art/${game.key}.jpg").takeIf { it.isFile } }
                            fun open() {
                                if (game.key in state.installed) StoreDetailActivity.open(this@StoreActivity, store.id, game.id)
                                else StoreSheets.game(this@StoreActivity, store.id, game.id)
                            }
                            OutlinedCard(onClick = ::open, shape = RoundedCornerShape(16.dp)) {
                                AndroidView(factory = { android.widget.ImageView(it).apply { scaleType = android.widget.ImageView.ScaleType.CENTER_CROP } },
                                    update = { Glide.with(it).load(art ?: game.image).error(store.icon).into(it) }, onRelease = { Glide.with(it.context.applicationContext).clear(it) },
                                    modifier = Modifier.fillMaxWidth().padding(6.dp).aspectRatio(460f / 215f).clip(RoundedCornerShape(12.dp)))
                                Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(game.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                                        Text(uiStr(if (game.key in state.installed) R.string.gog_installed else R.string.gog_not_installed), style = MaterialTheme.typography.labelSmall)
                                    }
                                    IconButton(onClick = ::open) { Icon(if (game.key in state.installed) Icons.Outlined.PlayArrow else Icons.Outlined.Download, null) }
                                }
                            }
                        }
                        if (visible.isEmpty() && !state.loading) item(span = { GridItemSpan(maxLineSpan) }) { Text(uiStr(R.string.store_empty)) }
                    }
                }
            }
        }
    }

}

@Composable internal fun StoreTransferPanel(store: LudashiStore, state: StoreSnapshot, modifier: Modifier = Modifier, transfer: JSONObject? = null) {
    val context = androidx.compose.ui.platform.LocalContext.current
    if (!state.busy && transfer == null) { Text(uiStr(R.string.store_no_downloads), modifier); return }
    val game = remember(transfer, state.activeGame) { state.gameForTransfer(transfer) }
    val active = game != null && state.activeGame?.id == game.id
    val scope = rememberCoroutineScope()
    var confirmDelete by remember(game?.id) { mutableStateOf(false) }
    var deleting by remember(game?.id) { mutableStateOf(false) }
    val incomplete = !active && transfer != null && transfer.optString("status") != "completed"
    val label = if (active) state.stage else uiStr(when (transfer?.optString("status")) { "completed" -> R.string.store_download_complete; "failed" -> R.string.store_download_failed; else -> R.string.store_download_paused })
    val done = if (active) state.done else transfer?.optLong("done") ?: 0L
    val total = if (active) state.total else transfer?.optLong("total") ?: 0L
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AndroidView(factory = { android.widget.ImageView(it) }, update = {
                    val image = game?.image.orEmpty()
                    if (it.tag != image) { it.tag = image; Glide.with(it).load(image).error(store.icon).into(it) }
                }, onRelease = { Glide.with(it.context.applicationContext).clear(it) }, modifier = Modifier.size(48.dp))
                Column(Modifier.weight(1f)) { Text(game?.title ?: store.title, style = MaterialTheme.typography.titleSmall); Text(label, style = MaterialTheme.typography.bodySmall) }
                if (active) TextButton(onClick = { StoreSessions.cancel(store) }) { Text(uiStr(R.string.steam_ui_pause)) }
            }
            if (incomplete && game != null && transfer != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !state.busy && !deleting && state.signedIn && !StoreSessions.paused, onClick = {
                    context.startForegroundService(Intent(context, StoreDownloadService::class.java).putExtra("store", store.id).putExtra("game", game.json().toString()).putExtra("container", transfer.optInt("container")).putExtra("upload", transfer.optString("upload")))
                }) { Text(uiStr(if (transfer.optString("status") == "failed") R.string.store_retry_download else R.string.steam_ui_resume)) }
                OutlinedButton(enabled = !state.busy && !deleting, onClick = { confirmDelete = true }) {
                    Text(uiStr(R.string.steam_download_cancel_delete))
                }
            }
            if (active) { if (total > 0) LinearProgressIndicator(progress = { (done.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if (active && state.speed > 0) StoreTransferStatistics(done, total, state.speed)
            if (total > 0) Text("${done / 1048576} / ${total / 1048576} MiB")
            if (!active && transfer?.optString("error").orEmpty().isNotBlank()) Text(transfer!!.optString("error"), color = MaterialTheme.colorScheme.error)
        }
    }
    if (confirmDelete && incomplete && game != null) {
        AlertDialog(onDismissRequest = { confirmDelete = false },
            title = { Text(uiStr(R.string.steam_download_cancel_delete)) }, text = { Text(uiStr(R.string.steam_download_cancel_confirm)) },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(uiStr(R.string.cancel)) } },
            confirmButton = { TextButton(onClick = {
                confirmDelete = false
                deleting = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) { runCatching { StoreTransfers.delete(context, game) } }
                    deleting = false
                    result.onFailure { android.widget.Toast.makeText(context, it.message.orEmpty(), android.widget.Toast.LENGTH_LONG).show() }
                }
            }) { Text(uiStr(R.string.steam_download_cancel_delete)) } })
    }
}

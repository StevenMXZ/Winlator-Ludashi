package com.winlator.cmod.ui.library

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.gog.GogApi
import com.winlator.cmod.gog.GogDownloadService
import com.winlator.cmod.gog.GogLibrary
import com.winlator.cmod.gog.GogState
import com.winlator.cmod.gog.GogTransfers
import com.winlator.cmod.steam.SteamSession
import com.winlator.cmod.steam.SteamUiSnapshot
import com.winlator.cmod.steam.downloadTimingText
import com.winlator.cmod.stores.DownloadNotifications
import com.winlator.cmod.stores.LudashiStore
import com.winlator.cmod.stores.StoreDownloadService
import com.winlator.cmod.stores.StoreSessions
import com.winlator.cmod.stores.StoreSnapshot
import com.winlator.cmod.stores.StoreTransfers
import com.winlator.cmod.stores.transferTimingText
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun LandscapeDownloadStrip(
    steam: SteamUiSnapshot,
    gog: GogState?,
    itch: StoreSnapshot?,
    epic: StoreSnapshot? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingCancel by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    val steamInstalled = remember(steam.id, steam.downloading, steam.tick) {
        steam.id > 0 && File(context.filesDir, "steam-library/${steam.id}.json").isFile
    }
    val steamPaused = !steam.downloading && steam.id > 0 && steam.name.isNotBlank() && !steamInstalled
    val gogTransfer = gog?.let { if (it.busy) it.transfers[it.activeId] else it.incompleteTransfers().firstOrNull() }
    val itchTransfer = itch?.let { if (it.busy) null else it.incompleteTransfers().firstOrNull() }
    val epicTransfer = epic?.let { if (it.busy) null else it.incompleteTransfers().firstOrNull() }

    val showSteam = steam.downloading || steamPaused
    val showGog = gog != null && (gog.busy || gogTransfer != null)
    val showItch = itch != null && (itch.busy || itchTransfer != null)
    val showEpic = epic != null && (epic.busy || epicTransfer != null)
    if (!showSteam && !showGog && !showItch && !showEpic) return

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (showSteam) {
            val failed = steamPaused && SteamSession.installErrorAppId == steam.id && SteamSession.installError.isNotBlank()
            val status = when {
                steam.downloading -> downloadTimingText(steam)
                failed -> uiStr(R.string.store_download_failed)
                else -> uiStr(R.string.store_download_paused)
            }
            TransferCard(
                store = "Steam",
                game = steam.name,
                done = steam.done,
                total = steam.total,
                status = status,
                active = steam.downloading,
                failed = failed,
                onPause = { SteamSession.cancel() },
                onResume = if (steam.signedIn && !steam.gameActive && SteamSession.installRequestId == 0) {
                    { SteamSession.install(steam.id) }
                } else null,
                onCancel = if (!steam.gameActive) {
                    { pendingCancel = steam.name to { SteamSession.discardPaused(steam.id) } }
                } else null,
                modifier = Modifier.weight(1f)
            )
        }
        if (showGog && gog != null) {
            val id = if (gog.busy) gog.activeId else gogTransfer?.optString("id").orEmpty()
            val title = gogTransfer?.optString("title").orEmpty()
            val transferStatus = gogTransfer?.optString("status").orEmpty()
            val failed = !gog.busy && transferStatus == "failed"
            val done = if (gog.busy) gog.done else gogTransfer?.optLong("done") ?: 0L
            val total = if (gog.busy) gog.total else gogTransfer?.optLong("total") ?: 0L
            val status = when {
                gog.busy && gog.speed > 0 -> transferTimingText(done, total, gog.speed)
                gog.busy -> gog.stage
                failed -> uiStr(R.string.store_download_failed)
                else -> uiStr(R.string.store_download_paused)
            }
            TransferCard(
                store = "GOG",
                game = title,
                done = done,
                total = total,
                status = status,
                active = gog.busy,
                failed = failed,
                onPause = { GogLibrary.cancelled = true; GogApi.cancelWork() },
                onResume = if (!gog.busy && gog.signedIn && !StoreSessions.paused && gogTransfer != null) {
                    {
                        context.startForegroundService(
                            Intent(context, GogDownloadService::class.java)
                                .putExtra("game", id)
                                .putExtra("container", gogTransfer.optInt("container"))
                                .putExtra("installer", gogTransfer.optString("installer"))
                        )
                    }
                } else null,
                onCancel = if (!gog.busy && id.isNotBlank()) {
                    {
                        pendingCancel = title to {
                            scope.launch {
                                withContext(Dispatchers.IO) { runCatching { GogLibrary.worker.submit { GogTransfers.remove(context.applicationContext, id) }.get() } }
                            }
                        }
                    }
                } else null,
                modifier = Modifier.weight(1f)
            )
        }
        if (showItch && itch != null) {
            StoreStripItem(LudashiStore.ITCH, itch, itchTransfer, Modifier.weight(1f)) { name, action ->
                pendingCancel = name to action
            }
        }
        if (showEpic && epic != null) {
            StoreStripItem(LudashiStore.EPIC, epic, epicTransfer, Modifier.weight(1f)) { name, action ->
                pendingCancel = name to action
            }
        }
    }

    pendingCancel?.let { (name, action) ->
        AlertDialog(
            onDismissRequest = { pendingCancel = null },
            title = { Text(uiStr(R.string.steam_download_cancel_delete)) },
            text = { Text(if (name.isNotBlank()) "$name\n${uiStr(R.string.steam_download_cancel_confirm)}" else uiStr(R.string.steam_download_cancel_confirm)) },
            dismissButton = { TextButton(onClick = { pendingCancel = null }) { Text(uiStr(R.string.cancel)) } },
            confirmButton = {
                TextButton(onClick = {
                    pendingCancel = null
                    action()
                }) { Text(uiStr(R.string.steam_download_cancel_delete), color = MaterialTheme.colorScheme.error) }
            }
        )
    }
}

@Composable
private fun StoreStripItem(
    store: LudashiStore,
    state: StoreSnapshot,
    transfer: org.json.JSONObject?,
    modifier: Modifier,
    requestCancel: (String, () -> Unit) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val game = remember(transfer, state.activeGame) { runCatching { state.gameForTransfer(transfer) }.getOrNull() }
    val title = game?.title.orEmpty()
    val transferStatus = transfer?.optString("status").orEmpty()
    val failed = !state.busy && transferStatus == "failed"
    val done = if (state.busy) state.done else transfer?.optLong("done") ?: 0L
    val total = if (state.busy) state.total else transfer?.optLong("total") ?: 0L
    val status = when {
        state.busy && state.speed > 0 -> transferTimingText(done, total, state.speed)
        state.busy -> state.stage
        failed -> uiStr(R.string.store_download_failed)
        else -> uiStr(R.string.store_download_paused)
    }
    TransferCard(
        store = store.title,
        game = title,
        done = done,
        total = total,
        status = status,
        active = state.busy,
        failed = failed,
        onPause = { StoreSessions.cancel(store) },
        onResume = if (!state.busy && state.signedIn && !StoreSessions.paused && game != null && transfer != null) {
            {
                context.startForegroundService(
                    Intent(context, StoreDownloadService::class.java)
                        .putExtra("store", store.id)
                        .putExtra("game", game.json().toString())
                        .putExtra("container", transfer.optInt("container"))
                        .putExtra("upload", transfer.optString("upload"))
                )
            }
        } else null,
        onCancel = if (!state.busy && game != null) {
            {
                requestCancel(title) {
                    scope.launch {
                        withContext(Dispatchers.IO) { runCatching { StoreTransfers.delete(context, game) } }
                    }
                }
            }
        } else null,
        modifier = modifier
    )
}

@Composable
private fun TransferCard(
    store: String,
    game: String,
    done: Long,
    total: Long,
    status: String,
    active: Boolean,
    failed: Boolean,
    onPause: () -> Unit,
    onResume: (() -> Unit)?,
    onCancel: (() -> Unit)?,
    modifier: Modifier
) {
    val context = LocalContext.current
    val progressColor = when {
        active -> MaterialTheme.colorScheme.primary
        failed -> MaterialTheme.colorScheme.error
        else -> Color(0xFFFBBF24)
    }
    Surface(
        onClick = { context.startActivity(DownloadNotifications.downloadsIntent(context, store)) },
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            Modifier.padding(start = 10.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val progress = DownloadNotifications.progress(done, total)
                Text(
                    listOf(store, game).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    listOfNotNull(
                        if (total > 0) "${progress / 10}%" else null,
                        status.ifBlank { uiStr(R.string.gog_preparing) }
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (total > 0) LinearProgressIndicator(
                    progress = { progress / 1000f },
                    modifier = Modifier.fillMaxWidth(),
                    color = progressColor
                ) else if (active) LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = progressColor
                )
            }
            if (active) {
                IconButton(onClick = onPause, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Outlined.Pause, uiStr(R.string.gog_pause_download), modifier = Modifier.size(16.dp))
                }
            } else {
                if (onResume != null) {
                    IconButton(onClick = onResume, modifier = Modifier.size(30.dp)) {
                        Icon(
                            if (failed) Icons.Outlined.Refresh else Icons.Outlined.PlayArrow,
                            uiStr(if (failed) R.string.store_retry_download else R.string.gog_resume_download),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
                if (onCancel != null) {
                    IconButton(onClick = onCancel, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Outlined.Close,
                            uiStr(R.string.steam_download_cancel_delete),
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

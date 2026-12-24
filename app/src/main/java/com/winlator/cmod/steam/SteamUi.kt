package com.winlator.cmod.steam

import com.winlator.cmod.ui.uiStr

import com.winlator.cmod.R

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.lifecycle.repeatOnLifecycle

data class SteamUiSnapshot(val signedIn: Boolean, val gameActive: Boolean, val savedAccount: Boolean, val restoring: Boolean, val authError: String, val ready: Boolean, val busy: Boolean, val status: String, val guard: String,
    val library: String, val libraryLoading: Boolean, val libraryError: String, val downloading: Boolean, val id: Int, val name: String, val done: Long, val total: Long, val tick: Int, val libraryProgress: Int, val rate: Long = 0, val etaSeconds: Long? = null, val verifying: Boolean = false)

@Composable fun observeSteam(): SteamUiSnapshot {
    val context = androidx.compose.ui.platform.LocalContext.current
    val enabled = SteamSettings.enabled(context)
    var tick by remember { mutableStateOf(0) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(enabled, owner) {
        if (enabled) owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) { delay(1000); tick++ }
        }
    }
    val transfer = SteamSession.downloadReading()
    return SteamUiSnapshot(SteamSession.signedIn, SteamSession.gameActive, SteamSession.savedAccount, SteamSession.restoring, SteamSession.authError, SteamSession.connected, SteamSession.signingIn, SteamSession.status,
        SteamSession.guard.label, SteamSession.library, SteamSession.libraryLoading, SteamSession.libraryError, SteamSession.downloading,
        SteamSession.downloadId, SteamSession.downloadName, SteamSession.downloadDone, SteamSession.downloadTotal, tick, SteamSession.libraryProgress, transfer?.bytesPerSecond ?: 0, transfer?.etaSeconds, transfer?.verifying ?: false)
}

@Composable fun SteamDownloadPanel(state: SteamUiSnapshot) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var confirmDelete by remember(state.id) { mutableStateOf(false) }
    val installed = remember(state.id, state.downloading, state.tick) {
        state.id > 0 && java.io.File(context.filesDir, "steam-library/${state.id}.json").isFile
    }
    val hasPaused = !state.downloading && state.id > 0 && state.name.isNotBlank() && !installed
    if (!state.downloading && !hasPaused) return
    val failure = if (hasPaused && SteamSession.installErrorAppId == state.id) SteamSession.installError.takeIf { it.isNotBlank() } else null
    val progressColor = when {
        state.downloading -> MaterialTheme.colorScheme.primary
        failure != null -> MaterialTheme.colorScheme.error
        else -> androidx.compose.ui.graphics.Color(0xFFFBBF24)
    }
    OutlinedCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SteamAppArt(state.id, "cover", Modifier.size(44.dp, 66.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(state.name, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                    if (state.downloading || state.total > 0) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            if (state.total > 0) LinearProgressIndicator(
                                progress = { (state.done.toFloat() / state.total).coerceIn(0f, 1f) },
                                modifier = Modifier.weight(1f),
                                color = progressColor
                            ) else LinearProgressIndicator(modifier = Modifier.weight(1f), color = progressColor)
                            if (state.downloading) IconButton(onClick = { SteamSession.cancel() }, modifier = Modifier.size(36.dp)) {
                                Icon(androidx.compose.material.icons.Icons.Outlined.Pause, uiStr(R.string.steam_ui_pause_download))
                            }
                        }
                    }
                    Text(
                        if (state.downloading) downloadTimingText(state)
                        else "Steam · " + uiStr(if (failure != null) R.string.store_download_failed else R.string.store_download_paused),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (failure != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (state.total > 0) Text("${state.done / 1048576} / ${state.total / 1048576} MB", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (hasPaused) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        enabled = state.signedIn && !state.gameActive && SteamSession.installRequestId == 0,
                        onClick = { SteamSession.install(state.id) }
                    ) { Text(uiStr(if (failure != null) R.string.store_retry_download else R.string.steam_ui_resume)) }
                    TextButton(
                        enabled = !state.gameActive,
                        onClick = { confirmDelete = true }
                    ) { Text(uiStr(R.string.steam_download_cancel_delete), color = MaterialTheme.colorScheme.error) }
                }
                if (failure != null) Text(steamStatusText(failure), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (confirmDelete && hasPaused) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(uiStr(R.string.steam_download_cancel_delete)) },
            text = { Text(uiStr(R.string.steam_download_cancel_confirm)) },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(uiStr(R.string.steam_ui_cancel)) } },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    SteamSession.discardPaused(state.id)
                }) { Text(uiStr(R.string.steam_download_cancel_delete), color = MaterialTheme.colorScheme.error) }
            }
        )
    }
}

internal fun downloadTimingText(state: SteamUiSnapshot): String {
    if (state.verifying) return uiStr(R.string.steam_download_verifying)
    val rate = "%.1f".format(state.rate / 1048576.0)
    val eta = state.etaSeconds?.let { seconds -> if (seconds >= 3600) "%d:%02d:%02d".format(seconds/3600, seconds/60%60, seconds%60) else "%d:%02d".format(seconds/60, seconds%60) }
        ?: uiStr(R.string.steam_download_estimating)
    return uiStr(R.string.steam_download_timing, rate, eta)
}

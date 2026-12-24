package com.winlator.cmod.gog

import android.content.Intent
import android.widget.ImageView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bumptech.glide.Glide
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr
import org.json.JSONObject
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.io.File

@Composable internal fun GogDownloadPanel(state: GogState, transfer: JSONObject? = null, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    val record = transfer ?: state.transfers[state.activeId] ?: state.incompleteTransfers().firstOrNull() ?: return
    val id = record.optString("id")
    val active = state.busy && state.activeId == id
    val transferStatus = record.optString("status")
    val status = if (active) state.stage else uiStr(when (transferStatus) {
        "completed" -> R.string.store_download_complete
        "failed" -> R.string.store_download_failed
        "cancelled" -> R.string.gog_download_cancelled
        else -> R.string.store_download_paused
    })
    val done = if (active) state.done else record.optLong("done")
    val total = if (active) state.total else record.optLong("total")
    val progressColor = when {
        active -> MaterialTheme.colorScheme.primary
        transferStatus == "failed" -> MaterialTheme.colorScheme.error
        transferStatus == "completed" -> androidx.compose.ui.graphics.Color(0xFF34D399)
        else -> androidx.compose.ui.graphics.Color(0xFFFBBF24)
    }
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val art = remember(id, state.revision) {
                    File(context.cacheDir, "gog-art/$id-cover-v2.jpg").takeIf { it.isFile }
                        ?: File(context.cacheDir, "gog-art/$id.jpg").takeIf { it.isFile }
                }
                AndroidView(
                    factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
                    update = { Glide.with(it).load(art ?: record.optString("image")).error(R.drawable.ic_gog).into(it) },
                    onRelease = { Glide.with(it.context.applicationContext).clear(it) },
                    modifier = Modifier.size(54.dp)
                )
                Column(Modifier.weight(1f)) {
                    Text(record.optString("title"), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Text("GOG · $status", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                if (active) Column(horizontalAlignment = Alignment.End) {
                    TextButton(enabled = state.cancellable, onClick = { GogLibrary.cancelled = true; GogApi.cancelWork() }) { Text(uiStr(R.string.gog_pause_download)) }
                    TextButton(enabled = state.cancellable, onClick = { GogLibrary.cancelRequested = true; GogLibrary.cancelled = true; GogApi.cancelWork() }) { Text(uiStr(R.string.cancel)) }
                }
            }
            if (active || (transferStatus != "completed" && total > 0)) {
                if (total > 0) LinearProgressIndicator(
                    progress = { (done.toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = progressColor
                ) else if (active) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = progressColor)
            }
            if (active && state.speed > 0) com.winlator.cmod.stores.StoreTransferStatistics(done, total, state.speed)
            if (total > 0) Text("${done / 1048576} / ${total / 1048576} MiB", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!active && transferStatus != "completed") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.signedIn) OutlinedButton(
                        enabled = !state.busy && !deleting && !com.winlator.cmod.stores.StoreSessions.paused,
                        onClick = {
                            context.startForegroundService(
                                Intent(context, GogDownloadService::class.java)
                                    .putExtra("game", id)
                                    .putExtra("container", record.optInt("container"))
                                    .putExtra("installer", record.optString("installer"))
                            )
                        }
                    ) { Text(uiStr(if (transferStatus == "failed") R.string.store_retry_download else R.string.gog_resume_download)) }
                    TextButton(
                        enabled = !state.busy && !deleting,
                        onClick = { confirmDelete = true }
                    ) { Text(uiStr(R.string.gog_delete_download), color = MaterialTheme.colorScheme.error) }
                }
            }
            if (deleteError.isNotBlank()) Text(deleteError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            if (!active && record.optString("error").isNotBlank()) Text(record.optString("error"), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
    if (confirmDelete && !active) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(uiStr(R.string.gog_delete_download)) },
            text = { Text(uiStr(R.string.steam_download_cancel_confirm)) },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(uiStr(R.string.cancel)) } },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    deleting = true; deleteError = ""
                    scope.launch {
                        val result = withContext(Dispatchers.IO) { runCatching { GogLibrary.worker.submit { GogTransfers.remove(context.applicationContext, id) }.get() } }
                        result.onFailure { deleteError = it.message.orEmpty() }
                        deleting = false
                    }
                }) { Text(uiStr(R.string.gog_delete_download), color = MaterialTheme.colorScheme.error) }
            }
        )
    }
}

package com.winlator.cmod.ui.container

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.core.MsstylesCatalog
import com.winlator.cmod.core.MsstylesStore
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/** Exists only while the user expands the catalogue; no startup or in-game work. */
@Composable
internal fun ThemeCatalogUi(busy: Boolean, onBusy: (Boolean) -> Unit, onImported: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var installed by remember { mutableStateOf<Set<String>>(emptySet()) }
    var ready by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { installed = withContext(Dispatchers.IO) { MsstylesStore.list(context).toSet() }; ready = true }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MsstylesCatalog.SOURCE))) } }) {
            Text("listumps/wine_themes", style = MaterialTheme.typography.labelMedium)
        }
        MsstylesCatalog.entries.forEach { entry ->
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(entry.name, style = MaterialTheme.typography.titleSmall)
                            Text(remember(entry) { String.format(Locale.US, "%.1f MB", entry.bytes / 1048576.0) }, style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(enabled = !busy && ready, onClick = {
                            if (entry.name in installed) onImported(entry.name)
                            else scope.launch {
                                downloading = entry.name; onBusy(true)
                                try {
                                    val result = withContext(Dispatchers.IO) { runCatching { MsstylesCatalog.install(context, entry) } }
                                    result.onSuccess { name -> installed = installed + name; onImported(name) }
                                        .onFailure { Toast.makeText(context, uiStr(R.string.theme_download_failed), Toast.LENGTH_SHORT).show() }
                                } finally { downloading = null; onBusy(false) }
                            }
                        }) {
                            Text(uiStr(if (downloading == entry.name) R.string.theme_downloading else if (entry.name in installed) R.string.theme_use else R.string.theme_download))
                        }
                    }
                }
            }
        }
    }
}

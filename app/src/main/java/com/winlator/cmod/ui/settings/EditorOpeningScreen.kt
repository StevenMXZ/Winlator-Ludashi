package com.winlator.cmod.ui.settings

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.delay
import org.json.JSONArray

/** Immutable asset data only. No contexts, managers, bitmaps or views are retained. */
internal object EditorGpuNames {
    private var names: List<String>? = null
    @Synchronized fun load(context: Context): List<String> {
        names?.let { return it }
        val result = linkedSetOf("Device")
        val loaded = runCatching {
            val array = JSONArray(FileUtils.readString(context, "gpu_cards.json"))
            for (index in 0 until array.length()) {
                val name = array.optJSONObject(index)?.optString("name").orEmpty()
                if (name.isNotBlank()) result.add(name)
            }
        }
        return result.toList().also {
            if (loaded.isSuccess && it.size <= 4096 && it.sumOf { name -> name.length } <= 131072) names = it
        }
    }
}

@Composable
internal fun EditorOpeningScreen(title: String, failed: Boolean, onBack: () -> Unit, onRetry: () -> Unit) {
    var showProgress by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(500); showProgress = true }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, uiStr(R.string.ui_back)) } })
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
            if (failed) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(uiStr(R.string.ui_editor_load_failed))
                TextButton(onClick = onRetry) { Text(uiStr(R.string.ui_editor_retry)) }
            } else if (showProgress) CircularProgressIndicator(Modifier.size(28.dp))
        }
    }
}

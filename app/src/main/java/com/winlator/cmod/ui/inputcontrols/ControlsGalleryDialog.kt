package com.winlator.cmod.ui.inputcontrols

import android.app.Activity
import android.app.Dialog
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.Typeface
import android.view.ViewGroup
import android.view.Window
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.theme.WinZTheme
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class LocalProfilePreviewEntry(
    val id: String,
    val displayName: String,
    val rawJson: String
)

private data class PreviewElement(
    val type: String,
    val shape: String,
    val x: Float,
    val y: Float,
    val scale: Float,
    val label: String,
    val color: Int,
    val orientation: Int,
    val bindingCount: Int,
    val areaW: Float,
    val areaH: Float
)

private data class ParsedProfilePreview(
    val name: String,
    val themeColor: Int,
    val elements: List<PreviewElement>,
    val customImageCount: Int
)

private fun parseProfilePreview(rawJson: String?): ParsedProfilePreview? {
    if (rawJson.isNullOrBlank()) return null
    return try {
        val obj = JSONObject(rawJson)
        val name = obj.optString("name", "Profile")
        val themeColor = obj.optInt("themeColor", 0)
        val embedded = obj.optJSONObject("customImages")
        val customImageCount = embedded?.length() ?: 0
        val arr = obj.optJSONArray("elements")
        val list = ArrayList<PreviewElement>(arr?.length() ?: 0)
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val el = arr.optJSONObject(i) ?: continue
                val type = el.optString("type", "BUTTON")
                val shape = el.optString("shape", "CIRCLE")
                val x = el.optDouble("x", 0.5).toFloat().coerceIn(0f, 1f)
                val y = el.optDouble("y", 0.5).toFloat().coerceIn(0f, 1f)
                val scale = el.optDouble("scale", 1.0).toFloat().coerceIn(0.4f, 2.5f)
                val text = el.optString("text", "").trim()
                val bindings = el.optJSONArray("bindings")
                val bindingCount = bindings?.length() ?: 4
                val fallbackLabel = if (text.isNotEmpty()) text else {
                    val b0 = bindings?.optString(0, "") ?: ""
                    b0.removePrefix("KEY_").removePrefix("GAMEPAD_BUTTON_")
                        .removePrefix("MOUSE_").replace("_", " ").take(4)
                }
                list.add(
                    PreviewElement(
                        type = type,
                        shape = shape,
                        x = x,
                        y = y,
                        scale = scale,
                        label = fallbackLabel,
                        color = el.optInt("customColor", 0),
                        orientation = el.optInt("orientation", 0),
                        bindingCount = bindingCount,
                        areaW = el.optDouble("areaWidthRatio", 0.38).toFloat(),
                        areaH = el.optDouble("areaHeightRatio", 0.64).toFloat()
                    )
                )
            }
        }
        ParsedProfilePreview(name, themeColor, list, customImageCount)
    } catch (_: Exception) {
        null
    }
}

@Composable
internal fun ProfileLayoutPreviewCanvas(
    rawJson: String?,
    modifier: Modifier = Modifier,
    loading: Boolean = false
) {
    val parsed = remember(rawJson) { parseProfilePreview(rawJson) }
    val textPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
    }
    Box(
        modifier = modifier
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0A111B))
            .border(1.dp, Color.White.copy(alpha = 0.12f), RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (loading && parsed == null) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        } else if (parsed == null) {
            Icon(
                Icons.Outlined.SportsEsports,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.25f),
                modifier = Modifier.size(28.dp)
            )
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val snap = (w / 100f).coerceAtLeast(1f)

                // Subtle grid
                val gridColor = Color.White.copy(alpha = 0.05f)
                val step = w / 10f
                var gx = step
                while (gx < w) {
                    drawLine(gridColor, Offset(gx, 0f), Offset(gx, h), strokeWidth = 1f)
                    gx += step
                }
                var gy = h / 5f
                while (gy < h) {
                    drawLine(gridColor, Offset(0f, gy), Offset(w, gy), strokeWidth = 1f)
                    gy += h / 5f
                }

                val defaultTint = if (parsed.themeColor != 0) Color(parsed.themeColor) else Color(0xFF4BA3FF)
                for (el in parsed.elements) {
                    val cx = el.x * w
                    val cy = el.y * h
                    val accent = if (el.color != 0) Color(el.color) else defaultTint
                    val fill = Color(0xFF132235).copy(alpha = 0.85f)
                    val strokeW = (snap * 0.28f).coerceAtLeast(1f)

                    when (el.type) {
                        "STICK" -> {
                            val r = snap * 6f * el.scale
                            drawCircle(fill, radius = r, center = Offset(cx, cy))
                            drawCircle(accent.copy(alpha = 0.65f), radius = r, center = Offset(cx, cy), style = Stroke(strokeW))
                            drawCircle(accent.copy(alpha = 0.9f), radius = r * 0.42f, center = Offset(cx, cy))
                        }
                        "DYNAMIC_STICK" -> {
                            val rw = w * el.areaW
                            val rh = h * el.areaH
                            drawRoundRect(
                                accent.copy(alpha = 0.14f),
                                topLeft = Offset(cx - rw / 2f, cy - rh / 2f),
                                size = Size(rw, rh),
                                cornerRadius = CornerRadius(snap * 1.5f)
                            )
                            drawRoundRect(
                                accent.copy(alpha = 0.55f),
                                topLeft = Offset(cx - rw / 2f, cy - rh / 2f),
                                size = Size(rw, rh),
                                cornerRadius = CornerRadius(snap * 1.5f),
                                style = Stroke(strokeW)
                            )
                            drawCircle(accent.copy(alpha = 0.7f), radius = snap * 3.5f, center = Offset(cx, cy), style = Stroke(strokeW))
                        }
                        "D_PAD" -> {
                            val base = snap * 16f * el.scale
                            val piece = base * 0.30f
                            val dist = piece * 1.12f
                            val cr = CornerRadius(piece * 0.25f)
                            val offsets = arrayOf(
                                Offset(cx, cy - dist), Offset(cx + dist, cy),
                                Offset(cx, cy + dist), Offset(cx - dist, cy)
                            )
                            for (o in offsets) {
                                drawRoundRect(fill, Offset(o.x - piece / 2f, o.y - piece / 2f), Size(piece, piece), cr)
                                drawRoundRect(accent.copy(alpha = 0.75f), Offset(o.x - piece / 2f, o.y - piece / 2f), Size(piece, piece), cr, style = Stroke(strokeW))
                            }
                        }
                        "TRACKPAD" -> {
                            val hw = snap * 6f * el.scale
                            val hh = snap * 6f * el.scale
                            drawRoundRect(fill, Offset(cx - hw, cy - hh), Size(hw * 2f, hh * 2f), CornerRadius(hh * 0.35f))
                            drawRoundRect(accent.copy(alpha = 0.7f), Offset(cx - hw, cy - hh), Size(hw * 2f, hh * 2f), CornerRadius(hh * 0.35f), style = Stroke(strokeW))
                        }
                        "RANGE_BUTTON" -> {
                            var hw = snap * ((el.bindingCount * 4f) / 2f) * el.scale
                            var hh = snap * 2f * el.scale
                            if (el.orientation == 1) {
                                val t = hw; hw = hh; hh = t
                            }
                            drawRoundRect(fill, Offset(cx - hw, cy - hh), Size(hw * 2f, hh * 2f), CornerRadius(snap * 0.8f))
                            drawRoundRect(accent.copy(alpha = 0.75f), Offset(cx - hw, cy - hh), Size(hw * 2f, hh * 2f), CornerRadius(snap * 0.8f), style = Stroke(strokeW))
                        }
                        else -> { // BUTTON
                            when (el.shape) {
                                "RECT" -> {
                                    val hw = snap * 4f * el.scale
                                    val hh = snap * 2f * el.scale
                                    drawRoundRect(fill, Offset(cx - hw, cy - hh), Size(hw * 2f, hh * 2f), CornerRadius(snap * 0.4f))
                                    drawRoundRect(accent.copy(alpha = 0.8f), Offset(cx - hw, cy - hh), Size(hw * 2f, hh * 2f), CornerRadius(snap * 0.4f), style = Stroke(strokeW))
                                }
                                "ROUND_RECT" -> {
                                    val hw = snap * 4f * el.scale
                                    val hh = snap * 2f * el.scale
                                    drawRoundRect(fill, Offset(cx - hw, cy - hh), Size(hw * 2f, hh * 2f), CornerRadius(hh * 0.9f))
                                    drawRoundRect(accent.copy(alpha = 0.8f), Offset(cx - hw, cy - hh), Size(hw * 2f, hh * 2f), CornerRadius(hh * 0.9f), style = Stroke(strokeW))
                                }
                                "SQUARE" -> {
                                    val hw = snap * 2.5f * el.scale
                                    drawRoundRect(fill, Offset(cx - hw, cy - hw), Size(hw * 2f, hw * 2f), CornerRadius(snap * 0.9f))
                                    drawRoundRect(accent.copy(alpha = 0.8f), Offset(cx - hw, cy - hw), Size(hw * 2f, hw * 2f), CornerRadius(snap * 0.9f), style = Stroke(strokeW))
                                }
                                else -> { // CIRCLE
                                    val r = snap * 3f * el.scale
                                    drawCircle(fill, radius = r, center = Offset(cx, cy))
                                    drawCircle(accent.copy(alpha = 0.85f), radius = r, center = Offset(cx, cy), style = Stroke(strokeW))
                                }
                            }
                            if (el.label.isNotEmpty() && w >= 120f) {
                                drawIntoCanvas { canvas ->
                                    textPaint.color = if (el.color != 0) el.color else (if (parsed.themeColor != 0) parsed.themeColor else AndroidColor.WHITE)
                                    textPaint.textSize = (snap * 2.0f * el.scale).coerceIn(7f, 22f)
                                    val yOff = -(textPaint.descent() + textPaint.ascent()) * 0.5f
                                    canvas.nativeCanvas.drawText(el.label.take(4), cx, cy + yOff, textPaint)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

object ControlsGalleryHost {
    interface OnlineDownloadCallback {
        fun onDownloadSelected(selectedFiles: List<String>, prefetchedJson: Map<String, String>)
    }

    interface LocalImportCallback {
        fun onConfirmImport(selectedIds: List<String>)
    }

    interface ImportSourceCallback {
        fun onOpenLocal()
        fun onDownloadOnline()
    }

    @JvmStatic
    fun showImportSourceDialog(activity: Activity, callback: ImportSourceCallback) {
        val dialog = createComposeDialog(activity, widthFraction = 0.88f, heightFraction = null) { dismiss ->
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.FileDownload, null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        uiStr(R.string.import_profile),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = dismiss) { Icon(Icons.Outlined.Close, null) }
                }
                ImportSourceCard(
                    icon = Icons.Outlined.FolderOpen,
                    title = "Open local profile",
                    subtitle = "Import .icp files from device storage with visual preview",
                    onClick = { dismiss(); callback.onOpenLocal() }
                )
                ImportSourceCard(
                    icon = Icons.Outlined.CloudDownload,
                    title = "Download profiles",
                    subtitle = "Browse online controls gallery with live layout previews",
                    onClick = { dismiss(); callback.onDownloadOnline() }
                )
            }
        }
        dialog.show()
    }

    @JvmStatic
    fun showOnlineGallery(
        activity: Activity,
        urlTemplate: String,
        filenames: Array<String>,
        callback: OnlineDownloadCallback
    ) {
        val cleanNames = filenames.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanNames.isEmpty()) return
        showGalleryDialog(activity) { dismiss ->
            OnlineControlsGalleryContent(
                urlTemplate = urlTemplate,
                filenames = cleanNames,
                onDismiss = dismiss,
                onDownload = { selected, cache ->
                    dismiss()
                    callback.onDownloadSelected(selected, cache)
                }
            )
        }
    }

    @JvmStatic
    fun showLocalImportPreview(
        activity: Activity,
        entries: List<LocalProfilePreviewEntry>,
        callback: LocalImportCallback
    ) {
        if (entries.isEmpty()) return
        showGalleryDialog(activity) { dismiss ->
            LocalControlsImportGalleryContent(
                entries = entries,
                onDismiss = dismiss,
                onConfirm = { selectedIds ->
                    dismiss()
                    callback.onConfirmImport(selectedIds)
                }
            )
        }
    }

    private fun showGalleryDialog(activity: Activity, content: @Composable (dismiss: () -> Unit) -> Unit) {
        createComposeDialog(activity, widthFraction = 0.94f, heightFraction = 0.90f, content = content).show()
    }

    private fun createComposeDialog(
        activity: Activity,
        widthFraction: Float,
        heightFraction: Float?,
        content: @Composable (dismiss: () -> Unit) -> Unit
    ): Dialog {
        val dialog = androidx.activity.ComponentDialog(activity, android.R.style.Theme_Material_Dialog_NoActionBar)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val composeView = ComposeView(activity).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                WinZTheme {
                    Surface(
                        modifier = if (heightFraction != null) Modifier.fillMaxSize() else Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.background,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        content { dialog.dismiss() }
                    }
                }
            }
        }
        dialog.setContentView(composeView)
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            val dm = activity.resources.displayMetrics
            val maxW = (dm.widthPixels * widthFraction).toInt().coerceAtMost(
                if (heightFraction == null) (520 * dm.density).toInt() else dm.widthPixels
            )
            val h = if (heightFraction != null) (dm.heightPixels * heightFraction).toInt() else ViewGroup.LayoutParams.WRAP_CONTENT
            setLayout(maxW, h)
        }
        return dialog
    }
}

@Composable
private fun ImportSourceCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(42.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private suspend fun fetchUrlText(urlStr: String): String? = withContext(Dispatchers.IO) {
    try {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            instanceFollowRedirects = true
        }
        if (conn.responseCode in 200..299) {
            conn.inputStream.bufferedReader().use { it.readText() }
        } else null
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun OnlineControlsGalleryContent(
    urlTemplate: String,
    filenames: List<String>,
    onDismiss: () -> Unit,
    onDownload: (List<String>, Map<String, String>) -> Unit
) {
    val config = LocalConfiguration.current
    val columns = if (config.screenWidthDp > config.screenHeightDp) 3 else 2
    var query by remember { mutableStateOf("") }
    val selected = remember { mutableStateMapOf<String, Boolean>() }
    val jsonCache = remember { mutableStateMapOf<String, String>() }
    val loadingMap = remember { mutableStateMapOf<String, Boolean>() }
    var zoomedFile by remember { mutableStateOf<String?>(null) }

    val filtered = remember(filenames, query) {
        if (query.isBlank()) filenames
        else filenames.filter { it.contains(query.trim(), ignoreCase = true) }
    }
    val selectedList = selected.entries.filter { it.value }.map { it.key }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.SportsEsports, null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(uiStr(R.string.import_profile), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("${filtered.size} profiles • ${selectedList.size} selected", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, null) }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search profiles...") },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = if (query.isNotEmpty()) {
                    { IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Clear, null) } }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )

            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filtered, key = { it }) { filename ->
                    val rawJson = jsonCache[filename]
                    val isLoading = loadingMap[filename] == true
                    LaunchedEffect(filename) {
                        if (rawJson == null && loadingMap[filename] != true) {
                            loadingMap[filename] = true
                            val downloaded = fetchUrlText(String.format(urlTemplate, filename))
                            if (downloaded != null) jsonCache[filename] = downloaded
                            loadingMap[filename] = false
                        }
                    }
                    val isChecked = selected[filename] == true
                    val displayName = filename.removeSuffix(".icp").replace('_', ' ')
                    GalleryProfileCard(
                        title = displayName,
                        rawJson = rawJson,
                        loading = isLoading,
                        selected = isChecked,
                        onToggle = { selected[filename] = !isChecked },
                        onZoom = { zoomedFile = filename }
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = {
                    if (selectedList.size == filtered.size && filtered.isNotEmpty()) {
                        selected.clear()
                    } else {
                        filtered.forEach { selected[it] = true }
                    }
                }) {
                    Text(if (selectedList.size == filtered.size && filtered.isNotEmpty()) "Clear" else "Select All")
                }
                Spacer(Modifier.weight(1f))
                OutlinedButton(onClick = onDismiss) { Text(uiStr(R.string.cancel)) }
                Button(
                    enabled = selectedList.isNotEmpty(),
                    onClick = { onDownload(selectedList, jsonCache.toMap()) }
                ) {
                    Icon(Icons.Outlined.Download, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("${uiStr(R.string.ui_import)} (${selectedList.size})")
                }
            }
        }

        zoomedFile?.let { file ->
            ZoomedPreviewOverlay(
                title = file.removeSuffix(".icp").replace('_', ' '),
                rawJson = jsonCache[file],
                onDismiss = { zoomedFile = null }
            )
        }
    }
}

@Composable
private fun LocalControlsImportGalleryContent(
    entries: List<LocalProfilePreviewEntry>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit
) {
    val config = LocalConfiguration.current
    val columns = if (config.screenWidthDp > config.screenHeightDp) minOf(3, entries.size.coerceAtLeast(1)) else minOf(2, entries.size.coerceAtLeast(1))
    val selected = remember(entries) {
        mutableStateMapOf<String, Boolean>().apply { entries.forEach { put(it.id, true) } }
    }
    var zoomed by remember { mutableStateOf<LocalProfilePreviewEntry?>(null) }
    val selectedIds = selected.entries.filter { it.value }.map { it.key }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.FileDownload, null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(uiStr(R.string.import_profile), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("${selectedIds.size} / ${entries.size} selected", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, null) }
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(entries, key = { it.id }) { entry ->
                    val isChecked = selected[entry.id] == true
                    GalleryProfileCard(
                        title = entry.displayName,
                        rawJson = entry.rawJson,
                        loading = false,
                        selected = isChecked,
                        onToggle = { selected[entry.id] = !isChecked },
                        onZoom = { zoomed = entry }
                    )
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = onDismiss) { Text(uiStr(R.string.cancel)) }
                Spacer(Modifier.width(10.dp))
                Button(enabled = selectedIds.isNotEmpty(), onClick = { onConfirm(selectedIds) }) {
                    Icon(Icons.Outlined.Check, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("${uiStr(R.string.ui_import)} (${selectedIds.size})")
                }
            }
        }

        zoomed?.let { entry ->
            ZoomedPreviewOverlay(
                title = entry.displayName,
                rawJson = entry.rawJson,
                onDismiss = { zoomed = null }
            )
        }
    }
}

@Composable
private fun GalleryProfileCard(
    title: String,
    rawJson: String?,
    loading: Boolean,
    selected: Boolean,
    onToggle: () -> Unit,
    onZoom: () -> Unit
) {
    val parsed = remember(rawJson) { parseProfilePreview(rawJson) }
    val borderColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Surface(
        onClick = onToggle,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        tonalElevation = if (selected) 4.dp else 1.dp
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth()) {
                ProfileLayoutPreviewCanvas(rawJson = rawJson, loading = loading, modifier = Modifier.fillMaxWidth())
                Surface(
                    shape = CircleShape,
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.55f),
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            if (selected) Icons.Outlined.Check else Icons.Outlined.Add,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                if (parsed != null) {
                    Surface(
                        onClick = onZoom,
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.55f),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).size(24.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Fullscreen, null, tint = Color.White, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
            Text(
                parsed?.name?.ifBlank { title } ?: title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                val count = parsed?.elements?.size ?: 0
                Text(
                    if (parsed != null) "$count controls" else if (loading) "..." else "Profile",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if ((parsed?.customImageCount ?: 0) > 0) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            "${parsed!!.customImageCount} skins",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomedPreviewOverlay(title: String, rawJson: String?, onDismiss: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.82f))
            .clickable(onClick = onDismiss)
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth().clickable(enabled = false) {}
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Outlined.Close, null) }
                }
                ProfileLayoutPreviewCanvas(rawJson = rawJson, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

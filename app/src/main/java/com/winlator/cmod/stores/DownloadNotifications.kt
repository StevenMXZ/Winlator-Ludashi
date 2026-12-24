package com.winlator.cmod.stores

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.text.format.Formatter
import android.view.View
import android.widget.RemoteViews
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.steam.SteamActivity
import com.winlator.cmod.ui.uiStr
import java.io.File
import java.util.concurrent.ConcurrentHashMap

internal object DownloadNotifications {
    private val last = ConcurrentHashMap<Int, Long>()
    private val bitmapCache = ConcurrentHashMap<String, Bitmap>()

    fun gameNotificationId(store: String, gameKey: String): Int {
        val hash = ("$store:$gameKey").hashCode() and 0x7FFFFFFF
        return 4000 + (hash % 45000)
    }

    fun channel(context: Context, id: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(id, uiStr(R.string.ludashi_download_channel), NotificationManager.IMPORTANCE_LOW).apply {
                description = uiStr(R.string.ludashi_download_channel_help)
            }
        )
    }

    fun downloadsIntent(context: Context, store: String): Intent = when {
        store.equals("Steam", true) -> Intent(context, SteamActivity::class.java).putExtra("steam_tab", 1)
        store.equals("GOG", true) -> Intent(context, com.winlator.cmod.gog.GogActivity::class.java).putExtra("gog_tab", 1)
        store.equals("Epic Games", true) || store.equals("Epic", true) ->
            Intent(context, StoreActivity::class.java).putExtra("store", "epic").putExtra("tab", 1)
        else -> Intent(context, StoreActivity::class.java).putExtra("store", "itch").putExtra("tab", 2)
    }

    private fun openDownloads(context: Context, store: String, requestCode: Int): PendingIntent {
        val open = downloadsIntent(context, store)
        return PendingIntent.getActivity(
            context,
            requestCode,
            open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    fun freeBytes(context: Context, dir: File? = null): Long = runCatching {
        val target = dir?.takeIf { it.exists() } ?: context.filesDir ?: Environment.getDataDirectory()
        StatFs(target.absolutePath).availableBytes
    }.getOrDefault(0L)

    fun totalBytes(context: Context, dir: File? = null): Long = runCatching {
        val target = dir?.takeIf { it.exists() } ?: context.filesDir ?: Environment.getDataDirectory()
        StatFs(target.absolutePath).totalBytes
    }.getOrDefault(0L)

    fun freeStorageText(context: Context, dir: File? = null): String {
        val free = freeBytes(context, dir)
        if (free <= 0L) return ""
        return Formatter.formatShortFileSize(context, free)
    }

    private fun loadCoverBitmap(coverPath: String?): Bitmap? {
        if (coverPath.isNullOrBlank()) return null
        bitmapCache[coverPath]?.let { if (!it.isRecycled) return it }
        val file = File(coverPath)
        if (!file.isFile || file.length() <= 0L) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 480 && bounds.outHeight / (sample * 2) >= 180) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            val maxW = 480
            val maxH = 180
            val scaled = if (decoded.width > maxW || decoded.height > maxH) {
                val ratio = minOf(maxW.toFloat() / decoded.width, maxH.toFloat() / decoded.height)
                val out = Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * ratio).toInt().coerceAtLeast(1),
                    (decoded.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
                if (out !== decoded) decoded.recycle()
                out
            } else decoded
            if (bitmapCache.size >= 8) bitmapCache.clear()
            bitmapCache[coverPath] = scaled
            scaled
        }.getOrNull()
    }

    fun resolveSteamCover(context: Context, appId: Int): String? {
        val dir = File(context.filesDir, "steam-artwork")
        val candidates = listOf(
            File(dir, "$appId-banner.jpg"),
            File(dir, "$appId-banner.png"),
            File(dir, "$appId-header.jpg"),
            File(dir, "$appId-cover.jpg"),
            File(dir, "$appId-cover.png")
        )
        return candidates.firstOrNull { it.isFile && it.length() > 0L }?.absolutePath
    }

    fun resolveGogCover(context: Context, gameId: String): String? {
        val dir = File(context.filesDir, "gog-artwork")
        return listOf(
            File(dir, "$gameId.jpg"),
            File(dir, "$gameId.png"),
            File(dir, "gog-$gameId.jpg"),
            File(dir, "gog-$gameId.png")
        ).firstOrNull { it.isFile && it.length() > 0L }?.absolutePath
    }

    fun resolveStoreCover(context: Context, storeId: String, gameKey: String): String? {
        val dir = File(context.filesDir, "store-artwork")
        return listOf(
            File(dir, "$storeId-$gameKey.jpg"),
            File(dir, "$storeId-$gameKey.png"),
            File(dir, "$gameKey.jpg"),
            File(dir, "$gameKey.png")
        ).firstOrNull { it.isFile && it.length() > 0L }?.absolutePath
    }

    private fun buildRemoteViews(
        context: Context,
        store: String,
        game: String,
        done: Long,
        total: Long,
        stage: String,
        speed: Long?,
        coverBitmap: Bitmap?,
        storageDir: File?,
        completed: Boolean = false
    ): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.notification_game_download)
        rv.setTextViewText(R.id.notif_title, game.ifBlank { store })
        rv.setTextViewText(R.id.notif_store, store)
        val freeText = freeStorageText(context, storageDir)
        rv.setTextViewText(R.id.notif_storage, if (freeText.isNotBlank()) "$freeText free" else "")
        rv.setViewVisibility(R.id.notif_storage, if (freeText.isNotBlank()) View.VISIBLE else View.GONE)

        if (coverBitmap != null && !coverBitmap.isRecycled) {
            rv.setImageViewBitmap(R.id.notif_cover, coverBitmap)
            rv.setViewVisibility(R.id.notif_cover, View.VISIBLE)
        } else {
            rv.setViewVisibility(R.id.notif_cover, View.GONE)
        }

        val pct = if (completed) 1000 else progress(done, total)
        if (completed) {
            rv.setProgressBar(R.id.notif_progress, 1000, 1000, false)
            rv.setTextViewText(R.id.notif_status, context.getString(R.string.store_download_complete))
            rv.setTextViewText(R.id.notif_speed, "")
        } else {
            rv.setProgressBar(R.id.notif_progress, 1000, pct, total <= 0L)
            val statusParts = buildList {
                val baseStage = stage.ifBlank { uiStr(R.string.gog_downloading) }
                if (total > 0L) add("$baseStage ${pct / 10}%") else add(baseStage)
                if (total > 0L) {
                    add("${Formatter.formatShortFileSize(context, done)} / ${Formatter.formatShortFileSize(context, total)}")
                }
            }
            rv.setTextViewText(R.id.notif_status, statusParts.joinToString(" · "))
            val speedText = if (speed != null && speed > 0L) transferTimingText(done, total, speed) else ""
            rv.setTextViewText(R.id.notif_speed, speedText)
        }
        return rv
    }

    fun build(
        context: Context,
        channel: String,
        store: String,
        game: String,
        done: Long = 0,
        total: Long = 0,
        stage: String = "",
        speed: Long? = null,
        coverPath: String? = null,
        storageDir: File? = null,
        requestCode: Int = 310
    ): Notification {
        val freeText = freeStorageText(context, storageDir)
        val detail = buildList {
            if (stage.isNotBlank()) add(stage)
            if (total > 0L) add("${progress(done, total) / 10}%")
            if (speed != null && speed > 0L) add(transferTimingText(done, total, speed))
            if (freeText.isNotBlank()) add("$freeText free")
        }.joinToString(" · ")
        val cover = loadCoverBitmap(coverPath)
        val rv = buildRemoteViews(context, store, game, done, total, stage, speed, cover, storageDir, completed = false)

        return Notification.Builder(context, channel)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(game.ifBlank { "Ludashi · $store" })
            .setContentText(detail)
            .setSubText(store)
            .setContentIntent(openDownloads(context, store, requestCode))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setGroup("ludashi-game-downloads")
            .setCustomContentView(rv)
            .setCustomBigContentView(rv)
            .apply {
                if (cover != null) setLargeIcon(cover)
                if (total > 0L) setProgress(1000, progress(done, total), false) else setProgress(0, 0, true)
            }
            .build()
    }

    fun progress(done: Long, total: Long): Int =
        if (total <= 0) 0 else (done.toDouble() / total * 1000).toInt().coerceIn(0, 1000)

    fun update(
        context: Context,
        id: Int,
        channel: String,
        store: String,
        game: String,
        done: Long,
        total: Long,
        stage: String,
        force: Boolean = false,
        speed: Long? = null,
        coverPath: String? = null,
        storageDir: File? = null
    ) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - (last[id] ?: -2000L) < 1000) return
        last[id] = now
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                .notify(id, build(context, channel, store, game, done, total, stage, speed, coverPath, storageDir, requestCode = id))
        }
    }

    fun cancel(context: Context, id: Int) {
        last.remove(id)
        runCatching { context.getSystemService(NotificationManager::class.java).cancel(id) }
    }

    fun completed(
        context: Context,
        id: Int,
        channel: String,
        store: String,
        game: String,
        coverPath: String? = null,
        storageDir: File? = null
    ) {
        runCatching {
            val cover = loadCoverBitmap(coverPath)
            val rv = buildRemoteViews(context, store, game, 1, 1, "", null, cover, storageDir, completed = true)
            val notification = Notification.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_download_complete)
                .setContentTitle(game)
                .setContentText(context.getString(R.string.store_download_complete))
                .setSubText("Ludashi · $store")
                .setContentIntent(openDownloads(context, store, id + 10000))
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setGroup("ludashi-game-downloads")
                .setCustomContentView(rv)
                .setCustomBigContentView(rv)
                .apply { if (cover != null) setLargeIcon(cover) }
                .build()
            context.getSystemService(NotificationManager::class.java).notify("download-complete", id, notification)
        }
    }
}

@Composable
internal fun StoreStorageSpaceCard(modifier: Modifier = Modifier, dir: File? = null) {
    val context = LocalContext.current
    val (free, total) = remember(context, dir) {
        DownloadNotifications.freeBytes(context, dir) to DownloadNotifications.totalBytes(context, dir)
    }
    if (total <= 0L) return
    val used = (total - free).coerceAtLeast(0L)
    val usedFraction = (used.toDouble() / total.toDouble()).toFloat().coerceIn(0f, 1f)
    val freeFormatted = remember(free) { Formatter.formatShortFileSize(context, free) }
    val totalFormatted = remember(total) { Formatter.formatShortFileSize(context, total) }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Storage, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    uiStr(R.string.storage_title),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "$freeFormatted free · $totalFormatted",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            LinearProgressIndicator(
                progress = { usedFraction },
                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp))
            )
        }
    }
}

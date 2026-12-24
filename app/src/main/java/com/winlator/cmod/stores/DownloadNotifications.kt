package com.winlator.cmod.stores

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.*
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.steam.SteamActivity
import com.winlator.cmod.ui.theme.WinlatorThemeManager
import com.winlator.cmod.ui.theme.winlatorColorScheme
import com.winlator.cmod.ui.uiStr
import java.io.File
import java.util.concurrent.ConcurrentHashMap

internal object DownloadNotifications {
    private enum class TransferVisualState { ACTIVE, PAUSED, FAILED, COMPLETED }

    private data class ArtPair(val cover: Bitmap, val backdrop: Bitmap)

    private val last = ConcurrentHashMap<Int, Long>()
    private val artCache = ConcurrentHashMap<String, ArtPair>()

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

    private fun actionIntent(
        context: Context,
        action: String,
        store: String,
        gameKey: String,
        notifId: Int,
        requestCode: Int
    ): PendingIntent {
        val intent = Intent(context, DownloadActionReceiver::class.java)
            .setAction(action)
            .putExtra(DownloadActionReceiver.EXTRA_STORE, store)
            .putExtra(DownloadActionReceiver.EXTRA_GAME_KEY, gameKey)
            .putExtra(DownloadActionReceiver.EXTRA_NOTIFICATION_ID, notifId)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun storeIconRes(store: String): Int = when {
        store.equals("Steam", true) -> R.drawable.ic_steam
        store.equals("GOG", true) -> R.drawable.ic_gog
        store.equals("Epic Games", true) || store.equals("Epic", true) -> R.drawable.ic_epic
        else -> R.drawable.ic_itch
    }

    private fun themeAccentColor(context: Context, state: TransferVisualState): Int = when (state) {
        TransferVisualState.PAUSED -> Color.parseColor("#FBBF24")
        TransferVisualState.FAILED -> Color.parseColor("#F87171")
        TransferVisualState.COMPLETED -> Color.parseColor("#34D399")
        TransferVisualState.ACTIVE -> runCatching {
            val scheme = winlatorColorScheme(WinlatorThemeManager.currentTheme(context), context)
            val argb = scheme.primary.toArgb()
            // Avoid invisible pure black/very dark accents on the dark notification surface.
            val lum = (0.299 * Color.red(argb) + 0.587 * Color.green(argb) + 0.114 * Color.blue(argb)) / 255.0
            if (lum < 0.35) Color.parseColor("#E2E8F0") else argb
        }.getOrDefault(Color.parseColor("#E2E8F0"))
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

    private fun loadArtPair(coverPath: String?): ArtPair? {
        if (coverPath.isNullOrBlank()) return null
        artCache[coverPath]?.let { cached ->
            if (!cached.cover.isRecycled && !cached.backdrop.isRecycled) return cached
        }
        val file = File(coverPath)
        if (!file.isFile || file.length() <= 0L) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= 240 && bounds.outHeight / (sample * 2) >= 240) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
            val roundedCover = createRoundedCenterCrop(decoded, sizePx = 168, radiusPx = 24f)
            val ambientBackdrop = createAmbientBackdrop(decoded, widthPx = 180, heightPx = 72)
            decoded.recycle()
            if (artCache.size >= 8) artCache.clear()
            ArtPair(roundedCover, ambientBackdrop).also { artCache[coverPath] = it }
        }.getOrNull()
    }

    private fun createRoundedCenterCrop(source: Bitmap, sizePx: Int, radiusPx: Float): Bitmap {
        val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val rect = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
        canvas.drawRoundRect(rect, radiusPx, radiusPx, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        val scale = maxOf(sizePx.toFloat() / source.width, sizePx.toFloat() / source.height)
        val drawW = source.width * scale
        val drawH = source.height * scale
        val dst = RectF((sizePx - drawW) / 2f, (sizePx - drawH) / 2f, (sizePx + drawW) / 2f, (sizePx + drawH) / 2f)
        canvas.drawBitmap(source, null, dst, paint)
        return out
    }

    private fun createAmbientBackdrop(source: Bitmap, widthPx: Int, heightPx: Int): Bitmap {
        // Downscale sharply then soften via 2-pass box blur so the game's palette wraps smoothly around the card.
        val tinyW = 48
        val tinyH = 20
        val tiny = Bitmap.createScaledBitmap(source, tinyW, tinyH, true)
        val blurred = fastBoxBlur(tiny, radius = 3)
        if (blurred !== tiny) tiny.recycle()
        val scaled = Bitmap.createScaledBitmap(blurred, widthPx, heightPx, true)
        if (scaled !== blurred) blurred.recycle()
        val out = scaled.copy(Bitmap.Config.ARGB_8888, true)
        if (out !== scaled) scaled.recycle()
        val canvas = Canvas(out)
        // Subtle vertical vignette to preserve contrast for light text.
        val gradient = LinearGradient(
            0f, 0f, widthPx.toFloat(), heightPx.toFloat(),
            intArrayOf(0x6612141A, 0x3312141A, 0x7712141A),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, widthPx.toFloat(), heightPx.toFloat(), Paint().apply { shader = gradient })
        return out
    }

    private fun fastBoxBlur(src: Bitmap, radius: Int): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        val temp = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        repeat(2) {
            // Horizontal pass
            for (y in 0 until h) {
                val row = y * w
                for (x in 0 until w) {
                    var r = 0; var g = 0; var b = 0; var count = 0
                    val x0 = (x - radius).coerceAtLeast(0)
                    val x1 = (x + radius).coerceAtMost(w - 1)
                    for (xx in x0..x1) {
                        val c = pixels[row + xx]
                        r += (c shr 16) and 0xFF
                        g += (c shr 8) and 0xFF
                        b += c and 0xFF
                        count++
                    }
                    temp[row + x] = (0xFF shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
                }
            }
            // Vertical pass
            for (x in 0 until w) {
                for (y in 0 until h) {
                    var r = 0; var g = 0; var b = 0; var count = 0
                    val y0 = (y - radius).coerceAtLeast(0)
                    val y1 = (y + radius).coerceAtMost(h - 1)
                    for (yy in y0..y1) {
                        val c = temp[yy * w + x]
                        r += (c shr 16) and 0xFF
                        g += (c shr 8) and 0xFF
                        b += c and 0xFF
                        count++
                    }
                    pixels[y * w + x] = (0xFF shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
                }
            }
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    fun resolveSteamCover(context: Context, appId: Int): String? {
        val primary = File(context.cacheDir, "steam-art")
        val legacy = File(context.filesDir, "steam-artwork")
        return listOf(
            File(primary, "$appId-cover-v2.jpg"),
            File(primary, "$appId-banner-v2.jpg"),
            File(legacy, "$appId-banner.jpg"),
            File(legacy, "$appId-banner.png"),
            File(legacy, "$appId-header.jpg"),
            File(legacy, "$appId-cover.jpg"),
            File(legacy, "$appId-cover.png")
        ).firstOrNull { it.isFile && it.length() > 0L }?.absolutePath
    }

    fun resolveGogCover(context: Context, gameId: String): String? {
        val primary = File(context.cacheDir, "gog-art")
        val legacy = File(context.filesDir, "gog-artwork")
        return listOf(
            File(primary, "$gameId-cover-v2.jpg"),
            File(primary, "$gameId.jpg"),
            File(primary, "$gameId.png"),
            File(legacy, "$gameId.jpg"),
            File(legacy, "$gameId.png"),
            File(legacy, "gog-$gameId.jpg"),
            File(legacy, "gog-$gameId.png")
        ).firstOrNull { it.isFile && it.length() > 0L }?.absolutePath
    }

    fun resolveStoreCover(context: Context, storeId: String, gameKey: String): String? {
        val primary = File(context.cacheDir, "$storeId-art")
        val legacy = File(context.filesDir, "store-artwork")
        return listOf(
            File(primary, "$gameKey.jpg"),
            File(primary, "$gameKey.png"),
            File(legacy, "$storeId-$gameKey.jpg"),
            File(legacy, "$storeId-$gameKey.png"),
            File(legacy, "$gameKey.jpg"),
            File(legacy, "$gameKey.png")
        ).firstOrNull { it.isFile && it.length() > 0L }?.absolutePath
    }

    private fun applyProgressBar(rv: RemoteViews, state: TransferVisualState, pct: Int, indeterminate: Boolean) {
        val activeVis = if (state == TransferVisualState.ACTIVE) View.VISIBLE else View.GONE
        val pausedVis = if (state == TransferVisualState.PAUSED) View.VISIBLE else View.GONE
        val failedVis = if (state == TransferVisualState.FAILED) View.VISIBLE else View.GONE
        val doneVis = if (state == TransferVisualState.COMPLETED) View.VISIBLE else View.GONE
        rv.setViewVisibility(R.id.notif_progress, activeVis)
        rv.setViewVisibility(R.id.notif_progress_paused, pausedVis)
        rv.setViewVisibility(R.id.notif_progress_failed, failedVis)
        rv.setViewVisibility(R.id.notif_progress_done, doneVis)
        val barId = when (state) {
            TransferVisualState.ACTIVE -> R.id.notif_progress
            TransferVisualState.PAUSED -> R.id.notif_progress_paused
            TransferVisualState.FAILED -> R.id.notif_progress_failed
            TransferVisualState.COMPLETED -> R.id.notif_progress_done
        }
        rv.setProgressBar(barId, 1000, pct, indeterminate)
    }

    private fun applyArt(rv: RemoteViews, store: String, art: ArtPair?) {
        if (art != null && !art.cover.isRecycled && !art.backdrop.isRecycled) {
            rv.setImageViewBitmap(R.id.notif_backdrop, art.backdrop)
            rv.setViewVisibility(R.id.notif_backdrop, View.VISIBLE)
            rv.setImageViewBitmap(R.id.notif_cover, art.cover)
            rv.setViewVisibility(R.id.notif_cover, View.VISIBLE)
            rv.setViewVisibility(R.id.notif_cover_placeholder, View.GONE)
        } else {
            rv.setViewVisibility(R.id.notif_backdrop, View.GONE)
            rv.setViewVisibility(R.id.notif_cover, View.GONE)
            rv.setImageViewResource(R.id.notif_cover_placeholder, storeIconRes(store))
            rv.setViewVisibility(R.id.notif_cover_placeholder, View.VISIBLE)
        }
    }

    private fun populateRemoteViews(
        context: Context,
        rv: RemoteViews,
        expanded: Boolean,
        store: String,
        game: String,
        gameKey: String,
        done: Long,
        total: Long,
        stage: String,
        speed: Long?,
        art: ArtPair?,
        storageDir: File?,
        state: TransferVisualState,
        notifId: Int,
        errorText: String = ""
    ) {
        val displayTitle = game.ifBlank { store }
        val pct = if (state == TransferVisualState.COMPLETED) 1000 else progress(done, total)
        val indeterminate = state == TransferVisualState.ACTIVE && total <= 0L

        applyArt(rv, store, art)
        rv.setTextViewText(R.id.notif_title, displayTitle)
        rv.setTextViewText(
            R.id.notif_percent,
            when {
                state == TransferVisualState.COMPLETED -> "100%"
                total > 0L -> "${pct / 10}%"
                else -> ""
            }
        )
        applyProgressBar(rv, state, pct, indeterminate)

        val stateLabel = when (state) {
            TransferVisualState.COMPLETED -> context.getString(R.string.store_download_complete)
            TransferVisualState.PAUSED -> context.getString(R.string.store_download_paused)
            TransferVisualState.FAILED -> context.getString(R.string.store_download_failed)
            TransferVisualState.ACTIVE -> stage.ifBlank { context.getString(R.string.gog_downloading) }
        }
        val bytesText = if (total > 0L && state != TransferVisualState.COMPLETED) {
            "${Formatter.formatShortFileSize(context, done)} / ${Formatter.formatShortFileSize(context, total)}"
        } else ""
        val speedText = if (state == TransferVisualState.ACTIVE && speed != null && speed > 0L) {
            transferTimingText(done, total, speed)
        } else ""

        if (expanded) {
            rv.setImageViewResource(R.id.notif_store_icon, storeIconRes(store))
            rv.setTextViewText(R.id.notif_store, store)
            rv.setTextViewText(R.id.notif_state_label, stateLabel)
            rv.setTextColor(R.id.notif_state_label, when (state) {
                TransferVisualState.PAUSED -> Color.parseColor("#FCD34D")
                TransferVisualState.FAILED -> Color.parseColor("#FCA5A5")
                TransferVisualState.COMPLETED -> Color.parseColor("#6EE7B7")
                TransferVisualState.ACTIVE -> Color.parseColor("#CBD5E1")
            })
            val freeText = freeStorageText(context, storageDir)
            rv.setTextViewText(
                R.id.notif_storage,
                if (freeText.isNotBlank()) context.getString(R.string.store_notif_free_space, freeText) else ""
            )
            rv.setViewVisibility(R.id.notif_storage, if (freeText.isNotBlank()) View.VISIBLE else View.GONE)

            val bottomPrimary = when {
                state == TransferVisualState.FAILED && errorText.isNotBlank() -> errorText
                bytesText.isNotBlank() -> bytesText
                state == TransferVisualState.COMPLETED -> context.getString(R.string.store_download_complete)
                else -> stateLabel
            }
            rv.setTextViewText(R.id.notif_status, bottomPrimary)
            rv.setTextViewText(R.id.notif_speed, speedText)
            rv.setViewVisibility(R.id.notif_speed, if (speedText.isNotBlank()) View.VISIBLE else View.GONE)

            val baseCode = notifId * 10
            when (state) {
                TransferVisualState.ACTIVE -> if (gameKey.isNotBlank()) {
                    rv.setTextViewText(R.id.notif_action_secondary, context.getString(R.string.gog_pause_download))
                    rv.setOnClickPendingIntent(
                        R.id.notif_action_secondary,
                        actionIntent(context, DownloadActionReceiver.ACTION_PAUSE, store, gameKey, notifId, baseCode + 1)
                    )
                    rv.setViewVisibility(R.id.notif_action_secondary, View.VISIBLE)
                    rv.setViewVisibility(R.id.notif_action_primary, View.GONE)
                } else {
                    rv.setViewVisibility(R.id.notif_action_secondary, View.GONE)
                    rv.setViewVisibility(R.id.notif_action_primary, View.GONE)
                }
                TransferVisualState.PAUSED, TransferVisualState.FAILED -> if (gameKey.isNotBlank()) {
                    rv.setTextViewText(R.id.notif_action_secondary, context.getString(R.string.cancel))
                    rv.setOnClickPendingIntent(
                        R.id.notif_action_secondary,
                        actionIntent(context, DownloadActionReceiver.ACTION_CANCEL, store, gameKey, notifId, baseCode + 2)
                    )
                    rv.setViewVisibility(R.id.notif_action_secondary, View.VISIBLE)
                    rv.setTextViewText(
                        R.id.notif_action_primary,
                        context.getString(
                            if (state == TransferVisualState.FAILED) R.string.store_notif_retry else R.string.gog_resume_download
                        )
                    )
                    rv.setOnClickPendingIntent(
                        R.id.notif_action_primary,
                        actionIntent(context, DownloadActionReceiver.ACTION_RESUME, store, gameKey, notifId, baseCode + 3)
                    )
                    rv.setViewVisibility(R.id.notif_action_primary, View.VISIBLE)
                } else {
                    rv.setViewVisibility(R.id.notif_action_secondary, View.GONE)
                    rv.setViewVisibility(R.id.notif_action_primary, View.GONE)
                }
                TransferVisualState.COMPLETED -> {
                    rv.setViewVisibility(R.id.notif_action_secondary, View.GONE)
                    rv.setTextViewText(R.id.notif_action_primary, context.getString(R.string.store_hint_open))
                    rv.setOnClickPendingIntent(R.id.notif_action_primary, openDownloads(context, store, baseCode + 4))
                    rv.setViewVisibility(R.id.notif_action_primary, View.VISIBLE)
                }
            }
        } else {
            val compactLine = buildList {
                add(store)
                add(stateLabel)
                if (bytesText.isNotBlank()) add(bytesText)
                if (speedText.isNotBlank()) add(speedText)
                else if (state == TransferVisualState.FAILED && errorText.isNotBlank()) add(errorText)
            }.joinToString(" · ")
            rv.setTextViewText(R.id.notif_status, compactLine)
        }
    }

    private fun buildInternal(
        context: Context,
        channel: String,
        store: String,
        game: String,
        gameKey: String,
        done: Long,
        total: Long,
        stage: String,
        speed: Long?,
        coverPath: String?,
        storageDir: File?,
        requestCode: Int,
        state: TransferVisualState,
        errorText: String = ""
    ): Notification {
        val art = loadArtPair(coverPath)
        val compact = RemoteViews(context.packageName, R.layout.notification_game_download_compact)
        val expanded = RemoteViews(context.packageName, R.layout.notification_game_download)
        populateRemoteViews(context, compact, false, store, game, gameKey, done, total, stage, speed, art, storageDir, state, requestCode, errorText)
        populateRemoteViews(context, expanded, true, store, game, gameKey, done, total, stage, speed, art, storageDir, state, requestCode, errorText)

        val fallbackText = buildList {
            add(store)
            when (state) {
                TransferVisualState.COMPLETED -> add(context.getString(R.string.store_download_complete))
                TransferVisualState.PAUSED -> add(context.getString(R.string.store_download_paused))
                TransferVisualState.FAILED -> add(errorText.ifBlank { context.getString(R.string.store_download_failed) })
                TransferVisualState.ACTIVE -> {
                    if (stage.isNotBlank()) add(stage)
                    if (total > 0L) add("${progress(done, total) / 10}%")
                }
            }
        }.joinToString(" · ")

        val ongoing = state == TransferVisualState.ACTIVE
        val smallIcon = when (state) {
            TransferVisualState.COMPLETED -> R.drawable.ic_download_complete
            TransferVisualState.PAUSED -> android.R.drawable.ic_media_pause
            TransferVisualState.FAILED -> android.R.drawable.stat_notify_error
            TransferVisualState.ACTIVE -> android.R.drawable.stat_sys_download
        }

        return Notification.Builder(context, channel)
            .setSmallIcon(smallIcon)
            .setColor(themeAccentColor(context, state))
            .setContentTitle(game.ifBlank { store })
            .setContentText(fallbackText)
            .setContentIntent(openDownloads(context, store, requestCode))
            .setOnlyAlertOnce(true)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setGroup("ludashi-game-downloads")
            .setCustomContentView(compact)
            .setCustomBigContentView(expanded)
            .apply {
                if (art != null) setLargeIcon(art.cover)
            }
            .build()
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
        requestCode: Int = 310,
        gameKey: String = ""
    ): Notification = buildInternal(
        context, channel, store, game, gameKey, done, total, stage, speed, coverPath, storageDir,
        requestCode, TransferVisualState.ACTIVE
    )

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
        storageDir: File? = null,
        gameKey: String = ""
    ) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - (last[id] ?: -2000L) < 1000) return
        last[id] = now
        runCatching {
            context.getSystemService(NotificationManager::class.java)
                .notify(
                    id,
                    build(context, channel, store, game, done, total, stage, speed, coverPath, storageDir, requestCode = id, gameKey = gameKey)
                )
        }
    }

    fun paused(
        context: Context,
        id: Int,
        channel: String,
        store: String,
        game: String,
        gameKey: String,
        done: Long,
        total: Long,
        coverPath: String? = null,
        storageDir: File? = null
    ) {
        last.remove(id)
        runCatching {
            val notification = buildInternal(
                context, channel, store, game, gameKey, done, total,
                context.getString(R.string.store_download_paused), null, coverPath, storageDir,
                requestCode = id, state = TransferVisualState.PAUSED
            )
            context.getSystemService(NotificationManager::class.java).notify(id, notification)
        }
    }

    fun failed(
        context: Context,
        id: Int,
        channel: String,
        store: String,
        game: String,
        gameKey: String,
        done: Long,
        total: Long,
        error: String,
        coverPath: String? = null,
        storageDir: File? = null
    ) {
        last.remove(id)
        runCatching {
            val notification = buildInternal(
                context, channel, store, game, gameKey, done, total,
                context.getString(R.string.store_download_failed), null, coverPath, storageDir,
                requestCode = id, state = TransferVisualState.FAILED, errorText = error
            )
            context.getSystemService(NotificationManager::class.java).notify(id, notification)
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
        last.remove(id)
        runCatching {
            val notification = buildInternal(
                context, channel, store, game, "", 1, 1,
                context.getString(R.string.store_download_complete), null, coverPath, storageDir,
                requestCode = id + 10000, state = TransferVisualState.COMPLETED
            )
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

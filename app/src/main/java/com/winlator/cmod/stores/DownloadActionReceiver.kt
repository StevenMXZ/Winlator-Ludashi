package com.winlator.cmod.stores

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.winlator.cmod.gog.GogApi
import com.winlator.cmod.gog.GogDownloadService
import com.winlator.cmod.gog.GogLibrary
import com.winlator.cmod.gog.GogTransfers
import com.winlator.cmod.steam.SteamService
import com.winlator.cmod.steam.SteamSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Handles inline Pause, Resume/Retry, and Cancel actions from store download notifications.
 */
class DownloadActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val store = intent.getStringExtra(EXTRA_STORE).orEmpty()
        val gameKey = intent.getStringExtra(EXTRA_GAME_KEY).orEmpty()
        val notifId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, 0)
        val app = context.applicationContext

        when (action) {
            ACTION_PAUSE -> when {
                store.equals("Steam", true) -> SteamSession.cancel()
                store.equals("GOG", true) -> {
                    GogLibrary.cancelRequested = false
                    GogLibrary.cancelled = true
                    GogApi.cancelWork()
                }
                else -> LudashiStore.find(storeId(store))?.let { StoreSessions.cancel(it) }
            }

            ACTION_RESUME -> {
                if (StoreSessions.paused) return
                when {
                    store.equals("Steam", true) -> {
                        val appId = gameKey.toIntOrNull() ?: return
                        if (notifId > 0) DownloadNotifications.cancel(app, notifId)
                        runCatching { app.startForegroundService(Intent(app, SteamService::class.java)) }
                        SteamSession.install(appId)
                    }
                    store.equals("GOG", true) -> {
                        if (gameKey.isBlank()) return
                        val pending = goAsync()
                        scope.launch {
                            try {
                                val record = GogLibrary.state.value.transfers[gameKey]
                                    ?: GogTransfers.load(app)[gameKey]
                                    ?: return@launch
                                val container = record.optInt("container")
                                val installer = record.optString("installer")
                                if (container <= 0 || installer.isBlank()) return@launch
                                if (notifId > 0) DownloadNotifications.cancel(app, notifId)
                                runCatching {
                                    app.startForegroundService(
                                        Intent(app, GogDownloadService::class.java)
                                            .putExtra("game", gameKey)
                                            .putExtra("container", container)
                                            .putExtra("installer", installer)
                                    )
                                }
                            } finally {
                                pending.finish()
                            }
                        }
                    }
                    else -> {
                        val selected = LudashiStore.find(storeId(store)) ?: return
                        if (gameKey.isBlank()) return
                        val pending = goAsync()
                        scope.launch {
                            try {
                                val record = StoreSessions.state(selected).value.transfers[gameKey]
                                    ?: StoreTransfers.load(app, selected)[gameKey]
                                    ?: return@launch
                                val gameJson = record.optJSONObject("game")?.toString() ?: return@launch
                                val container = record.optInt("container")
                                val upload = record.optString("upload")
                                if (container <= 0 || upload.isBlank()) return@launch
                                if (notifId > 0) DownloadNotifications.cancel(app, notifId)
                                runCatching {
                                    app.startForegroundService(
                                        Intent(app, StoreDownloadService::class.java)
                                            .putExtra("store", selected.id)
                                            .putExtra("game", gameJson)
                                            .putExtra("container", container)
                                            .putExtra("upload", upload)
                                    )
                                }
                            } finally {
                                pending.finish()
                            }
                        }
                    }
                }
            }

            ACTION_CANCEL -> when {
                store.equals("Steam", true) -> {
                    val appId = gameKey.toIntOrNull() ?: 0
                    if (SteamSession.downloading && (appId == 0 || SteamSession.downloadId == appId)) {
                        SteamSession.cancel()
                    } else if (appId > 0 && SteamSession.downloadId == appId) {
                        SteamSession.discardPaused(appId)
                    }
                    if (notifId > 0) DownloadNotifications.cancel(app, notifId)
                }
                store.equals("GOG", true) -> {
                    if (GogLibrary.state.value.busy && (gameKey.isBlank() || GogLibrary.state.value.activeId == gameKey)) {
                        GogLibrary.cancelRequested = true
                        GogLibrary.cancelled = true
                        GogApi.cancelWork()
                    } else if (gameKey.isNotBlank()) {
                        val pending = goAsync()
                        scope.launch {
                            try {
                                runCatching { GogTransfers.remove(app, gameKey) }
                            } finally {
                                pending.finish()
                            }
                        }
                    }
                    if (notifId > 0) DownloadNotifications.cancel(app, notifId)
                }
                else -> {
                    val selected = LudashiStore.find(storeId(store)) ?: return
                    if (StoreSessions.state(selected).value.busy && (gameKey.isBlank() || StoreSessions.state(selected).value.activeGame?.key == gameKey)) {
                        StoreSessions.cancel(selected)
                    } else if (gameKey.isNotBlank()) {
                        val pending = goAsync()
                        scope.launch {
                            try {
                                val record = StoreSessions.state(selected).value.transfers[gameKey]
                                    ?: StoreTransfers.load(app, selected)[gameKey]
                                val game = record?.optJSONObject("game")?.let { runCatching { StoreGame.parse(it) }.getOrNull() }
                                if (game != null) runCatching { StoreTransfers.delete(app, game) }
                            } finally {
                                pending.finish()
                            }
                        }
                    }
                    if (notifId > 0) DownloadNotifications.cancel(app, notifId)
                }
            }
        }
    }

    private fun storeId(store: String): String = when {
        store.equals("Epic Games", true) || store.equals("Epic", true) -> LudashiStore.EPIC.id
        store.equals("itch.io", true) || store.equals("itch", true) -> LudashiStore.ITCH.id
        else -> store.lowercase()
    }

    companion object {
        const val ACTION_PAUSE = "com.winlator.cmod.DOWNLOAD_ACTION_PAUSE"
        const val ACTION_RESUME = "com.winlator.cmod.DOWNLOAD_ACTION_RESUME"
        const val ACTION_CANCEL = "com.winlator.cmod.DOWNLOAD_ACTION_CANCEL"
        const val EXTRA_STORE = "store"
        const val EXTRA_GAME_KEY = "game_key"
        const val EXTRA_NOTIFICATION_ID = "notification_id"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

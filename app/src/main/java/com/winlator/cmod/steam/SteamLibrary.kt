package com.winlator.cmod.steam

import android.content.Context
import com.bumptech.glide.Glide
import com.winlator.cmod.stores.StoreSessions
import com.winlator.cmod.ui.library.LibraryItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

object SteamLibrary {
    // This singleton can first be initialized after a composition snapshot starts.
    // Keep its revision outside the Compose snapshot system.
    private val artworkRevision = MutableStateFlow(0)
    val artworkChanges = artworkRevision.asStateFlow()
    val artworkVersion get() = artworkRevision.value
    private val main by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val invalidationQueued = java.util.concurrent.atomic.AtomicBoolean(false)
    private val invalidateArtwork = Runnable {
        invalidationQueued.set(false)
        artworkRevision.value++
    }
    private fun publishArtwork() {
        // Coalesce a burst without continuously postponing visible updates.
        if (invalidationQueued.compareAndSet(false, true)) main.postDelayed(invalidateArtwork, 150)
    }
    @JvmStatic fun shortcutAppId(shortcut: com.winlator.cmod.container.Shortcut): Int? = shortcut.getExtra("steamAppId").toIntOrNull()
    private val images = ThreadPoolExecutor(4, 4, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue())
    private val requested = ConcurrentHashMap<String, FutureTask<Unit>>()
    private val artworkFailures = android.util.LruCache<String, Long>(256)
    private var artworkSnapshot = ""
    private var artworkByApp = emptyMap<Int, JSONObject>()
    private val parsedLock = Any()
    private var parsedOwnedJson: String? = null
    private var parsedOwnedApps: List<JSONObject> = emptyList()
    private var installedCacheDir: String? = null
    private var installedCacheVersion = -1
    private var installedCache: Map<Int, JSONObject> = emptyMap()

    @Synchronized private fun ownedArtwork(id: Int): JSONObject? {
        val library = SteamSession.library
        if (artworkSnapshot != library) {
            artworkByApp = ownedApps(library).mapNotNull { app -> app.optJSONObject("art")?.let { app.optInt("id") to it } }.toMap()
        }
        artworkSnapshot = library
        return artworkByApp[id]
    }

    private fun artworkAllowed() = !StoreSessions.paused && !SteamSession.gameActive

    internal fun pauseArtwork() {
        requested.values.forEach { it.cancel(true) }
        images.purge()
    }
    fun appId(path: String): Int? = path.removePrefix("steam://").takeIf { path.startsWith("steam://") }?.toIntOrNull()

    internal fun exportShortcut(context: Context, appId: Int) {
        val shortcut = SteamGames.shortcut(context, appId)
        if (shortcut != null && shortcut.getExtra("steamConfigured") == "1") {
            com.winlator.cmod.ui.library.ShortcutExporter.export(context, shortcut)
        } else {
            android.widget.Toast.makeText(context, com.winlator.cmod.ui.uiStr(com.winlator.cmod.R.string.steam_ui_configure_game_first),
                android.widget.Toast.LENGTH_LONG).show()
        }
    }
    fun added(context: Context, id: Int) = context.getSharedPreferences("steam-settings", 0).getBoolean("library-added-$id", false)
    fun setAdded(context: Context, id: Int, value: Boolean) {
        require(id > 0)
        context.getSharedPreferences("steam-settings", 0).edit().putBoolean("library-added-$id", value).apply()
        SteamGames.changed()
    }
    private fun ownedApps(json: String): Sequence<JSONObject> {
        val apps = runCatching { JSONObject(json).optJSONArray("owned_apps") }.getOrNull() ?: return emptySequence()
        return (0 until apps.length()).asSequence().mapNotNull { apps.optJSONObject(it)?.takeIf { app -> app.optInt("id") > 0 } }
    }
    private fun cachedOwnedApps(json: String): List<JSONObject> {
        synchronized(parsedLock) {
            if (parsedOwnedJson == json) return parsedOwnedApps
        }
        val parsed = ownedApps(json).toList()
        synchronized(parsedLock) {
            parsedOwnedJson = json
            parsedOwnedApps = parsed
        }
        return parsed
    }
    private fun cachedInstalled(context: Context): Map<Int, JSONObject> {
        val dir = File(context.filesDir, "steam-library")
        val version = SteamGames.version
        synchronized(parsedLock) {
            if (installedCacheDir == dir.path && installedCacheVersion == version) return installedCache
        }
        val records = dir.listFiles().orEmpty().filter {
            it.isFile && it.extension == "json" && it.nameWithoutExtension.toIntOrNull() != null
        }
        val parsed = records.associate { file ->
            val id = file.nameWithoutExtension.toInt()
            val common = runCatching { JSONObject(file.readText()).optJSONObject("common") }.getOrNull()
            id to JSONObject().put("id", id)
                .put("type", common?.optString("type").orEmpty())
                .put("name", common?.optString("name").orEmpty().ifBlank { "Steam game" })
        }
        synchronized(parsedLock) {
            installedCacheDir = dir.path
            installedCacheVersion = version
            installedCache = parsed
        }
        return parsed
    }
    fun items(context: Context, json: String, filterType: String = "game", mainLibraryOnly: Boolean = false, includeDemos: Boolean = false): List<LibraryItem> {
        val owned = cachedOwnedApps(json)
        val installed = cachedInstalled(context)
        val artworkNames = File(context.cacheDir, "steam-art").list()?.toSet().orEmpty()
        val preferences = context.getSharedPreferences("steam-settings", 0)
        return (owned + installed.values).distinctBy { it.optInt("id") }.mapNotNull { app ->
            val id = app.optInt("id")
            val local = installed[id]
            if (mainLibraryOnly && local == null && !preferences.getBoolean("library-added-$id", false)) return@mapNotNull null
            val type = local?.optString("type").orEmpty().trim().ifBlank { app.optString("type").trim() }
                .ifBlank { if (local != null) "game" else "" }
            if (!type.equals(filterType, true) && !(includeDemos && type.equals("demo", true))) return@mapNotNull null
            LibraryItem("steam-$id", "steam://$id",
                app.optString("name").ifBlank { local?.optString("name").orEmpty() }.ifBlank { "App $id" },
                if (local != null) "Steam · Installed" else "Steam · Not installed",
                artwork(context, id, "cover").takeIf { "$id-cover-v2.jpg" in artworkNames }?.path,
                artwork(context, id, "banner").takeIf { "$id-banner-v2.jpg" in artworkNames }?.path,
                null, null, preferences.getBoolean("favorite-$id", false), 0L)
        }
    }
    private fun artwork(context: Context, id: Int, kind: String) = File(context.cacheDir, "steam-art/$id-${if (kind == "cover") "cover-v2" else if (kind == "banner") "banner-v2" else kind}.jpg")

    internal fun artworkPath(context: Context, id: Int, kind: String) = artwork(context, id, kind).takeIf { it.isFile }?.path

    fun requestArtwork(context: Context, path: String, kind: String) {
        if (!artworkAllowed()) return
        val id = appId(path) ?: return
        val type = if (kind.contains("banner", true)) "banner" else "cover"
        val app = context.applicationContext
        val target = artwork(app, id, type)
        val key = target.path
        if (target.isFile || (artworkFailures.get(key) ?: 0L) > android.os.SystemClock.elapsedRealtime() || requested.containsKey(key)) return
        val fetch = Runnable {
            val tried = mutableSetOf<String>()
            fun checkActive() {
                if (!artworkAllowed() || Thread.currentThread().isInterrupted) throw InterruptedException()
            }
            fun save(urls: List<String>): Boolean = urls.any { url ->
                checkActive()
                if (!tried.add(url)) return@any false
                val request = Glide.with(app).downloadOnly().load(url).submit()
                try {
                    val file = request.get(12, java.util.concurrent.TimeUnit.SECONDS)
                    checkActive()
                    if (file.length() == 0L || !SteamArtwork.matchesKind(file, type)) return@any false
                    target.parentFile?.mkdirs()
                    val temporary = File.createTempFile("${target.name}-", ".pending", target.parentFile)
                    try { file.copyTo(temporary, true); checkActive(); check(temporary.renameTo(target)) }
                    finally { temporary.delete() }
                    publishArtwork()
                    true
                } catch (_: java.util.concurrent.ExecutionException) { false }
                catch (_: java.util.concurrent.TimeoutException) { false }
                finally { Glide.with(app).clear(request) }
            }
            try {
                checkActive()
                val ownedArt = ownedArtwork(id)
                val local = runCatching { SteamGames.info(app, id).optJSONObject("common") }.getOrNull()
                if (type == "banner") {
                    val candidates = (ownedArt?.let { SteamArtwork.fromSnapshot(it, type) }.orEmpty() +
                        local?.let { SteamArtwork.fromCommon(id, it, type) }.orEmpty())
                    if (save(candidates.filter { it.contains("hero", true) } + SteamArtwork.heroCandidates(id))) return@Runnable
                }
                if (ownedArt != null && save(SteamArtwork.fromSnapshot(ownedArt, type))) return@Runnable
                if (local != null && save(SteamArtwork.fromCommon(id, local, type))) return@Runnable
                if (save(SteamArtwork.urls(SteamArtwork.defaultUrl(id, type)))) return@Runnable
                checkActive()
                val live = if (SteamSession.signedIn) runCatching {
                    SteamSession.info(id).optJSONObject("common")
                }.onFailure { if (it is InterruptedException) throw it }.getOrNull() else null
                if (live != null && save(SteamArtwork.fromCommon(id, live, type))) return@Runnable
                checkActive()
                val store = runCatching { SteamStoreMetadata.fetch(id) }.getOrNull()
                if (type == "banner" && store != null && save(listOf(store.optString("header_image"), store.optString("capsule_image")).filter(SteamArtwork::isSteamAsset))) return@Runnable
                checkActive()
                val gridKey = com.winlator.cmod.ShortcutsFragment.artworkKey(app, false)
                val candidate = File(target.parentFile, target.name + ".grid.pending")
                candidate.delete()
                try {
                    if (com.winlator.cmod.bigpicture.steamgrid.LocalArtworkLookup.storeFallback(
                            app, gridKey, "", id, candidate, type == "banner", { artworkAllowed() }) &&
                        SteamArtwork.matchesKind(candidate, type)) {
                        checkActive()
                        check(candidate.renameTo(target))
                        publishArtwork()
                    }
                } finally { candidate.delete() }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } catch (error: Exception) {
                android.util.Log.d("SteamArtwork", "Could not cache Steam artwork for app $id", error)
            } finally {
                if (!target.isFile && artworkAllowed() && !Thread.currentThread().isInterrupted) {
                    artworkFailures.put(key, android.os.SystemClock.elapsedRealtime() + 60_000)
                }
            }
        }
        val task = object : FutureTask<Unit>(fetch, Unit) {
            override fun done() { requested.remove(key, this) }
        }
        if (requested.putIfAbsent(key, task) != null) return
        if (!artworkAllowed()) task.cancel(false) else images.execute(task)
    }
    @JvmStatic fun showMenu(context: Context) {
        SteamSheets.menu(context)
    }

    fun open(context: Context, path: String) {
        val id = appId(path)
        if (id != null && File(context.filesDir, "steam-library/$id.json").isFile && context is com.winlator.cmod.MainActivity) {
            context.supportFragmentManager.beginTransaction()
                .replace(com.winlator.cmod.R.id.FLFragmentContainer, SteamGameDetailFragment.newInstance(id))
                .addToBackStack("steam-game").commit()
            return
        }
        appId(path)?.let { SteamSheets.game(context, it) }
    }
}

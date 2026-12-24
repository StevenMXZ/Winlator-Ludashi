package com.winlator.cmod.stores

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.mutableIntStateOf
import com.winlator.cmod.ui.library.LibraryItem
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

object StoreSessions {
    internal val processStarted = System.currentTimeMillis()
    private val staleScanned = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile var paused = false
        private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val states = LudashiStore.entries.associateWith { MutableStateFlow(StoreSnapshot()) }
    private val cancellations = LudashiStore.entries.associateWith { java.util.concurrent.atomic.AtomicBoolean(false) }
    private val generations = LudashiStore.entries.associateWith { java.util.concurrent.atomic.AtomicInteger() }
    private val operationContext = ThreadLocal<Pair<LudashiStore, Int>?>()
    internal fun operation(store: LudashiStore) = operationContext.asContextElement(store to generations.getValue(store).get())
    internal fun live(store: LudashiStore): Boolean {
        val operation = operationContext.get()
        return !cancelled(store) && (operation == null || operation.first != store || operation.second == generations.getValue(store).get())
    }
    private val tasks = ConcurrentHashMap<LudashiStore, Job>()
    private val initialized = ConcurrentHashMap.newKeySet<LudashiStore>()
    private val processes = ConcurrentHashMap<String, Process>()
    internal fun state(store: LudashiStore) = states.getValue(store)
    internal fun cancelled(store: LudashiStore) = cancellations.getValue(store).get()
    internal fun fresh(store: LudashiStore) { cancellations.getValue(store).set(false) }
    fun cancel(store: LudashiStore) {
        if (store == LudashiStore.ITCH) ItchCatalog.cancel()
        generations.getValue(store).incrementAndGet()
        cancellations.getValue(store).set(true)
        tasks.remove(store)?.cancel()
        artworkTasks.entries.filter { LudashiStore.fromPath(it.key) == store }.forEach { it.value.cancel() }
        state(store).update { it.copy(loading = false) }
        StoreNetwork.stop(store)
        processes.remove(store.id)?.destroy()
    }
    @JvmStatic fun pauseForGame() {
        paused = true
        com.winlator.cmod.bigpicture.steamgrid.LocalArtworkLookup.cancelPending()
        com.winlator.cmod.steam.SteamLibrary.pauseArtwork()
        LudashiStore.entries.forEach(::cancel)
        processes.values.forEach { it.destroy() }
        com.winlator.cmod.gog.GogLibrary.cancelled = true
        com.winlator.cmod.gog.GogLibrary.pauseBackgroundWork()
    }
    @JvmStatic fun resumeForLibrary() {
        if (paused && !com.winlator.cmod.core.ContainerSessionGate.hasActiveSessions()) {
            paused = false
            LudashiStore.entries.forEach(::fresh)
            scope.launch { cleanDiscarded() }
        }
    }
    internal fun trackProcess(store: String, process: Process) { processes[store] = process; if (paused) process.destroy() }
    private val discarded = ConcurrentHashMap.newKeySet<File>()
    internal fun discard(folder: File) {
        discarded.add(folder)
        if (!paused) scope.launch { cleanDiscarded() }
    }
    private fun cleanDiscarded() {
        for (folder in discarded.toList()) {
            for (file in folder.walkBottomUp()) {
                if (paused) return
                if (file.exists() && !file.delete()) break
            }
            if (!folder.exists()) discarded.remove(folder)
        }
    }
    internal fun root(context: Context, store: LudashiStore) = File(context.filesDir, "ludashi-stores/${store.id}").apply { mkdirs() }
    internal fun records(context: Context, store: LudashiStore) = File(root(context, store), "installed").apply { mkdirs() }
    private fun cache(context: Context, store: LudashiStore): File? {
        val account = StoreVault.load(context, store)?.optString("account")?.takeIf { it.isNotBlank() } ?: return null
        return File(root(context, store), "libraries/${storeHash(account)}.json")
    }
    internal fun installed(context: Context, store: LudashiStore, check: () -> Unit = {}) {
        val records = records(context, store).listFiles().orEmpty().filter { it.extension == "json" }.mapNotNull { file ->
            check()
            StoreInstalls.installedRecord(context, store, file.nameWithoutExtension)?.let { file.nameWithoutExtension to it }
        }.toMap()
        state(store).update { it.copy(installed = records, revision = it.revision + 1) }
    }
    fun open(context: Context, store: LudashiStore) {
        if (!store.enabled(context) || paused) return
        fresh(store)
        if (!initialized.add(store)) return
        val app = context.applicationContext
        fresh(store)
        tasks[store] = scope.launch(operation(store)) {
            try {
                StoreNetwork.check(app, store)
                if (staleScanned.compareAndSet(false, true)) File(app.filesDir, "store-transfers").listFiles().orEmpty()
                    .filter { it.isDirectory && it.lastModified() < processStarted }.forEach(::discard)
                StoreNetwork.check(app, store)
                installed(app, store) { StoreNetwork.check(app, store) }
                StoreNetwork.check(app, store)
                StoreTransfers.restore(app, store)
                val saved = StoreVault.load(app, store)
                state(store).update { it.copy(signedIn = saved != null) }
                val cache = cache(app, store)
                if (cache?.isFile == true) runCatching {
                    val rows = JSONArray(cache.readText())
                    val games = (0 until rows.length()).map { i -> StoreNetwork.check(app, store); StoreGame.parse(rows.getJSONObject(i)) }
                    StoreNetwork.check(app, store)
                    state(store).update { it.copy(games = games) }
                }
                if (saved != null && (cache?.lastModified() ?: 0) < System.currentTimeMillis() - 6 * 3600000) refreshNow(app, store)
            } catch (error: Exception) {
                if (live(store) && !paused) state(store).update { it.copy(error = error.message.orEmpty(), loading = false) }
            } finally {
                if (!live(store) || paused) initialized.remove(store)
                StoreNetwork.stopIfIdle(store)
            }
        }
    }
    internal fun run(context: Context, store: LudashiStore, operation: suspend () -> Unit) {
        if (paused || !store.enabled(context) || state(store).value.busy) return
        cancel(store)
        fresh(store)
        tasks[store] = scope.launch(operation(store)) {
            state(store).update { it.copy(loading = true, error = "") }
            try { operation() }
            catch (error: Exception) { if (!cancelled(store) && !paused) state(store).update { it.copy(error = error.message ?: "Store operation failed") } }
            finally { if (live(store)) state(store).update { it.copy(loading = false) }; StoreNetwork.stopIfIdle(store) }
        }
    }
    fun refresh(context: Context, store: LudashiStore) { run(context, store) { refreshNow(context.applicationContext, store) } }
    internal suspend fun refreshNow(context: Context, store: LudashiStore) {
        StoreNetwork.check(context, store)
        state(store).update { it.copy(loading = true, error = "") }
        val loaded = when (store) {
            LudashiStore.ITCH -> ItchConnector.library(context)
            LudashiStore.EPIC -> EgsCatalog.fetchLibrary(context)
        }
        currentCoroutineContext().ensureActive()
        StoreNetwork.check(context, store)
        val games = libraryResult(loaded, state(store).value.games)
        atomicStoreFile(cache(context, store) ?: error("Store account is missing"), JSONArray().apply { games.forEach { put(it.json()) } }.toString())
        state(store).update { it.copy(games = games, signedIn = true, loading = false) }
    }
    internal fun libraryResult(loaded: List<StoreGame>, previous: List<StoreGame>): List<StoreGame> {
        val added = previous.filter { it.metadata.optBoolean("custom") }.map { it.id }.toSet()
        return (loaded.map { game -> if (game.id in added) game.copy(metadata = JSONObject(game.metadata.toString()).put("custom", true)) else game } +
            previous.filter { loaded.isEmpty() || it.id in added }).distinctBy { it.id }
    }
    fun signOut(context: Context, store: LudashiStore) {
        if (state(store).value.busy) return
        cancel(store)
        scope.launch {
            StoreVault.clear(context, store)
            val domains = when (store) {
                LudashiStore.ITCH -> listOf("itch.io")
                LudashiStore.EPIC -> listOf("epicgames.com", "unrealengine.com")
            }
            val cookies = android.webkit.CookieManager.getInstance()
            for (domain in domains) {
                for (host in listOf(domain, "www.$domain")) {
                    val address = "https://$host"
                    cookies.getCookie(address)?.split(';')?.forEach {
                        val name = it.substringBefore('=').trim()
                        cookies.setCookie(address, "$name=; Domain=.$domain; Path=/; Max-Age=0")
                        cookies.setCookie(address, "$name=; Path=/; Max-Age=0")
                    }
                }
            }
            cookies.flush()
            state(store).update { it.copy(games = emptyList(), signedIn = false, loading = false, error = "") }
        }
    }
    internal suspend fun loginFinished(context: Context, store: LudashiStore) {
        state(store).update { it.copy(games = emptyList(), signedIn = true) }
        refreshNow(context, store)
    }
    internal fun keepGame(context: Context, game: StoreGame) {
        val store = game.store
        val selected = game.copy(metadata = JSONObject(game.metadata.toString()).put("custom", true))
        val games = (state(store).value.games.filterNot { it.id == game.id } + selected)
        atomicStoreFile(cache(context, store) ?: error("Sign in first"), JSONArray().apply { games.forEach { put(it.json()) } }.toString())
        setLibraryVisibility(context, store, game.id, true)
        state(store).update { it.copy(games = games) }
    }
    private fun libraryVisibilityKey(store: LudashiStore, id: String) = "${store.id}-${storeHash(id).take(32)}-library-visible"

    internal fun isHiddenFromLibrary(context: Context, store: LudashiStore, id: String): Boolean =
        !context.getSharedPreferences("ludashi-store-games", 0).getBoolean(libraryVisibilityKey(store, id), true)

    internal fun setLibraryVisibility(context: Context, store: LudashiStore, id: String, visible: Boolean) {
        context.getSharedPreferences("ludashi-store-games", 0).edit()
            .putBoolean(libraryVisibilityKey(store, id), visible).apply()
        state(store).update { it.copy(revision = it.revision + 1) }
    }

    internal fun removeFromLibrary(context: Context, store: LudashiStore, path: String) {
        val id = Uri.decode(path.substringAfter("://"))
        setLibraryVisibility(context, store, id, false)
    }
    internal fun allGames(snapshot: StoreSnapshot): List<StoreGame> =
        (snapshot.games + snapshot.installed.values.mapNotNull { runCatching { StoreGame.parse(it.getJSONObject("game")) }.getOrNull() }).distinctBy { it.id }
    internal fun items(context: Context, store: LudashiStore, snapshot: StoreSnapshot, mainLibraryOnly: Boolean = false): List<LibraryItem> {
        if (!store.enabled(context)) return emptyList()
        val prefs = context.getSharedPreferences("ludashi-store-games", 0)
        val artNames = File(context.cacheDir, "${store.id}-art").list()?.toSet().orEmpty()
        return allGames(snapshot).filter { game ->
            val visibility = libraryVisibilityKey(store, game.id)
            val isDownloading = snapshot.activeGame?.key == game.key
            val hasTransfer = snapshot.transfers[game.key]?.optString("status")?.let { it != "completed" } == true
            prefs.getBoolean(visibility, true) && (!mainLibraryOnly || game.key in snapshot.installed ||
                isDownloading || hasTransfer || prefs.contains(visibility) || game.metadata.optBoolean("custom"))
        }.map { game ->
            val record = snapshot.installed[game.key]
            val isDownloading = snapshot.activeGame?.key == game.key
            val transfer = snapshot.transfers[game.key]
            val statusText = when {
                isDownloading -> {
                    val pct = if (snapshot.total > 0) ((snapshot.done * 100) / snapshot.total).toInt().coerceIn(0, 100) else -1
                    if (pct >= 0) "${store.title} · ${snapshot.stage.ifBlank { "Downloading" }} $pct%"
                    else "${store.title} · ${snapshot.stage.ifBlank { "Downloading…" }}"
                }
                record != null -> "${store.title} · Installed"
                transfer != null && transfer.optString("status") != "completed" -> {
                    val done = transfer.optLong("done", 0L)
                    val total = transfer.optLong("total", 0L)
                    val pct = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else -1
                    if (pct >= 0) "${store.title} · Paused $pct%" else "${store.title} · Paused"
                }
                else -> "${store.title} · Not installed"
            }
            val art = File(context.cacheDir, "${store.id}-art/${game.key}.jpg").takeIf { "${game.key}.jpg" in artNames }
            LibraryItem("${store.id}-${game.key}", game.uri, game.title, statusText,
                art?.path, art?.path, null, null, prefs.getBoolean("${store.id}-${game.key}-favorite", false), prefs.getLong("${store.id}-${game.key}-last", 0))
        }
    }
    fun openGame(context: Context, path: String) {
        val store = LudashiStore.fromPath(path) ?: return
        val id = Uri.decode(path.substringAfter("://"))
        val key = storeHash(id).take(32)
        if (StoreInstalls.installedRecord(context, store, key) != null) {
            StoreDetailActivity.open(context, store.id, id)
        } else {
            StoreSheets.game(context, store.id, id)
        }
    }
    private val artwork = ConcurrentHashMap.newKeySet<String>()
    private val artworkTasks = ConcurrentHashMap<String, Job>()
    private val artworkSlots = kotlinx.coroutines.sync.Semaphore(2)
    private val artRetry = android.util.LruCache<String, Long>(256)
    fun requestArt(context: Context, path: String) {
        val store = LudashiStore.fromPath(path) ?: return
        if (paused || !store.enabled(context)) return
        val game = allGames(state(store).value).find { it.id == Uri.decode(path.substringAfter("://")) } ?: ItchCatalog.game(Uri.decode(path.substringAfter("://"))) ?: return
        val target = File(context.cacheDir, "${store.id}-art/${game.key}.jpg")
        if (target.isFile || (artRetry.get(path) ?: 0L) > android.os.SystemClock.elapsedRealtime() || !artwork.add(path)) return
        val job = scope.launch(operation(store), start = CoroutineStart.LAZY) {
            artworkSlots.withPermit {
                try {
                    StoreNetwork.check(context, store)
                    target.parentFile?.mkdirs()
                    val temporary = File(target.parentFile, target.name + ".pending")
                    try {
                        if (game.image.isNotBlank()) {
                            val data = StoreNetwork.bytes(context, store, game.image, 20 * 1024 * 1024)
                            StoreNetwork.check(context, store)
                            temporary.writeBytes(data)
                            StoreNetwork.check(context, store)
                            check(temporary.renameTo(target))
                        }
                    } catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { StoreNetwork.check(context, store) }
                    finally { temporary.delete() }
                    if (!target.isFile) {
                        val key = com.winlator.cmod.ShortcutsFragment.artworkKey(context, false)
                        val activeJob = currentCoroutineContext()[Job]
                        val allowed = java.util.function.BooleanSupplier {
                            activeJob?.isActive == true && !paused && live(store) && store.enabled(context)
                        }
                        runInterruptible {
                            com.winlator.cmod.bigpicture.steamgrid.LocalArtworkLookup.storeFallback(context, key, game.title, 0, target, true, allowed) ||
                                com.winlator.cmod.bigpicture.steamgrid.LocalArtworkLookup.storeFallback(context, key, game.title, 0, target, false, allowed)
                        }
                    }
                    StoreNetwork.check(context, store)
                    if (target.isFile) {
                        state(store).value.installed[game.key]?.let { StoreInstalls.icon(context, game, it.getInt("container")) }
                        state(store).update { it.copy(revision = it.revision + 1) }
                    }
                } catch (_: Exception) { }
            }
        }
        artworkTasks[path] = job
        job.invokeOnCompletion {
            if (!target.isFile && !paused && !job.isCancelled) artRetry.put(path, android.os.SystemClock.elapsedRealtime() + 120_000)
            artwork.remove(path); artworkTasks.remove(path, job); StoreNetwork.stopIfIdle(store)
        }
        if (paused || !live(store)) job.cancel() else job.start()
    }
}

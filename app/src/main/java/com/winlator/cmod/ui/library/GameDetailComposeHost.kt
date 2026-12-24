package com.winlator.cmod.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import android.content.Context
import android.os.Environment
import android.graphics.Bitmap
import java.io.File
import java.nio.file.Files
import org.json.JSONObject
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.ui.KeepLandscapeChromeHidden
import com.winlator.cmod.ui.applyAppFullscreen
import com.winlator.cmod.ui.input.UiGamepadAction
import com.winlator.cmod.ui.input.UiGamepadHandler
import com.winlator.cmod.ui.input.gamepadFocusRing
import com.winlator.cmod.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface GameDetailCallbacks {
    fun onPlay()
    fun onConfigure()
    fun onArguments()
    fun onSaves()
    fun onFavorite(favorite: Boolean)
    fun onRemove()
    fun onHome()
}

interface NavigableGameDetailCallbacks : GameDetailCallbacks { fun onNavigateGame(delta: Int): Boolean }

interface StoreDetailCallbacks : GameDetailCallbacks { fun onStoreExecutable() }

interface SteamDetailCallbacks : GameDetailCallbacks { fun onSteamMode(mode: String); fun onSteamExecutable() }

// Layout and statistics adapted from teldommm/WinLite. Ludashi keeps its original
// artwork selection/crop (including offline icons) and all six user-selected palettes.
object GameDetailComposeHost {
    @Composable
    fun StoreContent(title: String, brand: String, artwork: String?, favorite: Boolean, shortcut: Shortcut?, callbacks: GameDetailCallbacks, installedSize: String?, installed: Boolean = true, executable: String = "", installOptions: @Composable () -> Unit = {}, information: @Composable () -> Unit) {
        CompositionLocalProvider(LocalStoreInformation provides information, LocalStoreSize provides installedSize, LocalStoreDetail provides true, LocalStoreInstalled provides installed, LocalStoreExecutable provides executable, LocalStoreInstallOptions provides installOptions) {
            GameDetailScreen(title, brand, artwork, null, favorite, shortcut, callbacks)
        }
    }
    @JvmStatic
    fun createSteam(context: Context, title: String, artwork: String?, id: Int, callbacks: GameDetailCallbacks): ComposeView =
        ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { WinZTheme {
                val revision = com.winlator.cmod.steam.SteamGames.version
                val artRevision by com.winlator.cmod.steam.SteamLibrary.artworkChanges.collectAsState()
                val resolvedArtwork = remember(context, id, artRevision, artwork) {
                    com.winlator.cmod.steam.SteamLibrary.artworkPath(context, id, "banner")
                        ?: com.winlator.cmod.steam.SteamLibrary.artworkPath(context, id, "cover")
                        ?: artwork
                }
                val shortcut by produceState<Shortcut?>(null, id, revision) {
                    value = withContext(Dispatchers.IO) { com.winlator.cmod.steam.SteamGames.shortcut(context, id) }
                }
                GameDetailScreen(title, "Steam", resolvedArtwork, null, context.getSharedPreferences("steam-settings", 0).getBoolean("favorite-$id", false), shortcut, callbacks, id)
            } }
        }
    @JvmStatic
    fun create(context: Context, title: String, subtitle: String, fallback: Bitmap?, favorite: Boolean, shortcut: Shortcut, fragment: androidx.fragment.app.Fragment, callbacks: GameDetailCallbacks): ComposeView {
        applyAppFullscreen(context as? MainActivity)
        return ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                WinZTheme {
                    val artworkPath by produceState<String?>(null, shortcut.file.path, LibraryImageCache.revision) {
                        value = withContext(Dispatchers.IO) {
                            val base = com.winlator.cmod.core.FileUtils.getBasename(shortcut.file.path)
                            val root = File(Environment.getExternalStorageDirectory(), "Winlator")
                            listOf("banners/$base.user.png", "icons/$base.user.png", "banners/$base.png",
                                "covers/$base.user.png", "covers/$base.png")
                                .firstOrNull { File(root, it).isFile }?.let { File(root, it).path }
                        }
                    }
                    val resolvedSubtitle by produceState(subtitle, subtitle, shortcut.container.wineVersion) {
                        value = withContext(Dispatchers.IO) {
                            runCatching {
                                val contents = com.winlator.cmod.contents.ContentsManager(context.applicationContext).apply { syncContents() }
                                val info = com.winlator.cmod.core.WineInfo.fromIdentifier(context.applicationContext, contents, shortcut.container.wineVersion)
                                var version = info.fullVersion()
                                if (version.endsWith(".0")) version = version.dropLast(2)
                                val runtime = (if (info.type.equals("proton", true)) "Proton " else "Wine ") + version + " " + info.getArch()
                                val renderer = if (shortcut.getUseDisplayX()) "DisplayX" else if (shortcut.getRendererNative()) "EGL" else "Vulkan"
                                "$runtime · $renderer"
                            }.getOrDefault(subtitle)
                        }
                    }
                    var editing by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
                    val editorCallbacks = remember(callbacks) {
                        object : GameDetailCallbacks by callbacks {
                            override fun onConfigure() { editing = true }
                        }
                    }
                    var editorBack by remember { mutableStateOf<(() -> Unit)?>(null) }
                    val registerEditorBack = remember { { action: (() -> Unit)? -> editorBack = action } }
                    val goBackFromEditor = { editorBack?.invoke() ?: run { editing = false } }
                    BackHandler(editing, onBack = goBackFromEditor)
                    SideEffect {
                        (fragment as? com.winlator.cmod.GameDetailFragment)?.setEditorCloseAction(
                            if (editing) Runnable { goBackFromEditor() } else null)
                    }
                    DisposableEffect(fragment) {
                        onDispose { (fragment as? com.winlator.cmod.GameDetailFragment)?.setEditorCloseAction(null) }
                    }
                    CompositionLocalProvider(LocalArtworkMotion provides rememberArtworkMotionEnabled()) {
                        AnimatedContent(editing, transitionSpec = {
                            if (targetState) (slideInHorizontally(tween(160)) { it / 6 } + fadeIn(tween(180)))
                                .togetherWith(fadeOut(tween(120)))
                            else fadeIn(tween(180)).togetherWith(slideOutHorizontally(tween(160)) { it / 6 } + fadeOut(tween(160)))
                        }, label = "gameEditor") { showEditor ->
                            if (showEditor) com.winlator.cmod.ui.shortcut.ShortcutEditorV2WithBack(
                                fragment, shortcut, registerEditorBack) { editing = false }
                            else GameDetailScreen(shortcut.name, resolvedSubtitle, artworkPath, fallback,
                                shortcut.getExtra("favorite", "0") == "1", shortcut, editorCallbacks)
                        }
                    }
                }
            }
        }
    }
}

private val LocalStoreDetail = compositionLocalOf { false }
private val LocalStoreExecutable = compositionLocalOf { "" }
private val LocalStoreInstalled = compositionLocalOf { true }
private val LocalStoreInstallOptions = compositionLocalOf<@Composable () -> Unit> { {} }
private val LocalStoreSize = compositionLocalOf<String?> { null }
private val LocalStoreInformation = compositionLocalOf<@Composable () -> Unit> { {} }
private val LocalSteamInfoId = compositionLocalOf<Int?> { null }
private val LocalSteamDetail = compositionLocalOf { false }
private val LocalSteamReady = compositionLocalOf { true }
private val LocalSteamExecutable = compositionLocalOf { "" }
private val LocalSteamMode = compositionLocalOf { "RealSteam" }

@Composable
private fun GameDetailScreen(title: String, subtitle: String, artworkPath: String?, fallback: Bitmap?, initialFavorite: Boolean, shortcut: Shortcut?, callbacks: GameDetailCallbacks, steamId: Int? = null) {
    val activity = LocalContext.current as? MainActivity
    val context = LocalContext.current.applicationContext
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    if (landscape) KeepLandscapeChromeHidden(activity, restoreChromeOnPortrait = false)
    DisposableEffect(activity, landscape) {
        activity?.setBottomNavigationVisible(false)
        activity?.setMainToolbarVisible(false)
        onDispose { }
    }
    val steamArtwork = if (steamId != null && artworkPath == null) com.winlator.cmod.steam.rememberSteamArtwork(steamId, "banner") else null
    val imagePath = artworkPath ?: steamArtwork
    // Use the same viewport cache as the library backdrop, instead of decoding
    // a second full-screen bitmap under the generic artwork key on each opening.
    val metrics = context.resources.displayMetrics
    val artworkWidth = metrics.widthPixels.coerceIn(1, 2560)
    val artworkHeight = metrics.heightPixels.coerceIn(1, 1440)
    val artwork = rememberLibraryArtwork(imagePath, fallback, artworkWidth, artworkHeight) {
        LibraryImageCache.loadViewport(imagePath, artworkWidth, artworkHeight)
    }
    var resumeSerial by remember { mutableIntStateOf(0) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumeSerial++
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val storeSize = LocalStoreSize.current
    val steamDataRevision = if (steamId != null) com.winlator.cmod.steam.SteamUserData.contentRevision.intValue else 0
    val stats by produceState(GameStats(), shortcut?.file?.path, steamId, steamDataRevision, resumeSerial) {
        val loaded = withContext(Dispatchers.IO) {
            shortcut?.let { GameStatsLoader.load(context, it) } ?: GameStats()
        }
        val steamPlay = withContext(Dispatchers.IO) {
            steamId?.let { com.winlator.cmod.steam.SteamUserData.game(context, it) }
        }
        val basic = loaded.copy(
            playtimeMillis = maxOf(loaded.playtimeMillis,
                steamPlay?.optLong("playtimeForever")?.coerceAtLeast(0L)?.times(60000L) ?: 0L),
            lastPlayedMillis = maxOf(loaded.lastPlayedMillis,
                steamPlay?.optLong("rtimeLastPlayed")?.coerceAtLeast(0L)?.times(1000L) ?: 0L)
        )
        value = basic
        value = withContext(Dispatchers.IO) {
            val cached = shortcut?.let { GameStatsLoader.cachedSize(context, it) }
            val existingSize = storeSize ?: shortcut?.let {
                if (cached?.fresh == true) cached.text else GameStatsLoader.sizeText(context, it)
            }
            basic.copy(sizeText = existingSize ?: steamId?.let { installedSteamSizeText(context, it) })
        }
    }
    var favorite by remember(initialFavorite) { mutableStateOf(initialFavorite) }
    val toggle = { favorite = !favorite; callbacks.onFavorite(favorite) }
    val navigable = callbacks as? NavigableGameDetailCallbacks
    com.winlator.cmod.ui.input.UiGamepadHandler { action ->
        when (action) {
            com.winlator.cmod.ui.input.UiGamepadAction.ActionX -> { callbacks.onPlay(); true }
            com.winlator.cmod.ui.input.UiGamepadAction.ActionY -> { toggle(); true }
            com.winlator.cmod.ui.input.UiGamepadAction.PrevTab -> navigable?.onNavigateGame(-1) == true
            com.winlator.cmod.ui.input.UiGamepadAction.NextTab -> navigable?.onNavigateGame(1) == true
            else -> false
        }
    }
    val configured = true
    val executable = shortcut?.getExtra("steamExecutable").orEmpty()
    val swipeModifier = if (navigable != null) {
        Modifier.fillMaxSize().pointerInput(navigable, title) {
            var totalDrag = 0f
            detectHorizontalDragGestures(
                onDragStart = { totalDrag = 0f },
                onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount },
                onDragEnd = {
                    if (totalDrag < -90f) navigable.onNavigateGame(1)
                    else if (totalDrag > 90f) navigable.onNavigateGame(-1)
                }
            )
        }
    } else {
        Modifier.fillMaxSize()
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalSteamExecutable provides executable, LocalSteamInfoId provides steamId, LocalSteamDetail provides (steamId != null), LocalSteamReady provides configured, LocalSteamMode provides (steamId?.let { com.winlator.cmod.steam.SteamSettings.mode(context, it) } ?: "RealSteam")) {
        Box(swipeModifier) {
            if (landscape) LandscapeDetail(title, subtitle, artwork, favorite, stats, callbacks, toggle)
            else PortraitDetail(title, subtitle, artwork, favorite, stats, callbacks, toggle)
        }
    }
}

@Composable
private fun Artwork(artwork: Bitmap?, modifier: Modifier, landscape: Boolean = false) {
    Box(modifier.clipToBounds().background(MaterialTheme.colorScheme.background)) {
        if (artwork != null) {
            val imageBitmap = remember(artwork) { artwork.asImageBitmap() }
            Image(imageBitmap, null, Modifier.fillMaxSize().kenBurns(), contentScale = ContentScale.Crop)
        }
        if (landscape) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(
                        0.0f to Color.Black.copy(0.88f),
                        0.38f to Color.Black.copy(0.68f),
                        0.62f to Color.Black.copy(0.24f),
                        1.0f to Color.Transparent
                    )
                )
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(0.32f),
                        0.28f to Color.Transparent,
                        0.68f to Color.Transparent,
                        1.0f to Color.Black.copy(0.82f)
                    )
                )
            )
        } else {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(.22f), Color.Transparent, Color.Black.copy(.88f)))))
        }
    }
}

private fun cleanHeroTitle(raw: String): String {
    val cleaned = raw
        .replace(Regex("[\\s_-]+Win(64|32)[\\s_-]+Shipping$", RegexOption.IGNORE_CASE), "")
        .replace(Regex("[\\s_-]+Shipping$", RegexOption.IGNORE_CASE), "")
        .trim()
    return cleaned.ifEmpty { raw }
}

private tailrec fun Context.findComponentActivity(): androidx.activity.ComponentActivity? = when (this) {
    is androidx.activity.ComponentActivity -> this
    is android.content.ContextWrapper -> baseContext.findComponentActivity()
    else -> null
}

@Composable
private fun ArtControls(favorite: Boolean, toggle: () -> Unit) {
    val context = LocalContext.current
    val activity = remember(context) { context.findComponentActivity() }
    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        ArtButton({
            if (activity is MainActivity) activity.onBackPressed()
            else activity?.onBackPressedDispatcher?.onBackPressed()
        }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.ui_back)) }
        ArtButton(toggle) { Icon(if (favorite) Icons.Outlined.Star else Icons.Outlined.StarBorder, stringResource(R.string.ui_favorite)) }
    }
}

@Composable
private fun ArtButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Surface(onClick, Modifier.size(44.dp).gamepadFocusRing(14.dp), shape = WinZShapes.Medium, color = Color.Black.copy(.48f), contentColor = Color.White,
        border = BorderStroke(1.dp, Color.White.copy(.16f))) { Box(contentAlignment = Alignment.Center) { content() } }
}

@Composable
private fun LandscapeDetail(title: String, subtitle: String, artwork: Bitmap?, favorite: Boolean, stats: GameStats, callbacks: GameDetailCallbacks, toggle: () -> Unit) {
    val displayTitle = remember(title) { cleanHeroTitle(title) }
    val subtitleTags = remember(subtitle) {
        subtitle.split("·").map { it.trim() }.filter { it.isNotEmpty() }
    }
    Box(Modifier.fillMaxSize()) {
        Artwork(artwork, Modifier.fillMaxSize(), landscape = true)
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
        ) {
            ArtControls(favorite, toggle)
            val heroWidth = (maxWidth * 0.45f).coerceIn(320.dp, 410.dp)
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 28.dp, end = 20.dp, top = 66.dp, bottom = 52.dp)
                    .width(heroWidth)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = displayTitle,
                    color = Color.White,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitleTags.isNotEmpty()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        subtitleTags.forEach { tag ->
                            Surface(
                                shape = WinZShapes.Small,
                                color = Color.White.copy(alpha = 0.12f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                            ) {
                                Text(
                                    text = tag,
                                    color = Color.White.copy(alpha = 0.90f),
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = WinZShapes.Large,
                    color = Color.Black.copy(alpha = 0.56f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (LocalStoreInstalled.current) {
                            PlayButton(
                                callbacks::onPlay,
                                { mode -> (callbacks as? SteamDetailCallbacks)?.onSteamMode(mode) },
                                {
                                    if (callbacks is StoreDetailCallbacks) callbacks.onStoreExecutable()
                                    else (callbacks as? SteamDetailCallbacks)?.onSteamExecutable()
                                }
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                LandscapeAction(Icons.Outlined.Settings, stringResource(R.string.ui_configure), Modifier.weight(1f), callbacks::onConfigure)
                                LandscapeAction(Icons.Outlined.Dns, stringResource(R.string.ui_container), Modifier.weight(1f), callbacks::onArguments)
                                LandscapeAction(Icons.Outlined.Backup, savesLabel(), Modifier.weight(1f), callbacks::onSaves)
                                LandscapeAction(Icons.Outlined.Home, stringResource(R.string.ui_home), Modifier.weight(1f), callbacks::onHome)
                                LandscapeAction(
                                    Icons.Outlined.DeleteOutline,
                                    if (LocalSteamDetail.current || LocalStoreDetail.current) stringResource(R.string.steam_ui_uninstall)
                                    else stringResource(R.string.remove),
                                    Modifier.weight(1f),
                                    callbacks::onRemove,
                                    destructive = true
                                )
                            }
                        } else {
                            LocalStoreInstallOptions.current()
                        }
                    }
                }
            }
            if (stats.hasAny || LocalSteamDetail.current) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    if (stats.hasAny) LandscapeStatsStrip(stats)
                    LocalSteamInfoId.current?.let {
                        com.winlator.cmod.steam.SteamGameInfoPanel(it, landscape = true, onArtwork = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun LandscapeStatsStrip(stats: GameStats) {
    val entries = buildList {
        if (stats.playtimeMillis > 0) add(Stat(Icons.Outlined.Schedule, stringResource(R.string.ui_stat_playtime), formatPlaytime(stats.playtimeMillis)))
        if (stats.playCount > 0) add(Stat(Icons.Outlined.SportsEsports, stringResource(R.string.ui_stat_plays), stats.playCount.toString()))
        if (stats.lastPlayedMillis > 0) add(Stat(Icons.Outlined.History, stringResource(R.string.ui_stat_last_played), formatLastPlayed(stats.lastPlayedMillis)))
        stats.sizeText?.let { add(Stat(Icons.Outlined.Storage, stringResource(R.string.ui_stat_size), it)) }
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(28.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        entries.forEach { entry ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = entry.icon,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(
                        text = entry.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.62f),
                        maxLines = 1
                    )
                    Text(
                        text = entry.value,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun PortraitDetail(title: String, subtitle: String, artwork: Bitmap?, favorite: Boolean, stats: GameStats, callbacks: GameDetailCallbacks, toggle: () -> Unit) {
    // One scrolling column: title, two-column statistics and actions stay reachable at large fonts.
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.28f)) {
            Artwork(artwork, Modifier.fillMaxSize())
            ArtControls(favorite, toggle)
            Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                Text(title, color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(subtitle, color = Color.White.copy(.75f), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (stats.hasAny) StatsGrid(stats, Modifier.fillMaxWidth())
            LocalSteamInfoId.current?.let { com.winlator.cmod.steam.SteamGameInfoPanel(it) }
            if (LocalStoreInstalled.current) {
                PlayButton(callbacks::onPlay, { mode -> (callbacks as? SteamDetailCallbacks)?.onSteamMode(mode) }, { if (callbacks is StoreDetailCallbacks) callbacks.onStoreExecutable() else (callbacks as? SteamDetailCallbacks)?.onSteamExecutable() })
                val steamId = LocalSteamInfoId.current
                val context = LocalContext.current
                if (steamId != null) DetailAction(Icons.Outlined.FileUpload, stringResource(R.string.export), click = {
                    com.winlator.cmod.steam.SteamLibrary.exportShortcut(context, steamId)
                })
                DetailAction(Icons.Outlined.Settings, stringResource(R.string.ui_configure), callbacks::onConfigure)
                DetailAction(Icons.Outlined.Dns, stringResource(R.string.ui_enter_container), callbacks::onArguments)
                DetailAction(Icons.Outlined.Backup, savesLabel(), callbacks::onSaves)
                DetailAction(Icons.Outlined.Home, stringResource(R.string.ui_add_to_home), callbacks::onHome)
                DetailAction(Icons.Outlined.DeleteOutline, if (LocalSteamDetail.current || LocalStoreDetail.current) stringResource(R.string.steam_ui_uninstall) else stringResource(R.string.remove), callbacks::onRemove, true)
            } else LocalStoreInstallOptions.current()
            LocalStoreInformation.current()
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun savesLabel(): String = if (LocalSteamDetail.current && LocalSteamMode.current == "RealSteam")
    stringResource(R.string.steam_cloud_saves) else stringResource(R.string.ui_saves)

@Composable
private fun PlayButton(click: () -> Unit, chooseMode: (String) -> Unit, chooseExecutable: () -> Unit) {
    val steam = LocalSteamDetail.current
    val mode = LocalSteamMode.current
    val modeProgress = LocalSteamInfoId.current?.let { com.winlator.cmod.steam.SteamLaunch.modeStatus(it) }
    val modeBusy = modeProgress?.busy == true
    var expanded by remember { mutableStateOf(false) }
    val stageText = when (modeProgress?.stage) {
        "download" -> stringResource(R.string.steam_mode_downloading)
        "verify" -> stringResource(R.string.steam_mode_verifying)
        "extract" -> stringResource(R.string.steam_mode_extracting)
        "client" -> stringResource(R.string.steam_mode_client)
        else -> stringResource(R.string.steam_mode_preparing)
    }
    val pct = if (modeProgress != null && modeProgress.total > 0) {
        ((modeProgress.done * 100) / modeProgress.total).toInt().coerceIn(0, 100)
    } else -1
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(click, enabled = LocalSteamReady.current && !modeBusy, modifier = Modifier.weight(1f).heightIn(min = 44.dp), shape = WinZShapes.Medium) {
            if (modeBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = LocalContentColor.current
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (pct >= 0) "$stageText ($pct%)" else stageText,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Icon(Icons.Outlined.PlayArrow, null); Spacer(Modifier.width(8.dp))
                Text(if (!LocalSteamReady.current) stringResource(R.string.steam_ui_configure_first)
                    else if (steam) stringResource(if (mode == "RealSteam") R.string.steam_ui_client else R.string.steam_ui_offline)
                    else stringResource(if (LocalStoreDetail.current && LocalStoreExecutable.current.isBlank()) R.string.steam_ui_choose_exe else R.string.ui_play), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (steam || LocalStoreDetail.current) IconButton(onClick = chooseExecutable, enabled = !modeBusy, modifier = Modifier.size(40.dp)) {
            Icon(Icons.Outlined.FolderOpen, stringResource(R.string.steam_ui_choose_exe), Modifier.size(20.dp))
        }
        if (steam) Box {
            FilledTonalIconButton(onClick = { expanded = true }, enabled = !com.winlator.cmod.steam.SteamSession.gameActive && !modeBusy) {
                Icon(Icons.Outlined.ArrowDropDown, stringResource(R.string.steam_ui_launch))
            }
            DropdownMenu(expanded, { expanded = false }) {
                listOf("RealSteam" to R.string.steam_ui_client, "Goldberg" to R.string.steam_ui_offline).forEach { (value, label) ->
                    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = { expanded = false; chooseMode(value) },
                        trailingIcon = { if (mode == value) Icon(Icons.Outlined.Check, null) })
                }
            }
        }
        val steamId = LocalSteamInfoId.current
        val context = LocalContext.current
        val configuration = LocalConfiguration.current
        if (steamId != null && configuration.screenWidthDp > configuration.screenHeightDp) {
            IconButton(
                onClick = { com.winlator.cmod.steam.SteamLibrary.exportShortcut(context, steamId) },
                enabled = !modeBusy,
                modifier = Modifier.size(40.dp)
            ) { Icon(Icons.Outlined.FileUpload, stringResource(R.string.export)) }
        }
    }
    if (modeProgress != null && modeBusy) {
        if (modeProgress.total > 0) LinearProgressIndicator(
            progress = { (modeProgress.done.toFloat() / modeProgress.total).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth()
        ) else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Text(
            if (pct >= 0) "$stageText · $pct%" else stageText,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.88f)
        )
    } else if (modeProgress?.error?.isNotBlank() == true) {
        Text(modeProgress.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
    }
}

@Composable
private fun LandscapeAction(icon: ImageVector, label: String, modifier: Modifier, click: () -> Unit, destructive: Boolean = false) {
    Surface(
        onClick = click,
        modifier = modifier.fillMaxHeight().gamepadFocusRing(12.dp, scaleOnFocus = 1.03f),
        shape = WinZShapes.Medium,
        color = Color.White.copy(.10f),
        contentColor = if (destructive) MaterialTheme.colorScheme.error else Color.White,
        border = BorderStroke(1.dp, Color.White.copy(.15f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 3.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Icon(icon, null, Modifier.size(18.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun DetailAction(icon: ImageVector, label: String, click: () -> Unit, destructive: Boolean = false) {
    Surface(click, Modifier.fillMaxWidth().heightIn(min = if (LocalSteamDetail.current) 48.dp else 54.dp).gamepadFocusRing(14.dp), shape = WinZShapes.Medium, color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null); Spacer(Modifier.width(12.dp)); Text(label, fontWeight = FontWeight.SemiBold)
        }
    }
}

private data class Stat(val icon: ImageVector, val label: String, val value: String)
@Composable
private fun StatsGrid(stats: GameStats, modifier: Modifier = Modifier, onArtwork: Boolean = false) {
    val entries = buildList {
        if (stats.playtimeMillis > 0) add(Stat(Icons.Outlined.Schedule, stringResource(R.string.ui_stat_playtime), formatPlaytime(stats.playtimeMillis)))
        if (stats.playCount > 0) add(Stat(Icons.Outlined.SportsEsports, stringResource(R.string.ui_stat_plays), stats.playCount.toString()))
        if (stats.lastPlayedMillis > 0) add(Stat(Icons.Outlined.History, stringResource(R.string.ui_stat_last_played), formatLastPlayed(stats.lastPlayedMillis)))
        stats.sizeText?.let { add(Stat(Icons.Outlined.Storage, stringResource(R.string.ui_stat_size), it)) }
    }
    BoxWithConstraints(modifier) {
        val columns = if (maxWidth >= (if (onArtwork) 200.dp else 280.dp) && LocalConfiguration.current.fontScale <= 1.3f) 2 else 1
        val showIcons = maxWidth >= 280.dp
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            entries.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { entry ->
                        Surface(Modifier.weight(1f), shape = WinZShapes.Small, color = if (onArtwork) Color.Black.copy(.58f) else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (onArtwork) Color.White else MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(1.dp, if (onArtwork) Color.White.copy(.16f) else MaterialTheme.colorScheme.outlineVariant)) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (showIcons) { Icon(entry.icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(10.dp)) }
                                Column(Modifier.weight(1f)) {
                                    Text(entry.label, style = MaterialTheme.typography.labelSmall, color = LocalContentColor.current.copy(.7f))
                                    Text(entry.value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                    if (row.size < columns) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

private fun installedSteamSizeText(context: Context, id: Int): String? = runCatching {
    val record = File(context.filesDir, "steam-library/$id.json")
    if (!record.isFile) return@runCatching null
    val dir = com.winlator.cmod.steam.SteamStorage.directory(context, JSONObject(record.readText()))
    if (!dir.isDirectory || Files.isSymbolicLink(dir.toPath())) return@runCatching null
    val deadline = android.os.SystemClock.uptimeMillis() + 3000L
    var size = 0L
    var examined = 0
    for (file in dir.walkTopDown().onEnter { !Files.isSymbolicLink(it.toPath()) }) {
        if (++examined > 150000 || android.os.SystemClock.uptimeMillis() > deadline) break
        if (file.isFile && !Files.isSymbolicLink(file.toPath())) size += file.length()
    }
    if (size > 0) formatBinarySize(size) else null
}.getOrNull()

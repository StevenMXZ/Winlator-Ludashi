package com.winlator.cmod.ui.library

import com.winlator.cmod.ui.MainNavigationGroup
import com.winlator.cmod.ui.input.gamepadFocusRing
import androidx.lifecycle.repeatOnLifecycle

import com.winlator.cmod.ui.uiStr
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.outlined.ExpandMore
import android.graphics.Bitmap
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.ViewCarousel
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap as composeAsImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.winlator.cmod.MainActivity
import com.winlator.cmod.steam.SteamActivity
import com.winlator.cmod.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

internal val LocalLibraryDataReady = androidx.compose.runtime.compositionLocalOf { true }

internal val LocalShowUninstalled = androidx.compose.runtime.compositionLocalOf<MutableState<Boolean>> { error("Library filter state missing") }

internal fun Bitmap.asImageBitmap(): ImageBitmap = this.composeAsImageBitmap()

@Composable
internal fun LibraryRoot(
    items: List<LibraryItem>,
    grid: Boolean,
    query: String,
    selectedShortcutPath: MutableState<String?>,
    cb: LibraryCallbacks,
    showAddGames: MutableState<Boolean>,
    steamFilterAvailable: Boolean
) {
    val context = LocalContext.current
    val cache = (context as? MainActivity)?.navigationCache
    val storePrefs = remember(context) { context.getSharedPreferences("library_compose_state", 0) }
    var filterName by rememberSaveable {
        val saved = storePrefs.getString("library_filter", cache?.libraryFilter ?: LibraryFilter.All.name)
            ?: LibraryFilter.All.name
        val valid = LibraryFilter.entries.any { it.name == saved }
        mutableStateOf(if (valid) saved else LibraryFilter.All.name)
    }
    val selectedFilter = LibraryFilter.valueOf(filterName)
    val filter = if (selectedFilter == LibraryFilter.Steam) LibraryFilter.All else selectedFilter
    val selectFilter: (LibraryFilter) -> Unit = {
        filterName = it.name
        cache?.libraryFilter = it.name
        storePrefs.edit().putString("library_filter", it.name).apply()
    }
    var storeMask by rememberSaveable { mutableStateOf(storePrefs.getInt("store-mask", 31)) }
    val changeStores: (Int) -> Unit = { mask -> storeMask = mask; storePrefs.edit().putInt("store-mask", mask).apply() }
    LaunchedEffect(Unit) {
        if (storePrefs.getInt("store-mask-version", 0) < 4) {
            if (storeMask == 7 || storeMask == 15) changeStores(31)
            storePrefs.edit().putInt("store-mask-version", 4).apply()
        }
        if (filterName == LibraryFilter.Steam.name) {
            selectFilter(LibraryFilter.All)
            changeStores(if (steamFilterAvailable) 2 else 31)
        }
    }
    val visible = remember(items, filter, query, storeMask) {
        val source = filterLibraryStores(filterLibraryItems(items, filter), storeMask)
        if (query.isBlank()) source else source.filter { it.name.contains(query, true) }
    }
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    val activity = LocalContext.current as? MainActivity
    DisposableEffect(activity, landscape) {
        activity?.setBottomNavigationVisible(!landscape)
        activity?.setMainToolbarVisible(!landscape)
        onDispose {
            activity?.setBottomNavigationVisible(true)
            activity?.setMainToolbarVisible(true)
        }
    }

    if (showAddGames.value) {
        ModalBottomSheet(
            onDismissRequest = { showAddGames.value = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
            dragHandle = null
        ) {
            Column(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 30.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LibraryAddGamesChoice("Stores", Icons.Outlined.Storefront) {
                    showAddGames.value = false
                    activity?.startActivity(Intent(activity, com.winlator.cmod.steam.StoresActivity::class.java))
                }
                LibraryAddGamesChoice("File Manager", Icons.Outlined.FolderOpen) {
                    showAddGames.value = false
                    activity?.navigateToMainDestination(R.id.main_menu_file_manager)
                }
            }
        }
    }

    val layoutPrefs = remember(context) {
        context.getSharedPreferences("library_compose_state", android.content.Context.MODE_PRIVATE)
    }
    var landscapeLayoutMode by remember {
        mutableStateOf(layoutPrefs.getInt("landscape_layout_mode", if (grid) 2 else 0).coerceIn(0, 3))
    }
    fun cycleLandscapeLayout() {
        val next = (landscapeLayoutMode + 1) % 4
        landscapeLayoutMode = next
        layoutPrefs.edit().putInt("landscape_layout_mode", next).apply()
        cb.onGridViewChanged(next == 2)
    }

    if (landscape && visible.isNotEmpty() && landscapeLayoutMode == 3) {
        var menu by remember { mutableStateOf<LibraryItem?>(null) }
        val installedLabel = uiStr(R.string.gog_installed)
        val hubGames = remember(visible, installedLabel) {
            visible.map { item ->
                val isStore = item.shortcutPath.startsWith("steam://") ||
                    item.shortcutPath.startsWith("gog://") ||
                    com.winlator.cmod.stores.LudashiStore.fromPath(item.shortcutPath) != null
                val installed = !isStore || item.containerName.endsWith("· Installed")
                val fallbackIcon = when {
                    item.shortcutPath.startsWith("steam://") -> R.drawable.ic_steam
                    item.shortcutPath.startsWith("gog://") -> R.drawable.ic_gog
                    item.shortcutPath.startsWith("epic://") -> R.drawable.ic_epic
                    item.shortcutPath.startsWith("itch://") -> R.drawable.ic_itch
                    else -> R.drawable.icon_shortcut
                }
                com.winlator.cmod.steam.StoreHubGame(
                    key = item.shortcutPath,
                    title = item.name,
                    subtitle = item.containerName,
                    imageModel = item.bannerPath ?: item.coverPath ?: (item.iconPath ?: item.fallbackIcon),
                    fallbackIcon = fallbackIcon,
                    installed = installed,
                    badge = if (isStore && installed) installedLabel else null,
                    positiveBadge = installed,
                    coverModel = item.coverPath ?: item.bannerPath ?: (item.iconPath ?: item.fallbackIcon)
                )
            }
        }
        val byPath = remember(visible) { visible.associateBy { it.shortcutPath } }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            com.winlator.cmod.steam.SteamOsBigPictureBrowser(
                games = hubGames,
                storeTitle = "MainLibrary",
                storeIcon = R.drawable.icon_shortcut,
                onOpenGame = { hub -> cb.onOpen(hub.key) },
                onSearchToggle = {},
                onRequestArt = { hub -> cb.onArtworkNeeded(hub.key, "banner") },
                topInset = 56.dp,
                topContent = { LibraryFilters(filter, selectFilter, storeMask, changeStores) },
                inlineActions = { hub ->
                    val item = byPath[hub.key]
                    if (item != null) {
                        Button(
                            onClick = { cb.onRun(item.shortcutPath) },
                            modifier = Modifier.height(38.dp).gamepadFocusRing(11.dp),
                            shape = RoundedCornerShape(11.dp),
                            colors = if (hub.installed) ButtonDefaults.buttonColors(
                                containerColor = com.winlator.cmod.steam.SteamOsPalette.Green,
                                contentColor = Color(0xFF061A0E)
                            ) else ButtonDefaults.buttonColors(),
                            contentPadding = PaddingValues(horizontal = 14.dp)
                        ) {
                            Icon(if (hub.installed) Icons.Outlined.PlayArrow else Icons.Outlined.Download, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                uiStr(if (hub.installed) R.string.ui_play else R.string.steam_ui_download),
                                fontWeight = FontWeight.Bold
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { cb.onAction(item.shortcutPath, LibraryComposeHost.ACTION_FAVORITE) },
                            modifier = Modifier.size(38.dp).gamepadFocusRing(11.dp)
                        ) {
                            Icon(
                                if (item.favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = uiStr(R.string.ui_favorite),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        OutlinedButton(
                            onClick = { cb.onOpen(item.shortcutPath) },
                            modifier = Modifier.height(38.dp).gamepadFocusRing(11.dp),
                            shape = RoundedCornerShape(11.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp)
                        ) {
                            Icon(Icons.Outlined.Info, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(uiStr(R.string.ui_view_details), style = MaterialTheme.typography.labelMedium)
                        }
                        IconButton(onClick = { menu = item }) {
                            Icon(Icons.Outlined.MoreVert, uiStr(R.string.ui_more_options), tint = Color.White)
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = 14.dp)) {
                LibraryLandscapeHeader(
                    activity = activity,
                    layoutMode = landscapeLayoutMode,
                    onArtwork = true,
                    onAddGames = { activity?.navigateToMainDestination(R.id.main_menu_file_manager) },
                    onCycleLayout = ::cycleLandscapeLayout
                )
            }
        }
        menu?.let { LibraryItemMenuCompat(it, cb) { menu = null } }
        return
    }

    if (landscape && visible.isNotEmpty() && landscapeLayoutMode == 0) {
        var menu by remember { mutableStateOf<LibraryItem?>(null) }
        LandscapePagerCore(
            items = visible,
            selectedShortcutPath = selectedShortcutPath,
            callbacks = cb,
            header = {
                LibraryLandscapeHeader(
                    activity = activity,
                    layoutMode = landscapeLayoutMode,
                    onArtwork = true,
                    onAddGames = { activity?.navigateToMainDestination(R.id.main_menu_file_manager) },
                    onCycleLayout = ::cycleLandscapeLayout
                )
                Spacer(Modifier.height(7.dp))
                LibraryFilters(filter, selectFilter, storeMask, changeStores)
            },
            footerActions = { item ->
                IconButton(onClick = { menu = item }) { Icon(Icons.Outlined.MoreVert, uiStr(R.string.ui_more_options), tint = Color.White) }
            }
        )
        menu?.let { LibraryItemMenuCompat(it, cb) { menu = null } }
        return
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 14.dp)) {
        if (landscape) {
            LibraryLandscapeHeader(
                activity = activity,
                layoutMode = landscapeLayoutMode,
                onArtwork = false,
                onAddGames = { activity?.navigateToMainDestination(R.id.main_menu_file_manager) },
                onCycleLayout = ::cycleLandscapeLayout
            )
            Spacer(Modifier.height(7.dp))
        }
        LibraryFilters(filter, selectFilter, storeMask, changeStores)
        if (visible.isEmpty()) {
            if (query.isNotBlank() || (filter != LibraryFilter.All && items.isNotEmpty())) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (query.isNotBlank()) uiStr(R.string.ui_no_games_match_your_search) else uiStr(R.string.ui_no_games_in_this_section),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Surface(
                        onClick = { activity?.navigateToMainDestination(R.id.main_menu_file_manager) },
                        modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Surface(
                                modifier = Modifier.size(72.dp),
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Add, null, modifier = Modifier.size(34.dp)) }
                            }
                            Spacer(Modifier.height(16.dp))
                            Text(uiStr(R.string.ui_add_games), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        } else if (landscape && landscapeLayoutMode == 1) {
            LandscapeSplitLibrary(
                visible = visible,
                selectedShortcutPath = selectedShortcutPath,
                cb = cb,
                modifier = Modifier.weight(1f)
            )
        } else {
            val initialSelectedIdx = remember(selectedShortcutPath.value, visible.size) {
                val target = selectedShortcutPath.value
                if (target != null) visible.indexOfFirst { it.shortcutPath == target }.takeIf { it >= 0 } else null
            }
            val scroll = rememberLazyGridState(
                initialFirstVisibleItemIndex = initialSelectedIdx ?: (cache?.libraryIndex ?: 0),
                initialFirstVisibleItemScrollOffset = if (initialSelectedIdx != null) 0 else (cache?.libraryOffset ?: 0)
            )
            var restoredPath by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(visible.size, selectedShortcutPath.value) {
                val target = selectedShortcutPath.value ?: return@LaunchedEffect
                if (restoredPath == target) return@LaunchedEffect
                val idx = visible.indexOfFirst { it.shortcutPath == target }
                if (idx >= 0) {
                    restoredPath = target
                    if (scroll.firstVisibleItemIndex != idx) {
                        scroll.scrollToItem(idx)
                    }
                }
            }
            LaunchedEffect(scroll, cache) {
                snapshotFlow { scroll.firstVisibleItemIndex to scroll.firstVisibleItemScrollOffset }
                    .collect { (index, offset) ->
                        cache?.libraryIndex = index
                        cache?.libraryOffset = offset
                    }
            }
            DisposableEffect(scroll, cache) {
                onDispose {
                    cache?.libraryIndex = scroll.firstVisibleItemIndex
                    cache?.libraryOffset = scroll.firstVisibleItemScrollOffset
                }
            }
            LazyVerticalGrid(
                state = scroll,
                columns = GridCells.Adaptive(if (grid || (landscape && landscapeLayoutMode == 2)) 172.dp else 360.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 112.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(visible, key = { it.id }) { item ->
                    if (grid || (landscape && landscapeLayoutMode == 2)) CoverArtworkCard(item, cb) else CompactArtworkCard(item, cb)
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LandscapeSplitLibrary(
    visible: List<LibraryItem>,
    selectedShortcutPath: MutableState<String?>,
    cb: LibraryCallbacks,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("library_compose_state", android.content.Context.MODE_PRIVATE) }
    val selection = remember(visible, selectedShortcutPath.value) {
        visible.firstOrNull { it.shortcutPath == selectedShortcutPath.value } ?: visible.firstOrNull()
    }
    val selectedIndex = remember(visible, selection?.shortcutPath) {
        selection?.let { sel -> visible.indexOfFirst { it.shortcutPath == sel.shortcutPath } }?.coerceAtLeast(0) ?: 0
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = selectedIndex)
    var restoredSplitPath by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(visible.size, selectedShortcutPath.value) {
        val target = selectedShortcutPath.value ?: return@LaunchedEffect
        if (restoredSplitPath == target) return@LaunchedEffect
        val idx = visible.indexOfFirst { it.shortcutPath == target }
        if (idx >= 0) {
            restoredSplitPath = target
            listState.scrollToItem(idx)
        }
    }
    val accent = com.winlator.cmod.ui.theme.controlAccentColor()
    Row(
        modifier = modifier.fillMaxSize().padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        androidx.compose.foundation.lazy.LazyColumn(
            state = listState,
            modifier = Modifier.weight(0.38f).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 14.dp)
        ) {
            items(visible, key = { it.id }) { item ->
                RequestArtworkCompat(item, cb)
                val selected = item.id == selection?.id
                Surface(
                    modifier = Modifier.fillMaxWidth().height(72.dp).gamepadFocusRing(13.dp).combinedClickable(
                        onClick = {
                            selectedShortcutPath.value = item.shortcutPath
                            prefs.edit().putString("selected_shortcut_path", item.shortcutPath).apply()
                        },
                        onLongClick = { cb.onAction(item.shortcutPath, LibraryComposeHost.ACTION_SETTINGS) }
                    ),
                    shape = RoundedCornerShape(13.dp),
                    color = if (selected) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) accent else MaterialTheme.colorScheme.outlineVariant
                    )
                ) {
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ArtworkCompat(
                            item.coverPath?.takeIf { it.endsWith(".user.png", true) }
                                ?: userArtworkPath(item)
                                ?: item.coverPath ?: item.bannerPath ?: item.iconPath,
                            item.fallbackIcon,
                            Modifier.size(52.dp).clip(RoundedCornerShape(9.dp))
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            LibraryStoreLabel(item, false)
                        }
                    }
                }
            }
        }

        if (selection != null) {
            BoxWithConstraints(Modifier.weight(0.62f).fillMaxHeight()) {
                val bannerWidth = (maxWidth - 16.dp).coerceAtLeast(0.dp)
                val bannerHeight = minOf(bannerWidth * (9f / 16f), (maxHeight - 120.dp).coerceAtLeast(110.dp))
                androidx.compose.animation.AnimatedContent(
                    targetState = selection,
                    contentKey = { it.id },
                    label = "librarySplitPreview"
                ) { item ->
                    RequestArtworkCompat(item, cb)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(bannerHeight)
                                    .clip(RoundedCornerShape(13.dp))
                                    .clickable { cb.onOpen(item.shortcutPath) }
                            ) {
                                ArtworkCompat(
                                    item.bannerPath?.takeIf { it.endsWith(".user.png", true) }
                                        ?: userArtworkPath(item)
                                        ?: item.bannerPath ?: item.coverPath ?: item.iconPath,
                                    item.fallbackIcon,
                                    Modifier.fillMaxSize()
                                )
                                Box(
                                    Modifier.fillMaxSize().background(
                                        Brush.verticalGradient(
                                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))
                                        )
                                    )
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        item.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    LibraryStoreLabel(item, false)
                                }
                                Button(
                                    onClick = { cb.onRun(item.shortcutPath) },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(uiStr(R.string.ui_play))
                                }
                                OutlinedButton(
                                    onClick = { cb.onOpen(item.shortcutPath) },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(uiStr(R.string.settings))
                                }
                                MenuButtonCompat(item, cb, false)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryLandscapeHeader(
    activity: MainActivity?,
    layoutMode: Int,
    onArtwork: Boolean,
    onAddGames: () -> Unit,
    onCycleLayout: () -> Unit
) {
    Box(Modifier.fillMaxWidth().height(48.dp)) {
        Row(
            modifier = Modifier.align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                uiStr(R.string.library),
                color = if (onArtwork) Color.White else MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(4.dp))
            LibraryTopIcon(
                when (layoutMode) {
                    0 -> Icons.Outlined.ViewList
                    1 -> Icons.Outlined.GridView
                    2 -> Icons.Outlined.Photo
                    else -> Icons.Outlined.ViewCarousel
                },
                uiStr(if (layoutMode == 2) R.string.ui_list_view else R.string.ui_grid_view),
                onCycleLayout,
                onArtwork
            )
            LibraryTopIcon(Icons.Outlined.Add, uiStr(R.string.ui_add_games), onAddGames, onArtwork)
            LibraryTopIcon(
                Icons.Outlined.ShoppingBag,
                uiStr(R.string.steam_ui_stores),
                { activity?.startActivity(Intent(activity, com.winlator.cmod.steam.StoresActivity::class.java)) },
                onArtwork
            )
        }
        Surface(
            modifier = Modifier.align(Alignment.Center),
            shape = RoundedCornerShape(14.dp),
            color = if (onArtwork) Color.Black.copy(alpha = 0.48f) else MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                1.dp,
                if (onArtwork) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            )
        ) {
            Box(Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                MainNavigationGroup(activity, R.id.main_menu_shortcuts, onArtwork)
            }
        }
        com.winlator.cmod.ui.LandscapeStatusCluster(
            modifier = Modifier.align(Alignment.CenterEnd),
            onArtwork = onArtwork
        )
    }
}

@Composable
private fun LibraryTopIcon(icon: ImageVector, label: String, click: () -> Unit, onArtwork: Boolean = true) {
    val whiteTheme = MaterialTheme.colorScheme.background.luminance() > .65f
    val background = when {
        onArtwork -> Color.Black.copy(alpha = 0.42f)
        whiteTheme -> Color.Black.copy(.78f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    }
    val content = when {
        onArtwork -> Color.White.copy(alpha = 0.9f)
        whiteTheme -> Color.White
        else -> MaterialTheme.colorScheme.onSurface
    }
    Surface(
        onClick = click,
        modifier = Modifier.padding(horizontal = 1.dp).gamepadFocusRing(11.dp),
        shape = RoundedCornerShape(11.dp),
        color = background,
        contentColor = content,
        border = if (onArtwork) BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)) else null
    ) { Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) { Icon(icon, label, modifier = Modifier.size(18.dp)) } }
}

@Composable
private fun LibraryAddGamesChoice(label: String, icon: ImageVector, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().gamepadFocusRing(14.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .35f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, Modifier.size(25.dp))
            Spacer(Modifier.width(16.dp))
            Text(label, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            Icon(Icons.Outlined.ChevronRight, null, Modifier.size(22.dp))
        }
    }
}

@Composable
private fun LibraryStoreLabel(item: LibraryItem, onArtwork: Boolean) {
    val gog = item.shortcutPath.startsWith("gog://")
    val steam = item.shortcutPath.startsWith("steam://")
    val extra = com.winlator.cmod.stores.LudashiStore.fromPath(item.shortcutPath)
    val color = if (onArtwork) Color.White.copy(.75f) else MaterialTheme.colorScheme.onSurfaceVariant
    if (!gog && !steam && extra == null) { Text(item.containerName, color = color, maxLines = 1); return }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(shape = RoundedCornerShape(16.dp), color = if (gog) Color(0xFF654080).copy(.75f) else MaterialTheme.colorScheme.surfaceVariant) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(painterResource(if (gog) R.drawable.ic_gog else extra?.icon ?: R.drawable.ic_steam), null, Modifier.size(16.dp), tint = if (gog || extra != null) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (gog) "GOG" else extra?.title ?: "Steam", style = MaterialTheme.typography.labelSmall)
            }
        }
        Text("· " + uiStr(if (item.containerName.endsWith("· Installed")) R.string.gog_installed else R.string.gog_not_installed), color = color, style = MaterialTheme.typography.bodySmall, maxLines = 1)
    }
}

@Composable
private fun LibraryFilters(filter: LibraryFilter, select: (LibraryFilter) -> Unit, mask: Int, stores: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val showUninstalled = LocalShowUninstalled.current
    Row(Modifier.padding(vertical = if (LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp) 4.dp else 12.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(LibraryFilter.All, LibraryFilter.Favorites, LibraryFilter.Recent).forEach { option ->
            LibraryFilterChip(option.name, option == filter) { select(option) }
        }
        Box {
            val filtered = mask != 31
            Surface(
                onClick = { expanded = true },
                modifier = Modifier.gamepadFocusRing(10.dp),
                shape = RoundedCornerShape(10.dp),
                color = if (filtered) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                border = BorderStroke(1.dp, if (filtered) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(Icons.Outlined.ShoppingBag, null, Modifier.size(16.dp))
                    Text(uiStr(R.string.steam_ui_stores), style = MaterialTheme.typography.labelLarge)
                    Icon(Icons.Outlined.ExpandMore, null, Modifier.size(16.dp))
                }
            }
            DropdownMenu(expanded, { expanded = false }) {
                DropdownMenuItem(text = { Text(uiStr(R.string.gog_all_stores)) }, leadingIcon = { Checkbox(mask == 31, null) }, onClick = { stores(if (mask == 31) 0 else 31) })
                listOf(1 to uiStr(R.string.gog_local_games), 2 to "Steam", 4 to "GOG", 8 to "itch.io", 16 to "Epic Games").forEach { (bit, name) ->
                    DropdownMenuItem(text = { Text(name) }, leadingIcon = { Checkbox(mask and bit != 0, null) }, onClick = { stores(mask xor bit) })
                }
                androidx.compose.material3.HorizontalDivider()
                DropdownMenuItem(text = { Text(uiStr(R.string.library_show_uninstalled)) },
                    leadingIcon = { Checkbox(showUninstalled.value, null) }, onClick = {
                        showUninstalled.value = !showUninstalled.value
                        context.getSharedPreferences("library_compose_state", 0).edit().putBoolean("show-uninstalled", showUninstalled.value).apply()
                    })
                DropdownMenuItem(text = { Text(uiStr(R.string.gog_manage_stores)) }, onClick = {
                    expanded = false; context.startActivity(Intent(context, com.winlator.cmod.steam.StoresActivity::class.java))
                })
            }
        }
    }
}

@Composable
private fun LibraryFilterChip(label: String, selected: Boolean, click: () -> Unit) {
    Surface(
        onClick = click,
        modifier = Modifier.gamepadFocusRing(10.dp),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) { Text(label, Modifier.padding(horizontal = 15.dp, vertical = 8.dp), style = MaterialTheme.typography.labelLarge) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CompactArtworkCard(item: LibraryItem, cb: LibraryCallbacks) {
    RequestArtworkCompat(item, cb)
    Surface(
        modifier = Modifier.fillMaxWidth().height(92.dp).gamepadFocusRing(15.dp).combinedClickable(
            onClick = { cb.onOpen(item.shortcutPath) },
            onLongClick = { cb.onAction(item.shortcutPath, LibraryComposeHost.ACTION_SETTINGS) }
        ),
        shape = RoundedCornerShape(15.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Box {
            ArtworkCompat(
                item.bannerPath?.takeIf { it.endsWith(".user.png", true) } ?: userArtworkPath(item) ?: item.bannerPath ?: item.coverPath ?: item.iconPath,
                item.fallbackIcon,
                Modifier.fillMaxSize().alpha(.52f)
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.surface.copy(.38f),
                            MaterialTheme.colorScheme.surface.copy(.82f),
                            MaterialTheme.colorScheme.surface.copy(.96f)
                        )
                    )
                )
            )
            Row(Modifier.fillMaxSize().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                ArtworkCompat(
                    item.coverPath?.takeIf { it.endsWith(".user.png", true) } ?: userArtworkPath(item) ?: item.coverPath ?: item.bannerPath ?: item.iconPath,
                    item.fallbackIcon,
                    Modifier.size(68.dp).clip(RoundedCornerShape(11.dp))
                )
                Spacer(Modifier.width(13.dp))
                Column(Modifier.weight(1f)) {
                    Text(item.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    LibraryStoreLabel(item, false)
                }
                PlayCompat(item, cb, false)
                MenuButtonCompat(item, cb, false)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CoverArtworkCard(item: LibraryItem, cb: LibraryCallbacks) {
    RequestArtworkCompat(item, cb)
    Surface(
        modifier = Modifier.fillMaxWidth().gamepadFocusRing(16.dp).combinedClickable(
            onClick = { cb.onOpen(item.shortcutPath) },
            onLongClick = { cb.onAction(item.shortcutPath, LibraryComposeHost.ACTION_SETTINGS) }
        ),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Box(Modifier.aspectRatio(.72f)) {
            ArtworkCompat(item.coverPath?.takeIf { it.endsWith(".user.png", true) } ?: userArtworkPath(item) ?: item.coverPath ?: item.bannerPath ?: item.iconPath, item.fallbackIcon, Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent, Color.Black.copy(.92f)))))
            Column(Modifier.align(Alignment.BottomStart).padding(start = 14.dp, end = 50.dp, bottom = 13.dp)) {
                Text(item.name, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                LibraryStoreLabel(item, true)
            }
            Box(Modifier.align(Alignment.TopEnd)) { MenuButtonCompat(item, cb, true) }
            Box(Modifier.align(Alignment.BottomEnd).padding(9.dp)) { PlayCompat(item, cb, true) }
        }
    }
}

@Composable
internal fun RequestArtworkCompat(item: LibraryItem, cb: LibraryCallbacks) {
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val dataReady = LocalLibraryDataReady.current
    LaunchedEffect(owner, item.id, item.coverPath, item.bannerPath, dataReady) {
        if (!dataReady) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            if (item.coverPath == null) cb.onArtworkNeeded(item.shortcutPath, "cover")
            if (item.bannerPath == null) cb.onArtworkNeeded(item.shortcutPath, "banner")
        }
    }
}

private fun userArtworkPath(item: LibraryItem): String? =
    item.iconPath?.takeIf { it.endsWith(".user.png", ignoreCase = true) }

@Composable
private fun ArtworkCompat(path: String?, fallback: Bitmap?, modifier: Modifier) {
    val bitmap = rememberLibraryArtwork(path, fallback) { LibraryImageCache.loadThumbnail(path) }
    if (bitmap != null) {
        val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
        Image(imageBitmap, null, modifier, contentScale = ContentScale.Crop)
    }
    else Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
}

@Composable
internal fun rememberLibraryArtwork(
    path: String?,
    fallback: Bitmap?,
    width: Int = 0,
    height: Int = 0,
    load: () -> Bitmap?
): Bitmap? = androidx.compose.runtime.key(path, fallback, width, height) {
    val revision = LibraryImageCache.revision
    val initial = remember {
        LibraryImageCache.peekArtwork(path, width, height)
            ?: if (path == null) fallback else null
    }
    val bitmap by produceState(initial, revision) {
        value = if (path == null) fallback else withContext(Dispatchers.IO) { load() } ?: fallback
    }
    bitmap
}

@Composable
private fun PlayCompat(item: LibraryItem, cb: LibraryCallbacks, overlay: Boolean) {
    Surface(
        onClick = { cb.onRun(item.shortcutPath) },
        modifier = Modifier.size(42.dp),
        shape = CircleShape,
        color = if (overlay) Color.Black.copy(.72f) else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (overlay) Color.White else MaterialTheme.colorScheme.onSurface
    ) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.PlayArrow, uiStr(R.string.play)) } }
}

@Composable
private fun MenuButtonCompat(item: LibraryItem, cb: LibraryCallbacks, light: Boolean) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(Icons.Outlined.MoreVert, uiStr(R.string.ui_more_options), tint = if (light) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (open) LibraryItemMenuCompat(item, cb) { open = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryItemMenuCompat(item: LibraryItem, cb: LibraryCallbacks, close: () -> Unit) {
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        dragHandle = {
            Surface(
                modifier = Modifier.padding(top = 10.dp, bottom = 8.dp).size(width = 36.dp, height = 4.dp),
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .42f)
            ) {}
        }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .widthIn(max = if (landscape) 920.dp else 760.dp)
                .padding(horizontal = if (landscape) 22.dp else 16.dp)
                .padding(bottom = if (landscape) 10.dp else 24.dp)
                .align(Alignment.CenterHorizontally)
        ) {
            Text(
                item.name,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            androidx.compose.material3.HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .65f)
            )
            val favoriteLabel = if (item.favorite) "Unfavorite" else "Favorite"
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LibraryActionTileCompat(
                    if (item.favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                    favoriteLabel,
                    Modifier.weight(1f),
                    horizontal = landscape
                ) {
                    close()
                    cb.onAction(item.shortcutPath, LibraryComposeHost.ACTION_FAVORITE)
                }
                LibraryActionTileCompat(Icons.Outlined.Settings, "Configure", Modifier.weight(1f), horizontal = landscape) {
                    close()
                    cb.onAction(item.shortcutPath, LibraryComposeHost.ACTION_SETTINGS)
                }
                LibraryActionTileCompat(Icons.Outlined.Photo, "Artwork", Modifier.weight(1f), horizontal = landscape) {
                    close()
                    cb.onAction(item.shortcutPath, LibraryComposeHost.ACTION_ICON)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LibraryActionTileCompat(Icons.Outlined.Home, "Home screen", Modifier.weight(1f), horizontal = landscape) {
                    close()
                    cb.onAction(item.shortcutPath, LibraryComposeHost.ACTION_HOME)
                }
                LibraryActionTileCompat(Icons.Outlined.ContentCopy, "Clone", Modifier.weight(1f), horizontal = landscape) {
                    close()
                    cb.onAction(item.shortcutPath, LibraryComposeHost.ACTION_CLONE)
                }
                LibraryActionTileCompat(Icons.Outlined.FileUpload, "Export", Modifier.weight(1f), horizontal = landscape) {
                    close()
                    cb.onAction(item.shortcutPath, LibraryComposeHost.ACTION_EXPORT)
                }
            }
            LibraryActionTileCompat(
                Icons.Outlined.DeleteOutline,
                "Remove from library",
                Modifier.fillMaxWidth().padding(top = 8.dp),
                destructive = true,
                horizontal = landscape
            ) {
                close()
                cb.onAction(item.shortcutPath, LibraryComposeHost.ACTION_REMOVE)
            }
        }
    }
}

@Composable
private fun LibraryActionTileCompat(
    icon: ImageVector,
    label: String,
    modifier: Modifier,
    destructive: Boolean = false,
    horizontal: Boolean = false,
    click: () -> Unit
) {
    val tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = click,
        modifier = modifier,
        shape = RoundedCornerShape(13.dp),
        color = if (destructive)
            MaterialTheme.colorScheme.errorContainer.copy(alpha = .22f)
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .42f),
        border = BorderStroke(
            1.dp,
            if (destructive) MaterialTheme.colorScheme.error.copy(alpha = .46f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = .70f)
        )
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (horizontal) 13.dp else 12.dp,
                vertical = if (horizontal) 9.dp else 10.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, null, modifier = Modifier.size(if (horizontal) 21.dp else 23.dp), tint = tint)
            Spacer(Modifier.width(9.dp))
            Text(
                label,
                style = if (horizontal) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

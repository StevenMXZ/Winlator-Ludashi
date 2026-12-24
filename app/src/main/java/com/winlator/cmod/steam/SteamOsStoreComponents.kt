package com.winlator.cmod.steam

import android.widget.ImageView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bumptech.glide.Glide
import com.winlator.cmod.R
import com.winlator.cmod.ui.LandscapeStatusCluster
import com.winlator.cmod.ui.input.ControllerConnectionMonitor
import com.winlator.cmod.ui.input.UiGamepadAction
import com.winlator.cmod.ui.input.UiGamepadHandler
import com.winlator.cmod.ui.input.gamepadFocusRing
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.launch

enum class UnifiedStoreKind(val id: String, val title: String, val icon: Int) {
    STEAM("steam", "Steam", R.drawable.ic_steam),
    ITCH("itch", "itch.io", R.drawable.ic_itch),
    GOG("gog", "GOG", R.drawable.ic_gog),
    EPIC("epic", "Epic Games", R.drawable.ic_epic)
}

data class StoreHubTab(
    val index: Int,
    val label: String,
    val icon: ImageVector,
    val badgeCount: Int? = null
)

data class StoreHubGame(
    val key: String,
    val title: String,
    val subtitle: String,
    val imageModel: Any?,
    val fallbackIcon: Int,
    val installed: Boolean,
    val badge: String? = null,
    val positiveBadge: Boolean = false,
    val coverModel: Any? = null
)

@Composable
fun StoreGlideImage(
    model: Any?,
    fallbackRes: Int,
    modifier: Modifier = Modifier,
    scaleType: ImageView.ScaleType = ImageView.ScaleType.CENTER_CROP,
    overrideWidth: Int = 0,
    overrideHeight: Int = 0,
    crossFadeMs: Int = 0
) {
    AndroidView(
        factory = { context ->
            ImageView(context).apply {
                this.scaleType = scaleType
                this.clipToOutline = true
                this.cropToPadding = true
            }
        },
        modifier = modifier.clipToBounds(),
        update = { view ->
            val tagKey = "${model?.toString().orEmpty()}#$fallbackRes#${overrideWidth}x${overrideHeight}"
            if (view.tag != tagKey) {
                view.tag = tagKey
                if (model == null || (model is String && model.isBlank())) {
                    runCatching { Glide.with(view.context.applicationContext).clear(view) }
                    view.setImageResource(fallbackRes)
                } else {
                    val loaded = runCatching {
                        var req = Glide.with(view)
                            .load(model)
                            .diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.ALL)
                            .skipMemoryCache(false)
                            .error(fallbackRes)
                        if (crossFadeMs > 0) {
                            req = req.transition(com.bumptech.glide.load.resource.drawable.DrawableTransitionOptions.withCrossFade(crossFadeMs))
                        } else {
                            req = req.dontAnimate()
                        }
                        if (overrideWidth > 0 && overrideHeight > 0) {
                            req = req.override(overrideWidth, overrideHeight)
                        }
                        req.into(view)
                    }
                    if (loaded.isFailure) {
                        view.setImageResource(fallbackRes)
                    }
                }
            }
        },
        onRelease = { view ->
            runCatching { Glide.with(view.context.applicationContext).clear(view) }
        }
    )
}

@Composable
fun SteamOsTopChrome(
    activeStore: UnifiedStoreKind,
    onSelectStore: (UnifiedStoreKind) -> Unit,
    tabs: List<StoreHubTab>,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    onBack: () -> Unit,
    searchOpen: Boolean,
    onToggleSearch: () -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    searchLabel: String,
    onSearchSubmit: (() -> Unit)? = null,
    showLayoutToggle: Boolean,
    bigPictureOrGrid: Boolean,
    onToggleLayout: () -> Unit,
    refreshEnabled: Boolean,
    onRefresh: () -> Unit,
    onOpenManage: () -> Unit,
    showTabsInTopBar: Boolean = true,
    transparent: Boolean = false,
    modifier: Modifier = Modifier,
    extraMenuItems: @Composable (ColumnScope.(dismiss: () -> Unit) -> Unit) = {}
) {
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    var moreMenu by remember { mutableStateOf(false) }

    Column(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
    ) {
        if (landscape) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SteamOsChromeIconButton(
                    icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = uiStr(R.string.steam_ui_back),
                    transparent = transparent,
                    onClick = onBack
                )
                StoreSwitcherBar(
                    activeStore = activeStore,
                    onSelectStore = onSelectStore,
                    compact = true,
                    transparent = transparent
                )
                if (showTabsInTopBar) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp)
                    ) {
                        itemsIndexed(tabs) { _, tab ->
                            SteamOsTabPill(
                                label = tab.label,
                                icon = tab.icon,
                                badgeCount = tab.badgeCount,
                                selected = selectedTab == tab.index,
                                onClick = { onSelectTab(tab.index) }
                            )
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
                SteamOsChromeIconButton(
                    icon = if (searchOpen) Icons.Outlined.Close else Icons.Outlined.Search,
                    contentDescription = uiStr(R.string.steam_ui_search_games),
                    active = searchOpen,
                    transparent = transparent,
                    onClick = onToggleSearch
                )
                if (showLayoutToggle) {
                    SteamOsChromeIconButton(
                        icon = if (bigPictureOrGrid) Icons.Outlined.GridView else Icons.Outlined.ViewCarousel,
                        contentDescription = uiStr(R.string.steam_ui_layout),
                        transparent = transparent,
                        onClick = onToggleLayout
                    )
                }
                SteamOsChromeIconButton(
                    icon = Icons.Outlined.Refresh,
                    contentDescription = uiStr(R.string.steam_ui_refresh),
                    enabled = refreshEnabled,
                    transparent = transparent,
                    onClick = onRefresh
                )
                Box {
                    SteamOsChromeIconButton(
                        icon = Icons.Outlined.MoreVert,
                        contentDescription = uiStr(R.string.ui_more_options),
                        transparent = transparent,
                        onClick = { moreMenu = true }
                    )
                    DropdownMenu(moreMenu, { moreMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(uiStr(R.string.store_manage_integrations)) },
                            leadingIcon = { Icon(Icons.Outlined.Tune, null) },
                            onClick = { moreMenu = false; onOpenManage() }
                        )
                        extraMenuItems { moreMenu = false }
                    }
                }
                LandscapeStatusCluster(onArtwork = transparent || MaterialTheme.colorScheme.background.luminance() < 0.5f)
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.gamepadFocusRing(12.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, uiStr(R.string.steam_ui_back))
                }
                Icon(
                    painter = painterResource(activeStore.icon),
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = if (activeStore == UnifiedStoreKind.STEAM) MaterialTheme.colorScheme.onBackground else Color.Unspecified
                )
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(
                        activeStore.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        uiStr(R.string.steam_ui_stores),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                IconButton(onClick = onToggleSearch, modifier = Modifier.gamepadFocusRing(12.dp)) {
                    Icon(
                        if (searchOpen) Icons.Outlined.Close else Icons.Outlined.Search,
                        uiStr(R.string.steam_ui_search_games)
                    )
                }
                if (showLayoutToggle) {
                    IconButton(onClick = onToggleLayout, modifier = Modifier.gamepadFocusRing(12.dp)) {
                        Icon(
                            if (bigPictureOrGrid) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                            uiStr(R.string.steam_ui_layout)
                        )
                    }
                }
                IconButton(
                    enabled = refreshEnabled,
                    onClick = onRefresh,
                    modifier = Modifier.gamepadFocusRing(12.dp)
                ) {
                    Icon(Icons.Outlined.Refresh, uiStr(R.string.steam_ui_refresh))
                }
                Box {
                    IconButton(onClick = { moreMenu = true }, modifier = Modifier.gamepadFocusRing(12.dp)) {
                        Icon(Icons.Outlined.MoreVert, uiStr(R.string.ui_more_options))
                    }
                    DropdownMenu(moreMenu, { moreMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(uiStr(R.string.store_manage_integrations)) },
                            leadingIcon = { Icon(Icons.Outlined.Tune, null) },
                            onClick = { moreMenu = false; onOpenManage() }
                        )
                        extraMenuItems { moreMenu = false }
                    }
                }
            }
            StoreSwitcherBar(
                activeStore = activeStore,
                onSelectStore = onSelectStore,
                compact = false,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(tabs) { _, tab ->
                    SteamOsTabPill(
                        label = tab.label,
                        icon = tab.icon,
                        badgeCount = tab.badgeCount,
                        selected = selectedTab == tab.index,
                        onClick = { onSelectTab(tab.index) }
                    )
                }
            }
        }

        AnimatedVisibility(visible = searchOpen) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                placeholder = { Text(searchLabel) },
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Outlined.Clear, null)
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.90f)
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearchSubmit?.invoke() }),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            )
        }
        if (!transparent) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        }
    }
}

/** Centered SteamOS Big Picture section pill bar (e.g. Games · Friends [3] · Installed · Downloads). */
@Composable
fun SteamOsSectionPills(
    tabs: List<StoreHubTab>,
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 2.dp)
        ) {
            itemsIndexed(tabs) { _, tab ->
                SteamOsTabPill(
                    label = tab.label,
                    icon = tab.icon,
                    badgeCount = tab.badgeCount,
                    selected = selectedTab == tab.index,
                    onClick = { onSelectTab(tab.index) }
                )
            }
        }
    }
}

@Composable
private fun StoreSwitcherBar(
    activeStore: UnifiedStoreKind,
    onSelectStore: (UnifiedStoreKind) -> Unit,
    compact: Boolean,
    transparent: Boolean = false,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = if (transparent) Color.Black.copy(alpha = 0.34f) else colors.surface.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, if (transparent) Color.White.copy(alpha = 0.16f) else colors.outlineVariant.copy(alpha = 0.65f))
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            UnifiedStoreKind.entries.forEach { store ->
                val selected = store == activeStore
                Surface(
                    onClick = { onSelectStore(store) },
                    modifier = (if (compact) Modifier else Modifier.weight(1f)).gamepadFocusRing(11.dp),
                    shape = RoundedCornerShape(11.dp),
                    color = if (selected) {
                        if (transparent) Color.White.copy(alpha = 0.22f) else colors.primaryContainer
                    } else Color.Transparent,
                    border = if (selected) BorderStroke(1.dp, if (transparent) Color.White.copy(alpha = 0.32f) else colors.primary.copy(alpha = 0.55f)) else null
                ) {
                    Row(
                        modifier = Modifier.padding(
                            horizontal = if (compact) 10.dp else 8.dp,
                            vertical = if (compact) 6.dp else 7.dp
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            painter = painterResource(store.icon),
                            contentDescription = store.title,
                            modifier = Modifier.size(18.dp),
                            tint = if (store == UnifiedStoreKind.STEAM) {
                                if (transparent) Color.White
                                else if (selected) colors.onPrimaryContainer else colors.onSurface
                            } else Color.Unspecified
                        )
                        if (!compact || selected) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = store.title,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (transparent) Color.White else if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SteamOsTabPill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    badgeCount: Int? = null
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.gamepadFocusRing(18.dp),
        shape = RoundedCornerShape(18.dp),
        color = if (selected) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.48f),
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) colors.primary.copy(alpha = 0.6f) else colors.outlineVariant.copy(alpha = 0.45f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, null, Modifier.size(15.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
            if (badgeCount != null && badgeCount > 0) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = SteamOsPalette.Green.copy(alpha = 0.22f)
                ) {
                    Text(
                        text = badgeCount.toString(),
                        color = SteamOsPalette.Green,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SteamOsChromeIconButton(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean = false,
    enabled: Boolean = true,
    transparent: Boolean = false,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(36.dp).gamepadFocusRing(11.dp),
        shape = RoundedCornerShape(11.dp),
        color = when {
            active && transparent -> Color.White.copy(alpha = 0.24f)
            active -> colors.primaryContainer
            transparent -> Color.Black.copy(alpha = 0.34f)
            else -> colors.surface.copy(alpha = 0.72f)
        },
        contentColor = when {
            !enabled -> (if (transparent) Color.White else colors.onSurface).copy(alpha = 0.35f)
            transparent -> Color.White
            active -> colors.onPrimaryContainer
            else -> colors.onSurface
        },
        border = BorderStroke(
            1.dp,
            when {
                active && transparent -> Color.White.copy(alpha = 0.36f)
                active -> colors.primary.copy(alpha = 0.6f)
                transparent -> Color.White.copy(alpha = 0.16f)
                else -> colors.outlineVariant.copy(alpha = 0.55f)
            }
        )
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription, Modifier.size(18.dp))
        }
    }
}

/**
 * Faithful SteamOS Big Picture layout:
 * - Full-bleed edge-to-edge top games rail (focused wide banner + portrait cover cards)
 * - Focused game title + inline action buttons directly below the rail (no modal required)
 * - Optional bottom section (centered SteamOS section pills / extra shelf)
 * - Theme-adapted backdrop gradient (no hardcoded blue)
 */
val LocalStoreSearchOpen = compositionLocalOf { false }

@Composable
fun SteamOsBigPictureBrowser(
    games: List<StoreHubGame>,
    storeTitle: String,
    storeIcon: Int,
    onOpenGame: (StoreHubGame) -> Unit,
    onSearchToggle: () -> Unit,
    modifier: Modifier = Modifier,
    onRequestArt: (StoreHubGame) -> Unit = {},
    topContent: (@Composable () -> Unit)? = null,
    inlineActions: (@Composable (StoreHubGame) -> Unit)? = null,
    bottomSection: (@Composable () -> Unit)? = null,
    belowFoldContent: (@Composable (StoreHubGame) -> Unit)? = null,
    topInset: androidx.compose.ui.unit.Dp = 60.dp
) {
    if (games.isEmpty()) return
    val context = LocalContext.current
    val searchOpen = LocalStoreSearchOpen.current
    val effectiveTopInset = if (searchOpen) topInset + 64.dp else topInset
    val focusPrefs = remember(context) { context.getSharedPreferences("ludashi-stores", 0) }
    val focusKey = remember(storeTitle) { "last-focused-$storeTitle" }
    val initialIndex = remember(games.size, games.firstOrNull()?.key, games.lastOrNull()?.key, focusKey) {
        val savedKey = focusPrefs.getString(focusKey, null)
        if (savedKey != null) games.indexOfFirst { it.key == savedKey }.coerceAtLeast(0) else 0
    }
    var selectedIndex by remember(games.size, games.firstOrNull()?.key, games.lastOrNull()?.key) { mutableIntStateOf(initialIndex) }
    val safeIndex = selectedIndex.coerceIn(games.indices)
    val focusedGame = games[safeIndex]
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = safeIndex)
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme

    LaunchedEffect(focusedGame.key) {
        focusPrefs.edit().putString(focusKey, focusedGame.key).apply()
        onRequestArt(focusedGame)
        games.getOrNull(safeIndex + 1)?.let(onRequestArt)
        games.getOrNull(safeIndex - 1)?.let(onRequestArt)
    }
    LaunchedEffect(safeIndex) {
        listState.animateScrollToItem(safeIndex)
    }

    UiGamepadHandler { action ->
        when (action) {
            UiGamepadAction.ActionX -> {
                onSearchToggle()
                true
            }
            else -> false
        }
    }

    Box(modifier.fillMaxSize()) {
        // Reusable high-res ambient artwork backdrop with fast Glide crossfade (clipped cleanly to bounds)
        Box(Modifier.fillMaxSize().clipToBounds()) {
            StoreGlideImage(
                model = focusedGame.imageModel,
                fallbackRes = focusedGame.fallbackIcon,
                overrideWidth = 1280,
                overrideHeight = 640,
                crossFadeMs = 130,
                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.68f)
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.42f),
                        0.32f to colors.background.copy(alpha = 0.65f),
                        0.66f to colors.background.copy(alpha = 0.98f),
                        1.0f to colors.background
                    )
                )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (belowFoldContent != null) Modifier.verticalScroll(rememberScrollState())
                    else Modifier
                )
                .padding(top = effectiveTopInset, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (topContent != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                        .padding(horizontal = 24.dp)
                ) {
                    topContent()
                }
            }

            // Full-bleed SteamOS Big Picture Games Rail (wide focused banner + portrait cover cards)
            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                itemsIndexed(games, key = { _, g -> g.key }) { idx, game ->
                    LaunchedEffect(game.key) { onRequestArt(game) }
                    val selected = idx == safeIndex
                    val cardWidth by animateDpAsState(
                        targetValue = if (selected) 288.dp else 108.dp,
                        animationSpec = tween(110, easing = FastOutSlowInEasing),
                        label = "bigPictureCardWidth"
                    )
                    Surface(
                        onClick = {
                            if (selected) onOpenGame(game)
                            else selectedIndex = idx
                        },
                        modifier = Modifier
                            .width(cardWidth)
                            .height(148.dp)
                            .onFocusChanged {
                                if (it.isFocused) selectedIndex = idx
                            }
                            .gamepadFocusRing(12.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surface,
                        border = BorderStroke(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) colors.onBackground.copy(alpha = 0.90f) else colors.outlineVariant.copy(alpha = 0.45f)
                        )
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            StoreGlideImage(
                                model = if (selected) game.imageModel else (game.coverModel ?: game.imageModel),
                                fallbackRes = game.fallbackIcon,
                                overrideWidth = if (selected) 960 else 360,
                                overrideHeight = if (selected) 480 else 540,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                Modifier.fillMaxSize().background(
                                    Brush.verticalGradient(
                                        0.0f to Color.Transparent,
                                        0.62f to Color.Transparent,
                                        1.0f to Color.Black.copy(alpha = if (selected) 0.55f else 0.80f)
                                    )
                                )
                            )
                            if (game.installed) {
                                Surface(
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(7.dp),
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.70f)
                                ) {
                                    Icon(
                                        Icons.Outlined.PlayArrow,
                                        contentDescription = null,
                                        tint = SteamOsPalette.Green,
                                        modifier = Modifier.padding(4.dp).size(14.dp)
                                    )
                                }
                            }
                            if (!selected) {
                                Text(
                                    text = game.title,
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(horizontal = 7.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Focused Game Info + Inline Actions Row (Download / Play / Favorite / Add to Library / Details)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                    .padding(horizontal = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = focusedGame.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = colors.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (focusedGame.badge != null) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (focusedGame.positiveBadge) SteamOsPalette.Green.copy(alpha = 0.18f) else colors.primaryContainer.copy(alpha = 0.75f),
                                border = BorderStroke(
                                    1.dp,
                                    if (focusedGame.positiveBadge) SteamOsPalette.Green.copy(alpha = 0.50f) else colors.primary.copy(alpha = 0.45f)
                                )
                            ) {
                                Text(
                                    text = focusedGame.badge,
                                    color = if (focusedGame.positiveBadge) SteamOsPalette.Green else colors.onPrimaryContainer,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    if (focusedGame.subtitle.isNotBlank()) {
                        Text(
                            text = focusedGame.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (inlineActions != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        inlineActions(focusedGame)
                    }
                } else {
                    Button(
                        onClick = { onOpenGame(focusedGame) },
                        modifier = Modifier.height(40.dp).gamepadFocusRing(12.dp),
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (focusedGame.installed) SteamOsPalette.Green else colors.primary,
                            contentColor = if (focusedGame.installed) Color(0xFF061A0E) else colors.onPrimary
                        )
                    ) {
                        Icon(
                            if (focusedGame.installed) Icons.Outlined.PlayArrow else Icons.Outlined.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = uiStr(
                                if (focusedGame.installed) R.string.steam_ui_view_game
                                else R.string.store_hint_open
                            ),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            if (bottomSection != null) {
                Box(Modifier.fillMaxWidth()) {
                    bottomSection()
                }
            }

            if (belowFoldContent != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                        .padding(horizontal = 24.dp, vertical = 4.dp)
                ) {
                    belowFoldContent(focusedGame)
                }
            } else {
                Spacer(Modifier.weight(1f))
            }

            if (ControllerConnectionMonitor.controllerConnected.value) {
                Box(Modifier.padding(horizontal = 24.dp)) {
                    GamepadHintBar()
                }
            }
        }
    }
}

@Composable
private fun GamepadHintBar(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = colors.surface.copy(alpha = 0.78f),
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.5f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HintChip("LB/RB", uiStr(R.string.store_hint_tab))
                HintChip("A", uiStr(R.string.store_hint_open))
                HintChip("X", uiStr(R.string.store_hint_search))
                HintChip("B", uiStr(R.string.store_hint_back))
            }
        }
    }
}

@Composable
private fun HintChip(key: String, label: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = colors.surfaceVariant
        ) {
            Text(
                text = key,
                color = colors.onSurface,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
        Text(
            text = label,
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
fun SteamOsArtworkCard(
    game: StoreHubGame,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    aspectRatio: Float = 460f / 235f
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().gamepadFocusRing(14.dp),
        shape = RoundedCornerShape(14.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.45f))
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(aspectRatio)) {
            StoreGlideImage(
                model = game.imageModel,
                fallbackRes = game.fallbackIcon,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.45f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.90f)
                    )
                )
            )
            if (game.badge != null) {
                Surface(
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = if (game.positiveBadge) Color(0xFF0E2B1B).copy(alpha = 0.88f) else Color.Black.copy(alpha = 0.72f),
                    border = BorderStroke(
                        1.dp,
                        if (game.positiveBadge) SteamOsPalette.Green.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.16f)
                    )
                ) {
                    Text(
                        text = game.badge,
                        color = if (game.positiveBadge) SteamOsPalette.Green else Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = game.title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (game.subtitle.isNotBlank()) {
                        Text(
                            text = game.subtitle,
                            color = Color.White.copy(alpha = 0.75f),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = if (game.installed) Icons.Outlined.PlayArrow else Icons.Outlined.Download,
                    contentDescription = null,
                    tint = if (game.installed) SteamOsPalette.Green else Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
fun SteamOsListRowCard(
    game: StoreHubGame,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().gamepadFocusRing(14.dp),
        shape = RoundedCornerShape(14.dp),
        color = colors.surface.copy(alpha = 0.90f),
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StoreGlideImage(
                model = game.imageModel,
                fallbackRes = game.fallbackIcon,
                modifier = Modifier
                    .width(96.dp)
                    .aspectRatio(460f / 215f)
                    .clip(RoundedCornerShape(10.dp))
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = game.title,
                    color = colors.onSurface,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = game.subtitle.ifBlank { game.badge.orEmpty() },
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1
                )
            }
            Icon(
                imageVector = if (game.installed) Icons.Outlined.PlayArrow else Icons.Outlined.Download,
                contentDescription = null,
                tint = if (game.installed) SteamOsPalette.Green else colors.primary,
                modifier = Modifier.padding(end = 6.dp).size(22.dp)
            )
        }
    }
}

@Composable
fun SteamOsFeaturedHeroCard(
    game: StoreHubGame,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(if (landscape) 2.6f else 1.78f)
            .gamepadFocusRing(18.dp),
        shape = RoundedCornerShape(18.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.35f))
    ) {
        Box(Modifier.fillMaxSize()) {
            StoreGlideImage(
                model = game.imageModel,
                fallbackRes = game.fallbackIcon,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.38f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.90f)
                    )
                )
            )
            Surface(
                modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                shape = RoundedCornerShape(9.dp),
                color = colors.primaryContainer.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.55f))
            ) {
                Text(
                    text = uiStr(R.string.store_featured),
                    color = colors.onPrimaryContainer,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = game.title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (game.subtitle.isNotBlank()) {
                        Text(
                            text = game.subtitle,
                            color = Color.White.copy(alpha = 0.78f),
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }
                }
                if (game.badge != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (game.positiveBadge) SteamOsPalette.Green.copy(alpha = 0.22f) else colors.primaryContainer,
                        border = BorderStroke(
                            1.dp,
                            if (game.positiveBadge) SteamOsPalette.Green.copy(alpha = 0.55f) else colors.primary.copy(alpha = 0.45f)
                        )
                    ) {
                        Text(
                            text = game.badge,
                            color = if (game.positiveBadge) SteamOsPalette.Green else colors.onPrimaryContainer,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SteamOsDisabledStoreCard(
    store: UnifiedStoreKind,
    onEnable: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = colors.surface.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.6f))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    painter = painterResource(store.icon),
                    contentDescription = null,
                    modifier = Modifier.size(56.dp),
                    tint = if (store == UnifiedStoreKind.STEAM) colors.onSurface else Color.Unspecified
                )
                Text(
                    text = uiStr(R.string.store_disabled_banner, store.title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface
                )
                Text(
                    text = uiStr(R.string.store_disabled_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = onEnable,
                        modifier = Modifier.weight(1f).height(46.dp).gamepadFocusRing(12.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(uiStr(R.string.store_enable, store.title), fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onSettings,
                        modifier = Modifier.height(46.dp).gamepadFocusRing(12.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Outlined.Settings, null, Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

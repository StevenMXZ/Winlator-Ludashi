package com.winlator.cmod.ui.library

import com.winlator.cmod.ui.uiStr
import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.onFocusChanged
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.stores.LudashiStore
import com.winlator.cmod.ui.KeepLandscapeChromeHidden
import com.winlator.cmod.ui.input.UiGamepadAction
import com.winlator.cmod.ui.input.UiGamepadHandler
import com.winlator.cmod.ui.input.gamepadFocusRing
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.math.absoluteValue

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LandscapePagerCore(
    items: List<LibraryItem>,
    selectedShortcutPath: MutableState<String?>,
    callbacks: LibraryCallbacks,
    header: @Composable () -> Unit,
    footerActions: @Composable (LibraryItem) -> Unit
) {
    if (items.isEmpty()) return
    val initialPage = remember {
        items.indexOfFirst { it.shortcutPath == selectedShortcutPath.value }.coerceAtLeast(0)
    }
    val pager = rememberPagerState(initialPage = initialPage, pageCount = { items.size })
    val activity = LocalContext.current as? MainActivity
    KeepLandscapeChromeHidden(activity)
    val paths = remember(items) { items.map { it.shortcutPath } }
    LaunchedEffect(paths, selectedShortcutPath.value) {
        val destination = selectedShortcutPath.value?.let { paths.indexOf(it) } ?: -1
        if (destination >= 0 && !pager.isScrollInProgress && pager.currentPage != destination) {
            pager.scrollToPage(destination)
        }
    }

    val latestItems by rememberUpdatedState(items)
    val prefs = remember(activity) {
        activity?.getSharedPreferences("library_compose_state", android.content.Context.MODE_PRIVATE)
    }
    LaunchedEffect(pager) {
        var moved = false
        snapshotFlow { pager.isScrollInProgress }.distinctUntilChanged().collect { scrolling ->
            if (scrolling) moved = true
            else if (moved) {
                moved = false
                val path = latestItems.getOrNull(pager.settledPage)?.shortcutPath
                if (path != null && selectedShortcutPath.value != path) {
                    selectedShortcutPath.value = path
                    prefs?.edit()?.putString("selected_shortcut_path", path)?.apply()
                }
            }
        }
    }

    var railHasFocus by remember { mutableStateOf(false) }
    val railScope = rememberCoroutineScope()
    UiGamepadHandler { action ->
        val current = items.getOrNull(pager.settledPage.coerceIn(items.indices))
        when (action) {
            UiGamepadAction.DpadLeft -> {
                if (railHasFocus && pager.currentPage > 0) {
                    railScope.launch { pager.animateScrollToPage(pager.currentPage - 1, animationSpec = tween(180, easing = FastOutSlowInEasing)) }
                    true
                } else false
            }
            UiGamepadAction.DpadRight -> {
                if (railHasFocus && pager.currentPage < items.lastIndex) {
                    railScope.launch { pager.animateScrollToPage(pager.currentPage + 1, animationSpec = tween(180, easing = FastOutSlowInEasing)) }
                    true
                } else false
            }
            UiGamepadAction.ActionX -> {
                if (current != null) { callbacks.onRun(current.shortcutPath); true } else false
            }
            else -> false
        }
    }

    val motion = rememberIdleArtworkClock(pager)
    Box(Modifier.fillMaxSize().clipToBounds().background(MaterialTheme.colorScheme.background)) {
        LibraryBackdropLayer(items, pager, motion, callbacks)
        val horizontalShade = remember { Brush.horizontalGradient(listOf(Color.Black.copy(.84f), Color.Black.copy(.48f), Color.Black.copy(.20f))) }
        val verticalShade = remember {
            Brush.verticalGradient(
                0.0f to Color.Black.copy(.52f),
                0.24f to Color.Transparent,
                0.65f to Color.Transparent,
                1.0f to Color.Black.copy(.74f)
            )
        }
        Box(Modifier.fillMaxSize().background(horizontalShade))
        Box(Modifier.fillMaxSize().background(verticalShade))
        Column(Modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 6.dp)) {
            // The header does not observe the pager's frame-by-frame position or artwork state.
            header()
            Spacer(Modifier.size(9.dp))
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                LibraryCoverRail(items, pager, motion, callbacks, Modifier.weight(1.16f).fillMaxHeight().onFocusChanged { railHasFocus = it.hasFocus })
                Spacer(Modifier.width(26.dp))
                LibraryFocusedActions(items, pager, callbacks, footerActions, Modifier.weight(.9f))
            }
        }
    }
}

/** One clock for the whole rail and backdrop. It stays frozen during gestures and in the background. */
@Composable
private fun rememberIdleArtworkClock(pager: PagerState): State<Float> {
    val phase = remember { mutableFloatStateOf(0f) }
    val owner = LocalLifecycleOwner.current
    val enabled = LocalArtworkMotion.current && !LocalArtworkMotionPaused.current
    LaunchedEffect(owner, pager, enabled) {
        if (!enabled) {
            phase.floatValue = 0f
            return@LaunchedEffect
        }
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow { pager.isScrollInProgress }.collectLatest { dragging ->
                if (dragging) return@collectLatest
                var previous = 0L
                while (isActive) {
                    withFrameNanos { now ->
                        if (previous != 0L) {
                            val seconds = (now - previous).coerceIn(0L, 50_000_000L) / 1_000_000_000f
                            phase.floatValue = (phase.floatValue + seconds / 20f) % 1f
                        }
                        previous = now
                    }
                }
            }
        }
    }
    return phase
}

private fun breathingAmount(phase: Float): Float {
    val wave = 1f - (phase * 2f - 1f).absoluteValue
    return wave * wave * (3f - 2f * wave)
}

private fun distanceFromFocus(pager: PagerState, index: Int): Float =
    (index - pager.currentPage) - pager.currentPageOffsetFraction

private fun backdropPath(item: LibraryItem): String? =
    item.bannerPath?.takeIf { it.endsWith(".user.png", true) } ?: userArtworkPath(item) ?: item.bannerPath ?: item.coverPath ?: item.iconPath

// IO-only: reuse sampled artwork in the bounded LRU, including broken/missing banners.
internal fun loadLibraryBackdrop(item: LibraryItem, width: Int, height: Int): Bitmap? {
    val path = backdropPath(item)
    val primary = if (path != null && path == item.bannerPath)
        LibraryImageCache.loadViewport(path, width, height) else LibraryImageCache.loadThumbnail(path)
    return primary
        ?: item.coverPath?.takeUnless { it == path }?.let { LibraryImageCache.loadThumbnail(it) }
        ?: item.iconPath?.takeUnless { it == path }?.let { LibraryImageCache.loadThumbnail(it) }
        ?: item.fallbackIcon
}

@Composable
private fun LibraryBackdropLayer(
    items: List<LibraryItem>,
    pager: PagerState,
    motion: State<Float>,
    callbacks: LibraryCallbacks
) {
    // Do not launch decodes for every game crossed by a fast fling.
    val index = pager.settledPage.coerceIn(items.indices)
    val game = items[index]
    RequestArtworkCompat(game, callbacks)
    // Warm only immediate neighbors, with the same lifecycle and request deduplication.
    listOfNotNull(items.getOrNull(index + 1), items.getOrNull(index - 1)).forEach { neighbor ->
        androidx.compose.runtime.key(neighbor.id) { RequestArtworkCompat(neighbor, callbacks) }
    }
    val revision = LibraryImageCache.revision
    val owner = LocalLifecycleOwner.current
    val colors = MaterialTheme.colorScheme
    val neutral = remember(colors) {
        Brush.horizontalGradient(listOf(colors.surfaceVariant, colors.surfaceContainerHighest, colors.surfaceVariant))
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val width = with(density) { maxWidth.roundToPx() }.coerceIn(1, 2560)
        val height = with(density) { maxHeight.roundToPx() }.coerceIn(1, 1440)
        val path = backdropPath(game)
        var current by remember { mutableStateOf<Bitmap?>(null) }
        var outgoing by remember { mutableStateOf<Bitmap?>(null) }
        var first by remember { mutableStateOf(true) }
        val reveal = remember { Animatable(1f) }

        LaunchedEffect(game.id, path, game.fallbackIcon, width, height, revision) {
            // Keep the last visible image until the next image (or neutral fallback) is ready.
            val next = withContext(Dispatchers.IO) {
                loadLibraryBackdrop(game, width, height)
            }
            if (next === current) {
                first = false
                outgoing = null
                reveal.snapTo(1f)
                return@LaunchedEffect
            }
            if (first) {
                first = false
                current = next
                outgoing = null
                reveal.snapTo(1f)
            } else {
                // Two buffers at most. A cancelled fade never accumulates old layers.
                outgoing = current
                reveal.snapTo(0f)
                current = next
                reveal.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
                outgoing = null
            }
        }

        LaunchedEffect(owner, index, items, width, height, revision) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                snapshotFlow { pager.isScrollInProgress }.collectLatest { scrolling ->
                    if (scrolling) return@collectLatest
                    delay(140)
                    withContext(Dispatchers.IO) {
                        for (neighbor in listOfNotNull(items.getOrNull(index + 1), items.getOrNull(index - 1))) {
                            ensureActive()
                            loadLibraryBackdrop(neighbor, width, height)
                        }
                    }
                }
            }
        }

        outgoing?.let { old ->
            val image = remember(old) { old.asImageBitmap() }
            Image(image, null, Modifier.fillMaxSize().graphicsLayer {
                val zoom = 1f + .035f * breathingAmount(motion.value)
                scaleX = zoom
                scaleY = zoom
            }, contentScale = ContentScale.Crop)
        }
        val shown = current
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = reveal.value }) {
            if (shown == null) Box(Modifier.fillMaxSize().background(neutral))
            else {
                val image = remember(shown) { shown.asImageBitmap() }
                Image(image, null, Modifier.fillMaxSize().graphicsLayer {
                    val zoom = 1f + .035f * breathingAmount(motion.value)
                    scaleX = zoom
                    scaleY = zoom
                }, contentScale = ContentScale.Crop)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibraryCoverRail(
    items: List<LibraryItem>,
    pager: PagerState,
    motion: State<Float>,
    callbacks: LibraryCallbacks,
    modifier: Modifier
) {
    val scope = rememberCoroutineScope()
    BoxWithConstraints(modifier) {
        val coverHeight = minOf(322.dp, maxHeight, (maxWidth - 16.dp).coerceAtLeast(1.dp) * 1.5f).coerceAtLeast(1.dp)
        val coverWidth = coverHeight * (2f / 3f)
        val pageWidth = coverWidth + 8.dp
        val edgePadding = 8.dp
        val trailingPadding = (maxWidth - pageWidth - edgePadding).coerceAtLeast(edgePadding)
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            pageSize = PageSize.Fixed(pageWidth),
            pageSpacing = 6.dp,
            contentPadding = PaddingValues(start = edgePadding, end = trailingPadding),
            verticalAlignment = Alignment.CenterVertically,
            userScrollEnabled = items.size > 1,
            beyondViewportPageCount = 1,
            snapPosition = SnapPosition.Start,
            key = { index -> items.getOrNull(index)?.id ?: "stale-library-page-$index" }
        ) { index ->
            val game = items.getOrNull(index) ?: return@HorizontalPager
            val density = LocalDensity.current
            val perspective = with(density) { 24.dp.toPx() }
            val cardWidth = with(density) { coverWidth.roundToPx() }.coerceIn(1, 768)
            val cardHeight = with(density) { coverHeight.roundToPx() }.coerceIn(1, 1024)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Surface(
                    onClick = {
                        if (!pager.isScrollInProgress && index == pager.settledPage) callbacks.onOpen(game.shortcutPath)
                        else scope.launch {
                            val target = items.indexOfFirst { it.id == game.id }
                            if (target >= 0 && target < pager.pageCount) {
                                pager.animateScrollToPage(target, animationSpec = tween(210, easing = FastOutSlowInEasing))
                            }
                        }
                    },
                    modifier = Modifier.size(coverWidth, coverHeight).gamepadFocusRing(16.dp).graphicsLayer {
                        val signed = distanceFromFocus(pager, index).coerceIn(-1f, 1f)
                        val distance = signed.absoluteValue
                        val scale = 1f - .30f * distance
                        scaleX = scale
                        scaleY = scale
                        alpha = 1f - .20f * distance
                        rotationY = -8f * signed
                        cameraDistance = perspective
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Black.copy(.30f)
                ) {
                    Box(Modifier.fillMaxSize().clipToBounds().drawWithContent {
                        drawContent()
                        // Continuous border follows the gesture without state changes in composition.
                        val focus = 1f - distanceFromFocus(pager, index).absoluteValue.coerceIn(0f, 1f)
                        val width = (1f + focus).dp.toPx()
                        val inset = width / 2
                        val radius = (16.dp.toPx() - inset).coerceAtLeast(0f)
                        drawRoundRect(
                            color = Color.White.copy(alpha = .20f + .68f * focus),
                            topLeft = Offset(inset, inset),
                            size = Size((size.width - width).coerceAtLeast(0f), (size.height - width).coerceAtLeast(0f)),
                            cornerRadius = CornerRadius(radius),
                            style = Stroke(width)
                        )
                    }) {
                        val cover = game.coverPath?.takeIf { it.endsWith(".user.png", true) }
                            ?: userArtworkPath(game) ?: game.coverPath
                        val storeGame = game.steamAppId != null || game.shortcutPath.startsWith("steam://") ||
                            game.shortcutPath.startsWith("gog://")
                        val fallbackPath = game.iconPath ?: game.bannerPath?.takeUnless { storeGame }
                        if (cover != null) {
                            val manual = cover.endsWith(".user.png", true)
                            SizedLibraryArtwork(cover, null, cardWidth, cardHeight,
                                Modifier.fillMaxSize(), if (manual) ContentScale.Crop else ContentScale.Fit)
                        } else if (storeGame && fallbackPath == null && game.fallbackIcon == null) {
                            // Do not present a horizontal header as a temporary vertical capsule.
                            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
                        } else {
                            // One full-bleed image for executable icons; never stack a second copy.
                            val icon = rememberLibraryArtwork(fallbackPath, game.fallbackIcon, cardWidth, cardWidth) {
                                LibraryImageCache.loadViewport(fallbackPath, cardWidth, cardWidth)
                            }
                            if (icon != null) {
                                val art = remember(icon) { icon.asImageBitmap() }
                                Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .12f)))
                            } else {
                                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant))
                            }
                        }
                        LandscapeStoreBadge(game, Modifier.align(Alignment.TopEnd).padding(10.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun LibraryFocusedActions(
    items: List<LibraryItem>, pager: PagerState, callbacks: LibraryCallbacks,
    footerActions: @Composable (LibraryItem) -> Unit, modifier: Modifier
) {
    val item = items.getOrNull(pager.currentPage) ?: items.first()
    val reveal = remember { Animatable(1f) }
    var previousId by remember { mutableStateOf(item.id) }
    LaunchedEffect(item.id) {
        if (previousId != item.id) {
            previousId = item.id
            reveal.snapTo(.55f)
            reveal.animateTo(1f, tween(165))
        }
    }
    Column(modifier) {
        // Only one title exists at any time; no overlapping layouts while flinging.
        Column(Modifier.graphicsLayer { alpha = reveal.value }) {
            Text(item.name, color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(libraryEnvironmentLabel(item), color = Color.White.copy(.72f), style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.size(13.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                onClick = { callbacks.onOpen(item.shortcutPath) },
                modifier = Modifier.gamepadFocusRing(11.dp),
                shape = RoundedCornerShape(11.dp),
                color = Color.White.copy(.20f),
                contentColor = Color.White,
                border = BorderStroke(1.dp, Color.White.copy(.22f))
            ) { Text(uiStr(R.string.ui_view_details), Modifier.padding(horizontal = 21.dp, vertical = 11.dp)) }
            Surface(
                onClick = { callbacks.onRun(item.shortcutPath) },
                modifier = Modifier.size(44.dp).gamepadFocusRing(22.dp),
                shape = CircleShape,
                color = Color.Black.copy(.62f),
                contentColor = Color.White
            ) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.PlayArrow, uiStr(R.string.play)) } }
            footerActions(item)
        }
    }
}

@Composable
private fun LandscapeStoreBadge(item: LibraryItem, modifier: Modifier) {
    val (label, logo) = when {
        item.steamAppId != null || item.shortcutPath.startsWith("steam://") -> "Steam" to R.drawable.ic_steam
        item.shortcutPath.startsWith("gog://") -> "GOG" to R.drawable.ic_gog
        else -> LudashiStore.fromPath(item.shortcutPath)?.let { it.title to it.icon } ?: return
    }
    Surface(modifier = modifier, shape = CircleShape, color = Color(0xFF171820).copy(alpha = .9f)) {
        Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
            Icon(painterResource(logo), label, Modifier.size(26.dp),
                tint = if (logo == R.drawable.ic_steam) Color.White else Color.Unspecified)
        }
    }
}

private fun userArtworkPath(item: LibraryItem): String? =
    item.iconPath?.takeIf { it.endsWith(".user.png", ignoreCase = true) }

@Composable
private fun SizedLibraryArtwork(path: String?, fallback: Bitmap?, width: Int, height: Int, modifier: Modifier, contentScale: ContentScale) {
    val shown = rememberLibraryArtwork(path, fallback, width, height) {
        LibraryImageCache.loadViewport(path, width, height)
    }
    if (shown != null) {
        val image = remember(shown) { shown.asImageBitmap() }
        Image(image, null, modifier, contentScale = contentScale)
    } else Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
}

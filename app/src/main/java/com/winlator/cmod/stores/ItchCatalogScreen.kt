package com.winlator.cmod.stores

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.winlator.cmod.R
import com.winlator.cmod.steam.*
import com.winlator.cmod.ui.input.gamepadFocusRing
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ItchCatalogScreen(
    modifier: Modifier = Modifier,
    searchQuery: String = "",
    bigPictureMode: Boolean = true,
    onToggleSearch: () -> Unit = {},
    sectionPills: (@Composable () -> Unit)? = null
) {
    val context = LocalContext.current
    val state by ItchCatalog.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var filterSheet by remember { mutableStateOf(false) }
    var tag by remember(state.query.tag) { mutableStateOf(state.query.tag) }
    var opening by remember { mutableStateOf(false) }
    var openError by remember { mutableStateOf("") }
    val owner = LocalLifecycleOwner.current
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp

    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            ItchCatalog.open(context)
            try { awaitCancellation() } finally { ItchCatalog.cancel() }
        }
    }
    DisposableEffect(Unit) { onDispose { ItchCatalog.cancel() } }

    LaunchedEffect(searchQuery) {
        val trimmed = searchQuery.trim()
        if (trimmed != state.query.search) {
            if (trimmed.isNotEmpty()) {
                kotlinx.coroutines.delay(350L)
                ItchCatalog.open(context, ItchBrowseQuery(search = trimmed, feedOnly = true))
            } else if (state.query.search.isNotEmpty()) {
                ItchCatalog.open(context, ItchBrowseQuery())
            }
        }
    }

    fun show(query: ItchBrowseQuery) { ItchCatalog.open(context, query) }

    fun open(game: StoreGame) {
        if (opening) return
        opening = true
        openError = ""
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { ItchCatalog.rememberGame(context, game) } }
            opening = false
            result.onSuccess {
                val installed = StoreInstalls.installedRecord(context, LudashiStore.ITCH, game.key) != null
                if (installed) StoreDetailActivity.open(context, "itch", game.id)
                else StoreSheets.game(context, "itch", game.id)
            }
                .onFailure { openError = it.message.orEmpty() }
        }
    }

    fun toHubGame(game: StoreGame): StoreHubGame {
        val free = game.metadata.optBoolean("free")
        val price = if (free) uiStr(R.string.store_free) else game.metadata.optString("price").ifBlank { uiStr(R.string.store_view_on_itch) }
        return StoreHubGame(
            key = game.id,
            title = game.title,
            subtitle = price,
            imageModel = game.image,
            fallbackIcon = R.drawable.ic_itch,
            installed = false,
            badge = price,
            positiveBadge = free
        )
    }

    val activeFilterSummary = buildList {
        if (!state.query.featured) add(sortLabel(state.query.sort))
        if (state.query.price != "any") add(priceLabel(state.query.price))
        if (state.query.tag.isNotBlank()) add("#${state.query.tag}")
    }.joinToString(" · ")

    val filterChipRow: @Composable () -> Unit = {
        val colors = MaterialTheme.colorScheme
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                onClick = { tag = ""; show(ItchBrowseQuery()) },
                modifier = Modifier.gamepadFocusRing(10.dp),
                shape = RoundedCornerShape(10.dp),
                color = if (state.query.featured) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, if (state.query.featured) colors.primary.copy(alpha = 0.55f) else colors.outlineVariant.copy(alpha = 0.5f))
            ) {
                Text(
                    uiStr(R.string.store_discover),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (state.query.featured) colors.onPrimaryContainer else colors.onSurface,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
            Surface(
                onClick = { filterSheet = true },
                modifier = Modifier.gamepadFocusRing(10.dp),
                shape = RoundedCornerShape(10.dp),
                color = if (activeFilterSummary.isNotEmpty()) colors.primaryContainer else colors.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, if (activeFilterSummary.isNotEmpty()) colors.primary.copy(alpha = 0.5f) else colors.outlineVariant.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Outlined.FilterList, null, Modifier.size(15.dp), tint = colors.onSurface)
                    Text(
                        activeFilterSummary.ifBlank { uiStr(R.string.store_filters) },
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurface,
                        maxLines = 1
                    )
                }
            }
        }
    }

    Column(modifier.fillMaxSize()) {
        if (state.loading || opening) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (state.error.isNotBlank() || openError.isNotBlank()) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(state.error.ifBlank { openError }, Modifier.weight(1f), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { ItchCatalog.open(context, force = true) }) { Text(uiStr(R.string.store_retry_download)) }
            }
        }

        val sections = listOf(
            "newest" to R.string.store_new_games,
            "sale" to R.string.store_on_sale,
            "free" to R.string.store_free_games,
            "popular" to R.string.store_popular
        )
        val featuredGames = remember(state.sections) {
            sections.flatMap { (id, _) -> state.sections[id].orEmpty() }.distinctBy { it.id }
        }

        if (state.query.featured && landscape && bigPictureMode && featuredGames.isNotEmpty()) {
            val hubGames = remember(featuredGames) { featuredGames.map(::toHubGame) }
            SteamOsBigPictureBrowser(
                games = hubGames,
                storeTitle = "itch.io",
                storeIcon = R.drawable.ic_itch,
                onOpenGame = { hub -> featuredGames.find { it.id == hub.key }?.let(::open) },
                onSearchToggle = onToggleSearch,
                topContent = {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        filterChipRow()
                    }
                },
                bottomSection = sectionPills,
                modifier = Modifier.weight(1f)
            )
        } else if (state.query.featured) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) { filterChipRow() }
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                sections.forEach { (id, label) ->
                    val games = state.sections[id].orEmpty()
                    if (games.isNotEmpty()) {
                        item(key = id) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        uiStr(label),
                                        Modifier.weight(1f),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    TextButton(
                                        onClick = {
                                            show(
                                                when (id) {
                                                    "newest" -> ItchBrowseQuery(sort = "newest", feedOnly = true)
                                                    "sale" -> ItchBrowseQuery(price = "on-sale", feedOnly = true)
                                                    "free" -> ItchBrowseQuery(price = "price-free", feedOnly = true)
                                                    else -> ItchBrowseQuery(feedOnly = true)
                                                }
                                            )
                                        },
                                        modifier = Modifier.gamepadFocusRing(10.dp)
                                    ) {
                                        Text(uiStr(R.string.store_see_all))
                                    }
                                }
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(games, key = { it.id }) { game ->
                                        SteamOsArtworkCard(
                                            game = toHubGame(game),
                                            onClick = { open(game) },
                                            modifier = Modifier.width(if (landscape) 232.dp else 204.dp),
                                            aspectRatio = 460f / 260f
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (!state.loading && state.sections.isEmpty() && state.error.isBlank()) {
                    item { Text(uiStr(R.string.store_catalog_empty), Modifier.padding(16.dp), color = SteamOsPalette.TextSecondary) }
                }
            }
        } else if (landscape && bigPictureMode && state.games.isNotEmpty()) {
            val hubGames = remember(state.games) { state.games.map(::toHubGame) }
            SteamOsBigPictureBrowser(
                games = hubGames,
                storeTitle = "itch.io",
                storeIcon = R.drawable.ic_itch,
                onOpenGame = { hub -> state.games.find { it.id == hub.key }?.let(::open) },
                onSearchToggle = onToggleSearch,
                topContent = {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        filterChipRow()
                        Spacer(Modifier.weight(1f))
                        if (!state.loading && state.more) {
                            OutlinedButton(
                                onClick = { ItchCatalog.open(context, more = true) },
                                modifier = Modifier.height(34.dp).gamepadFocusRing(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) { Text(uiStr(R.string.store_load_more), style = MaterialTheme.typography.labelMedium) }
                        }
                    }
                },
                bottomSection = sectionPills,
                modifier = Modifier.weight(1f)
            )
        } else {
            Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) { filterChipRow() }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(168.dp),
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(state.games, key = { it.id }) { game ->
                    SteamOsArtworkCard(
                        game = toHubGame(game),
                        onClick = { open(game) },
                        aspectRatio = 460f / 260f
                    )
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    if (!state.loading && state.more && state.games.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { ItchCatalog.open(context, more = true) },
                            modifier = Modifier.fillMaxWidth().gamepadFocusRing(12.dp)
                        ) { Text(uiStr(R.string.store_load_more)) }
                    } else if (!state.loading && state.games.isEmpty() && state.error.isBlank()) {
                        Text(uiStr(R.string.store_catalog_empty), color = SteamOsPalette.TextSecondary)
                    }
                }
            }
        }
    }

    if (filterSheet) {
        ModalBottomSheet(
            onDismissRequest = { filterSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            SteamDialogFullscreen()
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(uiStr(R.string.store_filters), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ItchCatalog.sorts) { sort ->
                        FilterChip(
                            selected = !state.query.featured && state.query.sort == sort,
                            onClick = { filterSheet = false; show(state.query.copy(search = "", sort = sort, feedOnly = true)) },
                            label = { Text(sortLabel(sort)) },
                            modifier = Modifier.gamepadFocusRing(10.dp)
                        )
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ItchCatalog.prices) { price ->
                        FilterChip(
                            selected = state.query.price == price,
                            onClick = { filterSheet = false; show(state.query.copy(search = "", price = price, feedOnly = true)) },
                            label = { Text(priceLabel(price)) },
                            modifier = Modifier.gamepadFocusRing(10.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = tag,
                    onValueChange = { tag = it },
                    singleLine = true,
                    label = { Text(uiStr(R.string.store_tags)) },
                    placeholder = { Text("action, horror, pixel-art…") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { filterSheet = false; tag = ""; show(ItchBrowseQuery()) },
                        modifier = Modifier.weight(1f).gamepadFocusRing(12.dp)
                    ) { Text(uiStr(R.string.store_discover)) }
                    Button(
                        onClick = { filterSheet = false; show(state.query.copy(search = "", tag = tag.trim(), feedOnly = true)) },
                        modifier = Modifier.weight(1f).gamepadFocusRing(12.dp)
                    ) { Text(uiStr(R.string.store_apply)) }
                }
            }
        }
    }
}

private fun sortLabel(sort: String) = uiStr(
    when (sort) {
        "newest" -> R.string.store_new_games
        "top-rated" -> R.string.store_top_rated
        "top-sellers" -> R.string.store_top_sellers
        "new-and-popular" -> R.string.store_new_popular
        else -> R.string.store_popular
    }
)

private fun priceLabel(price: String) = uiStr(
    when (price) {
        "price-free" -> R.string.store_free_games
        "on-sale" -> R.string.store_on_sale
        "store" -> R.string.store_paid_games
        else -> R.string.store_any_price
    }
)

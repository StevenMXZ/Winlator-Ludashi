package com.winlator.cmod.steam

import android.content.Intent
import android.widget.ImageView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.bumptech.glide.Glide
import com.winlator.cmod.R
import com.winlator.cmod.ui.input.gamepadFocusRing
import com.winlator.cmod.ui.uiStr
import org.json.JSONObject
import java.io.File

internal fun steamHubTabs(onlineFriendsCount: Int = 0): List<StoreHubTab> = listOf(
    StoreHubTab(0, uiStr(R.string.steam_ui_games), Icons.Outlined.SportsEsports),
    StoreHubTab(5, uiStr(R.string.steam_friends), Icons.Outlined.People, badgeCount = onlineFriendsCount),
    StoreHubTab(2, uiStr(R.string.steam_ui_installed), Icons.Outlined.DownloadDone),
    StoreHubTab(4, uiStr(R.string.steam_ui_demos), Icons.Outlined.SportsEsports),
    StoreHubTab(1, uiStr(R.string.steam_ui_downloads), Icons.Outlined.Download),
    StoreHubTab(3, uiStr(R.string.steam_ui_achievements), Icons.Outlined.EmojiEvents)
)

@Composable
fun SteamManagerScreen(
    state: SteamUiSnapshot,
    initialTab: Int,
    onBack: () -> Unit,
    signOut: () -> Unit,
    openGame: (Int) -> Unit
) {
    SteamOsStoreHubScreen(
        initialStore = UnifiedStoreKind.STEAM,
        initialTab = initialTab.coerceIn(0, 5),
        onBack = onBack,
        onOpenSteamGame = openGame,
        onSteamSignOut = signOut
    )
}

@Composable
internal fun SteamHubContent(
    state: SteamUiSnapshot,
    tab: Int,
    query: String,
    onToggleSearch: () -> Unit,
    bigPictureOrGrid: Boolean,
    onOpenManage: () -> Unit,
    openGame: (Int) -> Unit,
    sectionPills: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val enabled = SteamSettings.enabled(context)
    if (!enabled) {
        SteamOsDisabledStoreCard(
            store = UnifiedStoreKind.STEAM,
            onEnable = {
                runCatching { SteamSettings.setEnabled(context, true) }
                runCatching { context.startForegroundService(Intent(context, SteamService::class.java)) }
            },
            onSettings = {
                context.startActivity(Intent(context, StoreSettingsActivity::class.java))
            },
            modifier = modifier
        )
        return
    }

    if (!state.signedIn && !state.savedAccount) {
        SteamInlineLoginForm(state, modifier)
        return
    }

    val sortPrefs = remember(context) { context.getSharedPreferences("steam-settings", 0) }
    var sorting by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(sortPrefs.getString("library-sort", "Recent") ?: "Recent") }
    val updateSort: (String) -> Unit = { next ->
        sort = next
        sortPrefs.edit().putString("library-sort", next).apply()
    }
    val apps = rememberSteamLibrary(context, state.library)
    val demos = rememberSteamLibrary(context, state.library, filterType = "demo")
    val installedApps = remember(apps, demos) { (apps + demos).filter { it.containerName == "Steam · Installed" } }
    val user = rememberSteamUserSnapshot(context)
    val profile = user.profile
    val owned = user.owned
    val achievementCache = user.achievements
    val artRevision by SteamLibrary.artworkChanges.collectAsState()
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp

    LaunchedEffect(state.signedIn, state.libraryLoading) {
        if (state.signedIn && !state.libraryLoading && !state.gameActive) SteamUserData.refreshProfile(context)
    }

    Column(modifier.fillMaxSize()) {
        if (state.restoring || (!state.signedIn && state.savedAccount)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(steamStatusText(state.status), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                if (state.restoring) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else if (!state.gameActive) TextButton(onClick = { SteamSession.reconnect() }) { Text(uiStr(R.string.steam_ui_retry)) }
            }
        }
        if (state.signedIn && state.libraryLoading) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(uiStr(R.string.steam_ui_loading_library, state.libraryProgress), style = MaterialTheme.typography.labelMedium)
                LinearProgressIndicator(progress = { state.libraryProgress / 100f }, modifier = Modifier.fillMaxWidth())
            }
        } else if (state.libraryError.isNotEmpty()) {
            Text(state.libraryError, Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
        }

        if (tab == 5) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                SteamFriendsScreen(embedded = true)
            }
        } else if (tab == 1) {
            SteamDownloadsScreen(state, openGame, Modifier.weight(1f))
        } else if (tab == 3) {
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { SteamAccountCard(profile, state.signedIn, apps.size, installedApps.size) }
                item { Text(uiStr(R.string.steam_ui_achievements), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
                item { Text(uiStr(R.string.steam_ui_achievements_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(achievementCache.keys.toList()) { id ->
                    val list = achievementCache[id].orEmpty()
                    Surface(
                        onClick = { if (File(context.filesDir, "steam-library/$id.json").isFile) openGame(id) else SteamSheets.game(context, id) },
                        modifier = Modifier.fillMaxWidth().gamepadFocusRing(14.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = SteamOsPalette.Surface.copy(alpha = 0.88f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    ) {
                        ListItem(
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            headlineContent = { Text(apps.find { SteamLibrary.appId(it.shortcutPath) == id }?.name ?: uiStr(R.string.steam_ui_game)) },
                            supportingContent = { Text(uiStr(R.string.steam_ui_ach_count, list.count { it.unlocked }, list.size)) },
                            leadingContent = { Icon(Icons.Outlined.EmojiEvents, null, tint = SteamOsPalette.BlueFocus) }
                        )
                    }
                }
            }
        } else {
            val sourceApps = when (tab) { 2 -> installedApps; 4 -> demos; else -> apps }
            val filtered = remember(sourceApps, query) { sourceApps.filter { it.name.contains(query, true) } }
            val visible = remember(filtered, owned, sort) { sortSteamLibrary(filtered, owned, sort) }
            val hubGames = remember(visible, owned, artRevision) {
                visible.mapNotNull { app ->
                    val id = SteamLibrary.appId(app.shortcutPath) ?: return@mapNotNull null
                    val isInstalled = app.containerName == "Steam · Installed"
                    val minutes = owned[id]?.optLong("playtimeForever")
                    val sub = if (minutes != null) "◷ ${"%.1f".format(minutes / 60.0)} h"
                    else if (isInstalled) uiStr(R.string.steam_ui_installed_game)
                    else uiStr(R.string.steam_ui_not_installed)
                    StoreHubGame(
                        key = id.toString(),
                        title = app.name,
                        subtitle = sub,
                        imageModel = SteamLibrary.artworkPath(context, id, "banner"),
                        coverModel = SteamLibrary.artworkPath(context, id, "cover"),
                        fallbackIcon = R.drawable.ic_steam,
                        installed = isInstalled,
                        badge = if (isInstalled) uiStr(R.string.gog_installed) else null,
                        positiveBadge = isInstalled
                    )
                }
            }

            fun openHubGame(game: StoreHubGame) {
                val id = game.key.toIntOrNull() ?: return
                if (game.installed) openGame(id) else SteamSheets.game(context, id)
            }

            if (landscape && bigPictureOrGrid && hubGames.isNotEmpty()) {
                val prefs = remember { context.getSharedPreferences("steam-settings", 0) }
                SteamOsBigPictureBrowser(
                    games = hubGames,
                    storeTitle = "Steam",
                    storeIcon = R.drawable.ic_steam,
                    onOpenGame = ::openHubGame,
                    onSearchToggle = onToggleSearch,
                    onRequestArt = { game ->
                        val id = game.key.toIntOrNull()
                        if (id != null) {
                            if (SteamLibrary.artworkPath(context, id, "banner") == null) {
                                SteamLibrary.requestArtwork(context.applicationContext, "steam://$id", "banner")
                            }
                            if (SteamLibrary.artworkPath(context, id, "cover") == null) {
                                SteamLibrary.requestArtwork(context.applicationContext, "steam://$id", "cover")
                            }
                        }
                    },
                    topContent = {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SteamCompactAccountChip(profile, state.signedIn, apps.size, installedApps.size)
                            Spacer(Modifier.weight(1f))
                            Box {
                                FilledTonalButton(
                                    onClick = { sorting = true },
                                    modifier = Modifier.height(34.dp).gamepadFocusRing(12.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Outlined.SwapVert, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(steamSortLabel(sort), style = MaterialTheme.typography.labelMedium)
                                    Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(18.dp))
                                }
                                DropdownMenu(sorting, { sorting = false }) {
                                    listOf("Recent", "Name", "Playtime").forEach { title ->
                                        DropdownMenuItem(
                                            text = { Text(steamSortLabel(title)) },
                                            onClick = { updateSort(title); sorting = false }
                                        )
                                    }
                                }
                            }
                        }
                    },
                    inlineActions = { game ->
                        val id = game.key.toIntOrNull() ?: return@SteamOsBigPictureBrowser
                        val isDownloadingThis = state.downloading && state.id == id
                        val canDownload = state.signedIn && !state.downloading && !state.gameActive && SteamSession.installRequestId == 0
                        var favorite by remember(id) { mutableStateOf(prefs.getBoolean("favorite-$id", false)) }
                        var added by remember(id) { mutableStateOf(SteamLibrary.added(context, id)) }

                        if (game.installed) {
                            Button(
                                onClick = { openGame(id) },
                                modifier = Modifier.height(38.dp).gamepadFocusRing(11.dp),
                                shape = RoundedCornerShape(11.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = SteamOsPalette.Green,
                                    contentColor = Color(0xFF061A0E)
                                ),
                                contentPadding = PaddingValues(horizontal = 14.dp)
                            ) {
                                Icon(Icons.Outlined.PlayArrow, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(uiStr(R.string.steam_ui_view_game), fontWeight = FontWeight.Bold)
                            }
                        } else if (isDownloadingThis) {
                            val pct = if (state.total > 0) ((state.done * 100) / state.total).toInt().coerceIn(0, 100) else 0
                            FilledTonalButton(
                                onClick = { SteamSession.cancel() },
                                modifier = Modifier.height(38.dp).gamepadFocusRing(11.dp),
                                shape = RoundedCornerShape(11.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp)
                            ) {
                                Icon(Icons.Outlined.Pause, null, Modifier.size(17.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("${uiStr(R.string.steam_ui_pause)} ($pct%)", style = MaterialTheme.typography.labelMedium)
                            }
                        } else {
                            Button(
                                onClick = { SteamSession.install(id) },
                                enabled = canDownload,
                                modifier = Modifier.height(38.dp).gamepadFocusRing(11.dp),
                                shape = RoundedCornerShape(11.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp)
                            ) {
                                Icon(Icons.Outlined.Download, null, Modifier.size(17.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(uiStr(R.string.steam_ui_download), fontWeight = FontWeight.Bold)
                            }
                        }

                        FilledTonalIconButton(
                            onClick = {
                                favorite = !favorite
                                prefs.edit().putBoolean("favorite-$id", favorite).apply()
                                SteamGames.changed()
                            },
                            modifier = Modifier.size(38.dp).gamepadFocusRing(11.dp)
                        ) {
                            Icon(
                                if (favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                                contentDescription = uiStr(if (favorite) R.string.steam_ui_unfavorite else R.string.steam_ui_favorite),
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        if (!game.installed) {
                            OutlinedButton(
                                onClick = {
                                    added = !added
                                    SteamLibrary.setAdded(context, id, added)
                                },
                                modifier = Modifier.height(38.dp).gamepadFocusRing(11.dp),
                                shape = RoundedCornerShape(11.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp)
                            ) {
                                Icon(if (added) Icons.Outlined.Check else Icons.Outlined.Add, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    uiStr(if (added) R.string.store_remove_library else R.string.store_add_library),
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1
                                )
                            }
                        }

                        OutlinedButton(
                            onClick = { SteamSheets.game(context, id) },
                            modifier = Modifier.height(38.dp).gamepadFocusRing(11.dp),
                            shape = RoundedCornerShape(11.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp)
                        ) {
                            Icon(Icons.Outlined.Info, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(uiStr(R.string.store_details_action), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        }
                    },
                    bottomSection = sectionPills,
                    belowFoldContent = { game ->
                        val id = game.key.toIntOrNull()
                        if (id != null) {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            ) {
                                SteamStoreDetails(id = id, installed = game.installed, state = state, inline = true)
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            } else {
                LazyVerticalGrid(
                    columns = if (landscape || bigPictureOrGrid) GridCells.Adaptive(168.dp) else GridCells.Fixed(1),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item(key = "account", span = { GridItemSpan(maxLineSpan) }) {
                        SteamAccountCard(profile, state.signedIn, apps.size, installedApps.size)
                    }
                    item(key = "controls", span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (tab == 2) uiStr(R.string.steam_ui_installed)
                                else if (tab == 4) uiStr(R.string.steam_ui_demos)
                                else uiStr(R.string.steam_ui_library),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Box {
                                TextButton(
                                    onClick = { sorting = true },
                                    modifier = Modifier.gamepadFocusRing(10.dp)
                                ) {
                                    Icon(Icons.Outlined.SwapVert, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(steamSortLabel(sort))
                                    Icon(Icons.Outlined.ArrowDropDown, null)
                                }
                                DropdownMenu(sorting, { sorting = false }) {
                                    listOf("Recent", "Name", "Playtime").forEach { title ->
                                        DropdownMenuItem(
                                            text = { Text(steamSortLabel(title)) },
                                            onClick = { updateSort(title); sorting = false }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    items(hubGames, key = { it.key }) { game ->
                        LaunchedEffect(game.key) {
                            val id = game.key.toIntOrNull()
                            if (id != null && SteamLibrary.artworkPath(context, id, "banner") == null) {
                                SteamLibrary.requestArtwork(context.applicationContext, "steam://$id", "banner")
                            }
                        }
                        if (landscape || bigPictureOrGrid) {
                            SteamOsArtworkCard(game = game, onClick = { openHubGame(game) })
                        } else {
                            SteamOsListRowCard(game = game, onClick = { openHubGame(game) })
                        }
                    }
                    if (hubGames.isEmpty() && !state.libraryLoading) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                text = if (tab == 2) uiStr(R.string.steam_ui_no_installed)
                                else if (tab == 4) uiStr(R.string.steam_ui_no_demos)
                                else uiStr(R.string.steam_ui_no_games),
                                color = SteamOsPalette.TextSecondary,
                                modifier = Modifier.padding(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SteamCompactAccountChip(profile: JSONObject, connected: Boolean, games: Int, installed: Int) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color.Black.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val hash = profile.optString("avatarHash")
            if (hash.matches(Regex("[a-fA-F0-9]{40}")) && hash.any { it != '0' }) {
                SteamArt("https://avatars.akamai.steamstatic.com/${hash}_medium.jpg", Modifier.size(26.dp).clip(RoundedCornerShape(7.dp)))
            } else {
                Icon(painterResource(R.drawable.ic_steam), null, Modifier.size(22.dp), tint = Color.White)
            }
            Box(Modifier.size(7.dp).background(if (connected) SteamOsPalette.Green else SteamOsPalette.TextSecondary, CircleShape))
            Text(
                profile.optString("playerName").ifBlank { uiStr(R.string.steam_ui_profile) },
                style = MaterialTheme.typography.labelLarge,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "· $games / $installed ${uiStr(R.string.steam_ui_installed).lowercase()}",
                style = MaterialTheme.typography.labelSmall,
                color = SteamOsPalette.TextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun SteamInlineLoginForm(state: SteamUiSnapshot, modifier: Modifier = Modifier) {
    var username by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var qr by rememberSaveable { mutableStateOf(false) }
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp

    DisposableEffect(Unit) {
        onDispose { if (!SteamSession.savedAccount && SteamSession.signingIn) SteamSession.cancelLogin() }
    }
    LaunchedEffect(qr, state.ready) {
        if (qr && state.ready && !SteamSession.signingIn) SteamSession.loginQr()
    }

    val introduction: @Composable () -> Unit = {
        Icon(painterResource(R.drawable.ic_steam), null, Modifier.size(if (landscape) 48.dp else 64.dp), tint = Color.White)
        Text(uiStr(R.string.steam_ui_login_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(uiStr(R.string.steam_ui_login_intro), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }

    val form: @Composable () -> Unit = {
        OutlinedCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
            Row(Modifier.fillMaxWidth().padding(3.dp)) {
                listOf(false to R.string.steam_login_account, true to R.string.steam_login_qr).forEach { (value, label) ->
                    val choose = {
                        if (qr != value) { SteamSession.cancelLogin(); password = ""; code = ""; qr = value }
                    }
                    if (qr == value) Button(onClick = choose, modifier = Modifier.weight(1f).gamepadFocusRing(11.dp), shape = RoundedCornerShape(11.dp)) {
                        Icon(if (value) Icons.Outlined.QrCodeScanner else Icons.Outlined.PersonOutline, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text(uiStr(label))
                    } else TextButton(onClick = choose, modifier = Modifier.weight(1f).gamepadFocusRing(11.dp)) {
                        Icon(if (value) Icons.Outlined.QrCodeScanner else Icons.Outlined.PersonOutline, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp)); Text(uiStr(label))
                    }
                }
            }
        }
        if (qr) {
            SteamQrCode(SteamSession.qrUrl, if (landscape) 150.dp else 220.dp)
            if (!landscape) Text(uiStr(R.string.steam_qr_scan), style = MaterialTheme.typography.titleLarge)
            if (!landscape) Text(uiStr(R.string.steam_qr_help), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(
                onClick = { SteamSession.cancelLogin(); SteamSession.loginQr() },
                enabled = state.ready && !state.gameActive,
                modifier = Modifier.fillMaxWidth().gamepadFocusRing(12.dp)
            ) {
                Icon(Icons.Outlined.Refresh, null); Spacer(Modifier.width(8.dp)); Text(uiStr(R.string.steam_qr_refresh))
            }
        } else if (state.guard.isNotEmpty()) {
            Text(steamStatusText(state.guard), style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(code, { code = it }, singleLine = true, label = { Text(uiStr(R.string.steam_ui_guard_code)) }, modifier = Modifier.fillMaxWidth())
            Button(onClick = { SteamSession.guard.submit(code); code = "" }, enabled = code.isNotBlank(), modifier = Modifier.fillMaxWidth().gamepadFocusRing(12.dp)) {
                Text(uiStr(R.string.steam_ui_confirm_code))
            }
        } else {
            OutlinedTextField(
                username, { username = it },
                placeholder = { Text(uiStr(R.string.steam_ui_account_name)) },
                leadingIcon = { Icon(Icons.Outlined.PersonOutline, null) },
                singleLine = true, enabled = !state.busy,
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                password, { password = it },
                placeholder = { Text(uiStr(R.string.steam_ui_password)) },
                leadingIcon = { Icon(Icons.Outlined.Lock, null) },
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = { IconButton(onClick = { visible = !visible }) { Icon(if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, uiStr(R.string.steam_ui_show_password)) } },
                singleLine = true, enabled = !state.busy, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = { SteamSession.login(username, password); password = ""; visible = false },
                enabled = state.ready && !state.busy && username.isNotBlank() && password.isNotEmpty(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp).gamepadFocusRing(14.dp)
            ) {
                if (state.busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) else Text(uiStr(R.string.steam_ui_sign_in))
            }
        }
        if (state.authError.isNotEmpty()) Text(steamStatusText(state.authError), color = MaterialTheme.colorScheme.error)
        Text(steamStatusText(state.status), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!state.gameActive && !state.ready && !state.busy) TextButton(onClick = { SteamSession.reconnect() }) { Text(uiStr(R.string.steam_ui_reconnect)) }
        if (!qr && (state.busy || state.guard.isNotEmpty())) TextButton(onClick = { SteamSession.cancelLogin() }) { Text(uiStr(R.string.steam_ui_cancel_login)) }
    }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        if (landscape) {
            Row(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(.85f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (qr) {
                        Icon(painterResource(R.drawable.ic_steam), null, Modifier.size(48.dp), tint = Color.White)
                        Text(uiStr(R.string.steam_qr_scan), style = MaterialTheme.typography.titleLarge)
                        Text(uiStr(R.string.steam_qr_help), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    } else introduction()
                }
                Column(Modifier.weight(1.15f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) { form() }
            }
        } else {
            Column(
                Modifier.widthIn(max = 440.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (!qr) introduction()
                form()
            }
        }
    }
}

@Composable internal fun SteamArt(url: String, modifier: Modifier) {
    AndroidView(
        factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.CENTER_CROP } },
        update = { if (it.tag != url) { it.tag = url; SteamArtwork.request(it.context, url).into(it) } },
        onRelease = { Glide.with(it.context.applicationContext).clear(it) },
        modifier = modifier
    )
}

@Composable private fun SteamDownloadsScreen(state: SteamUiSnapshot, openGame: (Int) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    var confirmRemove by remember(state.id) { mutableStateOf(false) }
    val installed = state.id > 0 && File(context.filesDir, "steam-library/${state.id}.json").isFile
    LazyColumn(modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text(uiStr(R.string.steam_ui_downloads), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        item(key = "storage-space") { com.winlator.cmod.stores.StoreStorageSpaceCard() }
        if (state.id > 0) item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SteamOsPalette.Surface.copy(alpha = 0.90f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SteamAppArt(
                        state.id,
                        "banner",
                        Modifier.size(168.dp, 78.dp).clip(RoundedCornerShape(10.dp))
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(state.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (state.downloading) uiStr(R.string.steam_ui_downloading)
                            else if (installed) uiStr(R.string.steam_ui_installed_game)
                            else uiStr(R.string.steam_ui_paused),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (state.downloading && state.total > 0)
                            LinearProgressIndicator(progress = { (state.done.toFloat() / state.total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("${state.done / 1048576} / ${state.total / 1048576} MB", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (state.downloading) Text(downloadTimingText(state), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (state.downloading) {
                                OutlinedButton(onClick = { SteamSession.cancel() }, modifier = Modifier.height(36.dp).gamepadFocusRing(10.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
                                    Icon(Icons.Outlined.Pause, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(uiStr(R.string.steam_ui_pause), style = MaterialTheme.typography.labelMedium)
                                }
                            } else if (installed) {
                                Button(onClick = { openGame(state.id) }, modifier = Modifier.height(36.dp).gamepadFocusRing(10.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
                                    Text(uiStr(R.string.steam_ui_view_game), style = MaterialTheme.typography.labelMedium)
                                }
                            } else {
                                Button(enabled = state.signedIn && !state.gameActive, onClick = { SteamSession.install(state.id) }, modifier = Modifier.height(36.dp).gamepadFocusRing(10.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
                                    Icon(Icons.Outlined.Download, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(uiStr(R.string.steam_ui_resume), style = MaterialTheme.typography.labelMedium)
                                }
                                OutlinedButton(enabled = !state.gameActive, onClick = { confirmRemove = true }, modifier = Modifier.height(36.dp).gamepadFocusRing(10.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
                                    Icon(Icons.Outlined.DeleteOutline, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(uiStr(R.string.steam_download_cancel_delete), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                        val failure = SteamSession.installError.takeIf { SteamSession.installErrorAppId == state.id && it.isNotBlank() }
                        if (failure != null)
                            Text(steamStatusText(failure), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        } else item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = SteamOsPalette.Surface.copy(alpha = 0.85f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
            ) {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text(uiStr(R.string.steam_ui_no_downloads)) },
                    supportingContent = { Text(uiStr(R.string.steam_ui_choose_download)) },
                    leadingContent = { Icon(Icons.Outlined.DownloadDone, null) }
                )
            }
        }
    }
    if (confirmRemove && state.id > 0 && !installed && !state.downloading) {
        com.winlator.cmod.ui.theme.ThemedDialog(onDismissRequest = { confirmRemove = false }) {
            com.winlator.cmod.ui.theme.ThemedDialogTitle(uiStr(R.string.steam_download_cancel_delete))
            Text(uiStr(R.string.steam_download_cancel_confirm), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { confirmRemove = false }) { Text(uiStr(R.string.steam_ui_cancel)) }
                TextButton(onClick = {
                    confirmRemove = false
                    SteamSession.discardPaused(state.id)
                }) { Text(uiStr(R.string.steam_download_cancel_delete)) }
            }
        }
    }
}

@Composable private fun SteamAccountCard(profile: JSONObject, connected: Boolean, games: Int, installed: Int) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SteamOsPalette.Surface.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f))
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val hash = profile.optString("avatarHash")
            if (hash.matches(Regex("[a-fA-F0-9]{40}")) && hash.any { it != '0' }) {
                SteamArt("https://avatars.akamai.steamstatic.com/${hash}_medium.jpg", Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)))
            } else {
                Icon(painterResource(R.drawable.ic_steam), null, Modifier.size(36.dp), tint = Color.White)
            }
            Column(Modifier.weight(1f)) {
                Text(profile.optString("playerName").ifBlank { uiStr(R.string.steam_ui_profile) }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.size(7.dp).background(if (connected) SteamOsPalette.Green else MaterialTheme.colorScheme.onSurfaceVariant, CircleShape))
                    Text(if (connected) uiStr(R.string.steam_ui_connected) else uiStr(R.string.steam_ui_offline), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            listOf(games to uiStr(R.string.steam_ui_games), installed to uiStr(R.string.steam_ui_installed)).forEach { (count, label) ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(count.toString(), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                    Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, color = SteamOsPalette.TextSecondary)
                }
            }
        }
    }
}

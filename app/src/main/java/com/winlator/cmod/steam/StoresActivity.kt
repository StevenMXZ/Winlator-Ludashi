package com.winlator.cmod.steam

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.winlator.cmod.R
import com.winlator.cmod.gog.*
import com.winlator.cmod.stores.*
import com.winlator.cmod.ui.input.UiGamepadAction
import com.winlator.cmod.ui.input.UiGamepadHandler
import com.winlator.cmod.ui.input.gamepadFocusRing
import com.winlator.cmod.ui.uiStr
import java.io.File

class StoresActivity : ImmersiveSteamActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val requested = intent.getStringExtra("store")
        val initialStore = when (requested) {
            UnifiedStoreKind.ITCH.id -> UnifiedStoreKind.ITCH
            UnifiedStoreKind.GOG.id -> UnifiedStoreKind.GOG
            UnifiedStoreKind.STEAM.id -> UnifiedStoreKind.STEAM
            else -> when {
                SteamSettings.enabled(this) -> UnifiedStoreKind.STEAM
                LudashiStore.ITCH.enabled(this) -> UnifiedStoreKind.ITCH
                GogSettings.enabled(this) -> UnifiedStoreKind.GOG
                else -> UnifiedStoreKind.STEAM
            }
        }
        val initialTab = intent.getIntExtra("tab", 0).coerceAtLeast(0)
        setContent {
            StoreTheme {
                SteamOsStoreHubScreen(
                    initialStore = initialStore,
                    initialTab = initialTab,
                    onBack = { finish() },
                    onOpenSteamGame = { id ->
                        startActivity(Intent(this@StoresActivity, SteamActivity::class.java).putExtra("steam_app_id", id))
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        StoreSessions.resumeForLibrary()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SteamOsStoreHubScreen(
    initialStore: UnifiedStoreKind,
    initialTab: Int = 0,
    onBack: () -> Unit,
    onOpenSteamGame: (Int) -> Unit,
    onSteamSignOut: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var activeStoreName by rememberSaveable { mutableStateOf(initialStore.name) }
    val activeStore = remember(activeStoreName) { UnifiedStoreKind.valueOf(activeStoreName) }

    var steamTab by rememberSaveable { mutableIntStateOf(if (initialStore == UnifiedStoreKind.STEAM) initialTab else 0) }
    var itchTab by rememberSaveable { mutableIntStateOf(if (initialStore == UnifiedStoreKind.ITCH) initialTab else 0) }
    var gogTab by rememberSaveable { mutableIntStateOf(if (initialStore == UnifiedStoreKind.GOG) initialTab else 0) }
    var epicTab by rememberSaveable { mutableIntStateOf(if (initialStore == UnifiedStoreKind.EPIC) initialTab else 0) }

    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var bigPictureOrGrid by rememberSaveable { mutableStateOf(true) }
    var showManageSheet by remember { mutableStateOf(false) }

    val steamEnabled = SteamSettings.enabled(context)
    val steamState = observeSteam()
    val steamFriends by SteamSocial.friends.collectAsStateWithLifecycle()
    val onlineFriendsCount = remember(steamFriends) { steamFriends.count { it.state > 0 || it.app > 0 } }
    val itchEnabled = LudashiStore.ITCH.enabled(context)
    val itchState by StoreSessions.state(LudashiStore.ITCH).collectAsStateWithLifecycle()
    val gogEnabled = GogSettings.enabled(context)
    val gogState by GogLibrary.state.collectAsStateWithLifecycle()
    val epicEnabled = LudashiStore.EPIC.enabled(context)
    val epicState by StoreSessions.state(LudashiStore.EPIC).collectAsStateWithLifecycle()

    val itchLogin = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            StoreSessions.run(context.applicationContext, LudashiStore.ITCH) {
                StoreSessions.loginFinished(context.applicationContext, LudashiStore.ITCH)
            }
        }
    }
    val epicLogin = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            StoreSessions.run(context.applicationContext, LudashiStore.EPIC) {
                StoreSessions.loginFinished(context.applicationContext, LudashiStore.EPIC)
            }
        }
    }
    val gogLogin = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringExtra("code")?.let { GogLibrary.signIn(context.applicationContext, it) }
        }
    }

    LaunchedEffect(activeStore, steamEnabled, steamState.signedIn, itchEnabled, gogEnabled, epicEnabled) {
        when (activeStore) {
            UnifiedStoreKind.STEAM -> if (steamEnabled) {
                runCatching { context.startForegroundService(Intent(context, SteamService::class.java)) }
                if (steamState.signedIn) SteamSocial.appEvent(context)
            }
            UnifiedStoreKind.ITCH -> if (itchEnabled) {
                StoreSessions.resumeForLibrary()
                StoreSessions.open(context.applicationContext, LudashiStore.ITCH)
            }
            UnifiedStoreKind.GOG -> if (gogEnabled) {
                GogLibrary.open(context.applicationContext)
            }
            UnifiedStoreKind.EPIC -> if (epicEnabled) {
                StoreSessions.resumeForLibrary()
                StoreSessions.open(context.applicationContext, LudashiStore.EPIC)
            }
        }
    }

    val tabs = when (activeStore) {
        UnifiedStoreKind.STEAM -> steamHubTabs(onlineFriendsCount)
        UnifiedStoreKind.ITCH -> itchHubTabs()
        UnifiedStoreKind.GOG -> gogHubTabs()
        UnifiedStoreKind.EPIC -> epicHubTabs()
    }
    val selectedTab = when (activeStore) {
        UnifiedStoreKind.STEAM -> steamTab
        UnifiedStoreKind.ITCH -> itchTab
        UnifiedStoreKind.GOG -> gogTab
        UnifiedStoreKind.EPIC -> epicTab
    }
    fun selectTab(newTab: Int) {
        when (activeStore) {
            UnifiedStoreKind.STEAM -> steamTab = newTab
            UnifiedStoreKind.ITCH -> itchTab = newTab
            UnifiedStoreKind.GOG -> gogTab = newTab
            UnifiedStoreKind.EPIC -> epicTab = newTab
        }
    }

    UiGamepadHandler { action ->
        when (action) {
            UiGamepadAction.Back -> {
                when {
                    showManageSheet -> { showManageSheet = false; true }
                    searchOpen -> { searchOpen = false; query = ""; true }
                    else -> false
                }
            }
            UiGamepadAction.PrevTab -> {
                val idx = tabs.indexOfFirst { it.index == selectedTab }.coerceAtLeast(0)
                val nextIdx = (idx - 1 + tabs.size) % tabs.size
                selectTab(tabs[nextIdx].index)
                true
            }
            UiGamepadAction.NextTab -> {
                val idx = tabs.indexOfFirst { it.index == selectedTab }.coerceAtLeast(0)
                val nextIdx = (idx + 1) % tabs.size
                selectTab(tabs[nextIdx].index)
                true
            }
            UiGamepadAction.ActionX -> {
                searchOpen = !searchOpen
                if (!searchOpen) query = ""
                true
            }
            UiGamepadAction.Menu -> {
                showManageSheet = true
                true
            }
            else -> false
        }
    }

    val showLayoutToggle = when (activeStore) {
        UnifiedStoreKind.STEAM -> steamEnabled && (steamState.signedIn || steamState.savedAccount) && selectedTab in listOf(0, 2, 4)
        UnifiedStoreKind.ITCH -> itchEnabled && selectedTab in listOf(0, 1, 3)
        UnifiedStoreKind.GOG -> gogEnabled && selectedTab in listOf(0, 2)
        UnifiedStoreKind.EPIC -> epicEnabled && selectedTab in listOf(0, 2)
    }
    val refreshEnabled = when (activeStore) {
        UnifiedStoreKind.STEAM -> steamEnabled && !steamState.gameActive && !steamState.downloading
        UnifiedStoreKind.ITCH -> itchEnabled && !itchState.loading && !StoreSessions.paused
        UnifiedStoreKind.GOG -> gogEnabled && gogState.signedIn && !gogState.loading && !gogState.busy
        UnifiedStoreKind.EPIC -> epicEnabled && epicState.signedIn && !epicState.loading && !epicState.busy && !StoreSessions.paused
    }

    fun triggerRefresh() {
        when (activeStore) {
            UnifiedStoreKind.STEAM -> {
                if (steamState.signedIn) {
                    SteamSession.retryLibrary()
                    SteamUserData.refreshProfile(context, true)
                } else {
                    SteamSession.reconnect()
                }
            }
            UnifiedStoreKind.ITCH -> {
                if (selectedTab == 0) ItchCatalog.open(context.applicationContext, force = true)
                else if (itchState.signedIn && !itchState.busy) StoreSessions.refresh(context.applicationContext, LudashiStore.ITCH)
            }
            UnifiedStoreKind.GOG -> {
                GogLibrary.refresh(context.applicationContext)
            }
            UnifiedStoreKind.EPIC -> {
                if (epicState.signedIn && !epicState.busy) StoreSessions.refresh(context.applicationContext, LudashiStore.EPIC)
            }
        }
    }

    fun performSteamSignOut() {
        if (onSteamSignOut != null) {
            onSteamSignOut()
        } else {
            if (SteamSession.downloading) {
                Toast.makeText(context, uiStr(R.string.steam_ui_pause_logout), Toast.LENGTH_SHORT).show()
                return
            }
            SteamCredentials.clear(context)
            File(context.filesDir, "steam-library-cache.json").delete()
            SteamService.shutdown(context)
        }
    }

    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >
        androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp
    val storeReadyForBigPicture = when (activeStore) {
        UnifiedStoreKind.STEAM -> steamState.signedIn || steamState.savedAccount
        UnifiedStoreKind.ITCH -> selectedTab == 0 || itchState.signedIn
        UnifiedStoreKind.GOG -> gogState.signedIn || selectedTab == 2
        UnifiedStoreKind.EPIC -> epicState.signedIn
    }
    val inLandscapeBigPicture = landscape && showLayoutToggle && bigPictureOrGrid && storeReadyForBigPicture
    val sectionPillsBar: @Composable () -> Unit = {
        SteamOsSectionPills(
            tabs = tabs,
            selectedTab = selectedTab,
            onSelectTab = ::selectTab,
            modifier = Modifier.padding(vertical = 4.dp)
        )
    }

    val topChrome: @Composable (Boolean, Modifier) -> Unit = { isTransparent, chromeModifier ->
        SteamOsTopChrome(
            activeStore = activeStore,
            onSelectStore = { next ->
                activeStoreName = next.name
                query = ""
            },
            tabs = tabs,
            selectedTab = selectedTab,
            onSelectTab = ::selectTab,
            onBack = onBack,
            searchOpen = searchOpen,
            onToggleSearch = {
                searchOpen = !searchOpen
                if (!searchOpen) query = ""
            },
            query = query,
            onQueryChange = { query = it },
            searchLabel = when (activeStore) {
                UnifiedStoreKind.STEAM -> uiStr(R.string.steam_ui_search)
                UnifiedStoreKind.ITCH -> if (selectedTab == 0) uiStr(R.string.store_discover_search) else uiStr(R.string.gog_search)
                UnifiedStoreKind.GOG -> uiStr(R.string.gog_search)
                UnifiedStoreKind.EPIC -> uiStr(R.string.gog_search)
            },
            onSearchSubmit = if (activeStore == UnifiedStoreKind.ITCH && selectedTab == 0) {
                { ItchCatalog.open(context.applicationContext, ItchBrowseQuery(search = query.trim(), feedOnly = true)) }
            } else null,
            showLayoutToggle = showLayoutToggle,
            bigPictureOrGrid = bigPictureOrGrid,
            onToggleLayout = { bigPictureOrGrid = !bigPictureOrGrid },
            refreshEnabled = refreshEnabled,
            onRefresh = ::triggerRefresh,
            onOpenManage = { showManageSheet = true },
            showTabsInTopBar = !landscape,
            transparent = isTransparent,
            modifier = chromeModifier,
            extraMenuItems = { dismiss ->
                when (activeStore) {
                    UnifiedStoreKind.STEAM -> {
                        if (steamEnabled && steamState.signedIn) {
                            DropdownMenuItem(
                                text = { Text(uiStr(R.string.steam_friends)) },
                                onClick = { dismiss(); context.startActivity(Intent(context, SteamFriendsActivity::class.java)) }
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(uiStr(R.string.gog_store_settings)) },
                            onClick = { dismiss(); context.startActivity(Intent(context, StoreSettingsActivity::class.java)) }
                        )
                        if (steamEnabled && (steamState.signedIn || steamState.savedAccount)) {
                            DropdownMenuItem(
                                text = { Text(uiStr(R.string.steam_ui_sign_out)) },
                                onClick = { dismiss(); performSteamSignOut() }
                            )
                        }
                    }
                    UnifiedStoreKind.ITCH -> {
                        DropdownMenuItem(
                            text = { Text(uiStr(R.string.gog_store_settings)) },
                            onClick = { dismiss(); context.startActivity(Intent(context, StoreSettingsScreen::class.java).putExtra("store", LudashiStore.ITCH.id)) }
                        )
                        DropdownMenuItem(
                            text = { Text(uiStr(R.string.store_sign_in, LudashiStore.ITCH.title)) },
                            enabled = !itchState.busy && !itchState.loading,
                            onClick = { dismiss(); itchLogin.launch(Intent(context, StoreLoginActivity::class.java).putExtra("store", LudashiStore.ITCH.id)) }
                        )
                        if (itchState.signedIn) {
                            DropdownMenuItem(
                                text = { Text(uiStr(R.string.store_sign_out, LudashiStore.ITCH.title)) },
                                enabled = !itchState.busy && !itchState.loading,
                                onClick = { dismiss(); StoreSessions.signOut(context.applicationContext, LudashiStore.ITCH) }
                            )
                        }
                    }
                    UnifiedStoreKind.GOG -> {
                        DropdownMenuItem(
                            text = { Text(uiStr(R.string.gog_store_settings)) },
                            onClick = { dismiss(); context.startActivity(Intent(context, GogSettingsActivity::class.java)) }
                        )
                        DropdownMenuItem(
                            text = { Text(uiStr(if (gogState.signedIn) R.string.gog_sign_out else R.string.gog_sign_in)) },
                            enabled = !gogState.busy && !gogState.loading,
                            onClick = {
                                dismiss()
                                if (gogState.signedIn) GogLibrary.signOut(context.applicationContext)
                                else gogLogin.launch(Intent(context, GogLoginActivity::class.java))
                            }
                        )
                    }
                    UnifiedStoreKind.EPIC -> {
                        DropdownMenuItem(
                            text = { Text(uiStr(R.string.gog_store_settings)) },
                            onClick = { dismiss(); context.startActivity(Intent(context, StoreSettingsScreen::class.java).putExtra("store", LudashiStore.EPIC.id)) }
                        )
                        DropdownMenuItem(
                            text = { Text(uiStr(R.string.store_sign_in, LudashiStore.EPIC.title)) },
                            enabled = !epicState.busy && !epicState.loading,
                            onClick = { dismiss(); epicLogin.launch(Intent(context, StoreLoginActivity::class.java).putExtra("store", LudashiStore.EPIC.id)) }
                        )
                        if (epicState.signedIn) {
                            DropdownMenuItem(
                                text = { Text(uiStr(R.string.store_sign_out, LudashiStore.EPIC.title)) },
                                enabled = !epicState.busy && !epicState.loading,
                                onClick = { dismiss(); StoreSessions.signOut(context.applicationContext, LudashiStore.EPIC) }
                            )
                        }
                    }
                }
            }
        )
    }

    val hubBody: @Composable (Modifier) -> Unit = { bodyModifier ->
        Box(bodyModifier.fillMaxWidth()) {
            when (activeStore) {
                UnifiedStoreKind.STEAM -> SteamHubContent(
                    state = steamState,
                    tab = steamTab,
                    query = query,
                    onToggleSearch = { searchOpen = !searchOpen; if (!searchOpen) query = "" },
                    bigPictureOrGrid = bigPictureOrGrid,
                    onOpenManage = { showManageSheet = true },
                    openGame = onOpenSteamGame,
                    sectionPills = if (inLandscapeBigPicture) sectionPillsBar else null
                )
                UnifiedStoreKind.ITCH -> ItchHubContent(
                    tab = itchTab,
                    query = query,
                    onToggleSearch = { searchOpen = !searchOpen; if (!searchOpen) query = "" },
                    bigPictureOrGrid = bigPictureOrGrid,
                    sectionPills = if (inLandscapeBigPicture) sectionPillsBar else null
                )
                UnifiedStoreKind.GOG -> GogHubContent(
                    tab = gogTab,
                    query = query,
                    onToggleSearch = { searchOpen = !searchOpen; if (!searchOpen) query = "" },
                    bigPictureOrGrid = bigPictureOrGrid,
                    sectionPills = if (inLandscapeBigPicture) sectionPillsBar else null
                )
                UnifiedStoreKind.EPIC -> EpicHubContent(
                    tab = epicTab,
                    query = query,
                    onToggleSearch = { searchOpen = !searchOpen; if (!searchOpen) query = "" },
                    bigPictureOrGrid = bigPictureOrGrid,
                    sectionPills = if (inLandscapeBigPicture) sectionPillsBar else null
                )
            }
        }
    }

    if (inLandscapeBigPicture) {
        Box(
            Modifier
                .fillMaxSize()
                .storeBackground()
                .imePadding()
        ) {
            CompositionLocalProvider(LocalStoreSearchOpen provides searchOpen) {
                hubBody(Modifier.fillMaxSize())
            }
            topChrome(true, Modifier.align(Alignment.TopCenter).zIndex(10f))
        }
    } else {
        Column(
            Modifier
                .fillMaxSize()
                .storeBackground()
                .imePadding()
        ) {
            topChrome(false, Modifier)
            if (landscape) {
                sectionPillsBar()
            }
            hubBody(Modifier.weight(1f))
        }
    }

    if (showManageSheet) {
        ModalBottomSheet(
            onDismissRequest = { showManageSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            SteamDialogFullscreen()
            ManageIntegrationsSheetContent(
                onDismiss = { showManageSheet = false },
                onSelectStore = { activeStoreName = it.name; showManageSheet = false }
            )
        }
    }
}

@Composable
private fun ManageIntegrationsSheetContent(
    onDismiss: () -> Unit,
    onSelectStore: (UnifiedStoreKind) -> Unit
) {
    val context = LocalContext.current
    var error by remember { mutableStateOf("") }
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 20.dp, vertical = 10.dp)
            .padding(bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            uiStr(R.string.store_manage_integrations),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)

        // Steam
        val steamEnabled = SteamSettings.enabled(context)
        IntegrationManageRow(
            store = UnifiedStoreKind.STEAM,
            enabled = steamEnabled,
            onToggle = { value ->
                error = runCatching { SteamSettings.setEnabled(context, value) }.exceptionOrNull()?.message.orEmpty()
                if (value) runCatching { context.startForegroundService(Intent(context, SteamService::class.java)) }
            },
            onOpen = { onSelectStore(UnifiedStoreKind.STEAM) },
            onSettings = { onDismiss(); context.startActivity(Intent(context, StoreSettingsActivity::class.java)) }
        )

        // itch.io
        val itchEnabled = LudashiStore.ITCH.enabled(context)
        IntegrationManageRow(
            store = UnifiedStoreKind.ITCH,
            enabled = itchEnabled,
            onToggle = { value -> LudashiStore.ITCH.setEnabled(context, value) },
            onOpen = { onSelectStore(UnifiedStoreKind.ITCH) },
            onSettings = { onDismiss(); context.startActivity(Intent(context, StoreSettingsScreen::class.java).putExtra("store", LudashiStore.ITCH.id)) }
        )

        // GOG
        val gogEnabled = GogSettings.enabled(context)
        IntegrationManageRow(
            store = UnifiedStoreKind.GOG,
            enabled = gogEnabled,
            onToggle = { value ->
                error = runCatching { GogSettings.setEnabled(context, value) }.exceptionOrNull()?.message.orEmpty()
            },
            onOpen = { onSelectStore(UnifiedStoreKind.GOG) },
            onSettings = { onDismiss(); context.startActivity(Intent(context, GogSettingsActivity::class.java)) }
        )

        // Epic Games
        val epicEnabled = LudashiStore.EPIC.enabled(context)
        IntegrationManageRow(
            store = UnifiedStoreKind.EPIC,
            enabled = epicEnabled,
            onToggle = { value -> LudashiStore.EPIC.setEnabled(context, value) },
            onOpen = { onSelectStore(UnifiedStoreKind.EPIC) },
            onSettings = { onDismiss(); context.startActivity(Intent(context, StoreSettingsScreen::class.java).putExtra("store", LudashiStore.EPIC.id)) }
        )
    }
}

@Composable
private fun IntegrationManageRow(
    store: UnifiedStoreKind,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onOpen: () -> Unit,
    onSettings: () -> Unit
) {
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().gamepadFocusRing(14.dp),
        shape = RoundedCornerShape(14.dp),
        color = SteamOsPalette.SurfaceElevated.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                painter = painterResource(store.icon),
                contentDescription = null,
                modifier = Modifier.size(34.dp),
                tint = if (store == UnifiedStoreKind.STEAM) Color.White else Color.Unspecified
            )
            Column(Modifier.weight(1f)) {
                Text(store.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    uiStr(if (enabled) R.string.steam_ui_account_downloads else R.string.gog_integration_disabled),
                    style = MaterialTheme.typography.labelSmall,
                    color = SteamOsPalette.TextSecondary
                )
            }
            Switch(checked = enabled, onCheckedChange = onToggle)
            IconButton(onClick = onSettings, modifier = Modifier.gamepadFocusRing(10.dp)) {
                Icon(Icons.Outlined.Settings, uiStr(R.string.gog_store_settings))
            }
        }
    }
}

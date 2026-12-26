package com.winlator.cmod.ui.settings

import com.winlator.cmod.ui.uiStr
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Color
import android.view.View
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ScreenRotation
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.FileProvider
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.PreferenceManager
import android.widget.Toast
import com.winlator.cmod.core.UpstreamUpdates
import com.winlator.cmod.core.ActionsUpdateService
import com.winlator.cmod.widget.LogView
import kotlinx.coroutines.CancellationException
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.ui.LandscapeMainNavigation
import com.winlator.cmod.ui.theme.WinZTheme
import com.winlator.cmod.ui.theme.WinlatorThemePreferenceCard
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Immutable
data class SettingChoice(val id: String, val name: String)

@Immutable
data class SettingsModel(
    val box64Presets: List<SettingChoice>,
    val selectedBox64Preset: String,
    val fexPresets: List<SettingChoice>,
    val selectedFexPreset: String,
    val soundFonts: List<SettingChoice>,
    val winlatorPath: String,
    val shortcutPath: String,
    val cursorSpeedPercent: Int,
    val cursorLock: Boolean,
    val xInput: Boolean,
    val useDri3: Boolean,
    val useXr: Boolean,
    val xrSupported: Boolean,
    val highRefreshRate: Boolean,
    val fileProvider: Boolean,
    val openInBrowser: Boolean,
    val shareClipboard: Boolean,
    val pauseWine: Boolean,
    val removeLoadingBar: Boolean,
    val gameSavesAllShortcuts: Boolean,
    val autoDownloadGameArtwork: Boolean,
    val wineDebug: Boolean,
    val wineDebugChannels: String,
    val winlatorLogs: Boolean,
    val box64Logs: Boolean,
    val contentsUrl: String,
    val wineDebugOptions: List<String>
)

@Stable
interface SettingsCallbacks {
    fun onOpenComponents()
    fun onBox64PresetSelected(id: String)
    fun onFexPresetSelected(id: String)
    fun onInstallSoundFont()
    fun onRemoveSoundFont(name: String)
    fun onChooseWinlatorPath()
    fun onChooseShortcutPath()
    fun onBooleanChanged(key: String, value: Boolean)
    fun onCursorSpeedChanged(percent: Int)
    fun onContentsUrlChanged(value: String)
    fun onWineDebugChannelsChanged(value: String)
    fun onReinstallImageFs()
    fun onPresetAction(kind: String, id: String, action: String)
}

object SettingsComposeHost {
    private class HostState(initial: SettingsModel?) {
        var model by mutableStateOf(initial)
        var loadFailed by mutableStateOf(false)
    }

    @JvmStatic
    fun create(context: Context, model: SettingsModel, callbacks: SettingsCallbacks): ComposeView =
        createHost(context, model, callbacks, Runnable {})

    @JvmStatic
    fun createLoading(context: Context, callbacks: SettingsCallbacks, retry: Runnable): ComposeView =
        createHost(context, null, callbacks, retry)

    @JvmStatic
    fun createWithInitial(context: Context, model: SettingsModel?, callbacks: SettingsCallbacks, retry: Runnable): ComposeView =
        createHost(context, model, callbacks, retry)

    private fun createHost(
        context: Context, model: SettingsModel?, callbacks: SettingsCallbacks, retry: Runnable
    ): ComposeView {
        val state = HostState(model)
        return ComposeView(context).apply {
            tag = state
            setBackgroundColor(Color.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                WinZTheme {
                    SettingsScreen(state.model, callbacks, state.loadFailed) {
                        state.loadFailed = false
                        retry.run()
                    }
                }
            }
        }
    }

    @JvmStatic
    fun update(view: View?, model: SettingsModel) {
        (view?.tag as? HostState)?.let {
            it.model = model
            it.loadFailed = false
        }
    }

    @JvmStatic
    fun showLoadError(view: View?) {
        (view?.tag as? HostState)?.loadFailed = true
    }
}

@Composable
private fun SettingsScreen(
    model: SettingsModel?, callbacks: SettingsCallbacks, loadFailed: Boolean, retry: () -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    val activity = context as? MainActivity
    var updateNotice by remember { mutableStateOf<UpstreamUpdates.AvailableUpdate?>(null) }
    var openedUpdater by remember { mutableStateOf(false) }
    val settingsOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(activity, settingsOwner) {
        val host = activity ?: return@LaunchedEffect
        settingsOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            openedUpdater = false
            kotlinx.coroutines.delay(150)
            if (ActionsUpdateService.state.value.active) return@repeatOnLifecycle
            val development = PreferenceManager.getDefaultSharedPreferences(host)
                .getBoolean("app_update_development", false)
            try {
                val available = UpstreamUpdates.available(host, development)
                val prefs = PreferenceManager.getDefaultSharedPreferences(host)
                if (available != null && !openedUpdater && !host.isFinishing && !host.isDestroyed &&
                    !ActionsUpdateService.state.value.active &&
                    ActionsUpdateService.state.value.update?.key != available.key &&
                    prefs.getString("app_update_notice_key", "") != available.key) {
                    updateNotice = available
                    prefs.edit().putString("app_update_notice_key", available.key).apply()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Settings stays usable offline or when the update endpoint is unavailable.
            }
        }
    }
    updateNotice?.let { available ->
        AlertDialog(
            onDismissRequest = { updateNotice = null },
            icon = { Icon(Icons.Outlined.Download, contentDescription = null) },
            title = { Text("Update available") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(available.title, style = MaterialTheme.typography.titleMedium)
                    Text(available.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (available.downloadSize > 0) Text(UpstreamUpdates.sizeText(available.downloadSize), style = MaterialTheme.typography.titleLarge)
                }
            },
            confirmButton = {
                Button(onClick = {
                    updateNotice = null
                    openedUpdater = true
                    activity?.let { UpstreamUpdates.show(it, onDismiss = {}, initial = available) }
                }) { Text("View update") }
            },
            dismissButton = { TextButton(onClick = { updateNotice = null }) { Text("Later") } }
        )
    }
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.data?.getStringExtra("storage_action") == "containers") activity?.navigateToMainDestination(R.id.main_menu_containers)
    }

    DisposableEffect(activity, landscape) {
        if (landscape) {
            activity?.setBottomNavigationVisible(false)
            activity?.setMainToolbarVisible(false)
        }
        onDispose {
            if (landscape) {
                activity?.setBottomNavigationVisible(true)
                activity?.setMainToolbarVisible(true)
            }
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (landscape) LandscapeMainNavigation(activity, R.id.main_menu_settings, uiStr(R.string.settings))
        if (model == null) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                if (loadFailed) {
                    TextButton(onClick = retry) { Text(stringResource(R.string.steam_cloud_retry)) }
                } else {
                    // Avoid flashing a progress indicator for fast reads.
                    var showProgress by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        kotlinx.coroutines.delay(180)
                        showProgress = true
                    }
                    if (showProgress) CircularProgressIndicator(Modifier.size(24.dp))
                }
            }
            return@Column
        }
        val cache = activity?.navigationCache
        val scroll = rememberLazyListState(cache?.settingsIndex ?: 0, cache?.settingsOffset ?: 0)
        LaunchedEffect(scroll, cache) {
            snapshotFlow { scroll.firstVisibleItemIndex to scroll.firstVisibleItemScrollOffset }
                .collect { (index, offset) ->
                    cache?.settingsIndex = index
                    cache?.settingsOffset = offset
                }
        }
        DisposableEffect(scroll, cache) {
            onDispose {
                cache?.settingsIndex = scroll.firstVisibleItemIndex
                cache?.settingsOffset = scroll.firstVisibleItemScrollOffset
            }
        }
        LazyColumn(
            state = scroll,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            item("appearance-title") { SectionTitle(uiStr(R.string.ui_appearance)) }
            item("appearance-group") {
                GroupCard {
                    com.winlator.cmod.ui.theme.WinlatorThemePreferenceRow()
                    GroupDivider()
                    AppLanguagePreference()
                    GroupDivider()
                    ScreenOrientationPreference(activity)
                    GroupDivider()
                    ToggleRow(
                        title = uiStr(R.string.ui_immersive_menus),
                        checked = com.winlator.cmod.ui.theme.MenuImmersivePrefs.rememberEnabled(),
                        icon = Icons.Outlined.Fullscreen
                    ) { enabled ->
                        com.winlator.cmod.ui.theme.MenuImmersivePrefs.setEnabled(context, enabled)
                        callbacks.onBooleanChanged(com.winlator.cmod.ui.theme.MenuImmersivePrefs.PREF_KEY, enabled)
                    }
                }
            }

            item("environment-title") { SectionTitle(uiStr(R.string.ui_environments)) }
            item("environment-navigation") {
                GroupCard {
                    NavigationRow(Icons.Outlined.Apps, uiStr(R.string.ui_components), null, callbacks::onOpenComponents)
                    GroupDivider()
                    NavigationRow(Icons.Outlined.FolderOpen, uiStr(R.string.ui_file_manager), null) {
                        activity?.navigateToMainDestination(R.id.main_menu_file_manager)
                    }
                    GroupDivider()
                    NavigationRow(Icons.Outlined.Memory, uiStr(R.string.ui_labs), null) {
                        context.startActivity(Intent(context, WinlatorLabsActivity::class.java))
                    }
                }
            }
            item("presets-title") { SectionTitle(uiStr(R.string.ui_presets)) }
            item("presets") {
                GroupCard {
                    PresetChoiceRow(
                        icon = Icons.Outlined.Memory,
                        title = stringResource(R.string.box64_preset),
                        choices = model.box64Presets,
                        selectedId = model.selectedBox64Preset,
                        kind = "box64",
                        onSelected = callbacks::onBox64PresetSelected,
                        onAction = callbacks::onPresetAction
                    )
                    GroupDivider()
                    PresetChoiceRow(
                        icon = Icons.Outlined.Speed,
                        title = stringResource(R.string.fexcore_preset),
                        choices = model.fexPresets,
                        selectedId = model.selectedFexPreset,
                        kind = "fexcore",
                        onSelected = callbacks::onFexPresetSelected,
                        onAction = callbacks::onPresetAction
                    )
                }
            }

            item("paths-title") { SectionTitle(uiStr(R.string.ui_path_settings)) }
            item("storage-paths") {
                GroupCard {
                    NavigationRow(Icons.Outlined.Storage, uiStr(R.string.ui_winlator_path), model.winlatorPath, callbacks::onChooseWinlatorPath)
                    GroupDivider()
                    NavigationRow(Icons.Outlined.FolderOpen, uiStr(R.string.ui_shortcut_export_path), model.shortcutPath, callbacks::onChooseShortcutPath)
                    GroupDivider()
                    NavigationRow(Icons.Outlined.Storage, uiStr(R.string.storage_title), null) {
                        storage.launch(Intent(context, com.winlator.cmod.storage.StorageActivity::class.java))
                    }
                }
            }

            item("library-title") { SectionTitle(uiStr(R.string.ui_library)) }
            item("library-artwork") {
                GroupCard {
                    NavigationRow(Icons.Outlined.Storefront, uiStr(R.string.steam_ui_stores), null) {
                        context.startActivity(Intent(context, com.winlator.cmod.steam.StoresActivity::class.java))
                    }
                    GroupDivider()
                    ToggleRow(
                        uiStr(R.string.ui_download_game_artwork_automatically),
                        model.autoDownloadGameArtwork,
                        null
                    ) { callbacks.onBooleanChanged("auto_download_game_artwork", it) }
                    GroupDivider()
                    ToggleRow(
                        uiStr(R.string.ui_game_saves_for_all_shortcuts),
                        model.gameSavesAllShortcuts,
                        null
                    ) { callbacks.onBooleanChanged("game_saves_all_shortcuts", it) }
                    GroupDivider()
                    ToggleRow(uiStr(R.string.ui_animated_artwork), com.winlator.cmod.ui.library.rememberArtworkMotionEnabled()) {
                        callbacks.onBooleanChanged("animated_artwork", it)
                    }
                }
            }

            item("xserver-title") { SectionTitle(stringResource(R.string.xserver)) }
            item("xserver") {
                GroupCard {
                    CursorSpeedRow(model.cursorSpeedPercent, callbacks::onCursorSpeedChanged)
                    GroupDivider()
                    ToggleRow(stringResource(R.string.use_dri3_extension), model.useDri3) { callbacks.onBooleanChanged("use_dri3", it) }
                    if (model.xrSupported) {
                        GroupDivider()
                        ToggleRow(stringResource(R.string.use_xr), model.useXr) { callbacks.onBooleanChanged("use_xr", it) }
                    }
                    GroupDivider()
                    ToggleRow(uiStr(R.string.ui_capture_external_pointer), model.cursorLock) { callbacks.onBooleanChanged("cursor_lock", it) }
                    GroupDivider()
                    ToggleRow(uiStr(R.string.ui_disable_xinput_used_for_exclusive_m_kb_support), model.xInput) { callbacks.onBooleanChanged("xinput_toggle", it) }
                }
            }

            item("logs-title") { SectionTitle(stringResource(R.string.logs)) }
            item("logs") {
                GroupCard {
                    ToggleRow(stringResource(R.string.enable_wine_debug), model.wineDebug) { callbacks.onBooleanChanged("enable_wine_debug", it) }
                    if (model.wineDebug) {
                        GroupDivider()
                        WineDebugChannelsRow(
                            selectedValue = model.wineDebugChannels,
                            options = model.wineDebugOptions,
                            onSave = callbacks::onWineDebugChannelsChanged
                        )
                    }
                    GroupDivider()
                    ToggleRow(stringResource(R.string.enable_winlator_logs), model.winlatorLogs) { callbacks.onBooleanChanged("enable_winlator_logs", it) }
                    GroupDivider()
                    ToggleRow(stringResource(R.string.enable_box64_logs), model.box64Logs) { callbacks.onBooleanChanged("enable_box64_logs", it) }
                    if (model.wineDebug || model.winlatorLogs) {
                        GroupDivider()
                        ShareLogsRow()
                    }
                }
            }

            item("experimental-title") { SectionTitle(stringResource(R.string.experimental)) }
            item("experimental") {
                GroupCard {
                    ToggleRow(stringResource(R.string.enable_file_provider), model.fileProvider) { callbacks.onBooleanChanged("enable_file_provider", it) }
                    GroupDivider()
                    ToggleRow(stringResource(R.string.open_with_android_browser), model.openInBrowser) { callbacks.onBooleanChanged("open_with_android_browser", it) }
                    GroupDivider()
                    ToggleRow(stringResource(R.string.share_android_clipboard), model.shareClipboard) { callbacks.onBooleanChanged("share_android_clipboard", it) }
                    GroupDivider()
                    ToggleRow(stringResource(R.string.pause_resume_wine), model.pauseWine) { callbacks.onBooleanChanged("pause_resume_wine", it) }
                    GroupDivider()
                    ToggleRow(stringResource(R.string.high_refresh_rate), model.highRefreshRate) { callbacks.onBooleanChanged("high_refresh_rate_mode", it) }
                    GroupDivider()
                    ToggleRow(stringResource(R.string.remove_loading_bar_when_booting_games), model.removeLoadingBar) { callbacks.onBooleanChanged("remove_loading_bar_when_booting_games", it) }
                }
            }
            item("contents-url") { EditableValueCard(uiStr(R.string.ui_downloadable_contents_url), model.contentsUrl, callbacks::onContentsUrlChanged) }

            item("imagefs-title") { SectionTitle(stringResource(R.string.imagefs)) }
            item("imagefs") { GroupCard { NavigationRow(Icons.Outlined.Refresh, stringResource(R.string.reinstall_imagefs), null, callbacks::onReinstallImageFs) } }

            item("about-title") { SectionTitle(uiStr(R.string.ui_about)) }
            item("about-group") {
                GroupCard {
                NavigationRow(Icons.Outlined.Refresh, uiStr(R.string.ui_app_updates), uiStr(R.string.ui_check_for_upstream_updates)) {
                    openedUpdater = true
                    updateNotice = null
                    activity?.let { UpstreamUpdates.show(it) }
                }
                    GroupDivider()
                    NavigationRow(Icons.Outlined.Info, uiStr(R.string.about), null) { activity?.showAboutDialog() }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        modifier = Modifier.padding(start = 3.dp, top = 14.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun GroupCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
    ) { Column { content() } }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
}

@Composable
private fun NavigationRow(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = androidx.compose.ui.graphics.Color.Transparent
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallIcon(icon)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (!subtitle.isNullOrBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Icon(Icons.Outlined.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SmallIcon(icon: ImageVector) {
    Surface(Modifier.size(36.dp), shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f)) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, modifier = Modifier.size(21.dp)) }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    checked: Boolean,
    subtitle: String? = null,
    icon: ImageVector? = null,
    onChecked: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(start = if (icon != null) 14.dp else 15.dp, end = 11.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            SmallIcon(icon)
            Spacer(Modifier.width(11.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = if (icon != null) FontWeight.Medium else FontWeight.Normal)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}

@Composable
private fun CursorSpeedRow(value: Int, onChanged: (Int) -> Unit) {
    var draft by remember(value) { mutableFloatStateOf(value.coerceIn(10, 200).toFloat()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(uiStr(R.string.ui_cursor_speed), modifier = Modifier.weight(1f))
            Text("${draft.roundToInt()}%", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = draft,
            onValueChange = { draft = it },
            onValueChangeFinished = { onChanged(draft.roundToInt()) },
            valueRange = 10f..200f
        )
    }
}

@Composable
private fun PresetChoiceRow(
    icon: ImageVector,
    title: String,
    choices: List<SettingChoice>,
    selectedId: String,
    kind: String,
    onSelected: (String) -> Unit,
    onAction: (String, String, String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var actionsOpen by remember { mutableStateOf(false) }
    val selected = choices.firstOrNull { it.id == selectedId } ?: choices.firstOrNull()

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clickable { expanded = !expanded }
                    .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SmallIcon(icon)
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    Text(selected?.name.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Outlined.KeyboardArrowDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Box(
                Modifier
                    .width(1.dp)
                    .heightIn(min = 24.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = .45f))
            )
            Box {
                IconButton(onClick = { actionsOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, uiStr(R.string.ui_preset_actions))
                }
                DropdownMenu(expanded = actionsOpen, onDismissRequest = { actionsOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(uiStr(R.string.ui_create_new)) },
                        leadingIcon = { Icon(Icons.Outlined.Add, null) },
                        onClick = {
                            actionsOpen = false
                            onAction(kind, "", "add")
                        }
                    )
                    if (selectedId.isNotBlank()) {
                        DropdownMenuItem(
                            text = { Text(uiStr(R.string.ui_clone)) },
                            leadingIcon = { Icon(Icons.Outlined.ContentCopy, null) },
                            onClick = {
                                actionsOpen = false
                                onAction(kind, selectedId, "duplicate")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(uiStr(R.string.edit)) },
                            leadingIcon = { Icon(Icons.Outlined.Edit, null) },
                            onClick = {
                                actionsOpen = false
                                onAction(kind, selectedId, "edit")
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(uiStr(R.string.ui_delete)) },
                            leadingIcon = { Icon(Icons.Outlined.DeleteOutline, null) },
                            onClick = {
                                actionsOpen = false
                                onAction(kind, selectedId, "remove")
                            }
                        )
                    }
                }
            }
        }

        if (expanded) {
            HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f))
            choices.forEach { choice ->
                Surface(
                    onClick = {
                        onSelected(choice.id)
                        expanded = false
                    },
                    modifier = Modifier.fillMaxWidth(),
                    color = androidx.compose.ui.graphics.Color.Transparent
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 62.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            choice.name,
                            modifier = Modifier.weight(1f),
                            color = if (choice.id == selectedId) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (choice.id == selectedId) FontWeight.SemiBold else FontWeight.Normal
                        )
                        if (choice.id == selectedId) Text("✓", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun WineDebugChannelsRow(
    selectedValue: String,
    options: List<String>,
    onSave: (String) -> Unit
) {
    var dialogOpen by remember { mutableStateOf(false) }
    val selectedChannels = remember(selectedValue) {
        selectedValue.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }
    val summary = when {
        selectedChannels.isEmpty() -> uiStr(R.string.ui_no_channels_selected)
        selectedChannels.size <= 3 -> selectedChannels.joinToString(", ")
        else -> selectedChannels.take(3).joinToString(", ") + " +${selectedChannels.size - 3}"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { dialogOpen = true }
            .padding(horizontal = 15.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(uiStr(R.string.ui_wine_debug_channels), style = MaterialTheme.typography.bodyLarge)
            Text(
                summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(Icons.Outlined.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (dialogOpen) {
        WineDebugChannelsDialog(
            selectedValue = selectedValue,
            options = options,
            onDismiss = { dialogOpen = false },
            onApply = {
                dialogOpen = false
                onSave(it)
            }
        )
    }
}

@Composable
private fun WineDebugChannelsDialog(
    selectedValue: String,
    options: List<String>,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit
) {
    val selectedAtOpen = remember(selectedValue) {
        selectedValue.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    }
    val allOptions = remember(options, selectedValue) { (selectedAtOpen + options).distinct() }
    var selected by remember(selectedValue) { mutableStateOf(selectedAtOpen.toSet()) }
    var query by remember { mutableStateOf("") }
    val filtered = remember(allOptions, query) {
        if (query.isBlank()) allOptions else allOptions.filter { it.contains(query.trim(), ignoreCase = true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiStr(R.string.ui_wine_debug_channels)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(uiStr(R.string.ui_search_channels)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                    items(filtered, key = { it }) { channel ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selected = selected.toMutableSet().apply {
                                        if (!add(channel)) remove(channel)
                                    }
                                }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = channel in selected,
                                onCheckedChange = { checked ->
                                    selected = selected.toMutableSet().apply {
                                        if (checked) add(channel) else remove(channel)
                                    }
                                }
                            )
                            Text(channel, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(allOptions.filter { it in selected }.joinToString(",")) }) {
                Text(uiStr(R.string.ui_apply))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(uiStr(R.string.cancel)) } }
    )
}

@Composable
private fun SoundFontCard(choices: List<SettingChoice>, onInstall: () -> Unit, onRemove: (String) -> Unit) {
    GroupCard {
        choices.forEachIndexed { index, choice ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.MusicNote, null)
                Spacer(Modifier.width(10.dp))
                Text(choice.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = { onRemove(choice.name) }) { Icon(Icons.Outlined.DeleteOutline, null) }
            }
            if (index != choices.lastIndex) GroupDivider()
        }
        Button(onClick = onInstall, modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Icon(Icons.Outlined.Add, null)
            Spacer(Modifier.width(7.dp))
            Text(uiStr(R.string.ui_install_soundfont))
        }
    }
}

@Composable
private fun EditableValueCard(label: String, initial: String, onSave: (String) -> Unit) {
    GroupCard { EditableInlineValue(label, initial, onSave) }
}

@Composable
private fun EditableInlineValue(label: String, initial: String, onSave: (String) -> Unit) {
    var value by remember(initial) { mutableStateOf(initial) }
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text(label) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Button(onClick = { onSave(value) }, modifier = Modifier.align(Alignment.End)) { Text(uiStr(R.string.save)) }
    }
}

@Composable
private fun ScreenOrientationPreference(activity: MainActivity?) {
    var expanded by remember { mutableStateOf(false) }
    var revision by remember { mutableStateOf(0) }
    val state = remember(activity, revision) {
        Triple(
            activity?.isOrientationLocked ?: false,
            activity?.isVerticalModeEnabled ?: false,
            activity?.isHorizontalModeEnabled ?: false
        )
    }
    val currentLabel = when {
        state.second -> uiStr(R.string.ui_vertical_mode)
        state.third -> uiStr(R.string.ui_horizontal_mode)
        state.first -> uiStr(R.string.ui_lock_screen_orientation)
        else -> uiStr(R.string.auto)
    }
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = true }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SmallIcon(Icons.Outlined.ScreenRotation)
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    uiStr(R.string.orientation),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    currentLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                Icons.Outlined.ChevronRight,
                null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            DropdownMenuItem(
                text = { Text(uiStr(R.string.ui_lock_screen_orientation)) },
                trailingIcon = { Switch(checked = state.first, onCheckedChange = null) },
                onClick = {
                    activity?.toggleOrientationLock()
                    revision++
                    expanded = false
                }
            )
            DropdownMenuItem(
                text = { Text(uiStr(R.string.ui_vertical_mode)) },
                trailingIcon = { Switch(checked = state.second, onCheckedChange = null) },
                onClick = {
                    activity?.toggleVerticalMode()
                    revision++
                    expanded = false
                }
            )
            DropdownMenuItem(
                text = { Text(uiStr(R.string.ui_horizontal_mode)) },
                trailingIcon = { Switch(checked = state.third, onCheckedChange = null) },
                onClick = {
                    activity?.toggleHorizontalMode()
                    revision++
                    expanded = false
                }
            )
        }
    }
}

@Composable
private fun ShareLogsRow() {
    var dialogOpen by remember { mutableStateOf(false) }

    NavigationRow(
        icon = Icons.Outlined.Share,
        title = uiStr(R.string.ui_share_logs),
        subtitle = null,
        onClick = { dialogOpen = true }
    )

    if (dialogOpen) {
        ShareLogsDialog(onDismiss = { dialogOpen = false })
    }
}

@Composable
private fun ShareLogsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val logFiles = remember {
        val dir = LogView.getLogsDir(context)
        dir.listFiles { file -> file.isFile }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
    }
    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiStr(R.string.ui_share_logs)) },
        text = {
            if (logFiles.isEmpty()) {
                Text(
                    text = uiStr(R.string.ui_no_logs_found),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                ) {
                    items(logFiles, key = { it.absolutePath }) { file ->
                        val timestamp = dateFormat.format(Date(file.lastModified()))
                        val size = formatLogSize(file.length())
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    shareLogFile(context, file)
                                }
                                .padding(horizontal = 4.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = file.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$timestamp  •  $size",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Icon(
                                imageVector = Icons.Outlined.Share,
                                contentDescription = uiStr(R.string.ui_share_logs),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        GroupDivider()
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.ok))
            }
        }
    )
}

private fun shareLogFile(context: Context, file: File) {
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.tileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, file.name))
    } catch (_: Exception) {
        Toast.makeText(context, uiStr(R.string.ui_share_log_failed), Toast.LENGTH_SHORT).show()
    }
}

private fun formatLogSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.getDefault(), "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.getDefault(), "%.2f MB", mb)
}



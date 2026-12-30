@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.winlator.cmod.ui.container

import androidx.compose.material3.OutlinedButton
import com.winlator.cmod.ui.settings.EditorCategoryStrip
import com.winlator.cmod.ui.settings.EditorCategory
import com.winlator.cmod.ui.settings.EditorAlertDialog
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyListState
import com.winlator.cmod.ui.settings.EditorOpeningScreen
import com.winlator.cmod.ui.settings.EditorGpuNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import com.winlator.cmod.ui.uiOptionLabel
import com.winlator.cmod.ui.uiStr

import android.content.Context
import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.box64.Box64Preset
import com.winlator.cmod.box64.Box64PresetManager
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.core.OpenGLDriverDefaults
import com.winlator.cmod.core.DefaultVersion
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.GPUInformation
import com.winlator.cmod.core.ImageUtils
import com.winlator.cmod.core.StringUtils
import com.winlator.cmod.core.WineInfo
import com.winlator.cmod.core.WineRegistryEditor
import com.winlator.cmod.core.CursorTintStore
import com.winlator.cmod.core.MsstylesStore
import com.winlator.cmod.core.WineThemeManager
import com.winlator.cmod.fexcore.FEXCorePreset
import com.winlator.cmod.fexcore.FEXCorePresetManager
import com.winlator.cmod.midi.MidiManager
import com.winlator.cmod.ui.settings.CpuSelectorRow
import com.winlator.cmod.ui.shortcut.DriveLettersEditorV2
import com.winlator.cmod.ui.settings.DDrawWrapperChoice
import com.winlator.cmod.ui.settings.DriverOption
import com.winlator.cmod.ui.settings.DxvkAsyncMode
import com.winlator.cmod.ui.settings.EnvironmentVariablesEditor
import com.winlator.cmod.ui.settings.FrameGenerationSettings
import com.winlator.cmod.ui.settings.SettingChoice
import com.winlator.cmod.ui.settings.SettingDriverChoice
import com.winlator.cmod.ui.settings.SettingInstallChoice
import com.winlator.cmod.ui.settings.SettingMappedChoice
import com.winlator.cmod.ui.settings.SettingText
import com.winlator.cmod.ui.settings.SettingToggle
import com.winlator.cmod.ui.settings.SettingWineRuntimeChoice
import com.winlator.cmod.ui.settings.AudioDriverOptions
import com.winlator.cmod.ui.settings.audioOutputKeys
import com.winlator.cmod.ui.settings.SettingsCard
import com.winlator.cmod.ui.settings.SettingsCatalog
import com.winlator.cmod.ui.settings.SettingsDivider
import com.winlator.cmod.ui.settings.WineRuntimeOption
import com.winlator.cmod.ui.settings.cleanContainerEnvironment
import com.winlator.cmod.ui.settings.dxvkAsyncMode
import com.winlator.cmod.ui.settings.envPut
import com.winlator.cmod.ui.settings.envValue
import com.winlator.cmod.ui.settings.fallbackVersionCatalog
import com.winlator.cmod.ui.settings.filterDxvkForVkd3d
import com.winlator.cmod.ui.settings.installAdrenoDriver
import com.winlator.cmod.ui.settings.installRuntimeComponent
import com.winlator.cmod.ui.settings.installWineRuntimeComponent
import com.winlator.cmod.ui.settings.isDxvkCompatibleWithVkd3d
import com.winlator.cmod.ui.settings.isTurnipDriver
import com.winlator.cmod.ui.settings.isVkd3dEnabled
import com.winlator.cmod.ui.settings.loadSettingsCatalog
import com.winlator.cmod.ui.settings.loadWineRuntimeOptions
import com.winlator.cmod.ui.settings.localeDisplayValue
import com.winlator.cmod.ui.settings.normalizeLocaleValue
import com.winlator.cmod.ui.settings.normalizeResolution
import com.winlator.cmod.ui.settings.readConfig
import com.winlator.cmod.ui.settings.withSelectedDriver
import com.winlator.cmod.ui.settings.writeConfig
import com.winlator.cmod.winhandler.WinHandler
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

private val containerComponentRowsV2 = listOf(
    "direct3d" to "Direct3D",
    "directsound" to "DirectSound",
    "directmusic" to "DirectMusic",
    "directshow" to "DirectShow",
    "directplay" to "DirectPlay",
    "xaudio" to "XAudio",
    "vcrun2010" to "Visual C++ 2010"
)

private class ContainerEditorStateV2(
    context: Context,
    manager: ContainerManager,
    val editing: Container?,
    initialArm64: Boolean? = null
) {
    private val preferredDriver by lazy {
        if (GPUInformation.isDriverSupported(DefaultVersion.WRAPPER_ADRENO, context)) {
            DefaultVersion.WRAPPER_ADRENO
        } else DefaultVersion.WRAPPER
    }

    var runtime by mutableStateOf(editing?.wineVersion.orEmpty())
    var name by mutableStateOf(editing?.name ?: "Container-${manager.nextContainerId}")
    var screen by mutableStateOf(editing?.screenSize ?: Container.DEFAULT_SCREEN_SIZE)
    var builtinDecoder by mutableStateOf(editing?.getBuiltinDecoder() ?: "gstreamer")
    var softwareDecoding by mutableStateOf(editing?.getSoftwareDecoding() ?: false)
    var audio by mutableStateOf(editing?.audioDriver ?: Container.DEFAULT_AUDIO_DRIVER)
    val audioOptions = mutableStateMapOf<String, String>().apply {
        for (key in audioOutputKeys) {
            editing?.getExtra(key)?.takeIf { it.isNotEmpty() }?.let { put(key, it) }
        }
    }
    var hudMode by mutableIntStateOf(
        editing?.getExtra("hudMode", if (editing.isShowFPS) "2" else "0")?.toIntOrNull() ?: 0
    )
    var locale by mutableStateOf(
        editing?.getLC_ALL().orEmpty().ifBlank {
            if (editing == null) {
                val system = Locale.getDefault()
                normalizeLocaleValue("${system.language}_${system.country}")
            } else ""
        }
    )
    var soundFont by mutableStateOf(editing?.getMIDISoundFont().orEmpty())
    var fullscreen by mutableStateOf(editing?.isFullscreenStretched ?: false)
    var desktopTheme by mutableStateOf(themeStateOrDefault(context, themeStateFromValue(editing?.desktopTheme)))
    var importedThemes by mutableStateOf(MsstylesStore.list(context))
    private val savedCursorColors = CursorTintStore.get(editing)
    var cursorInside by mutableIntStateOf(savedCursorColors[0])
    var cursorOutline by mutableIntStateOf(savedCursorColors[1])
    var desktopColor by mutableIntStateOf(desktopColorFromValue(editing?.desktopTheme))
    var desktopBackground by mutableStateOf(if (editing?.desktopTheme.orEmpty().contains(",COLOR,", true)) "Solid Color" else "Image")
    var wallpaperStamp by mutableStateOf(
        WineThemeManager.getUserWallpaperFile(context).takeIf { it.isFile }?.lastModified() ?: 0L
    )
    var mouseWarp by mutableStateOf(editing?.getExtra("mouseWarpOverride", "disable") ?: "disable")
    var windowsVersion by mutableStateOf(
        com.winlator.cmod.core.WineWindowsVersion.normalizeContainerVersion(
            editing?.getExtra(com.winlator.cmod.core.WineWindowsVersion.EXTRA_KEY, "")
        )
    )
    var drives by mutableStateOf(editing?.drives ?: Container.DEFAULT_DRIVES)

    var displayServer by mutableStateOf(
        if ((editing?.getExtra("displayServer", "native") ?: "native") == "native") "X++"
        else "X11"
    )
    var renderer by mutableStateOf(
        when {
            editing == null -> "DisplayX"
            editing.getUseDisplayX() -> "DisplayX"
            editing.isRendererNative -> "EGL"
            else -> "Vulkan"
        }
    )
    var rendererPresentMode by mutableStateOf(editing?.rendererPresentMode ?: "fifo")
    var rendererDriver by mutableStateOf(editing?.rendererDriverId ?: "system")
    var filterMode by mutableIntStateOf(editing?.rendererFilterMode ?: 0)
    var surfaceFormat by mutableStateOf(editing?.getSurfaceFormat() ?: if (renderer == "DisplayX") "rgba8" else "bgra8")
    var trueDisplayX by mutableStateOf(editing?.getTrueDisplayX() ?: false)
    var displayXPerformanceMode by mutableStateOf(editing?.getDisplayXPerformanceMode() ?: true)
    var performanceBoost by mutableStateOf(editing?.getPerformanceBoost() ?: true)
    var displayXPresentAtRefreshRate by mutableStateOf(editing?.getDisplayXPresentAtRefreshRate() ?: false)
    var displayXDynamicRange by mutableStateOf(editing?.getDisplayXDynamicRange() ?: "sdr")
    var displayXPresentMode by mutableStateOf(editing?.getDisplayXPresentMode() ?: "auto")
    var displayXPrecisePresentation by mutableStateOf(editing?.getDisplayXPrecisePresentation() ?: false)
    var fpsLimit by mutableStateOf(com.winlator.cmod.widget.FpsLimitSettings.read(editing, null))
    var framePacing by mutableStateOf(com.winlator.cmod.core.VulkanPacer.isEnabled(editing, null))
    var frameGenEngine by mutableStateOf(
        when (editing?.getExtra("frameGenEngine", "zerofg")) {
            "lsfg" -> "lsfg"
            "wfg" -> "wfg"
            else -> "zerofg"
        }
    )
    var frameGenEnabled by mutableStateOf((editing?.getExtra("frameGen", "0") ?: "0") == "1")
    var frameGenMultiplier by mutableIntStateOf(
        (editing?.getExtra("frameGenMultiplier", "2") ?: "2").toIntOrNull()?.coerceIn(2, 4) ?: 2
    )
    var frameGenTargetRate by mutableIntStateOf(
        (editing?.getExtra("frameGenTargetRate", "-1") ?: "-1").toIntOrNull()?.coerceAtLeast(-1) ?: -1
    )
    var frameGenFlowScale by mutableIntStateOf(
        (editing?.getExtra("frameGenFlowScale", "70") ?: "70").toIntOrNull()?.coerceIn(25, 100) ?: 70
    )

    var graphicsDriver by mutableStateOf(
        editing?.graphicsDriver ?: if (OpenGLDriverDefaults.shouldUseFreedreno(context, preferredDriver)) {
            "freedreno"
        } else Container.DEFAULT_GRAPHICS_DRIVER
    )
    var graphicsConfig by mutableStateOf(
        (editing?.graphicsDriverConfig ?: Container.DEFAULT_GRAPHICSDRIVERCONFIG).let { original ->
            if (readConfig(original, "version", ';').isBlank()) writeConfig(original, "version", preferredDriver, ';') else original
        }
    )
    var freedrenoVersion by mutableStateOf(editing?.getExtra("freedrenoVersion", "Bundled") ?: "Bundled")
    var gladioVersion by mutableStateOf(editing?.getExtra("gladioVersion", "Bundled") ?: "Bundled")
    var driverVersion by mutableStateOf(readConfig(graphicsConfig, "version", ';').ifBlank { preferredDriver })
    var blacklistedExtensions by mutableStateOf(readConfig(graphicsConfig, "blacklistedExtensions", ';'))
    var vulkanVersion by mutableStateOf(readConfig(graphicsConfig, "vulkanVersion", ';').ifBlank { "1.3" })
    var gpuName by mutableStateOf(readConfig(graphicsConfig, "gpuName", ';').ifBlank { "Device" })
    var maxMemory by mutableStateOf(readConfig(graphicsConfig, "maxDeviceMemory", ';').ifBlank { "0" })
    var driverPresentMode by mutableStateOf(readConfig(graphicsConfig, "presentMode", ';').ifBlank { "mailbox" })
    var syncFrame by mutableStateOf(readConfig(graphicsConfig, "syncFrame", ';') == "1")
    var disablePresentWait by mutableStateOf(readConfig(graphicsConfig, "disablePresentWait", ';') == "1")
    var resourceType by mutableStateOf(readConfig(graphicsConfig, "resourceType", ';').ifBlank { "auto" })
    var bcn by mutableStateOf(readConfig(graphicsConfig, "bcnEmulation", ';').ifBlank { "auto" })
    var bcnType by mutableStateOf(readConfig(graphicsConfig, "bcnEmulationType", ';').ifBlank { "compute" })
    var bcnCache by mutableStateOf(readConfig(graphicsConfig, "bcnEmulationCache", ';') == "1")

    var wrapper by mutableStateOf(editing?.dxWrapper ?: Container.DEFAULT_DXWRAPPER)
    var wrapperConfig by mutableStateOf(editing?.dxWrapperConfig ?: Container.DEFAULT_DXWRAPPERCONFIG)
    var dxvkVersion by mutableStateOf(readConfig(wrapperConfig, "version", ',').ifBlank { DefaultVersion.DXVK })
    var vkd3dVersion by mutableStateOf(readConfig(wrapperConfig, "vkd3dVersion", ',').ifBlank { DefaultVersion.VKD3D })
    var vkd3dLevel by mutableStateOf(readConfig(wrapperConfig, "vkd3dLevel", ',').ifBlank { "12_1" })
    var frameRate by mutableStateOf(readConfig(wrapperConfig, "framerate", ',').ifBlank { "0" })
    var maxFrameLatency by mutableStateOf(readConfig(wrapperConfig, "maxFrameLatency", ',') == "1")
    var async by mutableStateOf(readConfig(wrapperConfig, "async", ',') == "1")
    var asyncCache by mutableStateOf(readConfig(wrapperConfig, "asyncCache", ',') == "1")
    var ddrawWrapper by mutableStateOf(readConfig(wrapperConfig, "ddrawrapper", ',').ifBlank { "none" })

    var emulator by mutableStateOf(
        when {
            editing == null -> "FEXCore"
            initialArm64 == true -> if (editing.emulator.equals("FEXCore", true)) "FEXCore" else "WOWBox64"
            else -> editing.emulator ?: "Box64"
        }
    )
    var fexVersion by mutableStateOf(editing?.fexCoreVersion ?: DefaultVersion.FEXCORE)
    var boxVersion by mutableStateOf(editing?.box64Version ?: DefaultVersion.BOX64)
    var fexPreset by mutableStateOf(editing?.fexCorePreset ?: FEXCorePreset.INTERMEDIATE)
    var boxPreset by mutableStateOf(editing?.box64Preset ?: Box64Preset.COMPATIBILITY)

    var exclusive by mutableStateOf(editing?.isExclusiveXInput ?: true)
    var forceSsbs by mutableStateOf(editing?.isForceSsbs ?: true)
    var xinput by mutableStateOf(editing?.let { (it.inputType and WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()) != 0 } ?: true)
    var dinput by mutableStateOf(editing?.let { (it.inputType and WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()) != 0 } ?: false)
    var syncCpu by mutableStateOf(editing?.isSyncCpuTopology ?: false)

    private val cpuCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
    val cpu64 = mutableStateListOf<Boolean>().apply {
        val set = editing?.getCPUList(true)?.split(',')?.map(String::trim)?.filter(String::isNotEmpty)?.toSet()
        repeat(cpuCount) { add(set == null || set.isEmpty() || it.toString() in set) }
    }
    val cpu32 = mutableStateListOf<Boolean>().apply {
        val set = editing?.getCPUListWoW64(true)?.split(',')?.map(String::trim)?.filter(String::isNotEmpty)?.toSet()
        repeat(cpuCount) { add(set == null || set.isEmpty() || it.toString() in set) }
    }

    var startup by mutableIntStateOf(editing?.startupSelection?.toInt() ?: Container.STARTUP_SELECTION_ESSENTIAL.toInt())
    var openGlDefaultInitialized by mutableStateOf((editing?.getExtra("openGlDefaultInitialized", "0") ?: "0") == "1")
    private val initialEnvVars = cleanContainerEnvironment(editing?.envVars ?: envPut(Container.DEFAULT_ENV_VARS, "DXVK_HUD", null)).let {
        if (envValue(it, "FD_MESA_DEBUG").isNullOrBlank()) envPut(it, "FD_MESA_DEBUG", "hiprio,sysmem") else it
    }
    var envVars by mutableStateOf(
        OpenGLDriverDefaults.withoutAutomaticMesaOverride(
            initialEnvVars, editing?.getExtra("autoMesaGlVersionOverride", "0") == "1"
        )
    )
    val components = mutableStateMapOf<String, Int>().apply {
        putAll(parseContainerComponentsV2(editing?.winComponents ?: Container.DEFAULT_WINCOMPONENTS))
    }

    fun graphics(key: String, value: String) {
        graphicsConfig = writeConfig(graphicsConfig, key, value, ';')
        if (key == "blacklistedExtensions") blacklistedExtensions = value
    }

    fun selectGraphicsDriver(value: String) {
        graphicsDriver = value
    }

    fun setEnvironment(value: String) {
        envVars = cleanContainerEnvironment(value)
    }

    fun wrapperValue(key: String, value: String) {
        wrapperConfig = writeConfig(wrapperConfig, key, value, ',')
    }

    fun selectDxvkVersion(version: String) {
        dxvkVersion = version
        wrapperValue("version", version)
        when (dxvkAsyncMode(version)) {
            DxvkAsyncMode.NONE -> {
                async = false
                asyncCache = false
                wrapperValue("async", "0")
                wrapperValue("asyncCache", "0")
            }
            DxvkAsyncMode.ASYNC -> {
                async = true
                asyncCache = false
                wrapperValue("async", "1")
                wrapperValue("asyncCache", "0")
            }
            DxvkAsyncMode.GPL_ASYNC -> {
                async = true
                asyncCache = true
                wrapperValue("async", "1")
                wrapperValue("asyncCache", "1")
            }
        }
    }

    fun fingerprint(): String = listOf(
        name, screen, audio, audioOptions.toSortedMap(), builtinDecoder, softwareDecoding, hudMode, locale, soundFont,
        fullscreen, desktopTheme, cursorInside, cursorOutline, desktopColor, desktopBackground, wallpaperStamp, mouseWarp, windowsVersion, drives,
        displayServer, renderer, rendererPresentMode, rendererDriver, filterMode, surfaceFormat, trueDisplayX,
        displayXPerformanceMode, performanceBoost, displayXPresentAtRefreshRate, displayXPresentMode, displayXDynamicRange,
        displayXPrecisePresentation, fpsLimit, framePacing, frameGenEngine, frameGenEnabled, frameGenMultiplier,
        frameGenTargetRate, frameGenFlowScale, graphicsDriver, freedrenoVersion, gladioVersion, graphicsConfig,
        wrapper, wrapperConfig, emulator, fexVersion, boxVersion, fexPreset, boxPreset, exclusive, xinput, dinput,
        forceSsbs, syncCpu, startup, openGlDefaultInitialized, envVars,
        cpu64.joinToString(), cpu32.joinToString(), components.entries.sortedBy { it.key }.joinToString()
    ).joinToString("|")
}

@Composable
internal fun ContainerEditorV2(editId: Int?, onBack: () -> Unit, onCreated: () -> Unit,
                               initialManager: ContainerManager? = null) {
    val context = LocalContext.current
    var attempt by remember(editId) { mutableIntStateOf(0) }
    val loaded by produceState<Result<ContainerEditorLoad>?>(null, editId, attempt) {
        value = null
        value = withContext(Dispatchers.IO) {
            runCatching {
                val manager = initialManager?.takeIf { attempt == 0 && editId != null &&
                    it.getContainerById(editId)?.configFile?.isFile == true } ?: ContainerManager(context)
                val editing = editId?.let { manager.getContainerById(it) ?: error("Container missing") }
                val contents = ContentsManager(context).apply { syncContents() }
                val initialArm64 = editing?.let {
                    runCatching { WineInfo.fromIdentifier(context, contents, it.wineVersion).isArm64EC }.getOrDefault(false)
                }
                val state = ContainerEditorStateV2(context, manager, editing, initialArm64)
                ContainerEditorLoad(manager, contents, editing, state, initialArm64)
            }
        }
    }
    val data = loaded?.getOrNull()
    if (data == null) {
        EditorOpeningScreen(uiStr(if (editId == null) R.string.ui_new_container else R.string.ui_container_settings),
            loaded?.isFailure == true, onBack, { attempt++ })
        return
    }
    ContainerEditorContent(data, onBack, onCreated)
}

private data class ContainerEditorLoad(
    val manager: ContainerManager,
    val contents: ContentsManager,
    val editing: Container?,
    val state: ContainerEditorStateV2,
    val initialArm64: Boolean?
)

@Composable
private fun ContainerEditorContent(data: ContainerEditorLoad, onBack: () -> Unit, onCreated: () -> Unit) {
    val context = LocalContext.current
    val manager = data.manager
    val contents = data.contents
    val editing = data.editing
    val state = data.state
    val scope = rememberCoroutineScope()

    var category by remember { mutableStateOf("General") }
    val categories = listOf("General", "Video", "Compatibility", "Input", "Storage", "Environment", "Advanced")
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    var revision by remember { mutableIntStateOf(0) }
    var installing by remember { mutableStateOf<Set<String>>(emptySet()) }
    var creating by remember { mutableStateOf(false) }

    val runtimeOptions by produceState<List<WineRuntimeOption>>(emptyList(), revision) {
        value = loadWineRuntimeOptions(context, refreshRemote = false)
        value = loadWineRuntimeOptions(context)
    }
    LaunchedEffect(runtimeOptions, editing?.id) {
        if (state.runtime.isBlank()) state.runtime = runtimeOptions.firstOrNull { it.installed }?.id.orEmpty()
    }
    LaunchedEffect(editing?.id, state.driverVersion) {
        if (!state.openGlDefaultInitialized) {
            if (isTurnipDriver(state.driverVersion) && !state.graphicsDriver.equals("gladio", true)) state.selectGraphicsDriver("freedreno")
            state.openGlDefaultInitialized = true
        }
    }

    val selectedRuntimeLabel = runtimeOptions.firstOrNull { it.id == state.runtime }?.label.orEmpty()
    val arm64 = remember(state.runtime, selectedRuntimeLabel, revision) {
        selectedRuntimeLabel.contains("arm64ec", true) || (data.initialArm64 ?: runCatching {
            state.runtime.isNotBlank() && WineInfo.fromIdentifier(context, contents, state.runtime).isArm64EC
        }.getOrDefault(false))
    }

    LaunchedEffect(arm64, editing?.id) {
        if (editing == null) {
            if (arm64) {
                if (state.emulator != "FEXCore" && state.emulator != "WOWBox64") state.emulator = "FEXCore"
                if (state.boxVersion == DefaultVersion.BOX64) state.boxVersion = DefaultVersion.WOWBOX64
            } else {
                state.emulator = "Box64"
                if (state.boxVersion == DefaultVersion.WOWBOX64) state.boxVersion = DefaultVersion.BOX64
            }
        } else if (arm64 && !state.emulator.equals("FEXCore", true)) {
            state.emulator = "WOWBox64"
        }
    }

    val screenEntries = remember { context.resources.getStringArray(R.array.screen_size_entries).toList() }
    val graphicsEntries = remember { context.resources.getStringArray(R.array.graphics_driver_entries).toList() }
    val wrapperEntries = remember { context.resources.getStringArray(R.array.dxwrapper_entries).toList() }
    val audioEntries = remember { context.resources.getStringArray(R.array.audio_driver_entries).toList() }
    val localeEntries = remember { listOf("Default") + context.resources.getStringArray(R.array.some_lc_all).toList() }
    val soundFonts by produceState(listOf("Disabled", MidiManager.DEFAULT_SF2_FILE), revision) {
        value = withContext(Dispatchers.IO) { loadContainerSoundFontsV2(context) }
    }
    val gpuNames by produceState(listOf("Device")) {
        value = withContext(Dispatchers.IO) { EditorGpuNames.load(context) }
    }
    val fexPresets by produceState<Map<String, String>>(emptyMap()) {
        value = withContext(Dispatchers.IO) { FEXCorePresetManager.getPresets(context).associate { it.id to it.name } }
    }
    val boxPresets by produceState<Map<String, String>>(emptyMap()) {
        value = withContext(Dispatchers.IO) { Box64PresetManager.getPresets("box64", context).associate { it.id to it.name } }
    }

    val catalog by produceState<SettingsCatalog?>(null, arm64, revision) {
        val dxvk = state.dxvkVersion
        val vkd3d = state.vkd3dVersion
        val fex = state.fexVersion
        val box = state.boxVersion
        val driver = state.driverVersion
        value = loadSettingsCatalog(context, arm64, dxvk, vkd3d, fex, box, driver, refreshRemote = false)
        value = loadSettingsCatalog(context, arm64, dxvk, vkd3d, fex, box, driver)
    }

    fun installRuntime(type: String, version: String, done: (String) -> Unit) {
        val key = "$type:$version"
        if (key in installing) return
        installing = installing + key
        scope.launch {
            val installed = installRuntimeComponent(context, type, version)
            installing = installing - key
            if (installed == null) Toast.makeText(context, uiStr(R.string.ui_unable_to_install_1_s, version), Toast.LENGTH_SHORT).show()
            else {
                done(installed)
                revision++
            }
        }
    }

    fun installWine(option: WineRuntimeOption) {
        val key = "wine:${option.id}"
        if (key in installing) return
        installing = installing + key
        scope.launch {
            val installedId = installWineRuntimeComponent(context, option)
            installing = installing - key
            if (installedId == null) Toast.makeText(context, uiStr(R.string.ui_unable_to_install_1_s, option.label), Toast.LENGTH_LONG).show()
            else {
                state.runtime = installedId
                withContext(Dispatchers.IO) { contents.syncContents() }
                revision++
            }
        }
    }

    fun installDriver(option: DriverOption) {
        val key = "driver:${option.remoteUrl ?: option.id}"
        if (key in installing) return
        installing = installing + key
        scope.launch {
            val installed = installAdrenoDriver(context, option)
            installing = installing - key
            if (installed == null) Toast.makeText(context, uiStr(R.string.ui_unable_to_install_1_s, option.label), Toast.LENGTH_SHORT).show()
            else {
                state.driverVersion = installed
                state.graphics("version", installed)
                revision++
            }
        }
    }

    fun applyMouseWarp(container: Container) {
        runCatching {
            WineRegistryEditor(File(container.rootDir, ".wine/user.reg")).use { registry ->
                registry.setStringValue("Software\\Wine\\DirectInput", "MouseWarpOverride", state.mouseWarp)
            }
        }
    }

    var savedMouseWarp by remember(editing) {
        mutableStateOf(editing?.takeIf {
            state.openGlDefaultInitialized && it.getExtra("autoMesaGlVersionOverride", "0") != "1"
        }?.getExtra("mouseWarpOverride", "disable"))
    }

    val gameDefaultsPreserved = remember(editing?.id) { booleanArrayOf(false) }
    fun saveExisting(container: Container) {
        if (!gameDefaultsPreserved[0]) {
            com.winlator.cmod.container.Shortcut.preserveContainerGameSettings(container)
            gameDefaultsPreserved[0] = true
        }
        container.setName(state.name.trim().ifBlank { container.name })
        container.setScreenSize(normalizeResolution(state.screen))
        container.setEnvVars(cleanContainerEnvironment(state.envVars))
        container.setDrives(state.drives)
        container.setCPUList(state.cpu64.indices.filter { state.cpu64[it] }.joinToString(","))
        container.setCPUListWoW64(state.cpu32.indices.filter { state.cpu32[it] }.joinToString(","))
        container.setSyncCpuTopology(state.syncCpu)
        container.putExtra("freedrenoVersion", state.freedrenoVersion)
        container.putExtra("gladioVersion", state.gladioVersion)
        container.setGraphicsDriver(state.graphicsDriver)
        container.setGraphicsDriverConfig(state.graphicsConfig)
        container.putExtra("displayServer", if (state.displayServer == "X++") "native" else "java")
        container.setRendererNative(state.renderer == "EGL")
        container.setRendererPresentMode(state.rendererPresentMode)
        container.setRendererDriverId(state.rendererDriver)
        container.setRendererFilterMode(state.filterMode)
        container.setUseDisplayX(state.renderer == "DisplayX")
        container.setSurfaceFormat(state.surfaceFormat)
        container.setTrueDisplayX(state.trueDisplayX)
        container.setDisplayXPerformanceMode(state.displayXPerformanceMode)
        container.setPerformanceBoost(state.performanceBoost)
        container.setDisplayXPresentAtRefreshRate(state.displayXPresentAtRefreshRate)
        container.setDisplayXDynamicRange(state.displayXDynamicRange)
        container.setDisplayXPresentMode(state.displayXPresentMode)
        container.setDisplayXPrecisePresentation(state.displayXPrecisePresentation)
        container.putExtra("nativeFpsLimit", state.fpsLimit.toString())
        container.putExtra("nativeFpsLimiterEnabled", if (state.fpsLimit > 0) "1" else "0")
        container.putExtra(com.winlator.cmod.core.VulkanPacer.EXTRA_ENABLED, if (state.fpsLimit > 0 && state.framePacing) "1" else "0")
        container.putExtra("frameGenEngine", state.frameGenEngine)
        container.putExtra("frameGen", if (state.frameGenEnabled) "1" else "0")
        container.putExtra("frameGenMultiplier", state.frameGenMultiplier.toString())
        container.putExtra("frameGenTargetRate", state.frameGenTargetRate.toString())
        container.putExtra("frameGenFlowScale", state.frameGenFlowScale.toString())
        container.setDXWrapper(state.wrapper)
        container.setDXWrapperConfig(state.wrapperConfig)
        container.setBuiltinDecoder(state.builtinDecoder)
        container.setSoftwareDecoding(state.softwareDecoding)
        container.setAudioDriver(state.audio)
        for (key in audioOutputKeys) {
            container.putExtra(key, state.audioOptions[key])
        }
        container.setEmulator(if (arm64) if (state.emulator == "FEXCore") "FEXCore" else "Box64" else "Box64")
        container.setWinComponents(serializeContainerComponentsV2(state.components))
        container.setShowFPS(state.hudMode != 0)
        container.setFullscreenStretched(state.fullscreen)
        container.setExclusiveXInput(state.exclusive)
        container.setForceSsbs(state.forceSsbs)
        var inputType = 0
        if (state.xinput) inputType = inputType or WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()
        if (state.dinput) inputType = inputType or WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()
        container.setInputType(inputType)
        container.setStartupSelection(state.startup.toByte())
        container.setBox64Version(state.boxVersion)
        container.setBox64Preset(state.boxPreset)
        container.setFEXCoreVersion(state.fexVersion)
        container.setFEXCorePreset(state.fexPreset)
        container.setDesktopTheme(containerDesktopThemeValueV2(state.desktopTheme, state.desktopBackground, state.wallpaperStamp, state.desktopColor))
        CursorTintStore.set(container, state.cursorInside, state.cursorOutline)
        container.setMidiSoundFont(state.soundFont)
        container.setLC_ALL(state.locale)
        container.putExtra("hudMode", state.hudMode.toString())
        container.putExtra("mouseWarpOverride", state.mouseWarp)
        val previousWinVer = container.getExtra(com.winlator.cmod.core.WineWindowsVersion.EXTRA_KEY, "")
        container.putExtra(com.winlator.cmod.core.WineWindowsVersion.EXTRA_KEY, state.windowsVersion)
        container.putExtra("openGlDefaultInitialized", if (state.openGlDefaultInitialized) "1" else "0")
        container.putExtra("autoMesaGlVersionOverride", "0")
        container.saveData()
        if (savedMouseWarp != state.mouseWarp) {
            applyMouseWarp(container)
            savedMouseWarp = state.mouseWarp
        }
        if (previousWinVer != state.windowsVersion) {
            runCatching {
                com.winlator.cmod.core.WineWindowsVersion.applyToContainer(
                    File(container.rootDir, ".wine"), state.windowsVersion
                )
            }
        }
    }

    // Keep migration writes, but do not serialize every setting merely for opening an
    // already initialized editor. A final synchronous flush protects immediate Back.
    val initialSaveRequired = remember(editing) {
        editing != null && (!state.openGlDefaultInitialized ||
            editing.getExtra("autoMesaGlVersionOverride", "0") == "1")
    }
    val lastSaved = remember(editing) {
        mutableStateOf(if (initialSaveRequired) null else state.fingerprint())
    }
    fun flushExisting() {
        if (editing == null || !state.openGlDefaultInitialized) return
        val current = state.fingerprint()
        if (current != lastSaved.value) {
            runCatching { saveExisting(editing) }.onSuccess { lastSaved.value = current }
        }
    }
    val latestFlush by rememberUpdatedState { flushExisting() }
    val fingerprint = state.fingerprint()
    LaunchedEffect(editing?.id, fingerprint, arm64) { flushExisting() }
    DisposableEffect(editing) { onDispose { latestFlush() } }

    fun createContainer() {
        if (creating || state.runtime.isBlank()) return
        val wineInfo = WineInfo.fromIdentifier(context, contents, state.runtime)
        if (wineInfo.path.isNullOrBlank()) {
            Toast.makeText(context, uiStr(R.string.ui_selected_wine_proton_is_not_installed), Toast.LENGTH_LONG).show()
            return
        }
        creating = true
        try {
            val data = JSONObject().apply {
                put("name", state.name.trim().ifBlank { "Container-${manager.nextContainerId}" })
                put("screenSize", normalizeResolution(state.screen))
                put("envVars", cleanContainerEnvironment(state.envVars))
                put("cpuList", state.cpu64.indices.filter { state.cpu64[it] }.joinToString(","))
                put("cpuListWoW64", state.cpu32.indices.filter { state.cpu32[it] }.joinToString(","))
                if (state.syncCpu) put("syncCpuTopology", true)
                put("graphicsDriver", state.graphicsDriver)
                put("graphicsDriverConfig", state.graphicsConfig)
                put("rendererNative", state.renderer == "EGL")
                put("rendererPresentMode", state.rendererPresentMode)
                if (state.rendererDriver.isNotBlank()) put("rendererDriverId", state.rendererDriver)
                if (state.filterMode != 0) put("rendererFilterMode", state.filterMode)
                put("dxwrapper", state.wrapper)
                put("dxwrapperConfig", state.wrapperConfig)
                put("audioDriver", state.audio)
                put("emulator", if (arm64) if (state.emulator == "FEXCore") "FEXCore" else "Box64" else "Box64")
                put("wincomponents", serializeContainerComponentsV2(state.components))
                put("drives", state.drives)
                put("showFPS", state.hudMode != 0)
                put("fullscreenStretched", state.fullscreen)
                put("exclusiveXInput", state.exclusive)
                put("forceSsbs", state.forceSsbs)
                var inputType = 0
                if (state.xinput) inputType = inputType or WinHandler.FLAG_INPUT_TYPE_XINPUT.toInt()
                if (state.dinput) inputType = inputType or WinHandler.FLAG_INPUT_TYPE_DINPUT.toInt()
                put("inputType", inputType)
                put("startupSelection", state.startup)
                put("box64Version", state.boxVersion)
                put("box64Preset", state.boxPreset)
                put("fexcoreVersion", state.fexVersion)
                put("fexcorePreset", state.fexPreset)
                put("desktopTheme", containerDesktopThemeValueV2(state.desktopTheme, state.desktopBackground, state.wallpaperStamp, state.desktopColor))
                put("wineVersion", state.runtime)
                put("midiSoundFont", state.soundFont)
                put("lc_all", state.locale)
                put("extraData", JSONObject(state.audioOptions.toMap()).put("freedrenoVersion", state.freedrenoVersion).put("gladioVersion", state.gladioVersion)
                    .put("builtinDecoder", state.builtinDecoder)
                    .put("softwareDecoding", if (state.softwareDecoding) "1" else "0")
                    .put("hudMode", state.hudMode.toString())
                    .put("mouseWarpOverride", state.mouseWarp)
                    .put(com.winlator.cmod.core.WineWindowsVersion.EXTRA_KEY, state.windowsVersion)
                    .apply {
                        if (state.cursorInside != CursorTintStore.DEFAULT_INSIDE || state.cursorOutline != CursorTintStore.DEFAULT_OUTLINE)
                            put("cursorColors", "${state.cursorInside and 0xffffff},${state.cursorOutline and 0xffffff}")
                    }
                    .put("displayServer", if (state.displayServer == "X++") "native" else "java")
                    .put("useDisplayX", if (state.renderer == "DisplayX") "1" else "0")
                    .put("surfaceFormat", state.surfaceFormat)
                    .put("trueDisplayX", if (state.trueDisplayX) "1" else "0")
                    .put("displayXPerformanceMode", if (state.displayXPerformanceMode) "1" else "0")
                    .put(com.winlator.cmod.core.GamePerformanceBooster.EXTRA_ENABLED, if (state.performanceBoost) "1" else "0")
                    .put("displayXPresentAtRefreshRate", if (state.displayXPresentAtRefreshRate) "1" else "0")
                    .put("displayXDynamicRange", state.displayXDynamicRange)
                    .put("displayXPresentMode", state.displayXPresentMode)
                    .put("displayXPrecisePresentation", if (state.displayXPrecisePresentation) "1" else "0")
                    .put("nativeFpsLimit", state.fpsLimit.toString())
                    .put("nativeFpsLimiterEnabled", if (state.fpsLimit > 0) "1" else "0")
                    .put(com.winlator.cmod.core.VulkanPacer.EXTRA_ENABLED, if (state.fpsLimit > 0 && state.framePacing) "1" else "0")
                    .put("frameGenEngine", state.frameGenEngine)
                    .put("frameGen", if (state.frameGenEnabled) "1" else "0")
                    .put("frameGenMultiplier", state.frameGenMultiplier.toString())
                    .put("frameGenTargetRate", state.frameGenTargetRate.toString())
                    .put("frameGenFlowScale", state.frameGenFlowScale.toString())
                    .put("openGlDefaultInitialized", if (state.openGlDefaultInitialized) "1" else "0")
                    .put("autoMesaGlVersionOverride", "0"))
            }
            manager.createContainerAsync(data, contents) { created ->
                creating = false
                if (created == null) Toast.makeText(context, uiStr(R.string.ui_unable_to_create_container), Toast.LENGTH_LONG).show()
                else {
                    applyMouseWarp(created)
                    onCreated()
                }
            }
        } catch (_: Exception) {
            creating = false
            Toast.makeText(context, uiStr(R.string.ui_unable_to_create_container), Toast.LENGTH_LONG).show()
        }
    }

    val runtimeChoices = if (editing == null) runtimeOptions else runtimeOptions.filter { it.id == state.runtime }

    val wallpaperScope = rememberCoroutineScope()
    var importingWallpaper by remember { mutableStateOf(false) }
    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) wallpaperScope.launch {
            importingWallpaper = true
            try {
                val result = withContext(Dispatchers.IO) {
                    runCatching { WineThemeManager.importWallpaper(context, uri) }
                }
                result.onSuccess { stamp ->
                    state.desktopBackground = "Image"
                    state.wallpaperStamp = stamp
                }.onFailure {
                    Toast.makeText(context, uiStr(R.string.ui_unable_to_set_wallpaper_image), Toast.LENGTH_SHORT).show()
                }
            } finally { importingWallpaper = false }
        }
    }

    val pageStates = remember { mutableMapOf<String, LazyListState>() }
    val pageScroll = pageStates.getOrPut(category) { LazyListState() }
    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(if (editing == null) uiStr(R.string.ui_new_container) else state.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = { flushExisting(); onBack() }) { Icon(Icons.Outlined.ArrowBack, null) } }
            )
        },
        bottomBar = {
            if (editing == null) {
                Surface(
                    modifier = Modifier.navigationBarsPadding(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Button(
                        onClick = ::createContainer,
                        enabled = state.runtime.isNotBlank() && !creating,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp).height(50.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(if (creating) uiStr(R.string.ui_creating) else uiStr(R.string.ui_create_container), fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    ) { padding ->
        if (landscape) {
            Row(
                Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    Modifier.width(220.dp).fillMaxHeight(),
                    shape = RoundedCornerShape(15.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            uiStr(R.string.ui_container_settings),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(8.dp)
                        )
                        EditorCategoryStrip(categories.map { EditorCategory(it, uiOptionLabel(it)) }, category, vertical = true, onSelect = { category = it })
                    }
                }
                LazyColumn(
                    Modifier.weight(1f).fillMaxHeight(),
                    state = pageScroll,
                    contentPadding = PaddingValues(bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ContainerCategoryV2(
                        category, state, runtimeChoices, arm64, screenEntries, graphicsEntries,
                        wrapperEntries, audioEntries, localeEntries, soundFonts, gpuNames, fexPresets,
                        boxPresets, catalog, installing, ::installWine, ::installDriver, ::installRuntime,
                        context, importingWallpaper, { wallpaperPicker.launch("image/*") }
                    )
                }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(padding)) {
                EditorCategoryStrip(categories.map { EditorCategory(it, uiOptionLabel(it)) }, category, vertical = false, onSelect = { category = it })
                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 14.dp),
                    state = pageScroll,
                    contentPadding = PaddingValues(bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ContainerCategoryV2(
                        category, state, runtimeChoices, arm64, screenEntries, graphicsEntries,
                        wrapperEntries, audioEntries, localeEntries, soundFonts, gpuNames, fexPresets,
                        boxPresets, catalog, installing, ::installWine, ::installDriver, ::installRuntime,
                        context, importingWallpaper, { wallpaperPicker.launch("image/*") }
                    )
                }
            }
        }
    }
}

@Suppress("LongParameterList")
private fun LazyListScope.ContainerCategoryV2(
    category: String,
    s: ContainerEditorStateV2,
    runtimes: List<WineRuntimeOption>,
    arm64: Boolean,
    screenEntries: List<String>,
    graphicsEntries: List<String>,
    wrapperEntries: List<String>,
    audioEntries: List<String>,
    localeEntries: List<String>,
    soundFonts: List<String>,
    gpuNames: List<String>,
    fexPresets: Map<String, String>,
    boxPresets: Map<String, String>,
    catalog: SettingsCatalog?,
    installing: Set<String>,
    installWine: (WineRuntimeOption) -> Unit,
    installDriver: (DriverOption) -> Unit,
    installRuntime: (String, String, (String) -> Unit) -> Unit,
    context: Context,
    importingWallpaper: Boolean,
    pickWallpaper: () -> Unit
) {
    when (category) {
        "General" -> {
            item(key = "general-0") {
                SettingsCard {
                    SettingText(uiStr(R.string.name), s.name) { s.name = it }
                    SettingsDivider()
                    if (s.editing == null) {
                        SettingWineRuntimeChoice(uiStr(R.string.ui_wine_proton), s.runtime, runtimes, installing, installWine) { s.runtime = it }
                    } else {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp)) {
                            Text(uiStr(R.string.ui_wine_proton), style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(runtimes.firstOrNull { it.id == s.runtime }?.label ?: s.runtime,
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            item(key = "general-1") {
                SettingsCard {
                    AudioDriverOptions(
                        s.audio,
                        audioEntries,
                        value = { s.audioOptions[it].orEmpty() },
                        onDriverChanged = { s.audio = it },
                        onOptionsConfirmed = { s.audioOptions.putAll(it) }
                    )
                    SettingsDivider()
                    val hudEntries = listOf("Off", "Classic", "Modern", "Complete")
                    SettingChoice(uiStr(R.string.ui_winlator_hud), hudEntries.getOrElse(s.hudMode) { "Off" }, hudEntries) {
                        s.hudMode = hudEntries.indexOf(it).coerceAtLeast(0)
                    }
                }
            }
            item(key = "general-2") {
                SettingsCard {
                    SettingToggle(uiStr(R.string.ui_dxvk_hud), !envValue(s.envVars, "DXVK_HUD").isNullOrBlank()) {
                        s.setEnvironment(envPut(s.envVars, "DXVK_HUD", if (it) "fps,devinfo,gpuload,version" else null))
                    }
                }
            }
            item(key = "general-3") {
                SettingsCard {
                    SettingChoice(uiStr(R.string.ui_locale_lc_all), localeDisplayValue(s.locale), localeEntries) {
                        s.locale = normalizeLocaleValue(it)
                    }
                    SettingsDivider()
                    SettingMappedChoice(
                        uiStr(R.string.ui_windows_version),
                        s.windowsVersion,
                        com.winlator.cmod.core.WineWindowsVersion.containerOptions()
                    ) { s.windowsVersion = it }
                    SettingsDivider()
                    SettingChoice(uiStr(R.string.midi_sound_font), s.soundFont.ifBlank { "Disabled" }, soundFonts) {
                        s.soundFont = if (it == "Disabled") "" else it
                    }
                    SettingsDivider()
                    SettingToggle(uiStr(R.string.ui_fullscreen_stretched), s.fullscreen) { s.fullscreen = it }
                }
            }
            item(key = "general-4") {
                SettingsCard {
                    SettingChoice(
                        uiStr(R.string.ui_desktop_theme),
                        themeEntryLabel(s.desktopTheme),
                        themeEntries(s.importedThemes)
                    ) { s.desktopTheme = themeStateFromEntry(it) }
                    ThemeImportRow(
                        selectedState = s.desktopTheme,
                        onImported = {
                            s.importedThemes = MsstylesStore.list(context)
                            s.desktopTheme = WineThemeManager.MSSTYLES_PREFIX + it
                        },
                        onRemoved = {
                            s.importedThemes = MsstylesStore.list(context)
                            s.desktopTheme = "Dark"
                        }
                    )
                    SettingsDivider()
                    CursorColorsEditor(s.cursorInside, s.cursorOutline) { inside, outline ->
                        s.cursorInside = inside
                        s.cursorOutline = outline
                    }
                    SettingsDivider()
                    SettingChoice(uiStr(R.string.ui_desktop_background), s.desktopBackground, listOf("Image", "Solid Color")) { s.desktopBackground = it }
                    if (s.desktopBackground == "Image") {
                        SettingsDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    uiStr(R.string.ui_wallpaper_image),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    if (s.wallpaperStamp > 0L) uiStr(R.string.ui_custom_image) else uiStr(R.string.ui_default_wallpaper),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            TextButton(enabled = !importingWallpaper, onClick = pickWallpaper) {
                                Text(if (s.wallpaperStamp > 0L) uiStr(R.string.ui_change) else uiStr(R.string.ui_choose))
                            }
                        }
                    } else {
                        SettingsDivider()
                        DesktopColorEditor(s.desktopColor) { s.desktopColor = it }
                    }
                    SettingsDivider()
                    SettingChoice(uiStr(R.string.mouse_warp_override), s.mouseWarp, listOf("disable", "enable", "force")) { s.mouseWarp = it }
                }
            }
        }

        "Video" -> {
            item(key = "video-0") {
                SettingsCard {
                    com.winlator.cmod.ui.settings.ResolutionSettingRow(
                        label = uiStr(R.string.screen_size),
                        currentResolution = s.screen,
                        screenEntries = screenEntries
                    ) { chosen ->
                        s.screen = normalizeResolution(chosen)
                    }
                    SettingsDivider()
                    SettingChoice(uiStr(R.string.ui_display_server), s.displayServer,
                        listOf("X11", "X++")) { s.displayServer = it }
                    SettingsDivider()
                    SettingChoice(uiStr(R.string.ui_renderer), s.renderer, listOf("Vulkan", "EGL", "DisplayX")) {
                        s.renderer = it
                        s.surfaceFormat = if (it == "DisplayX") "rgba8" else "bgra8"
                        if (it == "EGL" && s.filterMode == 5) s.filterMode = 0
                    }
                    if (s.displayServer == "X++" && s.renderer == "Vulkan") {
                        SettingsDivider()
                        val scope = rememberCoroutineScope()
                        TextButton(enabled = s.editing != null, onClick = {
                            scope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching { s.editing?.let { com.winlator.cmod.widget.RenderCache.reset(context, it.id, null) } }.isSuccess
                                }
                                Toast.makeText(context, uiStr(if (ok) R.string.xpp_cache_reset_done else R.string.xpp_cache_reset_failed),
                                    Toast.LENGTH_SHORT).show()
                            }
                        }) { Text(uiStr(R.string.render_cache_reset)) }
                    }
                    SettingsDivider()
                    SettingChoice(
                        uiStr(R.string.ui_surface_format),
                        if (s.surfaceFormat == "bgra8") "BGRA" else "RGBA",
                        listOf("RGBA", "BGRA")
                    ) { s.surfaceFormat = if (it == "BGRA") "bgra8" else "rgba8" }
                    if (!(s.renderer == "DisplayX" && s.trueDisplayX) && (s.renderer == "Vulkan" || s.renderer == "DisplayX" || s.displayServer != "X++")) {
                        SettingsDivider()
                        com.winlator.cmod.ui.settings.RendererFpsOptions(
                            limit = s.fpsLimit,
                            onLimit = { s.fpsLimit = it },
                            framePacing = s.framePacing,
                            onFramePacing = if (s.displayServer == "X++") ({ s.framePacing = it }) else null
                        )
                    }
                    if (s.renderer != "DisplayX") {
                        SettingsDivider()
                        SettingToggle(uiStr(R.string.ui_game_performance_mode), s.performanceBoost) {
                            s.performanceBoost = it
                        }
                    }
                    if (s.renderer == "DisplayX") {
                        SettingsDivider()
                        SettingChoice(uiStr(R.string.ui_displayx_backend), if (s.trueDisplayX) "DisplayX+" else "X11", listOf("X11", "DisplayX+")) {
                            s.trueDisplayX = it == "DisplayX+"
                        }
                        SettingsDivider()
                        SettingToggle(uiStr(R.string.ui_performance_mode), s.displayXPerformanceMode) {
                            s.displayXPerformanceMode = it
                        }
                        SettingsDivider()
                        SettingToggle(uiStr(R.string.ui_present_at_refresh_rate), s.displayXPresentAtRefreshRate) {
                            s.displayXPresentAtRefreshRate = it
                        }
                        SettingsDivider()
                        SettingChoice(uiStr(R.string.ui_present_mode), s.displayXPresentMode, listOf("auto", "mailbox", "fifo")) {
                            s.displayXPresentMode = it
                        }
                        if (s.trueDisplayX) {
                            SettingsDivider()
                            SettingChoice(uiStr(R.string.ui_dynamic_range), s.displayXDynamicRange.uppercase(), listOf("SDR", "HDR")) {
                                s.displayXDynamicRange = it.lowercase()
                            }
                        }
                        val dxRendererDrivers = catalog?.rendererDrivers ?: mapOf("system" to "System")
                        SettingsDivider()
                        SettingMappedChoice(uiStr(R.string.ui_renderer_driver), s.rendererDriver, dxRendererDrivers) {
                            s.rendererDriver = it
                        }
                        SettingsDivider()
                        val dxUpscalers = linkedMapOf(
                            "0" to uiStr(R.string.ui_off),
                            "2" to "Snapdragon Super Resolution",
                            "3" to "AMD FidelityFX Super Resolution",
                            "4" to "Lanczos 2 (16-tap)",
                            "6" to "LSR"
                        )
                        val selectedDxUpscaler = s.filterMode.toString().takeIf { dxUpscalers.containsKey(it) } ?: "0"
                        SettingMappedChoice(uiStr(R.string.ui_texture_filter), selectedDxUpscaler, dxUpscalers) {
                            s.filterMode = it.toIntOrNull() ?: 0
                        }
                    } else {
                        if (s.renderer != "EGL") {
                            SettingsDivider()
                            SettingChoice(uiStr(R.string.ui_present_mode), s.rendererPresentMode, listOf("fifo", "mailbox")) {
                                s.rendererPresentMode = it
                            }
                            val rendererDrivers = catalog?.rendererDrivers ?: mapOf("system" to "System")
                            SettingsDivider()
                            SettingMappedChoice(uiStr(R.string.ui_renderer_driver), s.rendererDriver, rendererDrivers) {
                                s.rendererDriver = it
                            }
                        }
                        SettingsDivider()
                        val filters = listOf(
                            "Bilinear",
                            "Nearest neighbor",
                            "Snapdragon Super Resolution",
                            "AMD FidelityFX Super Resolution",
                            "Lanczos 2 (16-tap)",
                            "Color Boost", "LSR"
                        )
                        SettingChoice(uiStr(R.string.ui_texture_filter), filters.getOrElse(s.filterMode) { filters.first() }, filters) {
                            s.filterMode = filters.indexOf(it).coerceAtLeast(0)
                        }
                    }
                }
            }
            if (s.renderer == "Vulkan" || s.renderer == "DisplayX") {
                item(key = "video-1") {
                    FrameGenerationSettings(
                        engine = s.frameGenEngine,
                        onEngineChanged = { s.frameGenEngine = it },
                        enabled = s.frameGenEnabled,
                        multiplier = s.frameGenMultiplier,
                        targetRate = s.frameGenTargetRate,
                        flowScale = s.frameGenFlowScale,
                        onEnabledChanged = { s.frameGenEnabled = it },
                        onMultiplierChanged = { s.frameGenMultiplier = it },
                        onTargetRateChanged = { s.frameGenTargetRate = it },
                        onFlowScaleChanged = { s.frameGenFlowScale = it },
                        isDisplayX = s.renderer == "DisplayX",
                    )
                }
            }
            item(key = "video-2") {
                SettingsCard {
                    SettingChoice(
                        uiStr(R.string.graphics_driver),
                        graphicsEntries.firstOrNull { StringUtils.parseIdentifier(it).equals(s.graphicsDriver, true) } ?: s.graphicsDriver,
                        graphicsEntries
                    ) { s.selectGraphicsDriver(StringUtils.parseIdentifier(it)) }
                    if (s.graphicsDriver.equals("freedreno", true)) {
                        val freedrenoLabels by androidx.compose.runtime.produceState<Map<String, String>>(
                            initialValue = emptyMap(),
                            key1 = s.freedrenoVersion
                        ) {
                            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                com.winlator.cmod.contents.OpenGLDriverManager(context).versionLabels(s.freedrenoVersion)
                            }
                        }
                        SettingsDivider()
                        SettingMappedChoice("Freedreno OpenGL", s.freedrenoVersion, freedrenoLabels) { s.freedrenoVersion = it }
                    }
                    if (s.graphicsDriver.equals("gladio", true)) {
                        val gladioLabels by androidx.compose.runtime.produceState<Map<String, String>>(
                            initialValue = emptyMap(),
                            key1 = s.gladioVersion
                        ) {
                            value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                com.winlator.cmod.contents.GladioPackageManager(context).versionLabels(s.gladioVersion)
                            }
                        }
                        SettingsDivider()
                        SettingMappedChoice("Gladio", s.gladioVersion, gladioLabels) { s.gladioVersion = it }
                    }
                    val driverChoices = (catalog?.drivers ?: emptyList()).withSelectedDriver(s.driverVersion)
                    SettingsDivider()
                    SettingDriverChoice(uiStr(R.string.ui_driver_version), s.driverVersion, driverChoices, installing, installDriver) {
                        s.driverVersion = it
                        s.graphics("version", it)
                    }
                    SettingsDivider()
                    ContainerVulkanExtensionsV2(context, s.driverVersion, s.blacklistedExtensions) {
                        s.graphics("blacklistedExtensions", it)
                    }
                    SettingsDivider()
                    SettingChoice(uiStr(R.string.graphics_driver_vulkan_version), s.vulkanVersion, listOf("1.1", "1.2", "1.3")) {
                        s.vulkanVersion = it; s.graphics("vulkanVersion", it)
                    }
                    SettingsDivider()
                    SettingChoice(uiStr(R.string.gpu_name), s.gpuName, gpuNames) { s.gpuName = it; s.graphics("gpuName", it) }
                    SettingsDivider()
                    SettingChoice(uiStr(R.string.max_device_memory), s.maxMemory, listOf("0", "512", "1024", "2048", "4096", "8192", "12288", "16384")) {
                        s.maxMemory = it; s.graphics("maxDeviceMemory", it)
                    }
                    SettingsDivider()
                    SettingChoice(uiStr(R.string.ui_driver_present_mode), s.driverPresentMode, listOf("mailbox", "fifo", "immediate", "relaxed")) {
                        s.driverPresentMode = it; s.graphics("presentMode", it)
                    }
                    SettingsDivider()
                    SettingToggle(uiStr(R.string.ui_sync_frame), s.syncFrame) { s.syncFrame = it; s.graphics("syncFrame", if (it) "1" else "0") }
                    SettingsDivider()
                    SettingToggle(uiStr(R.string.ui_disable_present_wait), s.disablePresentWait) {
                        s.disablePresentWait = it; s.graphics("disablePresentWait", if (it) "1" else "0")
                    }
                    SettingsDivider()
                    SettingChoice(uiStr(R.string.ui_resource_type), s.resourceType, listOf("auto", "dmabuf", "ahb", "opaque")) {
                        s.resourceType = it; s.graphics("resourceType", it)
                    }
                    SettingsDivider()
                    SettingChoice(uiStr(R.string.ui_bcn_emulation), s.bcn, listOf("none", "partial", "full", "auto")) {
                        s.bcn = it; s.graphics("bcnEmulation", it)
                    }
                    SettingsDivider()
                    SettingChoice(uiStr(R.string.ui_bcn_emulation_type), s.bcnType, listOf("software", "compute")) {
                        s.bcnType = it; s.graphics("bcnEmulationType", it)
                    }
                    SettingsDivider()
                    SettingToggle(uiStr(R.string.ui_bcn_emulation_cache), s.bcnCache) {
                        s.bcnCache = it; s.graphics("bcnEmulationCache", if (it) "1" else "0")
                    }
                }
            }
        }

        "Compatibility" -> {
            item(key = "compatibility-0") {
                SettingsCard {
                    val shownWrapper = wrapperEntries.firstOrNull { StringUtils.parseIdentifier(it).equals(s.wrapper, true) } ?: s.wrapper
                    SettingChoice(uiStr(R.string.dxwrapper), shownWrapper, wrapperEntries) { s.wrapper = StringUtils.parseIdentifier(it) }
                    if (s.wrapper.contains("dxvk", true)) {
                        val baseDxvk = (catalog?.dxvk ?: fallbackVersionCatalog(s.dxvkVersion)).withSelected(s.dxvkVersion)
                        val dxvkCatalog = filterDxvkForVkd3d(baseDxvk, s.vkd3dVersion)
                        val vkd3dCatalog = (catalog?.vkd3d ?: fallbackVersionCatalog(s.vkd3dVersion)).withSelected(s.vkd3dVersion)
                        SettingsDivider()
                        SettingInstallChoice(uiStr(R.string.dxvk_version), s.dxvkVersion, dxvkCatalog, installing, "DXVK", { v ->
                            installRuntime("DXVK", v) { installed -> s.selectDxvkVersion(installed) }
                        }) { s.selectDxvkVersion(it) }
                        SettingsDivider()
                        SettingInstallChoice(uiStr(R.string.vkd3d_version), s.vkd3dVersion, vkd3dCatalog, installing, "VKD3D", { v ->
                            installRuntime("VKD3D", v) { installed ->
                                s.vkd3dVersion = installed
                                s.wrapperValue("vkd3dVersion", installed)
                                if (isVkd3dEnabled(installed) && !isDxvkCompatibleWithVkd3d(s.dxvkVersion)) {
                                    baseDxvk.all.firstOrNull { candidate -> isDxvkCompatibleWithVkd3d(candidate) && candidate in baseDxvk.installed }?.let(s::selectDxvkVersion)
                                }
                            }
                        }) {
                            s.vkd3dVersion = it
                            s.wrapperValue("vkd3dVersion", it)
                            if (isVkd3dEnabled(it) && !isDxvkCompatibleWithVkd3d(s.dxvkVersion)) {
                                baseDxvk.all.firstOrNull { candidate -> isDxvkCompatibleWithVkd3d(candidate) && candidate in baseDxvk.installed }?.let(s::selectDxvkVersion)
                            }
                        }
                        SettingsDivider()
                        SettingChoice(uiStr(R.string.vkd3d_feature_level), s.vkd3dLevel, listOf("12_0", "12_1", "12_2", "11_1", "11_0", "10_1", "10_0", "9_3", "9_2", "9_1")) {
                            s.vkd3dLevel = it; s.wrapperValue("vkd3dLevel", it)
                        }
                        SettingsDivider()
                        SettingText(uiStr(R.string.frame_rate), s.frameRate) {
                            s.frameRate = it.filter(Char::isDigit).take(4); s.wrapperValue("framerate", s.frameRate.ifBlank { "0" })
                        }
                        SettingsDivider()
                        SettingToggle(uiStr(R.string.ui_max_frame_latency), s.maxFrameLatency) {
                            s.maxFrameLatency = it; s.wrapperValue("maxFrameLatency", if (it) "1" else "0")
                        }
                        val asyncMode = dxvkAsyncMode(s.dxvkVersion)
                        if (asyncMode != DxvkAsyncMode.NONE) {
                            SettingsDivider()
                            SettingToggle(uiStr(R.string.ui_async), s.async) { s.async = it; s.wrapperValue("async", if (it) "1" else "0") }
                        }
                        if (asyncMode == DxvkAsyncMode.GPL_ASYNC) {
                            SettingsDivider()
                            SettingToggle(uiStr(R.string.ui_async_cache), s.asyncCache) { s.asyncCache = it; s.wrapperValue("asyncCache", if (it) "1" else "0") }
                        }
                        SettingsDivider()
                        DDrawWrapperChoice(s.ddrawWrapper) {
                            s.ddrawWrapper = it; s.wrapperValue("ddrawrapper", it)
                        }
                    }
                }
            }
            item(key = "compatibility-1") {
                SettingsCard {
                    if (arm64) {
                        val shownEmulator = if (s.emulator.equals("FEXCore", true)) "FEXCore" else "WOWBox64"
                        SettingChoice(uiStr(R.string.ui_32_bit_emulator), shownEmulator, listOf("FEXCore", "WOWBox64")) { s.emulator = it }
                        val fexCatalog = (catalog?.fex ?: fallbackVersionCatalog(s.fexVersion)).withSelected(s.fexVersion)
                        SettingsDivider()
                        SettingInstallChoice(uiStr(R.string.fexcore_version), s.fexVersion, fexCatalog, installing, "FEXCore", { v ->
                            installRuntime("FEXCore", v) { installed -> s.fexVersion = installed }
                        }) { s.fexVersion = it }
                        SettingsDivider()
                        SettingMappedChoice(uiStr(R.string.fexcore_preset), s.fexPreset, fexPresets) { s.fexPreset = it }
                        SettingsDivider()
                        SettingToggle(uiStr(R.string.ui_force_ssbs_cpu_speed_fix), s.forceSsbs) { s.forceSsbs = it }
                    }
                    if (!arm64 || !s.emulator.equals("FEXCore", true)) {
                        val type = if (arm64) "WOWBox64" else "Box64"
                        val versions = ((if (arm64) catalog?.wow else catalog?.box) ?: fallbackVersionCatalog(s.boxVersion)).withSelected(s.boxVersion)
                        if (arm64) SettingsDivider()
                        SettingInstallChoice(uiStr(R.string.ui_1_s_version, type), s.boxVersion, versions, installing, type, { v ->
                            installRuntime(type, v) { installed -> s.boxVersion = installed }
                        }) { s.boxVersion = it }
                        SettingsDivider()
                        SettingMappedChoice(uiStr(R.string.box64_preset), s.boxPreset, boxPresets) { s.boxPreset = it }
                    }
                }
            }
        }

        "Input" -> {
            item(key = "input-0") {
                SettingsCard {
                    SettingToggle(uiStr(R.string.ui_exclusive_input), s.exclusive) { enabled ->
                        s.exclusive = enabled
                        if (!enabled) {
                            s.xinput = true; s.dinput = true
                        } else if (s.xinput && s.dinput) s.dinput = false
                    }
                    SettingsDivider()
                    SettingToggle(uiStr(R.string.ui_enable_xinput), s.xinput, s.exclusive) {
                        s.xinput = it; if (s.exclusive && it && s.dinput) s.dinput = false
                    }
                    SettingsDivider()
                    SettingToggle(uiStr(R.string.ui_enable_dinput), s.dinput, s.exclusive) {
                        s.dinput = it; if (s.exclusive && it && s.xinput) s.xinput = false
                    }
                }
            }
        }

        "Storage" -> {
            item(key = "storage-0") {
                DriveLettersEditorV2(
                    initialDrives = s.drives,
                    subtitle = uiStr(R.string.ui_changes_are_saved_with_this_container)
                ) { s.drives = it }
            }
        }

        "Environment" -> {
            item(key = "environment-0") {
                EnvironmentVariablesEditor(cleanContainerEnvironment(s.envVars), onChanged = { s.setEnvironment(it) })
            }
        }

        else -> {
            item(key = "advanced-0") {
                SettingsCard {
                    val startupEntries = listOf(
                        "Normal (Load all services)",
                        "Essential (Load only essential services)",
                        "Aggressive (Stop services on startup)"
                    )
                    SettingChoice(uiStr(R.string.startup_selection), startupEntries[s.startup.coerceIn(0, 2)], startupEntries) {
                        s.startup = startupEntries.indexOf(it).coerceAtLeast(0)
                    }
                }
            }
            item(key = "advanced-1") {
                SettingsCard {
                    SettingToggle(uiStr(R.string.ui_sync_cpu_topology), s.syncCpu) { s.syncCpu = it }
                    SettingsDivider()
                    CpuSelectorRow(uiStr(R.string.processor_affinity), s.cpu64) { index, checked -> s.cpu64[index] = checked }
                    SettingsDivider()
                    CpuSelectorRow(uiStr(R.string.processor_affinity_32_bit_apps), s.cpu32) { index, checked -> s.cpu32[index] = checked }
                }
            }
            item(key = "advanced-2") {
                com.winlator.cmod.ui.settings.CodecsSettings(s.builtinDecoder, s.softwareDecoding,
                    { s.builtinDecoder = it }, { s.softwareDecoding = it })
            }
            item(key = "advanced-3") {
                SettingsCard { com.winlator.cmod.components.WindowsComponentsEntry(s.editing) }
            }
            item(key = "advanced-4") {
                SettingsCard {
                    containerComponentRowsV2.forEachIndexed { index, (key, label) ->
                        val entries = listOf("Builtin (Wine)", "Native (Windows)")
                        val selected = entries[(s.components[key] ?: 0).coerceIn(0, 1)]
                        SettingChoice(label, selected, entries) { s.components[key] = entries.indexOf(it).coerceAtLeast(0) }
                        if (index != containerComponentRowsV2.lastIndex) SettingsDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun ContainerVulkanExtensionsV2(
    context: Context,
    driver: String,
    blacklisted: String,
    onChanged: (String) -> Unit
) {
    val extensions by produceState<List<String>>(emptyList(), driver) {
        value = emptyList()
        value = withContext(Dispatchers.IO) {
            runCatching { GPUInformation.enumerateExtensions(driver, context).toList().sorted() }.getOrDefault(emptyList())
        }
    }
    if (extensions.isEmpty()) {
        SettingText(uiStr(R.string.ui_disabled_vulkan_extensions), blacklisted, 2) { onChanged(it.replace(" ", "")) }
        return
    }
    val disabled = blacklisted.split(',').map(String::trim).filter(String::isNotBlank).toSet()
    val enabledCount = extensions.count { it !in disabled }
    var open by remember { mutableStateOf(false) }
    Surface(onClick = { open = true }, color = Color.Transparent, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp)) {
            Text(uiStr(R.string.ui_vulkan_extensions), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(uiStr(R.string.ui_1_s_of_2_s_enabled, enabledCount, extensions.size), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
        }
    }
    if (open) {
        val selected = remember(blacklisted, open, extensions) {
            mutableStateListOf<String>().apply { addAll(extensions.filter { it !in disabled }) }
        }
        EditorAlertDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                Button(onClick = {
                    onChanged(extensions.filterNot { it in selected }.joinToString(",")); open = false
                }) { Text(uiStr(R.string.ui_done)) }
            },
            dismissButton = { OutlinedButton(onClick = { open = false }) { Text(uiStr(R.string.cancel)) } },
            title = { Text(uiStr(R.string.ui_vulkan_extensions)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 460.dp)) {
                    items(extensions) { extension ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = extension in selected,
                                onCheckedChange = { checked ->
                                    if (checked) { if (extension !in selected) selected.add(extension) } else selected.remove(extension)
                                }
                            )
                            Text(extension, modifier = Modifier.weight(1f).padding(vertical = 10.dp))
                        }
                    }
                }
            }
        )
    }
}

private fun loadContainerSoundFontsV2(context: Context): List<String> {
    val result = linkedSetOf("Disabled", MidiManager.DEFAULT_SF2_FILE)
    MidiManager.getSoundFontDir(context).listFiles()?.filter(File::isFile)?.sortedBy { it.name.lowercase() }?.forEach { result.add(it.name) }
    return result.toList()
}

private fun parseContainerComponentsV2(raw: String): Map<String, Int> {
    val result = mutableMapOf<String, Int>()
    raw.split(',').forEach { token ->
        val split = token.indexOf('=')
        if (split > 0) result[token.substring(0, split)] = token.substring(split + 1).toIntOrNull()?.coerceIn(0, 1) ?: 0
    }
    containerComponentRowsV2.forEach { (key, _) -> result.putIfAbsent(key, 0) }
    return result
}

private fun serializeContainerComponentsV2(values: Map<String, Int>): String = containerComponentRowsV2.joinToString(",") { (key, _) ->
    "$key=${values[key] ?: 0}"
}

private fun containerDesktopThemeValueV2(theme: String, background: String, wallpaperStamp: Long, color: Int): String {
    val themeId = themeIdFromState(theme)
    val backgroundId = if (background.equals("Solid Color", true)) WineThemeManager.BackgroundType.COLOR else WineThemeManager.BackgroundType.IMAGE
    return if (backgroundId == WineThemeManager.BackgroundType.IMAGE)
        "$themeId,$backgroundId,${desktopColorHex(color)},$wallpaperStamp"
    else
        "$themeId,$backgroundId,${desktopColorHex(color)}"
}

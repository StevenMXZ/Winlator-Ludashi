package com.winlator.cmod.ui

import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.winlator.cmod.R
import com.winlator.cmod.XServerDisplayActivity
import com.winlator.cmod.ui.theme.*
import com.winlator.cmod.widget.SeekBar as LegacySlider
import kotlin.math.roundToInt

// WinLite's unified rail/panel presentation, adapted to Ludashi's existing rendering,
// HUD and input bindings. The native binding tree stays attached but hidden, so backend
// listeners and their autosave/renderer-specific visibility remain authoritative.
// Runtime diagnostics use a bounded background probe; renderer bindings stay authoritative.
class ModernSidebarController internal constructor(internal val activity: XServerDisplayActivity, private val root: ViewGroup) {
    internal var selected by mutableIntStateOf(R.id.LLSubFPS)
    internal var paused by mutableStateOf(false)
    internal var opened by mutableStateOf(false)
    internal val panelRoots = listOf(R.id.LLSubGraphics, R.id.LLSubScreen, R.id.LLSubInput, R.id.LLSubFPS, R.id.LLSubTaskManager)
        .associateWith { activity.findViewById<View>(it) }
    private val panelFields = mutableStateMapOf<Int, List<SidebarFieldState>>()
    internal val taskManagerState = TaskManagerPanelState()
    internal var runtimeRows by mutableStateOf<List<List<String>>>(emptyList())
        private set
    internal var displayMode by mutableIntStateOf(0)
        private set
    internal var softStretchSupported by mutableStateOf(false)
        private set
    internal fun fields(panel: Int): List<SidebarFieldState> = panelFields[panel].orEmpty()

    // Read the binding tree only after a real action, not in the composition.
    // Unchanged rows retain their own state and do not recompose.
    private fun snapshotSelected() {
        val panel = selected
        val source = panelRoots[panel] as? ViewGroup
        if (source != null && panel != R.id.LLSubTaskManager) {
            val section = sections.firstOrNull { it.id == panel } ?: sections[3]
            val headings = listOf(activity.getString(section.label), uiStr(R.string.ui_rendering),
                uiStr(R.string.ui_display_and_effects), uiStr(R.string.sidebar_controls), "HUD")
            val views = mutableListOf<View>()
            collectSidebarFields(source, headings, views)
            val previous = panelFields[panel].orEmpty().associateBy { it.view }
            panelFields[panel] = views.distinct().map { view ->
                val field = previous[view] ?: SidebarFieldState(view)
                field.update(activity)
                field
            }
        }
        if (panel == R.id.LLSubScreen) {
            displayMode = activity.sidebarDisplayMode
            softStretchSupported = activity.isSidebarSoftStretchSupported
        }
        if (panel == R.id.LLSubGraphics) updateRuntimeRows()
    }

    private fun updateRuntimeRows() {
        runtimeRows = activity.sidebarRuntimeStatusRows.map { it.toList() }
    }

    private var refreshPosted = false
    internal fun refresh() {
        if (!opened || refreshPosted) return
        refreshPosted = true
        root.post {
            refreshPosted = false
            if (opened) snapshotSelected()
        }
    }
    fun onRuntimeProbeChanged() {
        if (opened && selected == R.id.LLSubGraphics) updateRuntimeRows()
    }
    internal fun select(panel: Int) {
        selected = panel
        if (panel == -310) {
            activity.closeLegacySidebarPanels()
            activity.cancelSidebarRuntimeStatus()
            return
        }
        if (panel == R.id.LLSubTaskManager) {
            activity.getOrCreateTaskManagerSidebar()?.setComposeState(taskManagerState)
        }
        val button = when (panel) {
            R.id.LLSubGraphics -> R.id.BTItemGraphics
            R.id.LLSubScreen -> R.id.BTItemScreen
            R.id.LLSubInput -> R.id.BTItemInput
            R.id.LLSubTaskManager -> R.id.BTItemTaskManager
            else -> R.id.BTItemFPS
        }
        activity.findViewById<View>(button)?.performClick()
        if (panel == R.id.LLSubFPS) {
            (root.findViewWithTag<View>("complete-options") as? CompleteHudOptions)?.syncLayout()
        }
        if (opened && panel == R.id.LLSubGraphics) activity.requestSidebarRuntimeStatus()
        else activity.cancelSidebarRuntimeStatus()
        if (opened && panel != R.id.LLSubTaskManager) {
            if (panelFields[panel].isNullOrEmpty()) snapshotSelected()
            else refresh()
        }
    }
    fun onRuntimeStatusChanged() { refresh() }
    fun onLocaleChanged() { refresh() }
    private var openingPrepared = false
    fun prepareOpening() {
        if (opened || openingPrepared) return
        openingPrepared = true
        snapshotSelected()
    }
    fun onClosed() {
        opened = false
        openingPrepared = false
        activity.cancelSidebarRuntimeStatus()
    }
    fun onOpened(isPaused: Boolean) { opened = true; paused = isPaused; select(selected) }
    internal fun pause() { activity.findViewById<View>(R.id.BTItemPause)?.performClick(); paused = !paused }
    internal fun exit() { activity.findViewById<View>(R.id.BTItemExit)?.performClick() }
}

object ModernSidebarHost {
    @JvmStatic fun attach(activity: XServerDisplayActivity): ModernSidebarController? {
        val root = activity.findViewById<ViewGroup>(R.id.IngameSidebarRoot) ?: return null
        activity.findViewById<View>(R.id.SidebarScrollView)?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        val controller = ModernSidebarController(activity, root)
        // Hide the complete old presentation, rather than toggling individual descendants.
        // All its IDs/listeners remain available to the Activity and binding helpers.
        for (i in 0 until root.childCount) root.getChildAt(i).visibility = View.GONE
        val host = ComposeView(activity).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { WinZOverlayTheme { Sidebar(controller) } }
        }
        root.addView(host, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return controller
    }
}

private data class Section(val id: Int, val icon: Int, val label: Int)
private val sections = listOf(
    Section(R.id.LLSubGraphics, R.drawable.ic_sidebar_gpu, R.string.ui_rendering),
    Section(R.id.LLSubScreen, R.drawable.ic_sidebar_effects, R.string.ui_screen),
    Section(R.id.LLSubInput, R.drawable.icon_mouse, R.string.ui_input),
    Section(R.id.LLSubFPS, R.drawable.ic_sidebar_performance, R.string.ui_hud),
    Section(R.id.LLSubTaskManager, R.drawable.ic_sidebar_task_manager, R.string.ui_task_manager)
)

private data class RailMetrics(val cell: Dp, val gap: Dp, val pad: Dp)

private fun railMetrics(maxHeight: Dp, cells: Int, bounded: Boolean): RailMetrics {
    val gapWeight = (cells - 2).coerceAtLeast(0) + 2.8f
    fun totalHeight(cell: Float, gap: Float, pad: Float): Float =
        pad * 2f + cells * cell + gapWeight * gap + 1f

    if (!bounded) return RailMetrics(44.dp, 8.dp, 12.dp)
    val avail = (maxHeight.value - 0.5f).coerceAtLeast(60f)
    if (avail >= totalHeight(44f, 8f, 12f)) return RailMetrics(44.dp, 8.dp, 12.dp)

    val gap = (8f - (totalHeight(44f, 8f, 12f) - avail) / gapWeight).coerceIn(4f, 8f)
    if (avail >= totalHeight(44f, gap, 12f)) return RailMetrics(44.dp, gap.dp, 12.dp)

    val pad = (12f - (totalHeight(44f, 4f, 12f) - avail) / 2f).coerceIn(6f, 12f)
    if (avail >= totalHeight(44f, 4f, pad)) return RailMetrics(44.dp, 4.dp, pad.dp)

    val cell = (44f - (totalHeight(44f, 4f, 6f) - avail) / cells.coerceAtLeast(1).toFloat()).coerceIn(34f, 44f)
    if (avail >= totalHeight(cell, 4f, 6f)) return RailMetrics(cell.dp, 4.dp, 6.dp)

    val minTotal = (totalHeight(34f, 4f, 6f) - 1f).coerceAtLeast(1f)
    val scale = ((avail - 1f) / minTotal).coerceIn(0.45f, 1f)
    return RailMetrics((34f * scale).dp, (4f * scale).dp, (6f * scale).dp)
}

@Composable
private fun Sidebar(state: ModernSidebarController) {
    val scheme = MaterialTheme.colorScheme
    val boostedScheme = remember(scheme) {
        scheme.copy(onSurfaceVariant = lerp(scheme.onSurfaceVariant, scheme.onSurface, 0.35f))
    }
    val haptic = LocalHapticFeedback.current
    val activeShortcut = remember(state.activity) { state.activity.shortcut }
    val activeStoreId = remember(activeShortcut) { activeShortcut?.getExtra("ludashiStore").orEmpty() }
    val isEpicSession = remember(activeStoreId, state.activity) {
        activeStoreId == com.winlator.cmod.stores.LudashiStore.EPIC.id &&
            com.winlator.cmod.stores.LudashiStore.EPIC.enabled(state.activity)
    }
    val isSteamSession = remember(activeShortcut, activeStoreId, state.activity) {
        !isEpicSession && activeShortcut?.getExtra("steamAppId")?.isNotBlank() == true &&
            com.winlator.cmod.steam.SteamSocial.enabled(state.activity)
    }
    val showSteamFriends = isEpicSession || isSteamSession
    val navIds = remember(showSteamFriends) {
        if (showSteamFriends) sections.map { it.id } + listOf(-310) else sections.map { it.id }
    }
    val activeIdx = navIds.indexOf(state.selected).coerceAtLeast(0)
    val theme = WinlatorThemeManager.currentTheme()
    val backdropOpacity = when (theme) {
        WinlatorThemeType.BLACK -> 0.76f
        WinlatorThemeType.AMOLED -> 0.84f
        WinlatorThemeType.CUSTOM -> (WinlatorThemeManager.customAppearance().dialogOpacity / 100f).coerceIn(0.68f, 0.96f)
        else -> 0.80f
    }

    MaterialTheme(colorScheme = boostedScheme) {
        CompositionLocalProvider(LocalContentColor provides boostedScheme.onSurface) {
            val cardShape = MaterialTheme.shapes.extraLarge
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(start = 6.dp, top = 10.dp, end = 10.dp, bottom = 10.dp)
                    .shadow(8.dp, cardShape, clip = false)
                    .clip(cardShape)
                    .pointerInput(Unit) {}
                    .background(sidebarPanelColor().copy(alpha = backdropOpacity))
                    .border(BorderStroke(1.dp, hairlineColor()), cardShape)
            ) {
                Row(Modifier.fillMaxSize()) {
                    BoxWithConstraints(
                        Modifier
                            .width(56.dp)
                            .fillMaxHeight()
                            .background(boostedScheme.surface.copy(alpha = 0.40f))
                    ) {
                        val metrics = railMetrics(maxHeight, navIds.size + 2, constraints.hasBoundedHeight)
                        val cellShape = RoundedCornerShape((metrics.cell.value * (14f / 48f)).coerceAtLeast(8f).dp)
                        val iconSize = (metrics.cell.value * 0.5f).coerceIn(18f, 24f).dp
                        val pillOffset by animateDpAsState(
                            targetValue = (metrics.cell + metrics.gap) * activeIdx,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.82f),
                            label = "railPillOffset"
                        )

                        Column(
                            Modifier
                                .fillMaxSize()
                                .padding(vertical = metrics.pad),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                                Box(
                                    Modifier
                                        .offset(y = pillOffset)
                                        .size(metrics.cell)
                                        .clip(cellShape)
                                        .background(sidebarRailHighlightColor())
                                )
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(metrics.gap)
                                ) {
                                    sections.forEach { section ->
                                        val isSelected = state.selected == section.id
                                        RailButton(
                                            selected = isSelected,
                                            cellSize = metrics.cell,
                                            cellShape = cellShape,
                                            click = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                state.select(section.id)
                                            }
                                        ) {
                                            Icon(painterResource(section.icon), stringResource(section.label), Modifier.size(iconSize))
                                        }
                                    }
                                    if (showSteamFriends) {
                                        val isSelected = state.selected == -310
                                        RailButton(
                                            selected = isSelected,
                                            cellSize = metrics.cell,
                                            cellShape = cellShape,
                                            click = {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                state.select(-310)
                                            }
                                        ) {
                                            Icon(Icons.Outlined.People, stringResource(R.string.steam_friends), Modifier.size(iconSize))
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.weight(1f, fill = true))
                            HorizontalDivider(
                                Modifier
                                    .width(metrics.cell)
                                    .padding(vertical = metrics.gap * 1.4f),
                                thickness = 1.dp,
                                color = dividerColor()
                            )

                            val pauseFill by animateColorAsState(
                                if (state.paused) controlAccentColor().copy(alpha = 0.22f) else sidebarCardFillColor(),
                                WinZMotion.standard(150),
                                label = "railPauseFill"
                            )
                            val pauseBorder by animateColorAsState(
                                if (state.paused) controlAccentColor() else hairlineColor(),
                                WinZMotion.standard(150),
                                label = "railPauseBorder"
                            )
                            val pauseTint by animateColorAsState(
                                if (state.paused) controlAccentColor() else boostedScheme.onSurface,
                                WinZMotion.standard(130),
                                label = "railPauseTint"
                            )

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(metrics.gap)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(metrics.cell)
                                        .clip(cellShape)
                                        .background(pauseFill)
                                        .border(BorderStroke(1.dp, pauseBorder), cellShape)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            state.pause()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (state.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                        contentDescription = stringResource(if (state.paused) R.string.ui_resume else R.string.ui_pause),
                                        modifier = Modifier.size(iconSize),
                                        tint = pauseTint
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(metrics.cell)
                                        .clip(cellShape)
                                        .background(destructiveColor().copy(alpha = 0.14f))
                                        .border(BorderStroke(1.dp, destructiveColor().copy(alpha = 0.35f)), cellShape)
                                        .clickable {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            state.exit()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.PowerSettingsNew,
                                        contentDescription = stringResource(R.string.ui_exit),
                                        modifier = Modifier.size(iconSize),
                                        tint = destructiveColor()
                                    )
                                }
                            }
                        }
                    }
                    VerticalDivider(thickness = 1.dp, color = dividerColor())
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        sections.forEach { section ->
                            key(section.id) {
                                SidebarPanelLayer(visible = state.selected == section.id, scrollable = true) {
                                    SidebarPanel(state, section.id)
                                }
                            }
                        }
                        if (showSteamFriends) {
                            key(-310) {
                                SidebarPanelLayer(visible = state.selected == -310, scrollable = false) {
                                    SidebarPanel(state, -310)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SidebarPanelLayer(
    visible: Boolean,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val progress by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = if (visible) 130 else 85, easing = FastOutSlowInEasing),
        label = "panelLayer"
    )
    if (visible || progress > 0.01f) {
        val baseModifier = Modifier
            .fillMaxSize()
            .zIndex(if (visible) 1f else 0f)
            .graphicsLayer {
                alpha = progress
                translationX = -8.dp.toPx() * (1f - progress)
            }
        if (scrollable) {
            Column(
                modifier = baseModifier
                    .verticalScroll(rememberScrollState())
                    .padding(start = 12.dp, end = 14.dp, top = 14.dp, bottom = 14.dp),
                content = content
            )
        } else {
            Column(
                modifier = baseModifier.padding(horizontal = 12.dp, vertical = 12.dp),
                content = content
            )
        }
    }
}

@Composable
private fun SidebarPanel(state: ModernSidebarController, panel: Int) {
    if (panel == -310) {
        if (state.opened) {
            val isEpic = state.activity.shortcut?.getExtra("ludashiStore") == com.winlator.cmod.stores.LudashiStore.EPIC.id
            if (isEpic) com.winlator.cmod.stores.EpicFriendsScreen(embedded = true)
            else com.winlator.cmod.steam.SteamFriendsScreen()
        }
        return
    }
    if (panel == R.id.LLSubTaskManager) {
        val taskCallbacks = remember(state.activity) {
            state.activity.getOrCreateTaskManagerSidebar().also {
                it.setComposeState(state.taskManagerState)
            }.createComposeCallbacks()
        }
        ComposeTaskManagerPanel(state.taskManagerState, taskCallbacks)
        return
    }
    val section = sections.firstOrNull { it.id == panel } ?: sections[3]
    SidebarPanelTitle(stringResource(section.label))
    if (panel == R.id.LLSubGraphics && state.runtimeRows.isNotEmpty()) {
        RuntimeStatusCard(state.runtimeRows)
        SidebarGap()
    }
    if (panel == R.id.LLSubScreen) {
        ScreenSidebarPanel(state)
        return
    }
    val refresh = remember(state) { { state.refresh() } }
    val rawFields = state.fields(panel)
    val entries = remember(rawFields) { buildSidebarEntries(rawFields) }
    val inputState = if (panel == R.id.LLSubInput) state else null
    entries.forEachIndexed { index, entry ->
        if (index > 0) SidebarGap()
        key(entry.key) { SidebarEntry(entry, refresh, inputState) }
    }
    if (panel == R.id.LLSubGraphics && state.activity.isDisplayXEffectComposerActive) {
        if (entries.isNotEmpty()) SidebarGap()
        DisplayXUpscalerCard(state.activity)
    }
}

@Composable
private fun RailButton(
    selected: Boolean,
    cellSize: Dp,
    cellShape: RoundedCornerShape,
    click: () -> Unit,
    icon: @Composable () -> Unit
) {
    val contentColor by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        WinZMotion.standard(130),
        label = "railTint"
    )
    Box(
        modifier = Modifier
            .size(cellSize)
            .clip(cellShape)
            .clickable(onClick = click),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            icon()
        }
    }
}

// Keep the real view inside a disposable host. Restoring the original parent on
// release makes Activity.findViewById and native panel listeners valid after switching.
private class NativeSidebarContainer(private val control: View) : FrameLayout(control.context) {
    private val originalParent = control.parent as? ViewGroup
    private val originalParams = control.layoutParams
    private val marker = originalParent?.let { parent ->
        val index = parent.indexOfChild(control)
        val placeholder = View(control.context).apply { tag = control }
        parent.removeView(control)
        parent.addView(placeholder, index, ViewGroup.LayoutParams(0, 0))
        placeholder
    }

    init {
        control.visibility = View.VISIBLE
        val height = if (control.id == R.id.LLSubTaskManager) LayoutParams.MATCH_PARENT else LayoutParams.WRAP_CONTENT
        addView(control, LayoutParams(LayoutParams.MATCH_PARENT, height))
    }

    fun setActive(active: Boolean) {
        control.importantForAccessibility = if (active) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        (control as? ViewGroup)?.descendantFocusability = if (active) ViewGroup.FOCUS_AFTER_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
        if (!active) control.clearFocus()
    }

    fun restore() {
        removeView(control)
        val parent = originalParent ?: return
        val placeholder = marker ?: return
        val index = parent.indexOfChild(placeholder)
        if (index >= 0) {
            parent.removeView(placeholder)
            parent.addView(control, index, originalParams)
        }
    }
}

@Composable
private fun NativeBlock(view: View, active: Boolean, modifier: Modifier = Modifier.fillMaxWidth()) {
    AndroidView(factory = { NativeSidebarContainer(view) },
        modifier = modifier,
        onReset = null,
        onRelease = { it.restore() },
        update = { it.setActive(active) })
}

private fun labelOf(view: View): String {
    if (view is TextView && view.text.isNotBlank()) return view.text.toString()
    if (view is ViewGroup) for (i in 0 until view.childCount) {
        val text = labelOf(view.getChildAt(i))
        if (text.isNotBlank()) return text
    }
    return view.contentDescription?.toString().orEmpty()
}

// Flatten the legacy bindings at the boundary; Compose only observes the individual
// row snapshots. Backend listeners remain responsible for runtime changes and autosave.
private fun collectSidebarFields(group: ViewGroup, headings: List<String>, result: MutableList<View>) {
    for (i in 0 until group.childCount) {
        val view = group.getChildAt(i)
        if (view.visibility != View.VISIBLE) continue
        if (view is TextView && view.id == View.NO_ID &&
            headings.any { view.text.toString().trim().equals(it, ignoreCase = true) }) continue
        if (view.id == R.id.BTItemToggleFullscreen ||
            view.id == R.id.BTItemSoftStretch ||
            view.id == R.id.BTInputControlsSettings ||
            view.id == R.id.TVReshadeStrengthValue) continue
        when {
            (view.tag == "winz-hud-options-v2" || view.tag == "winz-complete-options") && view is ViewGroup -> result.add(view)
            view.tag is FpsLimiterControl -> result.add(view.tag as FpsLimiterControl)
            view is FpsLimiterControl -> result.add(view)
            view is CompoundButton || view is Spinner || view is LegacySlider ||
                view is android.widget.SeekBar || view.hasOnClickListeners() || view is TextView -> result.add(view)
            view is ViewGroup -> collectSidebarFields(view, headings, result)
        }
    }
}

internal data class SidebarFieldSnapshot(
    val label: String = "",
    val enabled: Boolean = true,
    val checked: Boolean = false,
    val options: List<String> = emptyList(),
    val selected: Int = 0,
    val value: Float = 0f,
    val min: Float = 0f,
    val max: Float = 1f,
    val editEnabled: Boolean = false,
    val hudMetrics: List<Triple<String, Boolean, Boolean>> = emptyList()
)

private fun hudMetrics(group: ViewGroup): List<Triple<String, Boolean, Boolean>> {
    val values = mutableListOf<Triple<String, Boolean, Boolean>>()
    fun visit(view: View) {
        if (view.visibility != View.VISIBLE) return
        if (view is CompoundButton) values.add(Triple(view.text.toString(), view.isChecked, view.isEnabled))
        else if (view is ViewGroup) for (i in 0 until view.childCount) visit(view.getChildAt(i))
    }
    visit(group)
    return values
}

@Stable
internal class SidebarFieldState(val view: View) {
    var snapshot by mutableStateOf(SidebarFieldSnapshot())
        private set

    fun update(activity: XServerDisplayActivity) {
        snapshot = when {
            (view.tag == "winz-hud-options-v2" || view.tag == "winz-complete-options") && view is ViewGroup ->
                SidebarFieldSnapshot(hudMetrics = hudMetrics(view))
            view is CompoundButton -> SidebarFieldSnapshot(view.text.toString(), view.isEnabled, view.isChecked)
            view is Spinner -> {
                val adapter = view.adapter
                SidebarFieldSnapshot(enabled = view.isEnabled,
                    options = if (adapter == null) emptyList() else (0 until adapter.count).map { adapter.getItem(it).toString() },
                    selected = view.selectedItemPosition,
                    editEnabled = view.id == R.id.SPInputControlsProfile &&
                        activity.findViewById<View>(R.id.BTInputControlsSettings)?.isEnabled == true)
            }
            view is LegacySlider -> SidebarFieldSnapshot(enabled = view.isEnabled, value = view.value,
                min = view.minValue, max = view.maxValue)
            view is android.widget.SeekBar -> SidebarFieldSnapshot(enabled = view.isEnabled,
                value = view.progress.toFloat(), max = view.max.toFloat().coerceAtLeast(1f))
            view.hasOnClickListeners() -> SidebarFieldSnapshot(labelOf(view), view.isEnabled)
            view is TextView -> SidebarFieldSnapshot(view.text.toString(), view.isEnabled)
            else -> SidebarFieldSnapshot()
        }
    }
}

private sealed interface SidebarUiEntry {
    val key: Any
    data class PairedField(val labelField: SidebarFieldState, val controlField: SidebarFieldState) : SidebarUiEntry {
        override val key: Any get() = controlField.view
    }
    data class SingleField(val item: SidebarFieldState) : SidebarUiEntry {
        override val key: Any get() = item.view
    }
}

private fun isPlainLabelView(view: View): Boolean =
    view is TextView && view !is CompoundButton && !view.hasOnClickListeners()

private fun isPairableControl(view: View): Boolean =
    view is Spinner || view is LegacySlider || view is android.widget.SeekBar

private fun buildSidebarEntries(fields: List<SidebarFieldState>): List<SidebarUiEntry> {
    val out = ArrayList<SidebarUiEntry>(fields.size)
    var i = 0
    while (i < fields.size) {
        val current = fields[i]
        if (isPlainLabelView(current.view) && i + 1 < fields.size && isPairableControl(fields[i + 1].view)) {
            out.add(SidebarUiEntry.PairedField(current, fields[i + 1]))
            i += 2
        } else {
            out.add(SidebarUiEntry.SingleField(current))
            i += 1
        }
    }
    return out
}

private fun formatSliderValue(value: Float, max: Float): String =
    if (max > 2f) "${value.roundToInt()}%" else String.format(java.util.Locale.ROOT, "%.2f", value)

@Composable
private fun SidebarEntry(entry: SidebarUiEntry, refresh: () -> Unit, sidebar: ModernSidebarController?) {
    val (caption, field) = when (entry) {
        is SidebarUiEntry.PairedField -> entry.labelField.snapshot.label.trim().takeIf { it.isNotEmpty() } to entry.controlField
        is SidebarUiEntry.SingleField -> null to entry.item
    }
    SidebarField(caption, field, refresh, sidebar)
}

@Composable
private fun SidebarField(
    caption: String?,
    field: SidebarFieldState,
    refresh: () -> Unit,
    sidebar: ModernSidebarController?
) {
    val view = field.view
    val model = field.snapshot
    when {
        (view.tag == "winz-hud-options-v2" || view.tag == "winz-complete-options") && view is ViewGroup ->
            HudCheckboxGrid(view, model.hudMetrics, refresh)
        view.tag is FpsLimiterControl -> SidebarPanelCard { NativeBlock(view.tag as View, true) }
        view is FpsLimiterControl -> SidebarPanelCard { NativeBlock(view, true) }
        view is CompoundButton -> {
            SidebarToggleRow(
                label = model.label,
                checked = model.checked,
                enabled = model.enabled,
                onCheckedChange = {
                    view.isChecked = it
                    refresh()
                }
            )
        }
        view is Spinner -> {
            val options = model.options
            if (options.isNotEmpty()) {
                val selectOption: (Int) -> Unit = { index ->
                    val adapter = view.adapter
                    if (adapter != null && index < adapter.count && index != view.selectedItemPosition) {
                        view.setSelection(index, false)
                        view.onItemSelectedListener?.onItemSelected(view, null, index, adapter.getItemId(index))
                        refresh()
                    }
                }
                if (view.id == R.id.SPInputControlsProfile) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.weight(1f)) {
                            SidebarDropdownCard(
                                caption = caption,
                                options = options,
                                selectedIndex = model.selected,
                                enabled = model.enabled,
                                onSelect = selectOption
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(SidebarDimens.StandaloneRowHeight)
                                .sidebarCardSurface()
                                .clickable(enabled = model.editEnabled) {
                                    sidebar?.activity?.findViewById<View>(R.id.BTInputControlsSettings)?.performClick()
                                    refresh()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = uiStr(R.string.controls_editor),
                                modifier = Modifier.size(20.dp),
                                tint = if (model.editEnabled) {
                                    controlAccentColor()
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                }
                            )
                        }
                    }
                } else {
                    SidebarDropdownCard(
                        caption = caption,
                        options = options,
                        selectedIndex = model.selected,
                        enabled = model.enabled,
                        onSelect = selectOption
                    )
                }
            }
        }
        view is LegacySlider -> {
            val safeMax = model.max.coerceAtLeast(model.min + 0.01f)
            var value by remember(model.value) { mutableFloatStateOf(model.value.coerceIn(model.min, safeMax)) }
            SidebarPanelCard {
                SidebarSlider(
                    label = caption.orEmpty(),
                    valueText = formatSliderValue(value, safeMax),
                    value = value.coerceIn(model.min, safeMax),
                    onValueChange = {
                        value = it
                        view.value = it
                        view.onValueChangeListener?.onValueChangeListener(view, view.value, false)
                    },
                    valueRange = model.min..safeMax,
                    enabled = model.enabled,
                    onValueChangeFinished = {
                        view.onValueChangeListener?.onValueChangeListener(view, view.value, true)
                        refresh()
                    }
                )
            }
        }
        view is android.widget.SeekBar -> {
            val safeMax = model.max.coerceAtLeast(1f)
            var value by remember(model.value) { mutableFloatStateOf(model.value.coerceIn(0f, safeMax)) }
            SidebarPanelCard {
                SidebarSlider(
                    label = caption.orEmpty(),
                    valueText = formatSliderValue(value, safeMax),
                    value = value.coerceIn(0f, safeMax),
                    onValueChange = {
                        value = it
                        val target = it.roundToInt()
                        if (view.progress != target) view.progress = target
                    },
                    valueRange = 0f..safeMax,
                    enabled = model.enabled,
                    onValueChangeFinished = refresh
                )
            }
        }
        view.hasOnClickListeners() -> {
            if (model.label.isNotBlank()) {
                SidebarActionRow(
                    label = model.label,
                    enabled = model.enabled,
                    onClick = {
                        view.performClick()
                        refresh()
                    }
                )
            }
        }
        view is TextView -> {
            val text = model.label.trim()
            if (text.isNotEmpty()) {
                if (text.length > 45) SidebarCaption(text) else SidebarSectionTitle(text)
            }
        }
    }
}

@Composable
private fun ScreenSidebarPanel(state: ModernSidebarController) {
    val activity = state.activity
    val isDisplayX = remember(activity) { activity.isDisplayXEffectComposerActive }

    // 1. Display Mode: direct clickable 2x2 pills (no dropdown/dialog).
    DisplayModePillCard(state)
    SidebarGap()

    // 2. Quick Window Tools side-by-side.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val pipBtn = remember(activity) { activity.findViewById<View>(R.id.BTItemPipMode) }
        val magBtn = remember(activity) { activity.findViewById<View>(R.id.BTItemMagnifier) }
        ScreenToolButton(
            label = uiStr(R.string.sidebar_picture_in_picture),
            modifier = Modifier.weight(1f),
            onClick = { pipBtn?.performClick() }
        )
        ScreenToolButton(
            label = uiStr(R.string.magnifier),
            modifier = Modifier.weight(1f),
            onClick = { magBtn?.performClick() }
        )
    }
    SidebarGap()

    if (isDisplayX) {
        // 3a. DisplayX / EGL EffectComposer shaders (non-duplicated chips).
        ScreenEffectsChipCard(activity)
        SidebarGap()
        // 3b. Manual Color & Tonemap (direct native calls — no SeekBar fromUser bug).
        ManualTonemapCard(activity)
        SidebarGap()
        // 4. Invert Colors toggle at the bottom.
        InvertColorsButton(activity)
    } else {
        // 3c. Vulkan Post-FX & ReShade in one cohesive card (kept separate from DisplayX).
        VulkanEffectsCard(state)
    }
}

@Composable
private fun DisplayModePillCard(state: ModernSidebarController) {
    val options = listOf(
        uiStr(R.string.sidebar_fit),
        uiStr(R.string.sidebar_stretch),
        uiStr(R.string.sidebar_soft_stretch),
        uiStr(R.string.sidebar_integer_scaling)
    )
    val selected = state.displayMode.coerceIn(0, 3)
    val softSupported = state.softStretchSupported

    SidebarPanelCard {
        SidebarSectionTitle(uiStr(R.string.ui_display_mode))
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ModePill(options[0], selected == 0, true, Modifier.weight(1f)) {
                state.activity.setSidebarDisplayMode(0)
                state.refresh()
            }
            ModePill(options[1], selected == 1, true, Modifier.weight(1f)) {
                state.activity.setSidebarDisplayMode(1)
                state.refresh()
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ModePill(options[2], selected == 2, softSupported, Modifier.weight(1f)) {
                state.activity.setSidebarDisplayMode(2)
                state.refresh()
            }
            ModePill(options[3], selected == 3, softSupported, Modifier.weight(1f)) {
                state.activity.setSidebarDisplayMode(3)
                state.refresh()
            }
        }
    }
}

@Composable
private fun ModePill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(10.dp)
    val accent = controlAccentColor()
    val bgColor = when {
        selected -> accent.copy(alpha = 0.22f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
    }
    val borderColor = when {
        selected -> accent
        else -> hairlineColor()
    }
    val textColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
        selected -> accent
        else -> MaterialTheme.colorScheme.onSurface
    }
    Box(
        modifier = modifier
            .heightIn(min = 38.dp)
            .clip(shape)
            .background(bgColor)
            .border(BorderStroke(if (selected) 1.2.dp else 1.dp, borderColor), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = SidebarText.caption().copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ScreenToolButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val shape = sidebarCardShape()
    Box(
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(shape)
            .background(sidebarCardFillColor())
            .border(BorderStroke(1.dp, hairlineColor()), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = SidebarText.caption().copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DisplayXUpscalerCard(activity: XServerDisplayActivity) {
    val modes = remember {
        listOf(
            2 to "SGSR",
            3 to "FSR",
            4 to "Lanczos 2",
            6 to "LSR"
        )
    }
    var selectedMode by remember(activity) { mutableIntStateOf(activity.displayXUpscalerMode) }
    var sharpness by remember(activity) { mutableFloatStateOf(activity.displayXUpscalerSharpness) }

    fun selectMode(mode: Int) {
        val next = if (selectedMode == mode) 0 else mode
        selectedMode = next
        activity.setDisplayXUpscalerMode(next)
    }

    SidebarPanelCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SidebarSectionTitle("Upscaler")
            Spacer(Modifier.weight(1f))
            if (selectedMode != 0) {
                Text(
                    text = "Off",
                    style = SidebarText.caption().copy(fontWeight = FontWeight.SemiBold),
                    color = controlAccentColor(),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            selectedMode = 0
                            activity.setDisplayXUpscalerMode(0)
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        modes.chunked(2).forEachIndexed { rowIdx, pair ->
            if (rowIdx > 0) Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pair.forEach { (id, label) ->
                    ModePill(label, selectedMode == id, true, Modifier.weight(1f)) { selectMode(id) }
                }
            }
        }
        if (selectedMode != 0 && selectedMode != 4) {
            Spacer(Modifier.height(10.dp))
            SidebarSlider(
                label = uiStr(R.string.sidebar_strength),
                valueText = "${(sharpness * 100f).roundToInt()}%",
                value = sharpness,
                onValueChange = {
                    sharpness = it
                    activity.setDisplayXUpscalerSharpness(it)
                },
                valueRange = 0f..1f
            )
        }
    }
}

@Composable
private fun ScreenEffectsChipCard(activity: XServerDisplayActivity) {
    val allEffects = remember {
        listOf(
            "hdr" to "HDR",
            "vivid" to "Vivid",
            "filmic" to "Filmic",
            "gameclarity" to "Game Clarity",
            "anime" to "Anime",
            "crt" to "CRT",
            "dls" to "DLS",
            "natural" to "Natural",
            "vibrance" to "Vibrance",
            "curves" to "Curves",
            "technicolor" to "Technicolor",
            "levels" to "Levels",
            "cinematic" to "Cinematic",
            "competitive" to "Competitive",
            "arcade" to "Arcade"
        )
    }
    var activeSet by remember(activity) {
        mutableStateOf(
            activity.sidebarScreenEffectsCsv
                .split(";")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
        )
    }
    fun toggle(key: String) {
        val next = if (activeSet.contains(key)) activeSet - key else activeSet + key
        activeSet = next
        activity.setSidebarScreenEffectsCsv(allEffects.map { it.first }.filter { next.contains(it) }.joinToString(";"))
    }

    SidebarPanelCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SidebarSectionTitle("Screen Effects")
            Spacer(Modifier.weight(1f))
            if (activeSet.isNotEmpty()) {
                Text(
                    text = "Clear",
                    style = SidebarText.caption().copy(fontWeight = FontWeight.SemiBold),
                    color = controlAccentColor(),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            activeSet = emptySet()
                            activity.setSidebarScreenEffectsCsv("")
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        allEffects.chunked(2).forEachIndexed { rowIdx, pair ->
            if (rowIdx > 0) Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pair.forEach { (id, label) ->
                    ModePill(label, activeSet.contains(id), true, Modifier.weight(1f)) { toggle(id) }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun InvertColorsButton(activity: XServerDisplayActivity) {
    var inverted by remember(activity) { mutableStateOf(activity.tonemapInvertColors) }
    SidebarPanelCard {
        ModePill(
            label = if (inverted) "Swap Colors (R↔B): ON" else "Swap Colors (R↔B)",
            selected = inverted,
            enabled = true,
            modifier = Modifier.fillMaxWidth()
        ) {
            inverted = !inverted
            activity.setTonemapInvertColors(inverted)
        }
    }
}

@Composable
private fun ManualTonemapCard(activity: XServerDisplayActivity) {
    val curves = remember { listOf("Off", "Reinhard", "AgX") }
    var curve by remember(activity) { mutableIntStateOf(activity.tonemapCurve.coerceIn(0, 2)) }
    var brightness by remember(activity) { mutableFloatStateOf(activity.tonemapBrightness) }
    var exposure by remember(activity) { mutableFloatStateOf(activity.tonemapExposure) }
    var contrast by remember(activity) { mutableFloatStateOf(activity.tonemapContrast) }
    var saturation by remember(activity) { mutableFloatStateOf(activity.tonemapSaturation) }
    var gamma by remember(activity) { mutableFloatStateOf(activity.tonemapGamma) }

    fun push() {
        activity.applyTonemapValues(curve, brightness, exposure, contrast, saturation, gamma)
    }

    SidebarPanelCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SidebarSectionTitle("Color & Tonemap")
            Spacer(Modifier.weight(1f))
            Text(
                text = "Reset",
                style = SidebarText.caption().copy(fontWeight = FontWeight.SemiBold),
                color = controlAccentColor(),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        curve = 0; brightness = 0f; exposure = 0f
                        contrast = 1f; saturation = 1f; gamma = 1f
                        push()
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            curves.forEachIndexed { idx, label ->
                ModePill(label, curve == idx, true, Modifier.weight(1f)) {
                    curve = idx
                    push()
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        SidebarSlider(
            label = "Brightness",
            valueText = "%+.0f%%".format(java.util.Locale.US, brightness * 100f),
            value = brightness,
            onValueChange = { brightness = it; push() },
            valueRange = -0.5f..0.5f
        )
        SidebarSlider(
            label = "Exposure",
            valueText = "%+.2f EV".format(java.util.Locale.US, exposure),
            value = exposure,
            onValueChange = { exposure = it; push() },
            valueRange = -2.0f..2.0f
        )
        SidebarSlider(
            label = "Contrast",
            valueText = "%.2f".format(java.util.Locale.US, contrast),
            value = contrast,
            onValueChange = { contrast = it; push() },
            valueRange = 0.5f..1.5f
        )
        SidebarSlider(
            label = "Saturation",
            valueText = "%.2f".format(java.util.Locale.US, saturation),
            value = saturation,
            onValueChange = { saturation = it; push() },
            valueRange = 0.0f..2.0f
        )
        SidebarSlider(
            label = "Gamma",
            valueText = "%.2f".format(java.util.Locale.US, gamma),
            value = gamma,
            onValueChange = { gamma = it; push() },
            valueRange = 0.5f..2.0f
        )
    }
}

@Composable
private fun VulkanEffectsCard(state: ModernSidebarController) {
    val activity = state.activity
    val effects = remember {
        listOf(
            3 to "HDR",
            12 to "Vivid",
            15 to "Filmic",
            10 to "Game Clarity",
            20 to "Anime Edge",
            2 to "CRT",
            1 to "DLS",
            4 to "Natural",
            5 to "Vibrance",
            6 to "Curves",
            8 to "Technicolor",
            9 to "Levels",
            11 to "Cinematic",
            13 to "Competitive",
            16 to "Arcade",
            17 to "Retro CRT",
            19 to "Pixel Clean",
            21 to "Color Boost"
        )
    }
    var selectedMode by remember(activity) { mutableIntStateOf(activity.vulkanPostFXMode) }
    var strength by remember(activity) { mutableFloatStateOf(activity.vulkanPostFXStrength) }

    fun selectMode(mode: Int) {
        val next = if (selectedMode == mode) 0 else mode
        selectedMode = next
        activity.setVulkanPostFXMode(next)
    }

    SidebarPanelCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SidebarSectionTitle("Screen Effects")
            Spacer(Modifier.weight(1f))
            if (selectedMode != 0) {
                Text(
                    text = "Clear",
                    style = SidebarText.caption().copy(fontWeight = FontWeight.SemiBold),
                    color = controlAccentColor(),
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            selectedMode = 0
                            activity.setVulkanPostFXMode(0)
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        effects.chunked(2).forEachIndexed { rowIdx, pair ->
            if (rowIdx > 0) Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pair.forEach { (id, label) ->
                    ModePill(label, selectedMode == id, true, Modifier.weight(1f)) { selectMode(id) }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (selectedMode != 0) {
            Spacer(Modifier.height(10.dp))
            SidebarSlider(
                label = uiStr(R.string.sidebar_strength),
                valueText = "${(strength * 100f).roundToInt()}%",
                value = strength,
                onValueChange = {
                    strength = it
                    activity.setVulkanPostFXStrength(it)
                },
                valueRange = 0f..1f
            )
        }
    }
}

@Composable
private fun RuntimeStatusCard(rows: List<List<String>>) {
    SidebarPanelCard {
        SidebarSectionTitle(uiStr(R.string.ui_runtime_status))
        Spacer(Modifier.height(7.dp))
        rows.forEachIndexed { idx, row ->
            if (idx > 0) Spacer(Modifier.height(5.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = row.getOrElse(0) { "" },
                    modifier = Modifier.weight(1f),
                    style = SidebarText.small(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = row.getOrElse(1) { "" },
                    modifier = Modifier.weight(1.6f),
                    style = SidebarText.small().copy(fontWeight = FontWeight.Medium),
                    color = when (row.getOrElse(2) { "" }) {
                        "active" -> Color(0xFF81C995)
                        "warning" -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
            }
        }
    }
}

/** Compact metric grid: the full cell is the tap target, not an oversized checkbox. */
@Composable
private fun HudCheckboxGrid(group: ViewGroup, metrics: List<Triple<String, Boolean, Boolean>>, refresh: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val snapshot = metrics
    SidebarPanelCard {
        for (i in 0 until group.childCount) {
            val row = group.getChildAt(i)
            if (row is android.widget.Switch) {
                HorizontalDivider(Modifier.padding(top = 4.dp, bottom = 2.dp), color = dividerColor())
                SidebarInlineToggleRow(
                    label = row.text.toString(),
                    checked = row.isChecked,
                    enabled = row.isEnabled,
                    labelStyle = SidebarText.caption(),
                    onCheckedChange = {
                        row.isChecked = it
                        refresh()
                    }
                )
            } else {
                val fields = if (row is ViewGroup)
                    (0 until row.childCount).map { row.getChildAt(it) }
                else listOf(row)
                val checkboxes = fields.filterIsInstance<android.widget.CheckBox>().filter { it.visibility == View.VISIBLE }
                if (checkboxes.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        checkboxes.forEach { field ->
                            HudMetricCell(field, field.isChecked, Modifier.weight(1f), refresh)
                        }
                        if (checkboxes.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun HudMetricCell(field: android.widget.CheckBox, checked: Boolean, modifier: Modifier, refresh: () -> Unit) {
    Row(
        modifier
            .heightIn(min = 42.dp)
            .toggleable(
                checked,
                enabled = field.isEnabled,
                role = Role.Checkbox,
                onValueChange = {
                    field.isChecked = it
                    refresh()
                }
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.size(20.dp),
            enabled = field.isEnabled,
            colors = CheckboxDefaults.colors(
                checkedColor = controlAccentColor(),
                checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
        Text(
            text = field.text.toString(),
            modifier = Modifier.weight(1f),
            style = SidebarText.caption(),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (field.isEnabled) 1f else 0.38f),
            softWrap = field.text.contains(' '),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

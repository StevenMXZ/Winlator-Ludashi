package com.winlator.cmod.ui

import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer

import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.winlator.cmod.R
import com.winlator.cmod.XServerDisplayActivity
import com.winlator.cmod.ui.theme.*
import com.winlator.cmod.widget.SeekBar as LegacySlider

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

@Composable
private fun Sidebar(state: ModernSidebarController) {
    Surface(Modifier.fillMaxSize().padding(start = 6.dp, top = 10.dp, end = 10.dp, bottom = 10.dp).pointerInput(Unit) { },
        shape = WinZShapes.ExtraLarge, color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, hairlineColor()), shadowElevation = 8.dp) {
        Row(Modifier.fillMaxSize()) {
            // Two independent tap buttons are always reachable; on short screens the rail scrolls.
            BoxWithConstraints(Modifier.width(58.dp).fillMaxHeight()) {
            val cellSize = minOf(44.dp, (maxHeight - 45.dp) / 7).coerceAtLeast(36.dp)
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 5.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                sections.forEach { section ->
                    RailButton(state.selected == section.id, { state.select(section.id) }, cellSize) {
                        Icon(painterResource(section.icon), stringResource(section.label), Modifier.size(23.dp))
                    }
                }
                if (com.winlator.cmod.steam.SteamSocial.enabled(state.activity)) RailButton(state.selected == -310, { state.select(-310) }, cellSize) {
                    Icon(Icons.Outlined.People, stringResource(R.string.steam_friends))
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = dividerColor())
                RailButton(false, state::pause, cellSize) {
                    Icon(if (state.paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, stringResource(if (state.paused) R.string.ui_resume else R.string.ui_pause))
                }
                RailButton(false, state::exit, cellSize) { Icon(Icons.Outlined.PowerSettingsNew, stringResource(R.string.ui_exit), tint = MaterialTheme.colorScheme.error) }
            }
            }
            VerticalDivider(color = dividerColor())
            Box(Modifier.weight(1f).fillMaxHeight()) {
                val savedPanels = rememberSaveableStateHolder()
                androidx.compose.animation.AnimatedContent(
                    targetState = state.selected,
                    transitionSpec = {
                        androidx.compose.animation.fadeIn(tween(110)) togetherWith
                            androidx.compose.animation.fadeOut(tween(70))
                    },
                    label = "sidebarPanel"
                ) { panel ->
                    savedPanels.SaveableStateProvider(panel) {
                        SidebarPanel(state, panel)
                    }
                }
            }
        }
    }
}

@Composable
private fun SidebarPanel(state: ModernSidebarController, panel: Int) {
    val section = sections.firstOrNull { it.id == panel } ?: sections[3]
    if (panel == R.id.LLSubTaskManager) {
        val taskCallbacks = remember(state.activity) {
            state.activity.getOrCreateTaskManagerSidebar().also {
                it.setComposeState(state.taskManagerState)
            }.createComposeCallbacks()
        }
        ComposeTaskManagerPanel(state.taskManagerState, taskCallbacks)
        return
    }
    Column(
        Modifier.fillMaxSize()
            .then(if (panel == -310) Modifier
                else Modifier.verticalScroll(rememberScrollState()))
            .padding(if (panel == R.id.LLSubFPS) 10.dp else 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (panel == -310) {
            if (state.opened) com.winlator.cmod.steam.SteamFriendsScreen()
        } else {
            Text(stringResource(section.label), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold)
            if (panel == R.id.LLSubGraphics) RuntimeStatusCard(state.runtimeRows)
            if (panel == R.id.LLSubScreen) FullscreenModeSelector(state)
            val refresh = remember(state) { { state.refresh() } }
            state.fields(panel).forEach { field ->
                key(field.view) { SidebarField(field, refresh, if (panel == R.id.LLSubInput) state else null) }
            }
        }
    }
}

@Composable
private fun RailButton(selected: Boolean, click: () -> Unit, cellSize: androidx.compose.ui.unit.Dp, icon: @Composable () -> Unit) {
    val fill by animateColorAsState(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, WinZMotion.standard(150), label = "railSelection")
    Surface(click, Modifier.size(cellSize), shape = WinZShapes.Medium,
        color = fill,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface) {
        Box(contentAlignment = Alignment.Center) { icon() }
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
        if (view.id == R.id.BTItemToggleFullscreen || view.id == R.id.BTItemSoftStretch) continue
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

@Composable
private fun SidebarField(field: SidebarFieldState, refresh: () -> Unit, sidebar: ModernSidebarController?) {
    val view = field.view
    val model = field.snapshot
    when {
        (view.tag == "winz-hud-options-v2" || view.tag == "winz-complete-options") && view is ViewGroup ->
            HudCheckboxGrid(view, model.hudMetrics, refresh)
        view.tag is FpsLimiterControl -> NativeBlock(view.tag as View, true)
        view is FpsLimiterControl -> NativeBlock(view, true)
        view is CompoundButton -> {
            Surface(shape = WinZShapes.Medium, color = MaterialTheme.colorScheme.surfaceVariant) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(model.label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(model.checked, { view.isChecked = it; refresh() }, enabled = model.enabled)
                }
            }
        }
        view is Spinner -> {
            val options = model.options
            if (options.isNotEmpty()) {
                var expanded by remember { mutableStateOf(false) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        OutlinedButton({ expanded = true }, Modifier.fillMaxWidth(), shape = WinZShapes.Small, enabled = model.enabled) {
                            Text(options.getOrElse(model.selected) { options.first() }, Modifier.weight(1f))
                            Icon(Icons.Outlined.KeyboardArrowDown, null)
                        }
                        DropdownMenu(expanded, { expanded = false }) {
                            options.forEachIndexed { index, text ->
                                DropdownMenuItem(text = { Text(text) }, onClick = {
                                    expanded = false
                                    val adapter = view.adapter
                                    if (adapter != null && index < adapter.count && index != view.selectedItemPosition) {
                                        view.setSelection(index, false)
                                        view.onItemSelectedListener?.onItemSelected(view, null, index, adapter.getItemId(index))
                                        refresh()
                                    }
                                })
                            }
                        }
                    }
                    if (view.id == R.id.SPInputControlsProfile) {
                        IconButton(enabled = model.editEnabled, onClick = {
                            sidebar?.activity?.findViewById<View>(R.id.BTInputControlsSettings)?.performClick()
                            refresh()
                        }) { Icon(Icons.Outlined.Settings, uiStr(R.string.controls_editor)) }
                    }
                }
            }
        }
        view is LegacySlider -> {
            var value by remember(model.value) { mutableFloatStateOf(model.value) }
            Slider(value.coerceIn(model.min, model.max), {
                value = it; view.value = it
                view.onValueChangeListener?.onValueChangeListener(view, view.value, false)
            }, onValueChangeFinished = {
                view.onValueChangeListener?.onValueChangeListener(view, view.value, true); refresh()
            }, valueRange = model.min..model.max, enabled = model.enabled)
        }
        view is android.widget.SeekBar -> {
            var value by remember(model.value) { mutableFloatStateOf(model.value) }
            Slider(value.coerceIn(0f, model.max), { value = it; view.progress = it.toInt() },
                onValueChangeFinished = refresh, valueRange = 0f..model.max, enabled = model.enabled)
        }
        view.hasOnClickListeners() -> {
            if (model.label.isNotBlank()) OutlinedButton({ view.performClick(); refresh() },
                Modifier.fillMaxWidth(), shape = WinZShapes.Medium, enabled = model.enabled) { Text(model.label) }
        }
        view is TextView -> if (model.label.isNotBlank()) Text(model.label, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Keep all display modes in one selector.
@Composable
private fun FullscreenModeSelector(state: ModernSidebarController) {
    val mode = state.displayMode
    val entries = listOf(
        0 to uiStr(R.string.sidebar_fit),
        1 to uiStr(R.string.sidebar_stretch),
        2 to uiStr(R.string.sidebar_soft_stretch),
        3 to uiStr(R.string.sidebar_integer_scaling)
    )
    Surface(shape = WinZShapes.Medium, color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(uiStr(R.string.ui_display_mode), style = MaterialTheme.typography.labelLarge)
            entries.chunked(2).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    row.forEach { (selectedMode, label) ->
                        FilterChip(
                            selected = mode == selectedMode,
                            onClick = { state.activity.setSidebarDisplayMode(selectedMode); state.refresh() },
                            enabled = selectedMode < 2 || state.softStretchSupported,
                            label = { Text(label, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RuntimeStatusCard(rows: List<List<String>>) {
    Surface(shape = WinZShapes.Medium, color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, hairlineColor())) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(uiStr(R.string.ui_runtime_status), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            rows.forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(row[0], Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    Text(row[1], Modifier.weight(1.6f), style = MaterialTheme.typography.bodySmall,
                        color = when (row[2]) {
                            "active" -> Color(0xFF81C995)
                            "warning" -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        })
                }
            }
        }
    }
}

/** Compact metric grid: the full cell is the tap target, not an oversized checkbox. */
@Composable
private fun HudCheckboxGrid(group: ViewGroup, metrics: List<Triple<String, Boolean, Boolean>>, refresh: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val snapshot = metrics
    Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            for (i in 0 until group.childCount) {
                val row = group.getChildAt(i)
                if (row is android.widget.Switch) {
                    HorizontalDivider(Modifier.padding(top = 4.dp, bottom = 6.dp), color = dividerColor())
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp)
                        .toggleable(row.isChecked, role = Role.Switch, onValueChange = {
                            row.isChecked = it; refresh()
                        }), verticalAlignment = Alignment.CenterVertically) {
                        Text(row.text.toString(), Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 17.sp),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        // Scale only the track; the enclosing row remains an easy tap target.
                        Box(Modifier.width(42.dp), contentAlignment = Alignment.Center) {
                            Switch(row.isChecked, null, Modifier.graphicsLayer { scaleX = .75f; scaleY = .75f })
                        }
                    }
                } else {
                    val fields = if (row is ViewGroup)
                        (0 until row.childCount).map { row.getChildAt(it) }
                    else listOf(row)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        fields.filterIsInstance<android.widget.CheckBox>().forEach { field ->
                            HudMetricCell(field, field.isChecked, Modifier.weight(1f), refresh)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HudMetricCell(field: android.widget.CheckBox, checked: Boolean, modifier: Modifier, refresh: () -> Unit) {
    Row(modifier.heightIn(min = 44.dp)
        .toggleable(checked, enabled = field.isEnabled, role = Role.Checkbox,
            onValueChange = { field.isChecked = it; refresh() }),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Checkbox(checked, null, Modifier.size(20.dp), enabled = field.isEnabled,
            colors = CheckboxDefaults.colors(
                checkedColor = MaterialTheme.colorScheme.onSurface,
                checkmarkColor = MaterialTheme.colorScheme.surface,
                uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant))
        Text(field.text.toString(), Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, lineHeight = 17.sp),
            softWrap = field.text.contains(' '), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

package com.winlator.cmod.ui

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.theme.controlAccentColor
import com.winlator.cmod.ui.theme.destructiveColor
import com.winlator.cmod.ui.theme.hairlineColor

@Immutable
data class ProcessRowData(
    val pid: Int,
    val rawName: String,
    val displayName: String,
    val pidLabel: String,
    val memoryLabel: String,
    val affinityMask: Int,
    val iconBitmap: Bitmap?
)

interface TaskManagerCallbacks {
    fun onNewTask()
    fun onProcessorAffinity(pid: Int, rawName: String, affinityMask: Int)
    fun onApplyProcessorAffinity(pid: Int, rawName: String, newMask: Int)
    fun onBringToFront(pid: Int, rawName: String)
    fun onEndProcess(pid: Int, rawName: String)
}

class TaskManagerPanelState {
    var cpuLabel by mutableStateOf("--%")
    var memoryLabel by mutableStateOf("-- / --")
    var processes by mutableStateOf<List<ProcessRowData>>(emptyList())

    fun updateMetrics(cpu: String, memory: String) {
        cpuLabel = cpu
        memoryLabel = memory
    }

    fun updateProcesses(list: List<ProcessRowData>) {
        processes = list
    }
}

private const val AffinityColumns = 4
private val AffinityMenuPadding = 10.dp
private val AffinityChipWidth = 48.dp
private val AffinityChipGap = 4.dp
private val AffinityMenuWidth =
    AffinityMenuPadding * 2 + AffinityChipWidth * AffinityColumns +
        AffinityChipGap * (AffinityColumns - 1) + 8.dp

@Composable
internal fun ComposeTaskManagerPanel(
    state: TaskManagerPanelState,
    callbacks: TaskManagerCallbacks
) {
    val processes = state.processes

    Column(modifier = Modifier.fillMaxWidth()) {
        SidebarPanelTitle(uiStr(R.string.ui_task_manager))

        Row(Modifier.fillMaxWidth().height(66.dp)) {
            TaskMetricCard(
                modifier = Modifier.weight(0.7f),
                title = "CPU",
                value = state.cpuLabel
            )
            Spacer(Modifier.width(SidebarDimens.CardGap))
            TaskMetricCard(
                modifier = Modifier.weight(1.3f),
                title = stringResource(R.string.memory),
                value = state.memoryLabel
            )
        }

        Spacer(Modifier.height(SidebarDimens.TitleGap))
        SidebarSectionTitle(stringResource(R.string.sidebar_processes_1_d, processes.size))
        Spacer(Modifier.height(8.dp))

        if (processes.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().height(160.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.no_items_to_display),
                    style = SidebarText.caption(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val seenPids = remember { processes.mapTo(mutableSetOf()) { it.pid } }
            processes.forEach { row ->
                key(row.pid) {
                    val isNew = remember { row.pid !in seenPids }
                    SideEffect { seenPids.add(row.pid) }
                    var shown by remember { mutableStateOf(!isNew) }
                    LaunchedEffect(Unit) { shown = true }
                    AnimatedVisibility(
                        visible = shown,
                        enter = fadeIn(tween(140)) + expandVertically(tween(160))
                    ) {
                        Column {
                            ProcessRowCard(row = row, callbacks = callbacks)
                            SidebarGap()
                        }
                    }
                }
            }
        }

        TaskActionCard(
            label = stringResource(R.string.new_task),
            onClick = callbacks::onNewTask
        )
    }
}

@Composable
private fun TaskMetricCard(modifier: Modifier, title: String, value: String) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .sidebarCardSurface()
            .padding(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Text(
            text = title,
            style = SidebarText.small().copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = value,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = SidebarText.section(),
            color = controlAccentColor()
        )
    }
}

@Composable
private fun TaskActionCard(label: String, onClick: () -> Unit) {
    val accent = controlAccentColor()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SidebarDimens.StandaloneRowHeight)
            .sidebarCardSurface()
            .clickable(onClick = onClick)
            .padding(horizontal = SidebarDimens.CardPaddingH, vertical = SidebarDimens.CardPaddingV),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.Add,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = accent
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = SidebarText.row().copy(fontWeight = FontWeight.SemiBold),
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ProcessRowCard(row: ProcessRowData, callbacks: TaskManagerCallbacks) {
    var menuExpanded by remember(row.rawName) { mutableStateOf(false) }
    var affinityExpanded by remember(row.rawName) { mutableStateOf(false) }
    var affinityMask by remember(row.rawName) { mutableStateOf(row.affinityMask) }
    val haptic = LocalHapticFeedback.current

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 62.dp)
            .sidebarCardSurface()
            .padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val icon = row.iconBitmap
        if (icon != null) {
            Image(
                bitmap = icon.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.size(24.dp)
            )
        } else {
            Icon(
                imageVector = Icons.Outlined.Apps,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(
                text = row.displayName,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (row.memoryLabel.isNotEmpty()) "${row.pidLabel} · ${row.memoryLabel}" else row.pidLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = SidebarText.small(),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.MoreVert,
                    contentDescription = stringResource(R.string.options),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            SidebarMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false }
            ) {
                SidebarActionItem(
                    label = stringResource(R.string.processor_affinity),
                    leadingIcon = { Icon(Icons.Outlined.Memory, null, Modifier.size(18.dp)) },
                    onClick = {
                        affinityMask = if (row.affinityMask != 0) row.affinityMask else ((1 shl Runtime.getRuntime().availableProcessors().coerceIn(1, 31)) - 1)
                        menuExpanded = false
                        affinityExpanded = true
                    }
                )
                SidebarActionItem(
                    label = stringResource(R.string.bring_to_front),
                    leadingIcon = { Icon(Icons.Outlined.OpenInNew, null, Modifier.size(18.dp)) },
                    onClick = {
                        menuExpanded = false
                        callbacks.onBringToFront(row.pid, row.rawName)
                    }
                )
                SidebarActionItem(
                    label = stringResource(R.string.end_process),
                    destructive = true,
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.Close,
                            null,
                            Modifier.size(18.dp),
                            tint = destructiveColor()
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        callbacks.onEndProcess(row.pid, row.rawName)
                    }
                )
            }

            SidebarMenu(
                expanded = affinityExpanded,
                onDismissRequest = { affinityExpanded = false },
                modifier = Modifier.width(AffinityMenuWidth)
            ) {
                ProcessAffinityMenu(affinityMask) { bit ->
                    val newMask = affinityMask xor bit
                    if (affinityExpanded && newMask != 0) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        affinityMask = newMask
                        callbacks.onApplyProcessorAffinity(row.pid, row.rawName, newMask)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProcessAffinityMenu(mask: Int, onToggle: (Int) -> Unit) {
    val cpuCount = remember { Runtime.getRuntime().availableProcessors().coerceIn(1, Int.SIZE_BITS) }
    val accent = controlAccentColor()
    Column(Modifier.padding(horizontal = AffinityMenuPadding, vertical = 4.dp)) {
        Text(
            text = stringResource(R.string.processor_affinity),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(
            maxItemsInEachRow = AffinityColumns,
            horizontalArrangement = Arrangement.spacedBy(AffinityChipGap),
            verticalArrangement = Arrangement.spacedBy(AffinityChipGap)
        ) {
            repeat(cpuCount) { index ->
                val bit = 1 shl index
                val checked = (mask and bit) != 0
                val canToggle = mask != bit
                val fill by animateColorAsState(
                    if (checked) accent.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    tween(110),
                    label = "tmCpuFill"
                )
                val border by animateColorAsState(
                    if (checked) accent else hairlineColor(),
                    tween(110),
                    label = "tmCpuBorder"
                )
                Box(
                    modifier = Modifier
                        .width(AffinityChipWidth)
                        .height(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(fill)
                        .border(1.dp, border, RoundedCornerShape(8.dp))
                        .clickable(enabled = canToggle) { onToggle(bit) },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "C$index",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (checked) accent else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

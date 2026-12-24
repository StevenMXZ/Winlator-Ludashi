package com.winlator.cmod.ui

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.theme.WinZShapes
import com.winlator.cmod.ui.theme.controlAccentColor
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
    fun onBringToFront(pid: Int, rawName: String)
    fun onEndProcess(pid: Int, rawName: String)
}

class TaskManagerPanelState {
    var cpuLabel by mutableStateOf("0%")
    var memoryLabel by mutableStateOf("—")
    var processes by mutableStateOf<List<ProcessRowData>>(emptyList())

    fun updateMetrics(cpu: String, memory: String) {
        cpuLabel = cpu
        memoryLabel = memory
    }

    fun updateProcesses(list: List<ProcessRowData>) {
        processes = list
    }
}

@Composable
internal fun ComposeTaskManagerPanel(
    state: TaskManagerPanelState,
    callbacks: TaskManagerCallbacks
) {
    val processes = state.processes
    val accent = controlAccentColor()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp)
    ) {
        Text(
            uiStr(R.string.ui_task_manager),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(10.dp))

        Row(Modifier.fillMaxWidth().height(64.dp)) {
            TaskMetricCard(
                modifier = Modifier.weight(0.75f),
                title = "CPU",
                value = state.cpuLabel
            )
            Spacer(Modifier.width(10.dp))
            TaskMetricCard(
                modifier = Modifier.weight(1.25f),
                title = stringResource(R.string.memory),
                value = state.memoryLabel
            )
        }

        Spacer(Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.sidebar_processes_1_d, processes.size),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(8.dp))

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (processes.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.no_items_to_display),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 8.dp)
                ) {
                    items(processes, key = { "${it.pid}:${it.rawName}" }) { row ->
                        TaskProcessRow(row = row, callbacks = callbacks)
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = callbacks::onNewTask,
            modifier = Modifier.fillMaxWidth().height(42.dp),
            shape = WinZShapes.Medium,
            colors = ButtonDefaults.buttonColors(
                containerColor = accent.copy(alpha = 0.18f),
                contentColor = accent
            ),
            elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp, 0.dp, 0.dp, 0.dp)
        ) {
            Icon(Icons.Outlined.Add, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                stringResource(R.string.new_task),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun TaskMetricCard(modifier: Modifier, title: String, value: String) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .border(BorderStroke(1.dp, hairlineColor()), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = controlAccentColor()
        )
    }
}

@Composable
private fun TaskProcessRow(row: ProcessRowData, callbacks: TaskManagerCallbacks) {
    var menuExpanded by remember(row.pid, row.rawName) { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
            .border(BorderStroke(1.dp, hairlineColor()), shape)
            .padding(start = 12.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val icon = row.iconBitmap
        if (icon != null) {
            Image(
                bitmap = remember(icon) { icon.asImageBitmap() },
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
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = if (row.memoryLabel.isNotEmpty()) "${row.pidLabel} · ${row.memoryLabel}" else row.pidLabel,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.MoreVert,
                    contentDescription = uiStr(R.string.ui_more_options),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                shape = WinZShapes.Medium,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.processor_affinity)) },
                    leadingIcon = { Icon(Icons.Outlined.Memory, null) },
                    onClick = {
                        menuExpanded = false
                        callbacks.onProcessorAffinity(row.pid, row.rawName, row.affinityMask)
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.bring_to_front)) },
                    leadingIcon = { Icon(Icons.Outlined.OpenInNew, null) },
                    onClick = {
                        menuExpanded = false
                        callbacks.onBringToFront(row.pid, row.rawName)
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(R.string.end_process),
                            color = MaterialTheme.colorScheme.error
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.Close,
                            null,
                            tint = MaterialTheme.colorScheme.error
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        callbacks.onEndProcess(row.pid, row.rawName)
                    }
                )
            }
        }
    }
}

package com.winlator.cmod.ui.settings

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr

private val variableNamePattern = Regex("[A-Za-z_][A-Za-z0-9_]*")

internal fun isAddableVariableName(name: String, existing: Set<String>): Boolean =
    variableNamePattern.matches(name) && name !in existing

// The existing environment storage is a space-delimited NAME=VALUE string.
// Reject unsupported whitespace instead of silently changing the value.
internal fun isAddableVariableValue(value: String): Boolean =
    value.none { it.isWhitespace() || it == '\u0000' }

internal fun togglePresetFlag(value: String, flag: String): String {
    val parts = value.split(',').filter { it.isNotEmpty() }.toMutableList()
    if (parts.remove(flag)) return parts.joinToString(",")
    if ('=' in flag) {
        val key = flag.substringBefore('=') + "="
        parts.removeAll { it.startsWith(key) }
    }
    parts.add(flag)
    return parts.joinToString(",")
}

internal fun readSingleVariable(text: String): EditableEnvVariable? {
    val assignment = text.trimEnd('\r', '\n')
    val split = assignment.indexOf('=')
    if (split <= 0) return null
    val name = assignment.substring(0, split)
    val value = assignment.substring(split + 1)
    if (!variableNamePattern.matches(name) || !isAddableVariableValue(value)) return null
    return EditableEnvVariable(name, value)
}

private fun initialPresetValue(spec: EnvVariableSpec?): String = when (spec?.kind) {
    EnvValueKind.CHECKBOX, EnvValueKind.SELECT, EnvValueKind.NUMBER -> spec.options.firstOrNull().orEmpty()
    else -> ""
}

@Composable
internal fun AddVariableForm(
    existing: Set<String>,
    onDismiss: () -> Unit,
    onAdd: (String, String) -> Unit
) {
    val available = remember(existing) { knownEnvironmentVariables.filter { it.name != "WINE_OFFSCREEN_CHECK_MS" && it.name !in existing } }
    var custom by rememberSaveable { mutableStateOf(available.isEmpty()) }
    var presetName by rememberSaveable { mutableStateOf(available.firstOrNull()?.name.orEmpty()) }
    val spec = available.firstOrNull { it.name == presetName }
    var presetValue by rememberSaveable(presetName) { mutableStateOf(initialPresetValue(spec)) }
    var customName by rememberSaveable { mutableStateOf("") }
    var customValue by rememberSaveable { mutableStateOf("") }
    var picker by remember { mutableStateOf(false) }
    var pasteError by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val landscape = LocalConfiguration.current.screenWidthDp > LocalConfiguration.current.screenHeightDp
    val name = if (custom) customName else presetName
    val value = if (custom) customValue else presetValue
    val nameValid = isAddableVariableName(name, existing)
    val valueValid = isAddableVariableValue(value)
    val canAdd = nameValid && valueValid && (custom || spec != null) &&
        (custom || spec?.kind != EnvValueKind.NUMBER || value.all(Char::isDigit))

    EditorAlertDialog(
        onDismissRequest = onDismiss,
        scrollBody = true,
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(uiStr(R.string.ui_add_variable), modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                IconButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val clip = clipboard?.primaryClip
                    val entry = if (clip != null && clip.itemCount > 0)
                        readSingleVariable(clip.getItemAt(0).coerceToText(context).toString()) else null
                    pasteError = entry == null
                    if (entry != null) {
                        custom = true
                        customName = entry.name
                        customValue = entry.value
                    }
                }) { Icon(Icons.Outlined.ContentPaste, uiStr(R.string.ui_env_paste_assignment)) }
            }
        },
        confirmButton = {
            Button(enabled = canAdd, onClick = { if (canAdd) onAdd(name, value) }) {
                Text(uiStr(R.string.add))
            }
        },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text(uiStr(R.string.cancel)) } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VariableModeCard(
                        uiStr(R.string.preset), Icons.Outlined.List, !custom, available.isNotEmpty(),
                        Modifier.weight(1f)
                    ) { custom = false; pasteError = false }
                    VariableModeCard(
                        uiStr(R.string.ui_env_custom), Icons.Outlined.Code, custom, true,
                        Modifier.weight(1f)
                    ) { custom = true; pasteError = false }
                }
                if (pasteError) Text(uiStr(R.string.ui_env_paste_invalid),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                if (custom) {
                    val nameField: @Composable () -> Unit = {
                        OutlinedTextField(
                            value = customName,
                            onValueChange = { customName = it; pasteError = false },
                            label = { Text(uiStr(R.string.name)) },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                            isError = customName.isNotEmpty() && !nameValid,
                            supportingText = when {
                                customName in existing -> ({ Text(uiStr(R.string.ui_env_duplicate)) })
                                customName.isNotEmpty() && !nameValid -> ({ Text(uiStr(R.string.ui_env_name_invalid)) })
                                else -> null
                            }
                        )
                    }
                    val valueField: @Composable () -> Unit = {
                        VariableValueField(customValue, false) { customValue = it; pasteError = false }
                    }
                    if (landscape) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.weight(1f)) { nameField() }
                        Box(Modifier.weight(1f)) { valueField() }
                    } else {
                        nameField()
                        valueField()
                    }
                } else if (spec != null) {
                    val variableField: @Composable () -> Unit = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(uiStr(R.string.ui_env_variable), style = MaterialTheme.typography.labelLarge)
                            Box(Modifier.fillMaxWidth()) {
                                Surface(onClick = { picker = true }, modifier = Modifier.fillMaxWidth(),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .35f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    shape = RoundedCornerShape(12.dp)) {
                                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(spec.name, modifier = Modifier.weight(1f), softWrap = true,
                                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                        Icon(Icons.Outlined.KeyboardArrowDown, null)
                                    }
                                }
                                EditorOptionMenu(
                                    expanded = picker, onDismissRequest = { picker = false },
                                    modifier = Modifier.widthIn(min = 220.dp, max = 400.dp),
                                    title = uiStr(R.string.ui_env_variable), options = available, catalogMenu = true, searchText = { it.name }, itemKey = { it.name }
                                ) { option ->
                                    DropdownMenuItem(
                                        text = { Text(option.name, softWrap = true, style = MaterialTheme.typography.bodyMedium, color = if (option.name == presetName) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            fontWeight = if (option.name == presetName) FontWeight.SemiBold else FontWeight.Normal) },
                                        trailingIcon = { if (option.name == presetName) Icon(Icons.Outlined.Check, null) },
                                        onClick = { presetName = option.name; picker = false }
                                    )
                                }
                            }
                        }
                    }
                    val valueField: @Composable () -> Unit = {
                        PresetValueControls(spec, presetValue) { presetValue = it }
                    }
                    if (landscape) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.weight(.9f)) { variableField() }
                        Box(Modifier.weight(1.1f)) { valueField() }
                    } else {
                        variableField()
                        valueField()
                    }
                }
            }
        }
    )
}

@Composable
private fun VariableModeCard(label: String, icon: ImageVector, selected: Boolean, enabled: Boolean,
                             modifier: Modifier, onClick: () -> Unit) {
    Surface(
        modifier = modifier.selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(icon, null, Modifier.size(18.dp), tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f))
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .5f))
            if (selected) Icon(Icons.Outlined.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetValueControls(spec: EnvVariableSpec, value: String, onValue: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (spec.kind) {
            EnvValueKind.CHECKBOX -> {
                Text(uiStr(R.string.value), style = MaterialTheme.typography.labelLarge)
                Column(Modifier.selectableGroup()) {
                    spec.options.forEachIndexed { index, option ->
                        Row(Modifier.fillMaxWidth().selectable(
                            selected = value == option, role = Role.RadioButton, onClick = { onValue(option) }
                        ), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = value == option, onClick = null, modifier = Modifier.padding(8.dp))
                            Text(uiStr(if (index == 0) R.string.disabled else R.string.ui_env_enabled) + " (" + option + ")")
                        }
                    }
                }
            }
            EnvValueKind.SELECT, EnvValueKind.MULTI -> {
                Text(uiStr(R.string.value), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    spec.options.forEach { option ->
                        val selected = if (spec.kind == EnvValueKind.MULTI) option in value.split(',') else option == value
                        FilterChip(selected = selected,
                            onClick = { onValue(if (spec.kind == EnvValueKind.MULTI) togglePresetFlag(value, option) else option) },
                            label = { Text(option) },
                            leadingIcon = if (selected) ({ Icon(Icons.Outlined.Check, null, Modifier.size(16.dp)) }) else null)
                    }
                }
            }
            EnvValueKind.NUMBER -> VariableValueField(value, true, onValue)
            EnvValueKind.TEXT -> VariableValueField(value, false, onValue)
        }
    }
}

@Composable
private fun VariableValueField(value: String, numeric: Boolean, onValue: (String) -> Unit) {
    val invalid = !isAddableVariableValue(value) || (numeric && !value.all(Char::isDigit))
    OutlinedTextField(
        value = value, onValueChange = onValue, modifier = Modifier.fillMaxWidth(),
        label = { Text(uiStr(R.string.value)) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
        isError = invalid,
        supportingText = if (invalid) ({ Text(uiStr(if (numeric) R.string.ui_env_number_invalid else R.string.ui_env_value_invalid)) }) else null
    )
}

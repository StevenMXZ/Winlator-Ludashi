package com.winlator.cmod.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr

@Composable
internal fun RendererFpsOptions(
    limit: Int,
    onLimit: (Int) -> Unit,
    framePacing: Boolean = false,
    onFramePacing: ((Boolean) -> Unit)? = null
) {
    var custom by remember { mutableStateOf(limit > 0 && limit !in listOf(30, 40, 60)) }
    var input by remember { mutableStateOf(limit.coerceAtLeast(1).toString()) }
    val off = uiStr(R.string.ui_off)
    val customLabel = uiStr(R.string.fps_custom)
    val choices = listOf(off, "30 FPS", "40 FPS", "60 FPS", customLabel)
    val selected = when { limit == 0 -> off; custom -> customLabel; else -> "$limit FPS" }
    SettingChoice(uiStr(R.string.fps_limiter), selected, choices) { choice ->
        custom = choice == customLabel
        val next = when (choice) { off -> 0; customLabel -> if (limit > 0) limit else 60; else -> choice.substringBefore(' ').toInt() }
        input = next.toString(); onLimit(next)
    }
    if (custom && limit > 0) SettingText(uiStr(R.string.fps_custom), input) { value ->
        input = value
        value.toIntOrNull()?.takeIf { it in 1..1000 }?.let(onLimit)
    }
    if (onFramePacing != null) {
        SettingsDivider()
        SettingToggle(
            label = uiStr(R.string.ui_frame_pacing),
            checked = limit > 0 && framePacing,
            enabled = limit > 0,
            onChanged = onFramePacing
        )
    }
}

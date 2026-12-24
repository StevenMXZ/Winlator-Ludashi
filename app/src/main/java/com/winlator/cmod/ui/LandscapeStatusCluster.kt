package com.winlator.cmod.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.SignalCellularAlt
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.winlator.cmod.ui.theme.controlAccentColor
import com.winlator.cmod.ui.theme.hairlineColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class NetKind { Wifi, Cellular, Other, None }

private class StatusState {
    var time by mutableStateOf("")
    var percent by mutableIntStateOf(-1)
    var charging by mutableStateOf(false)
    var network by mutableStateOf(NetKind.None)
}

@Composable
fun LandscapeStatusCluster(
    modifier: Modifier = Modifier,
    onArtwork: Boolean = false
) {
    val state = rememberStatusState()
    val compact = LocalConfiguration.current.screenWidthDp < 740
    val onBg = if (onArtwork) Color.White else MaterialTheme.colorScheme.onBackground
    val primary = controlAccentColor()
    val low = state.percent in 0..15 && !state.charging
    val textColor = onBg.copy(alpha = .92f)
    val batteryColor = when {
        low -> MaterialTheme.colorScheme.error
        state.charging -> primary
        else -> textColor
    }
    val description = if (state.percent >= 0) "${state.time}, ${state.percent}%" else state.time

    Surface(
        modifier = modifier
            .height(36.dp)
            .semantics(mergeDescendants = true) { contentDescription = description },
        shape = RoundedCornerShape(12.dp),
        color = if (onArtwork) Color.Black.copy(alpha = 0.34f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (onArtwork) Color.White.copy(alpha = 0.16f) else hairlineColor())
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            StatusText(state.time, 13, textColor)

            val netIcon: ImageVector = when (state.network) {
                NetKind.Wifi -> Icons.Outlined.Wifi
                NetKind.Cellular -> Icons.Outlined.SignalCellularAlt
                NetKind.Other -> Icons.Outlined.Language
                NetKind.None -> Icons.Outlined.WifiOff
            }
            Icon(
                netIcon,
                contentDescription = null,
                tint = if (state.network == NetKind.None) onBg.copy(alpha = .5f) else textColor,
                modifier = Modifier.size(16.dp)
            )

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                BatteryGlyph(
                    percent = state.percent,
                    outline = onBg.copy(alpha = .55f),
                    fill = batteryColor
                )
                if (!compact) {
                    if (state.charging) {
                        Icon(Icons.Outlined.Bolt, null, tint = primary, modifier = Modifier.size(12.dp))
                    }
                    if (state.percent >= 0) {
                        StatusText(
                            "${state.percent}%",
                            12,
                            if (low) MaterialTheme.colorScheme.error else textColor
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusText(text: String, sizeDp: Int, color: Color) {
    val size = with(LocalDensity.current) { sizeDp.dp.toSp() }
    Text(
        text = text,
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Visible,
        style = MaterialTheme.typography.labelLarge.copy(
            fontSize = size,
            fontWeight = FontWeight.Medium,
            lineHeight = TextUnit.Unspecified,
            fontFeatureSettings = "tnum"
        )
    )
}

@Composable
private fun BatteryGlyph(percent: Int, outline: Color, fill: Color) {
    Canvas(Modifier.size(width = 20.dp, height = 10.dp)) {
        val stroke = 1.2.dp.toPx()
        val nubW = 2.dp.toPx()
        val nubH = 4.5.dp.toPx()
        val bodyW = size.width - nubW

        drawRoundRect(
            color = outline,
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(bodyW - stroke, size.height - stroke),
            cornerRadius = CornerRadius(2.5.dp.toPx()),
            style = Stroke(stroke)
        )
        drawRoundRect(
            color = outline,
            topLeft = Offset(bodyW, (size.height - nubH) / 2),
            size = Size(nubW, nubH),
            cornerRadius = CornerRadius(1.dp.toPx())
        )

        if (percent > 0) {
            val inset = stroke + 1.dp.toPx()
            val innerW = bodyW - inset * 2
            val fillW = (innerW * percent.coerceAtMost(100) / 100f).coerceAtLeast(1.5.dp.toPx())
            drawRoundRect(
                color = fill,
                topLeft = Offset(inset, inset),
                size = Size(fillW, size.height - inset * 2),
                cornerRadius = CornerRadius(1.2.dp.toPx())
            )
        }
    }
}

@Composable
private fun rememberStatusState(): StatusState {
    val context = LocalContext.current.applicationContext
    val state = remember { StatusState() }

    LifecycleResumeEffect(context) {
        state.time = formatClock(context)
        state.network = currentNetworkKind(context)

        val clockReceiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                state.time = formatClock(c)
            }
        }
        val clockFilter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, clockReceiver, clockFilter, ContextCompat.RECEIVER_NOT_EXPORTED)

        val batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                applyBattery(state, intent)
            }
        }
        ContextCompat.registerReceiver(
            context, batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED
        )?.let { applyBattery(state, it) }

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val netCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                state.network = caps.toKind()
            }

            override fun onLost(network: Network) {
                state.network = NetKind.None
            }
        }
        val netRegistered = runCatching {
            cm?.registerDefaultNetworkCallback(netCallback, Handler(Looper.getMainLooper()))
        }.isSuccess

        onPauseOrDispose {
            runCatching { context.unregisterReceiver(clockReceiver) }
            runCatching { context.unregisterReceiver(batteryReceiver) }
            if (netRegistered) runCatching { cm?.unregisterNetworkCallback(netCallback) }
        }
    }
    return state
}

private fun formatClock(context: Context): String {
    val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date())
}

private fun applyBattery(state: StatusState, intent: Intent) {
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    if (level >= 0 && scale > 0) state.percent = (level * 100 / scale).coerceIn(0, 100)
    state.charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
}

private fun currentNetworkKind(context: Context): NetKind {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return NetKind.None
    return runCatching { cm.getNetworkCapabilities(cm.activeNetwork).toKind() }.getOrDefault(NetKind.None)
}

private fun NetworkCapabilities?.toKind(): NetKind = when {
    this == null -> NetKind.None
    hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetKind.Wifi
    hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetKind.Cellular
    hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) -> NetKind.Other
    else -> NetKind.None
}

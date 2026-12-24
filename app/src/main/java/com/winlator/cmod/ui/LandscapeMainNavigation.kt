package com.winlator.cmod.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import android.app.Activity
import android.content.res.Configuration
import android.os.Build
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.GravityCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.winlator.cmod.ui.input.gamepadFocusRing
import androidx.drawerlayout.widget.DrawerLayout
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R

fun applyAppFullscreen(activity: Activity?) {
    if (activity == null) return

    val window = activity.window
    val immersive = com.winlator.cmod.ui.theme.MenuImmersivePrefs.isEnabled(activity)
    WindowCompat.setDecorFitsSystemWindows(window, !immersive)
    if (immersive) {
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val cutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        val attributes = window.attributes
        if (attributes.layoutInDisplayCutoutMode != cutoutMode) {
            attributes.layoutInDisplayCutoutMode = cutoutMode
            window.attributes = attributes
        }
    }

    WindowInsetsControllerCompat(window, window.decorView).apply {
        if (immersive) {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            show(WindowInsetsCompat.Type.systemBars())
        }
    }
}

@Composable
fun KeepLandscapeChromeHidden(activity: MainActivity?, restoreChromeOnPortrait: Boolean = true) {
    DisposableEffect(activity, restoreChromeOnPortrait) {
        val toolbar = activity?.findViewById<View>(R.id.Toolbar)
        val bottomNavigation = activity?.findViewById<View>(R.id.BottomNavigation)
        val drawer = activity?.findViewById<DrawerLayout>(R.id.DrawerLayout)

        fun forceLandscapeChrome() {
            if (activity?.resources?.configuration?.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                if (toolbar?.visibility != View.GONE) toolbar?.visibility = View.GONE
                if (bottomNavigation?.visibility != View.GONE) bottomNavigation?.visibility = View.GONE
                if (drawer != null && drawer.getDrawerLockMode(GravityCompat.START) != DrawerLayout.LOCK_MODE_LOCKED_CLOSED) {
                    drawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
                }
            }
        }

        applyAppFullscreen(activity)
        forceLandscapeChrome()

        onDispose {
            if (restoreChromeOnPortrait &&
                activity?.resources?.configuration?.orientation != Configuration.ORIENTATION_LANDSCAPE
            ) {
                toolbar?.visibility = View.VISIBLE
                bottomNavigation?.visibility = View.VISIBLE
            }
            drawer?.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED)
            drawer?.closeDrawer(GravityCompat.START, false)
        }
    }

    LaunchedEffect(activity) {
        applyAppFullscreen(activity)
        activity?.setBottomNavigationVisible(false)
        activity?.setMainToolbarVisible(false)
        withFrameNanos { }
        applyAppFullscreen(activity)
        activity?.setBottomNavigationVisible(false)
        activity?.setMainToolbarVisible(false)
    }
}

@Composable
fun LandscapeMainNavigation(
    activity: MainActivity?,
    selected: Int,
    title: String,
    modifier: Modifier = Modifier,
    actionIcon: ImageVector? = null,
    actionDescription: String = "Action",
    onAction: (() -> Unit)? = null
) {
    KeepLandscapeChromeHidden(activity)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .padding(start = 20.dp, end = 16.dp)
    ) {
        Row(
            modifier = Modifier.align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onBackground
            )
            if (actionIcon != null && onAction != null) {
                Destination(actionIcon, actionDescription, false, onAction)
            }
        }
        Box(modifier = Modifier.align(Alignment.Center)) {
            MainNavigationGroup(activity, selected)
        }
        LandscapeStatusCluster(
            modifier = Modifier.align(Alignment.CenterEnd),
            onArtwork = false
        )
    }
}

@Composable
private fun Destination(
    icon: ImageVector,
    description: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val whiteTheme = MaterialTheme.colorScheme.background.luminance() > .65f
    val normalIcon = if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onBackground.copy(alpha = .68f)
    val iconColor = if (whiteTheme) Color.White else normalIcon
    val selectedBackground = MaterialTheme.colorScheme.primary.copy(alpha = .12f)
    val background = if (whiteTheme) {
        Color.Black.copy(alpha = if (selected) .90f else .78f)
    } else if (selected) selectedBackground else Color.Transparent

    Surface(
        onClick = onClick,
        modifier = Modifier.padding(horizontal = 3.dp).gamepadFocusRing(12.dp),
        shape = RoundedCornerShape(12.dp),
        color = background,
        contentColor = iconColor
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            Icon(icon, description, modifier = Modifier.size(23.dp))
        }
    }
}

private val mainNavigationIds = listOf(R.id.main_menu_shortcuts, R.id.main_menu_containers,
    R.id.main_menu_input_controls, R.id.main_menu_settings)

@Composable
internal fun MainNavigationGroup(activity: MainActivity?, selected: Int, onArtwork: Boolean = false) {
    val index = mainNavigationIds.indexOf(selected).coerceAtLeast(0)
    val previous = activity?.getPreviousMainDestination(selected) ?: selected
    val indicator = remember { Animatable(mainNavigationIds.indexOf(previous).coerceAtLeast(0).toFloat()) }
    LaunchedEffect(index) { indicator.animateTo(index.toFloat(), tween(140, easing = FastOutSlowInEasing)) }
    val colors = MaterialTheme.colorScheme
    val ink = if (onArtwork) Color.White else colors.primary
    val unselected = if (onArtwork) Color.White.copy(alpha = .68f) else colors.onSurfaceVariant
    Surface(color = Color.Transparent) {
        Row(Modifier.padding(3.dp).drawBehind {
            val left = (indicator.value * 44.dp.toPx())
            val radius = 12.dp.toPx()
            val size = Size(42.dp.toPx(), 42.dp.toPx())
            val origin = Offset(left, 0f)
            drawRoundRect(ink.copy(alpha = .13f), origin, size, CornerRadius(radius))
            // The moving fill is the indicator; no second outline.
        }, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            val icons = listOf(Icons.Outlined.Home, Icons.Outlined.Dns, Icons.Outlined.SportsEsports, Icons.Outlined.Settings)
            val labels = listOf(uiStr(R.string.library), uiStr(R.string.containers), uiStr(R.string.input_controls), uiStr(R.string.settings))
            mainNavigationIds.forEachIndexed { i, id ->
                val interaction = remember { MutableInteractionSource() }
                val pressed by interaction.collectIsPressedAsState()
                val scale by animateFloatAsState(if (pressed) .94f else 1f, tween(100), label = "navPress")
                Box(Modifier.size(42.dp).semantics { this.selected = selected == id }
                    .clip(RoundedCornerShape(12.dp)).gamepadFocusRing(12.dp).clickable(interactionSource = interaction,
                        indication = null, role = Role.Tab, onClick = { activity?.navigateToMainDestination(id) }),
                    contentAlignment = Alignment.Center) {
                    Icon(icons[i], labels[i], Modifier.size(23.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                        tint = if (selected == id) ink else unselected)
                }
            }
        }
    }
}

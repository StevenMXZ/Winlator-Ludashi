package com.winlator.cmod.ui.theme

import android.os.Build
import android.content.res.Configuration
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontVariation
import com.winlator.cmod.ui.uiOptionLabel
import com.winlator.cmod.ui.uiStr
import android.R as AndroidR
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.view.View
import androidx.appcompat.widget.Toolbar
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.preference.PreferenceManager
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigation.NavigationView
import com.winlator.cmod.R

enum class WinlatorThemeType(
    val id: String,
    private val nameKey: String,
    private val descriptionId: Int
) {
    WHITE("white", "White", R.string.ui_bright_surfaces_with_dark_text),
    BLACK("black", "Black", R.string.ui_balanced_dark_theme_default),
    AMOLED("amoled", "AMOLED", R.string.ui_pure_black_background_for_oled_displays),
    BLUE("blue", "Blue", R.string.ui_dark_interface_with_cool_blue_accents),
    RED("red", "Red", R.string.ui_dark_interface_with_warm_red_accents),
    PURPLE("purple", "Purple", R.string.ui_dark_interface_with_rich_purple_accents),
    SYSTEM("system", "System", R.string.ui_ludashi_system_theme),
    CUSTOM("custom", "Custom", R.string.ui_ludashi_custom_theme);

    val displayName: String get() = when (this) {
        SYSTEM -> uiStr(R.string.ui_ludashi_system)
        CUSTOM -> uiStr(R.string.ui_ludashi_custom)
        else -> uiOptionLabel(nameKey)
    }
    val description: String get() = uiStr(descriptionId)

    companion object {
        fun fromId(id: String?): WinlatorThemeType = values().firstOrNull { it.id == id } ?: BLACK
    }
}

object WinlatorThemeManager {
    private const val PREF_KEY = "winlator_ui_theme"
    private val currentState = mutableStateOf(WinlatorThemeType.BLACK)
    private var initialized = false
    private val slotsState = mutableStateOf<List<CustomAppearance?>>(List(3) { null })
    private val activeSlotState = mutableStateOf(0)

    internal fun customSlots(): List<CustomAppearance?> = slotsState.value
    internal fun activeCustomSlot(): Int = activeSlotState.value
    internal fun customAppearance(): CustomAppearance =
        slotsState.value[activeSlotState.value] ?: CustomAppearance()

    private fun slotPrefix(slot: Int): String =
        if (slot == 0) "custom_theme_" else "custom_theme_slot_${slot}_"

    internal fun selectCustomSlot(context: Context, slot: Int) {
        ensureInitialized(context)
        require(slot in 0..2)
        if (slotsState.value[slot] == null) return
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext).edit()
            .putInt("custom_theme_active_slot", slot)
            .putString(PREF_KEY, WinlatorThemeType.CUSTOM.id).apply()
        activeSlotState.value = slot
        currentState.value = WinlatorThemeType.CUSTOM
    }

    internal fun setCustomAppearance(context: Context, appearance: CustomAppearance, slot: Int = activeSlotState.value) {
        ensureInitialized(context)
        require(slot in 0..2)
        val value = appearance.normalized()
        val prefix = slotPrefix(slot)
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext).edit()
            .putInt(prefix + "background", value.background)
            .putInt(prefix + "surface", value.surface)
            .putInt(prefix + "accent", value.accent)
            .putInt(prefix + "corners", value.corners)
            .putBoolean(prefix + "borders", value.borders)
            .putInt(prefix + "dialog_opacity", value.dialogOpacity)
            .putInt("custom_theme_active_slot", slot)
            .putString(PREF_KEY, WinlatorThemeType.CUSTOM.id).apply()
        slotsState.value = slotsState.value.toMutableList().apply { set(slot, value) }.toList()
        activeSlotState.value = slot
        currentState.value = WinlatorThemeType.CUSTOM
    }

    private fun ensureInitialized(context: Context) {
        if (initialized) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        val stored = WinlatorThemeType.fromId(prefs.getString(PREF_KEY, WinlatorThemeType.BLACK.id))
        val defaults = CustomAppearance()
        slotsState.value = List(3) { slot ->
            val prefix = slotPrefix(slot)
            if (!prefs.contains(prefix + "background") && !(slot == 0 && stored == WinlatorThemeType.CUSTOM)) null
            else CustomAppearance(
                prefs.getInt(prefix + "background", defaults.background),
                prefs.getInt(prefix + "surface", defaults.surface),
                prefs.getInt(prefix + "accent", defaults.accent),
                prefs.getInt(prefix + "corners", defaults.corners),
                prefs.getBoolean(prefix + "borders", defaults.borders),
                prefs.getInt(prefix + "dialog_opacity", defaults.dialogOpacity)
            ).normalized()
        }
        activeSlotState.value = prefs.getInt("custom_theme_active_slot", 0).coerceIn(0, 2)
        currentState.value = stored
        initialized = true
    }

    @Composable
    fun currentTheme(): WinlatorThemeType {
        val context = LocalContext.current
        ensureInitialized(context)
        return currentState.value
    }

    fun currentTheme(context: Context): WinlatorThemeType {
        ensureInitialized(context)
        return currentState.value
    }

    fun setTheme(context: Context, theme: WinlatorThemeType) {
        ensureInitialized(context)
        if (currentState.value == theme) return
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
            .edit()
            .putString(PREF_KEY, theme.id)
            .apply()
        currentState.value = theme
    }
}

private val BlackColors = darkColorScheme(
    primary = Color(0xFFE4E4E8), onPrimary = Color(0xFF101012),
    primaryContainer = Color(0xFF343438), onPrimaryContainer = Color(0xFFF5F5F6),
    secondary = Color(0xFFC6C6CE), onSecondary = Color(0xFF19191C),
    secondaryContainer = Color(0xFF29292E), onSecondaryContainer = Color(0xFFE7E7EA),
    background = Color(0xFF0D0D0F), onBackground = Color(0xFFF3F3F5),
    surface = Color(0xFF19191C), onSurface = Color(0xFFF3F3F5),
    surfaceVariant = Color(0xFF27272B), onSurfaceVariant = Color(0xFFB0B0B8),
    outline = Color(0xFF525258), outlineVariant = Color(0xFF2B2B30),
    surfaceDim = Color(0xFF0D0D0F), surfaceBright = Color(0xFF303035),
    surfaceContainerLowest = Color(0xFF101012), surfaceContainerLow = Color(0xFF17171A),
    surfaceContainer = Color(0xFF1D1D20), surfaceContainerHigh = Color(0xFF242428),
    surfaceContainerHighest = Color(0xFF303035),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

private val AmoledColors = darkColorScheme(
    primary = Color.White, onPrimary = Color.Black,
    primaryContainer = Color(0xFF191919), onPrimaryContainer = Color.White,
    secondary = Color(0xFFD0D0D0), onSecondary = Color.Black,
    secondaryContainer = Color(0xFF101010), onSecondaryContainer = Color(0xFFECECEC),
    background = Color.Black, onBackground = Color(0xFFF7F7F7),
    surface = Color(0xFF0A0A0A), onSurface = Color(0xFFF7F7F7),
    surfaceVariant = Color(0xFF151515), onSurfaceVariant = Color(0xFFB0B0B0),
    outline = Color(0xFF383838), outlineVariant = Color(0xFF202020),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

private val WhiteColors = lightColorScheme(
    primary = Color(0xFF23252B), onPrimary = Color.White,
    primaryContainer = Color(0xFFE1E3E8), onPrimaryContainer = Color(0xFF17191E),
    secondary = Color(0xFF555861), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7E8EC), onSecondaryContainer = Color(0xFF26282E),
    background = Color(0xFFF0F1F4), onBackground = Color(0xFF18191D),
    surface = Color.White, onSurface = Color(0xFF18191D),
    surfaceVariant = Color(0xFFE8E9ED), onSurfaceVariant = Color(0xFF60636B),
    outline = Color(0xFF92959D), outlineVariant = Color(0xFFD1D3D8),
    error = Color(0xFFBA1A1A), onError = Color.White
)

private val BlueColors = darkColorScheme(
    primary = Color(0xFF82B8FF), onPrimary = Color(0xFF001B3A),
    primaryContainer = Color(0xFF173A63), onPrimaryContainer = Color(0xFFD5E7FF),
    secondary = Color(0xFFAFC9EA), onSecondary = Color(0xFF102033),
    secondaryContainer = Color(0xFF17283D), onSecondaryContainer = Color(0xFFD3E5FF),
    background = Color(0xFF050A12), onBackground = Color(0xFFF2F6FC),
    surface = Color(0xFF0C1320), onSurface = Color(0xFFF2F6FC),
    surfaceVariant = Color(0xFF121D2D), onSurfaceVariant = Color(0xFFA9B9CD),
    outline = Color(0xFF45617F), outlineVariant = Color(0xFF25384F),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

private val RedColors = darkColorScheme(
    primary = Color(0xFFFF8A8F), onPrimary = Color(0xFF3C0006),
    primaryContainer = Color(0xFF662128), onPrimaryContainer = Color(0xFFFFDADB),
    secondary = Color(0xFFE7B7BA), onSecondary = Color(0xFF301416),
    secondaryContainer = Color(0xFF432326), onSecondaryContainer = Color(0xFFFFDADB),
    background = Color(0xFF0C0607), onBackground = Color(0xFFFFF2F2),
    surface = Color(0xFF160B0D), onSurface = Color(0xFFFFF2F2),
    surfaceVariant = Color(0xFF241214), onSurfaceVariant = Color(0xFFCDB0B2),
    outline = Color(0xFF74454A), outlineVariant = Color(0xFF45292C),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

private val PurpleColors = darkColorScheme(
    primary = Color(0xFFD0BCFF), onPrimary = Color(0xFF381E72),
    primaryContainer = Color(0xFF4F378B), onPrimaryContainer = Color(0xFFEADDFF),
    secondary = Color(0xFFCCC2DC), onSecondary = Color(0xFF332D41),
    secondaryContainer = Color(0xFF4A4458), onSecondaryContainer = Color(0xFFE8DEF8),
    background = Color(0xFF0E0A13), onBackground = Color(0xFFE9E1EC),
    surface = Color(0xFF17111E), onSurface = Color(0xFFE9E1EC),
    surfaceVariant = Color(0xFF241C2D), onSurfaceVariant = Color(0xFFCCC2DC),
    outline = Color(0xFF958DA0), outlineVariant = Color(0xFF494151),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

internal fun winlatorColorScheme(theme: WinlatorThemeType, context: Context? = null): ColorScheme = when (theme) {
    WinlatorThemeType.WHITE -> WhiteColors
    WinlatorThemeType.BLACK -> BlackColors
    WinlatorThemeType.AMOLED -> AmoledColors
    WinlatorThemeType.BLUE -> BlueColors
    WinlatorThemeType.RED -> RedColors
    WinlatorThemeType.PURPLE -> PurpleColors
    WinlatorThemeType.CUSTOM -> customColorScheme(WinlatorThemeManager.customAppearance())
    WinlatorThemeType.SYSTEM -> {
        // AppCompat can force an app-local uiMode. System follows Android's actual configuration.
        val dark = (android.content.res.Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        if (context != null && Build.VERSION.SDK_INT >= 31) {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        } else if (dark) BlackColors else WhiteColors
    }
}

// Inter from the upstream rsms/inter project (SIL Open Font License 1.1).
// Keep Android font fallback for scripts not present in the bundled face.
@OptIn(ExperimentalTextApi::class)
private val interfaceFont = FontFamily(
    Font(R.font.ludashi_inter, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.ludashi_inter, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.ludashi_inter, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.ludashi_inter, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700)))
)

private fun interfaceStyle(size: Int, leading: Int, weight: FontWeight, tracking: Float = 0f) =
    TextStyle(fontFamily = interfaceFont, fontWeight = weight, fontSize = size.sp,
        lineHeight = leading.sp, letterSpacing = tracking.sp)

internal val WinlatorTypography = Typography(
    displayLarge = interfaceStyle(52, 60, FontWeight.SemiBold, -.7f),
    displayMedium = interfaceStyle(44, 52, FontWeight.SemiBold, -.5f),
    displaySmall = interfaceStyle(38, 44, FontWeight.SemiBold, -.4f),
    headlineLarge = interfaceStyle(34, 40, FontWeight.SemiBold, -.35f),
    headlineMedium = interfaceStyle(28, 34, FontWeight.SemiBold, -.25f),
    headlineSmall = interfaceStyle(24, 30, FontWeight.SemiBold, -.2f),
    titleLarge = interfaceStyle(22, 28, FontWeight.Medium, -.2f),
    titleMedium = interfaceStyle(17, 23, FontWeight.SemiBold),
    titleSmall = interfaceStyle(14, 20, FontWeight.Medium),
    bodyLarge = interfaceStyle(16, 23, FontWeight.Normal),
    bodyMedium = interfaceStyle(14, 20, FontWeight.Normal),
    bodySmall = interfaceStyle(12, 17, FontWeight.Normal),
    labelLarge = interfaceStyle(15, 20, FontWeight.Medium),
    labelMedium = interfaceStyle(13, 18, FontWeight.Medium),
    labelSmall = interfaceStyle(11, 15, FontWeight.Medium)
)

internal val WinlatorShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

@Composable
fun WinlatorTheme(content: @Composable () -> Unit) {
    com.winlator.cmod.ui.UiStrings.install(LocalContext.current)
    val theme = WinlatorThemeManager.currentTheme()
    val colors = rememberThemeColors(theme, LocalContext.current, LocalConfiguration.current.uiMode)
    ConfigureComposeHostFocus()
    HideSystemBars(colors)
    ApplyLegacyChrome(colors)
    MaterialTheme(colorScheme = colors, typography = WinlatorTypography, shapes = activeThemeShapes(theme)) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.foundation.LocalIndication provides com.winlator.cmod.ui.input.SteamFocusIndication
        ) {
            Surface(
                color = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground
            ) {
                key(LocalConfiguration.current.locales.toLanguageTags()) { content() }
            }
        }
    }
}

@Composable
fun WinZTheme(content: @Composable () -> Unit) = WinlatorTheme(content)

@Composable
private fun ConfigureComposeHostFocus() {
    val owner = LocalView.current
    DisposableEffect(owner) {
        val previousHighlight = owner.defaultFocusHighlightEnabled
        owner.defaultFocusHighlightEnabled = false
        val host = owner.parent as? AbstractComposeView
        val previousHostFocusable = host?.focusable
        val previousHostTouchFocus = host?.isFocusableInTouchMode
        val previousHostHighlight = host?.defaultFocusHighlightEnabled
        val previousDescendantFocus = host?.descendantFocusability
        val previousAccessibility = host?.importantForAccessibility
        host?.apply {
            isFocusableInTouchMode = false
            isFocusable = false
            descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
            defaultFocusHighlightEnabled = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        onDispose {
            owner.defaultFocusHighlightEnabled = previousHighlight
            host?.apply {
                isFocusableInTouchMode = previousHostTouchFocus!!
                focusable = previousHostFocusable!!
                descendantFocusability = previousDescendantFocus!!
                defaultFocusHighlightEnabled = previousHostHighlight!!
                importantForAccessibility = previousAccessibility!!
            }
        }
    }
}

object MenuImmersivePrefs {
    const val PREF_KEY = "immersive_menus"
    private val enabledState = mutableStateOf<Boolean?>(null)

    @JvmStatic
    fun isEnabled(context: Context): Boolean {
        val current = enabledState.value
        if (current != null) return current
        val stored = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
            .getBoolean(PREF_KEY, true)
        enabledState.value = stored
        return stored
    }

    @JvmStatic
    fun setEnabled(context: Context, enabled: Boolean) {
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
            .edit().putBoolean(PREF_KEY, enabled).apply()
        enabledState.value = enabled
    }

    @JvmStatic
    fun applyToWindow(window: android.view.Window, context: Context, backgroundColor: Int, lightBars: Boolean) {
        val immersive = isEnabled(context)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (immersive) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.statusBarColor = backgroundColor
            window.navigationBarColor = backgroundColor
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            WindowCompat.setDecorFitsSystemWindows(window, true)
            window.statusBarColor = backgroundColor
            window.navigationBarColor = backgroundColor
            controller.show(WindowInsetsCompat.Type.systemBars())
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                window.decorView.systemUiVisibility = 0
            }
        }
        controller.isAppearanceLightStatusBars = lightBars
        controller.isAppearanceLightNavigationBars = lightBars
    }

    @JvmStatic
    fun applyToActivity(activity: Activity?) {
        if (activity == null) return
        val window = activity.window ?: return
        val bg = WinlatorThemeManager.currentTheme(activity)
        val light = bg == WinlatorThemeType.WHITE
        val bgColor = when (bg) {
            WinlatorThemeType.WHITE -> android.graphics.Color.parseColor("#F5F6F8")
            WinlatorThemeType.AMOLED -> android.graphics.Color.BLACK
            else -> android.graphics.Color.parseColor("#111214")
        }
        applyToWindow(window, activity, bgColor, light)
    }

    @Composable
    internal fun rememberEnabled(): Boolean {
        val context = LocalContext.current
        val current = enabledState.value
        return current ?: isEnabled(context)
    }
}

@Composable
private fun HideSystemBars(colors: ColorScheme) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val immersive = MenuImmersivePrefs.rememberEnabled()
    DisposableEffect(activity, colors, immersive) {
        val window = activity?.window
        if (window != null) {
            val light = colors.background.luminance() > .45f
            MenuImmersivePrefs.applyToWindow(window, context, colors.background.toArgb(), light)
        }
        onDispose { }
    }
}

@Composable
private fun ApplyLegacyChrome(colors: ColorScheme) {
    val activity = LocalContext.current.findActivity()
    DisposableEffect(activity, colors) {
        activity?.let { host ->
            val background = colors.background.toArgb()
            val surface = colors.surface.toArgb()
            val onSurface = colors.onSurface.toArgb()

            host.window.decorView.setBackgroundColor(background)
            host.findViewById<DrawerLayout>(R.id.DrawerLayout)?.let { drawerLayout ->
                drawerLayout.setBackgroundColor(background)
                if (drawerLayout.childCount > 0) {
                    drawerLayout.getChildAt(0)?.setBackgroundColor(background)
                }
            }
            host.findViewById<View>(R.id.FLFragmentContainer)?.setBackgroundColor(background)

            val toolbar = host.findViewById<Toolbar>(R.id.Toolbar)
            toolbar?.setBackgroundColor(surface)
            toolbar?.setTitleTextColor(onSurface)
            toolbar?.navigationIcon = toolbar?.navigationIcon?.mutate()?.apply { setTint(onSurface) }
            toolbar?.menu?.let { menu ->
                for (i in 0 until menu.size()) {
                    menu.getItem(i).icon?.mutate()?.setTint(onSurface)
                }
            }

            val selectedStates = arrayOf(
                intArrayOf(AndroidR.attr.state_checked),
                intArrayOf()
            )
            val navColors = intArrayOf(colors.primary.toArgb(), colors.onSurfaceVariant.toArgb())
            val tint = ColorStateList(selectedStates, navColors)

            host.findViewById<BottomNavigationView>(R.id.BottomNavigation)?.let { bottom ->
                if (bottom is com.winlator.cmod.ui.WinZBottomNavigationView) {
                    bottom.applyNavigationColors(surface, colors.primary.toArgb(), colors.outlineVariant.toArgb())
                    bottom.itemRippleColor = null
                    bottom.itemBackgroundResource = 0
                } else {
                    ViewCompat.setBackgroundTintList(bottom, ColorStateList.valueOf(surface))
                    bottom.itemRippleColor = ColorStateList.valueOf(colors.primary.copy(alpha = 0.14f).toArgb())
                }
                bottom.itemIconTintList = tint
                bottom.itemTextColor = tint
            }

            host.findViewById<NavigationView>(R.id.NavigationView)?.let { drawer ->
                drawer.setBackgroundColor(surface)
                drawer.itemIconTintList = tint
                drawer.itemTextColor = ColorStateList.valueOf(onSurface)
            }
        }
        onDispose { }
    }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

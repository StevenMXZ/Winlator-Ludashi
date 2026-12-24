package com.winlator.cmod.ui.input

import android.app.Activity
import android.app.Application
import android.content.Context
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.PopupWindow
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.winlator.cmod.BigPictureActivity
import com.winlator.cmod.ControlsEditorActivity
import com.winlator.cmod.ExternalControllerBindingsActivity
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.XServerDisplayActivity
import com.winlator.cmod.inputcontrols.ExternalController
import com.winlator.cmod.ui.UiStrings
import com.winlator.cmod.ui.toast.ForegroundActivityTracker
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.math.abs

enum class UiGamepadAction {
    Back,
    PrevTab,
    NextTab,
    ActionA,
    ActionX,
    ActionY,
    Menu,
    DpadUp,
    DpadDown,
    DpadLeft,
    DpadRight
}

object UiControllerActionBus {
    private class Registration(
        val windowRef: WeakReference<Window>?,
        val handler: (UiGamepadAction) -> Boolean
    )

    private val handlers = ArrayList<Registration>()

    fun register(handler: (UiGamepadAction) -> Boolean): () -> Unit = register(null, handler)

    fun register(window: Window?, handler: (UiGamepadAction) -> Boolean): () -> Unit {
        val reg = Registration(window?.let(::WeakReference), handler)
        synchronized(handlers) { handlers.add(reg) }
        return {
            synchronized(handlers) { handlers.remove(reg) }
        }
    }

    fun dispatch(action: UiGamepadAction, sourceWindow: Window? = null): Boolean {
        val snapshot = synchronized(handlers) { handlers.toList() }
        for (i in snapshot.indices.reversed()) {
            val reg = snapshot[i]
            if (reg.windowRef != null) {
                val targetWindow = reg.windowRef.get() ?: continue
                if (sourceWindow != null && targetWindow !== sourceWindow) continue
            }
            if (reg.handler.invoke(action)) return true
        }
        return false
    }
}

@Composable
fun UiGamepadHandler(enabled: Boolean = true, onAction: (UiGamepadAction) -> Boolean) {
    val latest by androidx.compose.runtime.rememberUpdatedState(onAction)
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val view = androidx.compose.ui.platform.LocalView.current
    val context = androidx.compose.ui.platform.LocalContext.current
    DisposableEffect(enabled, lifecycleOwner, view) {
        if (!enabled) {
            onDispose { }
        } else {
            val targetWindow = (view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
                ?: (context as? Activity)?.window
            var unregister: (() -> Unit)? = null
            fun sync(state: androidx.lifecycle.Lifecycle.State) {
                if (state.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                    if (unregister == null) {
                        unregister = UiControllerActionBus.register(targetWindow) { action -> latest(action) }
                    }
                } else {
                    unregister?.invoke()
                    unregister = null
                }
            }
            val observer = androidx.lifecycle.LifecycleEventObserver { _, _ ->
                sync(lifecycleOwner.lifecycle.currentState)
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            sync(lifecycleOwner.lifecycle.currentState)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                unregister?.invoke()
                unregister = null
            }
        }
    }
}

object ControllerConnectionMonitor {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val trackedDevices = mutableStateMapOf<Int, String>()
    private var installed = false
    private var inputManager: InputManager? = null
    private val recentNotifications = HashMap<String, Long>()
    private var activePopupRef: WeakReference<PopupWindow>? = null
    private var activePopupActivityRef: WeakReference<Activity>? = null
    private var dismissRunnable: Runnable? = null

    val controllerConnected = mutableStateOf(false)

    @JvmStatic
    fun onActivityPaused(activity: Activity) {
        if (activePopupActivityRef?.get() === activity) {
            dismissActivePopup()
        }
    }

    @JvmStatic
    fun install(app: Application) {
        if (installed) return
        installed = true
        val im = app.getSystemService(Context.INPUT_SERVICE) as? InputManager ?: return
        inputManager = im
        UiStrings.install(app)

        mainHandler.post {
            refreshConnectedDevices(im)
            im.registerInputDeviceListener(object : InputManager.InputDeviceListener {
                override fun onInputDeviceAdded(deviceId: Int) {
                    val device = InputDevice.getDevice(deviceId) ?: return
                    if (!ExternalController.isGameController(device)) return
                    val name = cleanDeviceName(device.name)
                    trackedDevices[deviceId] = name
                    controllerConnected.value = trackedDevices.isNotEmpty()
                    if (shouldAnnounce("add:$name")) {
                        showControllerPopup(name, connected = true)
                    }
                }

                override fun onInputDeviceRemoved(deviceId: Int) {
                    val removedName = trackedDevices.remove(deviceId)
                    refreshConnectedDevices(im)
                    if (removedName != null && trackedDevices.values.none { it == removedName }) {
                        if (shouldAnnounce("rem:$removedName")) {
                            showControllerPopup(removedName, connected = false)
                        }
                    }
                }

                override fun onInputDeviceChanged(deviceId: Int) {
                    val device = InputDevice.getDevice(deviceId)
                    if (device != null && ExternalController.isGameController(device)) {
                        trackedDevices[deviceId] = cleanDeviceName(device.name)
                    } else {
                        trackedDevices.remove(deviceId)
                    }
                    controllerConnected.value = trackedDevices.isNotEmpty()
                }
            }, mainHandler)
        }
    }

    private fun refreshConnectedDevices(im: InputManager) {
        val currentIds = im.inputDeviceIds
        val validIds = HashSet<Int>()
        for (id in currentIds) {
            val device = InputDevice.getDevice(id)
            if (device != null && ExternalController.isGameController(device)) {
                validIds.add(id)
                if (!trackedDevices.containsKey(id)) {
                    trackedDevices[id] = cleanDeviceName(device.name)
                }
            }
        }
        val toRemove = trackedDevices.keys.filter { it !in validIds }
        for (id in toRemove) trackedDevices.remove(id)
        controllerConnected.value = trackedDevices.isNotEmpty()
    }

    private fun cleanDeviceName(raw: String?): String {
        val cleaned = raw?.trim().orEmpty()
        return if (cleaned.isNotEmpty()) cleaned else "Controller"
    }

    private fun shouldAnnounce(key: String): Boolean {
        val now = SystemClock.uptimeMillis()
        val prev = recentNotifications[key]
        if (prev != null && now - prev < 1500L) return false
        recentNotifications[key] = now
        return true
    }

    private fun showControllerPopup(deviceName: String, connected: Boolean) {
        val activity = ForegroundActivityTracker.current as? ComponentActivity ?: return
        if (activity.isFinishing || activity.isDestroyed || isExcludedUiControllerActivity(activity)) return
        UiStrings.install(activity)

        dismissActivePopup()
        var visible by mutableStateOf(false)
        val composeView = ComposeView(activity).apply {
            setContent {
                LaunchedEffect(Unit) { visible = true }
                AnimatedVisibility(
                    visible = visible,
                    enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { -it / 2 },
                    exit = fadeOut(tween(180)) + slideOutVertically(tween(180)) { -it / 2 }
                ) {
                    ControllerToastBanner(deviceName = deviceName, connected = connected)
                }
            }
        }
        val container = object : FrameLayout(activity) {
            override fun onAttachedToWindow() {
                rootView.setViewTreeLifecycleOwner(activity)
                rootView.setViewTreeViewModelStoreOwner(activity)
                rootView.setViewTreeSavedStateRegistryOwner(activity)
                super.onAttachedToWindow()
            }
        }
        container.addView(
            composeView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val popup = PopupWindow(
            container,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            false
        ).apply {
            isTouchable = false
            isOutsideTouchable = false
            isClippingEnabled = false
            animationStyle = 0
            windowLayoutType = WindowManager.LayoutParams.TYPE_APPLICATION_SUB_PANEL
        }

        val topOffset = (16 * activity.resources.displayMetrics.density).toInt()
        runCatching {
            popup.showAtLocation(
                activity.window.decorView,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
                0,
                topOffset
            )
        }.onFailure {
            return
        }
        activePopupRef = WeakReference(popup)
        activePopupActivityRef = WeakReference(activity)

        val dismiss = Runnable {
            visible = false
            mainHandler.postDelayed({
                runCatching { if (popup.isShowing) popup.dismiss() }
                if (activePopupRef?.get() === popup) {
                    activePopupRef = null
                    activePopupActivityRef = null
                }
            }, 200L)
        }
        dismissRunnable = dismiss
        mainHandler.postDelayed(dismiss, if (connected) 3000L else 2200L)
    }

    private fun dismissActivePopup() {
        dismissRunnable?.let { mainHandler.removeCallbacks(it) }
        dismissRunnable = null
        activePopupRef?.get()?.let { popup ->
            runCatching { if (popup.isShowing) popup.dismiss() }
        }
        activePopupRef = null
        activePopupActivityRef = null
    }
}

@Composable
private fun ControllerToastBanner(deviceName: String, connected: Boolean) {
    val accent = if (connected) Color(0xFF338FFF) else Color(0xFF94A3B8)
    Surface(
        modifier = Modifier
            .statusBarsPadding()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF0E1726).copy(alpha = 0.95f),
        border = BorderStroke(1.2.dp, accent.copy(alpha = 0.65f)),
        shadowElevation = 10.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(accent.copy(alpha = 0.18f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Outlined.SportsEsports,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = uiStr(if (connected) R.string.controller_connected_title else R.string.controller_disconnected_title),
                    color = Color(0xFFF1F5FC),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    text = if (connected) "$deviceName · ${uiStr(R.string.controller_connected_hint)}" else deviceName,
                    color = Color(0xFFB6C1D1),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun isExcludedUiControllerActivity(activity: Activity): Boolean =
    activity is XServerDisplayActivity ||
        activity is ControlsEditorActivity ||
        activity is ExternalControllerBindingsActivity ||
        activity is BigPictureActivity

object UiControllerWindowHook {
    private val wrappedWindows = WeakHashMap<Window, ControllerWindowCallback>()

    @JvmStatic
    fun attach(activity: Activity) {
        if (isExcludedUiControllerActivity(activity)) return
        val window = activity.window ?: return
        attachWindow(activity, window)
    }

    @JvmStatic
    fun attachWindow(activity: Activity, window: Window) {
        if (isExcludedUiControllerActivity(activity)) return
        val current = window.callback ?: return
        if (current is ControllerWindowCallback) return
        val wrapper = ControllerWindowCallback(activity, window, current)
        wrappedWindows[window] = wrapper
        window.callback = wrapper
    }

    @JvmStatic
    fun onPaused(activity: Activity) {
        val window = activity.window ?: return
        wrappedWindows[window]?.clearStickRepeat()
    }
}

private class ControllerWindowCallback(
    private val activity: Activity,
    private val window: Window,
    private val wrapped: Window.Callback
) : Window.Callback by wrapped {

    private val handler = Handler(Looper.getMainLooper())
    private var bDown = false
    private var aConsumedDown = false
    private var lastHardwareDpadAt = 0L
    private var heldStickKey = 0
    private var heldStickDeviceId = -1
    private var heldStickSource = InputDevice.SOURCE_DPAD

    private val repeatRunnable = object : Runnable {
        override fun run() {
            if (heldStickKey != 0 && !activity.isFinishing && !activity.isDestroyed) {
                emitSyntheticDpad(heldStickKey, heldStickDeviceId, heldStickSource)
                handler.postDelayed(this, 165L)
            }
        }
    }

    fun clearStickRepeat() {
        heldStickKey = 0
        handler.removeCallbacks(repeatRunnable)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        if (!hasFocus) clearStickRepeat()
        wrapped.onWindowFocusChanged(hasFocus)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val isController = ExternalController.isControllerKeyEvent(event) || KeyEvent.isGamepadButton(code)
        if (!isController) {
            if (code in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT && event.action == KeyEvent.ACTION_DOWN) {
                lastHardwareDpadAt = SystemClock.uptimeMillis()
            }
            return wrapped.dispatchKeyEvent(event)
        }

        if (code in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT && event.action == KeyEvent.ACTION_DOWN) {
            lastHardwareDpadAt = SystemClock.uptimeMillis()
        }

        when (code) {
            KeyEvent.KEYCODE_BUTTON_B -> {
                if (window !== activity.window) {
                    val backEvent = KeyEvent(
                        event.downTime,
                        event.eventTime,
                        event.action,
                        KeyEvent.KEYCODE_BACK,
                        event.repeatCount,
                        event.metaState,
                        event.deviceId,
                        event.scanCode,
                        event.flags,
                        event.source
                    )
                    return wrapped.dispatchKeyEvent(backEvent)
                }
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (event.repeatCount == 0) bDown = true
                    return true
                }
                if (event.action == KeyEvent.ACTION_UP) {
                    val trigger = bDown
                    bDown = false
                    if (trigger && !event.isCanceled) {
                        if (!UiControllerActionBus.dispatch(UiGamepadAction.Back, window)) {
                            if (activity is ComponentActivity) activity.onBackPressedDispatcher.onBackPressed()
                            else @Suppress("DEPRECATION") activity.onBackPressed()
                        }
                    }
                    return true
                }
            }

            KeyEvent.KEYCODE_BUTTON_A -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (event.repeatCount == 0 && UiControllerActionBus.dispatch(UiGamepadAction.ActionA, window)) {
                        aConsumedDown = true
                        return true
                    }
                    aConsumedDown = false
                } else if (event.action == KeyEvent.ACTION_UP && aConsumedDown) {
                    aConsumedDown = false
                    return true
                }
                val remapped = KeyEvent(
                    event.downTime,
                    event.eventTime,
                    event.action,
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    event.repeatCount,
                    event.metaState,
                    event.deviceId,
                    event.scanCode,
                    event.flags,
                    event.source
                )
                return wrapped.dispatchKeyEvent(remapped)
            }

            KeyEvent.KEYCODE_BUTTON_L1 -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    if (UiControllerActionBus.dispatch(UiGamepadAction.PrevTab, window)) return true
                    if (window === activity.window && cycleMainTab(activity, -1)) return true
                }
                if (event.action == KeyEvent.ACTION_UP) return true
            }

            KeyEvent.KEYCODE_BUTTON_R1 -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    if (UiControllerActionBus.dispatch(UiGamepadAction.NextTab, window)) return true
                    if (window === activity.window && cycleMainTab(activity, 1)) return true
                }
                if (event.action == KeyEvent.ACTION_UP) return true
            }

            KeyEvent.KEYCODE_BUTTON_X -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    if (UiControllerActionBus.dispatch(UiGamepadAction.ActionX, window)) return true
                }
                if (event.action == KeyEvent.ACTION_UP) return true
            }

            KeyEvent.KEYCODE_BUTTON_Y -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    if (UiControllerActionBus.dispatch(UiGamepadAction.ActionY, window)) return true
                }
                if (event.action == KeyEvent.ACTION_UP) return true
            }

            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    if (UiControllerActionBus.dispatch(UiGamepadAction.Menu, window)) return true
                }
            }

            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (event.action == KeyEvent.ACTION_DOWN && UiControllerActionBus.dispatch(UiGamepadAction.DpadLeft, window)) return true
                ensureWindowHasFocus()
            }

            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (event.action == KeyEvent.ACTION_DOWN && UiControllerActionBus.dispatch(UiGamepadAction.DpadRight, window)) return true
                ensureWindowHasFocus()
            }

            KeyEvent.KEYCODE_DPAD_UP -> {
                if (event.action == KeyEvent.ACTION_DOWN && UiControllerActionBus.dispatch(UiGamepadAction.DpadUp, window)) return true
                ensureWindowHasFocus()
            }

            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (event.action == KeyEvent.ACTION_DOWN && UiControllerActionBus.dispatch(UiGamepadAction.DpadDown, window)) return true
                ensureWindowHasFocus()
            }
        }

        return wrapped.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val isJoystick = event.isFromSource(InputDevice.SOURCE_JOYSTICK) && !event.isFromSource(InputDevice.SOURCE_MOUSE)
        if (isJoystick && event.actionMasked == MotionEvent.ACTION_MOVE) {
            val ax = event.getAxisValue(MotionEvent.AXIS_X)
            val ay = event.getAxisValue(MotionEvent.AXIS_Y)
            val hx = event.getAxisValue(MotionEvent.AXIS_HAT_X)
            val hy = event.getAxisValue(MotionEvent.AXIS_HAT_Y)

            val recentHardwareDpad = SystemClock.uptimeMillis() - lastHardwareDpadAt < 80L
            val useX = if (abs(hx) >= 0.55f && !recentHardwareDpad) hx else ax
            val useY = if (abs(hy) >= 0.55f && !recentHardwareDpad) hy else ay

            val nextKey = when {
                abs(useX) >= abs(useY) && useX <= -0.55f -> KeyEvent.KEYCODE_DPAD_LEFT
                abs(useX) >= abs(useY) && useX >= 0.55f -> KeyEvent.KEYCODE_DPAD_RIGHT
                abs(useY) > abs(useX) && useY <= -0.55f -> KeyEvent.KEYCODE_DPAD_UP
                abs(useY) > abs(useX) && useY >= 0.55f -> KeyEvent.KEYCODE_DPAD_DOWN
                else -> 0
            }

            if (nextKey != heldStickKey) {
                clearStickRepeat()
                heldStickKey = nextKey
                heldStickDeviceId = event.deviceId
                heldStickSource = event.source
                if (nextKey != 0) {
                    emitSyntheticDpad(nextKey, event.deviceId, event.source)
                    handler.postDelayed(repeatRunnable, 340L)
                }
            }
            if (nextKey != 0) return true
        }
        return wrapped.dispatchGenericMotionEvent(event)
    }

    private fun emitSyntheticDpad(keyCode: Int, deviceId: Int, source: Int) {
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, 0, deviceId, 0, 0, source)
        val up = KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, 0, deviceId, 0, 0, source)
        dispatchKeyEvent(down)
        dispatchKeyEvent(up)
    }

    private fun ensureWindowHasFocus() {
        val decor = window.decorView
        if (window.currentFocus == null) {
            decor.requestFocus()
        }
    }
}

private fun cycleMainTab(activity: Activity, delta: Int): Boolean {
    if (activity !is MainActivity) return false
    val fm = activity.supportFragmentManager
    if (fm.backStackEntryCount > 0) return false
    val current = activity.visibleMainFragment ?: return false
    val tabs = listOf(
        R.id.main_menu_shortcuts,
        R.id.main_menu_containers,
        R.id.main_menu_input_controls,
        R.id.main_menu_settings
    )
    val currentIndex = when (current) {
        is com.winlator.cmod.ShortcutsFragment -> 0
        is com.winlator.cmod.ContainersFragment -> 1
        is com.winlator.cmod.InputControlsFragment -> 2
        is com.winlator.cmod.SettingsFragment -> 3
        else -> return false
    }
    val nextIndex = (currentIndex + delta + tabs.size) % tabs.size
    activity.navigateToMainDestination(tabs[nextIndex])
    return true
}

/** Draws a crisp SteamOS-style focus ring + subtle press/hover feedback for Modifier.clickable() nodes. */
object SteamFocusIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): androidx.compose.ui.node.DelegatableNode =
        SteamFocusNode(interactionSource)

    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = System.identityHashCode(this)
}

private class SteamFocusNode(
    private val interactionSource: InteractionSource
) : Modifier.Node(), DrawModifierNode {
    private var isPressed = false
    private var isFocused = false
    private var isHovered = false

    override fun onAttach() {
        coroutineScope.launch {
            var pressCount = 0
            var focusCount = 0
            var hoverCount = 0
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> pressCount++
                    is PressInteraction.Release, is PressInteraction.Cancel -> pressCount = (pressCount - 1).coerceAtLeast(0)
                    is FocusInteraction.Focus -> focusCount++
                    is FocusInteraction.Unfocus -> focusCount = (focusCount - 1).coerceAtLeast(0)
                    is HoverInteraction.Enter -> hoverCount++
                    is HoverInteraction.Exit -> hoverCount = (hoverCount - 1).coerceAtLeast(0)
                }
                isPressed = pressCount > 0
                isFocused = focusCount > 0
                isHovered = hoverCount > 0
                invalidateDraw()
            }
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (isPressed) {
            drawRect(color = Color.White.copy(alpha = 0.14f), size = size)
        } else if (isHovered) {
            drawRect(color = Color.White.copy(alpha = 0.06f), size = size)
        }
        if (isFocused) {
            val stroke = 2.dp.toPx()
            val inset = stroke / 2f
            val radius = 12.dp.toPx()
            drawRect(color = Color(0xFF338FFF).copy(alpha = 0.12f), size = size)
            drawRoundRect(
                color = Color(0xFF6BB4FF),
                topLeft = Offset(inset, inset),
                size = Size((size.width - stroke).coerceAtLeast(0f), (size.height - stroke).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(radius, radius),
                style = Stroke(stroke)
            )
        }
    }
}

fun Modifier.gamepadFocusRing(
    cornerRadius: Dp = 14.dp,
    focusColor: Color? = null,
    scaleOnFocus: Float = 1f
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val primary = MaterialTheme.colorScheme.primary
    val resolvedColor = focusColor ?: if (primary.red * 0.299f + primary.green * 0.587f + primary.blue * 0.114f < 0.22f) {
        Color.White.copy(alpha = 0.90f)
    } else {
        primary
    }
    this
        .onFocusChanged { focused = it.isFocused }
        .graphicsLayer {
            if (focused && scaleOnFocus != 1f) {
                scaleX = scaleOnFocus
                scaleY = scaleOnFocus
            }
        }
        .drawWithContent {
            drawContent()
            if (focused) {
                val stroke = 2.2.dp.toPx()
                val inset = stroke / 2f
                val r = cornerRadius.toPx()
                drawRoundRect(
                    color = resolvedColor,
                    topLeft = Offset(inset, inset),
                    size = Size((size.width - stroke).coerceAtLeast(0f), (size.height - stroke).coerceAtLeast(0f)),
                    cornerRadius = CornerRadius(r, r),
                    style = Stroke(stroke)
                )
            }
        }
}

fun Modifier.composeDialogGamepadBridge(onBack: (() -> Unit)? = null): Modifier = onPreviewKeyEvent { keyEvent ->
    val native = keyEvent.nativeKeyEvent
    val code = native.keyCode
    if (keyEvent.type == KeyEventType.KeyUp && code == KeyEvent.KEYCODE_BUTTON_B && !native.isCanceled) {
        if (!UiControllerActionBus.dispatch(UiGamepadAction.Back)) {
            onBack?.invoke()
        }
        onBack != null
    } else if (keyEvent.type == KeyEventType.KeyDown && code == KeyEvent.KEYCODE_BUTTON_B) {
        onBack != null
    } else {
        false
    }
}

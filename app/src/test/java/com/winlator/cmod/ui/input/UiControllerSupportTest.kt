package com.winlator.cmod.ui.input

import android.app.Activity
import android.view.InputDevice
import android.view.KeyEvent
import com.winlator.cmod.BigPictureActivity
import com.winlator.cmod.ControlsEditorActivity
import com.winlator.cmod.XServerDisplayActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class UiControllerSupportTest {

    @Test
    fun actionBusDispatchesLifoAndStopsWhenConsumed() {
        val log = mutableListOf<String>()
        val u1 = UiControllerActionBus.register { action ->
            log.add("bottom:$action")
            false
        }
        val u2 = UiControllerActionBus.register { action ->
            log.add("top:$action")
            action == UiGamepadAction.ActionX
        }
        try {
            assertTrue(UiControllerActionBus.dispatch(UiGamepadAction.ActionX))
            assertEquals(listOf("top:ActionX"), log)

            log.clear()
            assertFalse(UiControllerActionBus.dispatch(UiGamepadAction.ActionY))
            assertEquals(listOf("top:ActionY", "bottom:ActionY"), log)
        } finally {
            u2()
            u1()
        }
    }

    @Test
    fun windowHookWrapsUiActivityAndMapsGamepadKeys() {
        Robolectric.buildActivity(Activity::class.java).setup().use { controller ->
            val activity = controller.get()
            val original = activity.window.callback
            UiControllerWindowHook.attach(activity)
            val wrapped = activity.window.callback
            assertNotSame(original, wrapped)

            // Calling attach again is idempotent.
            UiControllerWindowHook.attach(activity)
            assertSame(wrapped, activity.window.callback)

            val received = mutableListOf<UiGamepadAction>()
            val unregister = UiControllerActionBus.register { action ->
                received.add(action)
                true
            }
            try {
                val l1Down = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_L1, 0, 0, 1, 0, 0, InputDevice.SOURCE_GAMEPAD)
                assertTrue(wrapped.dispatchKeyEvent(l1Down))
                assertEquals(listOf(UiGamepadAction.PrevTab), received)

                val bDown = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B, 0, 0, 1, 0, 0, InputDevice.SOURCE_GAMEPAD)
                val bUp = KeyEvent(0L, 0L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_B, 0, 0, 1, 0, 0, InputDevice.SOURCE_GAMEPAD)
                assertTrue(wrapped.dispatchKeyEvent(bDown))
                assertTrue(wrapped.dispatchKeyEvent(bUp))
                assertEquals(listOf(UiGamepadAction.PrevTab, UiGamepadAction.Back), received)
            } finally {
                unregister()
            }
        }
    }

    @Test
    fun windowHookSkipsInGameAndEditorActivities() {
        Robolectric.buildActivity(XServerDisplayActivity::class.java).create().use { controller ->
            val activity = controller.get()
            val original = activity.window.callback
            UiControllerWindowHook.attach(activity)
            assertSame(original, activity.window.callback)
        }
        Robolectric.buildActivity(ControlsEditorActivity::class.java).create().use { controller ->
            val activity = controller.get()
            val original = activity.window.callback
            UiControllerWindowHook.attach(activity)
            assertSame(original, activity.window.callback)
        }
        Robolectric.buildActivity(BigPictureActivity::class.java).create().use { controller ->
            val activity = controller.get()
            val original = activity.window.callback
            UiControllerWindowHook.attach(activity)
            assertSame(original, activity.window.callback)
        }
    }
}

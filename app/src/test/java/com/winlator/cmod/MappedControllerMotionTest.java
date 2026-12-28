package com.winlator.cmod;

import android.content.Context;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;

import com.winlator.cmod.inputcontrols.Binding;
import com.winlator.cmod.inputcontrols.ControlsProfile;
import com.winlator.cmod.inputcontrols.ExternalController;
import com.winlator.cmod.inputcontrols.ExternalControllerBinding;
import com.winlator.cmod.inputcontrols.FakeInputWriter;
import com.winlator.cmod.widget.InputControlsView;
import com.winlator.cmod.winhandler.WinHandler;
import com.winlator.cmod.xserver.Drawable;
import com.winlator.cmod.xserver.ScreenInfo;
import com.winlator.cmod.xserver.XServer;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.InputDeviceBuilder;
import org.robolectric.shadows.ShadowInputDevice;

import java.io.File;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {
        MappedControllerMotionTest.TestShadowInputDevice.class,
        MappedControllerMotionTest.DrawableShadow.class
})
public class MappedControllerMotionTest {
    private static final int PAD_ID = 7;

    @Implements(value = Drawable.class, isInAndroidSdk = false)
    public static class DrawableShadow {
        @Implementation protected static void __staticInitializer__() {}
        @Implementation protected static long allocate(int w, int h, int f) { return 1L; }
    }

    @Implements(InputDevice.class)
    public static class TestShadowInputDevice extends ShadowInputDevice {
        static InputDevice activeDevice;

        @Implementation
        protected static InputDevice getDevice(int id) {
            return activeDevice != null && activeDevice.getId() == id ? activeDevice : null;
        }

        @Implementation
        protected static int[] getDeviceIds() {
            return activeDevice != null ? new int[]{activeDevice.getId()} : new int[0];
        }
    }

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private XServerDisplayActivity activity;
    private InputControlsView inputControlsView;
    private WinHandler winHandler;
    private ControlsProfile profile;
    private InputDevice padDevice;
    private File fakeInputDir;

    @Before
    public void setUp() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        padDevice = InputDeviceBuilder.newBuilder()
                .setId(PAD_ID)
                .setName("GameSir X4 Aileron")
                .setDescriptor("gamesir-x4-test")
                .setExternal(true)
                .setSources(InputDevice.SOURCE_GAMEPAD | InputDevice.SOURCE_JOYSTICK)
                .addMotionRange(MotionEvent.AXIS_X, InputDevice.SOURCE_JOYSTICK, -1f, 1f, 0f, 0f, 0f)
                .addMotionRange(MotionEvent.AXIS_Y, InputDevice.SOURCE_JOYSTICK, -1f, 1f, 0f, 0f, 0f)
                .addMotionRange(MotionEvent.AXIS_HAT_X, InputDevice.SOURCE_JOYSTICK, -1f, 1f, 0f, 0f, 0f)
                .addMotionRange(MotionEvent.AXIS_HAT_Y, InputDevice.SOURCE_JOYSTICK, -1f, 1f, 0f, 0f, 0f)
                .addMotionRange(MotionEvent.AXIS_LTRIGGER, InputDevice.SOURCE_JOYSTICK, 0f, 1f, 0f, 0f, 0f)
                .build();
        TestShadowInputDevice.activeDevice = padDevice;

        activity = Robolectric.buildActivity(XServerDisplayActivity.class).get();
        activity.getWindow().getDecorView();
        XServer xServer = new XServer(new ScreenInfo("1280x720"), "", null);
        winHandler = new WinHandler(activity);
        fakeInputDir = tmp.newFolder("fakeinput");
        winHandler.setFakeInputPath(fakeInputDir.getAbsolutePath());
        xServer.setWinHandler(winHandler);

        inputControlsView = new InputControlsView(ctx);
        inputControlsView.setXServer(xServer);
        // Simulate focus stolen by touchpadView after restorePointerAfterSidebar()
        inputControlsView.clearFocus();
        inputControlsView.setVisibility(View.GONE);

        profile = new ControlsProfile(ctx, 1);
        inputControlsView.setProfile(profile);

        setField(activity, "inputControlsView", inputControlsView);
        setField(activity, "winHandler", winHandler);
        setField(activity, "xServer", xServer);
    }

    @After
    public void tearDown() {
        if (winHandler != null) winHandler.closeFakeInputWriter();
        TestShadowInputDevice.activeDevice = null;
    }

    @Test
    public void mappedStickAndHatMotionReachesInputControlsViewWithoutFocus() throws Exception {
        ExternalController controller = profile.addController(padDevice.getDescriptor());
        bind(controller, ExternalControllerBinding.AXIS_X_NEGATIVE, Binding.GAMEPAD_LEFT_THUMB_LEFT);
        bind(controller, ExternalControllerBinding.AXIS_X_POSITIVE, Binding.GAMEPAD_LEFT_THUMB_RIGHT);
        bind(controller, KeyEvent.KEYCODE_DPAD_LEFT, Binding.GAMEPAD_DPAD_LEFT);
        bind(controller, KeyEvent.KEYCODE_DPAD_RIGHT, Binding.GAMEPAD_DPAD_RIGHT);

        MotionEvent stickEv = joystickEvent(0.75f, 0f, 0f, 0f);
        MotionEvent hatEv = joystickEvent(0f, 0f, -1.0f, 0f);
        try {
            assertTrue(activity.dispatchGenericMotionEvent(stickEv));
            assertEquals(0.75f, controller.remappedState.thumbLX, 0.001f);

            assertTrue(activity.dispatchGenericMotionEvent(hatEv));
            assertTrue(controller.remappedState.dpad[3]);
            assertFalse(controller.remappedState.dpad[1]);
        } finally {
            stickEv.recycle();
            hatEv.recycle();
        }

        List<short[]> events = readEvents(new File(fakeInputDir, "event0"));
        assertTrue(hasEvent(events, FakeInputWriter.EV_ABS, FakeInputWriter.ABS_X, (int) (0.75f * 32767)));
        assertTrue(hasEvent(events, FakeInputWriter.EV_ABS, FakeInputWriter.ABS_HAT0X, -1));

        // Handled mapped motion must NOT fall through to WinHandler.onGenericMotionEvent
        Field controllersField = WinHandler.class.getDeclaredField("controllers");
        controllersField.setAccessible(true);
        assertTrue(((java.util.Map<?, ?>) controllersField.get(winHandler)).isEmpty());
    }

    @Test
    public void directOppositeAxisFlipReleasesPreviousDirection() {
        ExternalController controller = profile.addController(padDevice.getDescriptor());
        bind(controller, KeyEvent.KEYCODE_DPAD_LEFT, Binding.GAMEPAD_DPAD_LEFT);
        bind(controller, KeyEvent.KEYCODE_DPAD_RIGHT, Binding.GAMEPAD_DPAD_RIGHT);

        MotionEvent left = joystickEvent(0f, 0f, -1.0f, 0f);
        MotionEvent right = joystickEvent(0f, 0f, 1.0f, 0f);
        try {
            assertTrue(activity.dispatchGenericMotionEvent(left));
            assertTrue(controller.remappedState.dpad[3]);
            assertFalse(controller.remappedState.dpad[1]);

            assertTrue(activity.dispatchGenericMotionEvent(right));
            assertFalse(controller.remappedState.dpad[3]);
            assertTrue(controller.remappedState.dpad[1]);
        } finally {
            left.recycle();
            right.recycle();
        }
    }

    @Test
    public void unboundKeyEventDoesNotWipeMappedRemappedState() throws Exception {
        ExternalController controller = profile.addController(padDevice.getDescriptor());
        bind(controller, KeyEvent.KEYCODE_BUTTON_A, Binding.GAMEPAD_BUTTON_A);

        KeyEvent aDown = new KeyEvent(1, 1, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A,
                0, 0, PAD_ID, 0, 0, InputDevice.SOURCE_GAMEPAD);
        assertTrue(activity.dispatchKeyEvent(aDown));
        assertTrue(controller.remappedState.isPressed(ExternalController.IDX_BUTTON_A));

        File evFile = new File(fakeInputDir, "event0");
        long sizeBeforeUnbound = evFile.length();

        // Unbound B hits WinHandler.onKeyEvent with WinHandler's own ExternalController (zeroed remappedState)
        KeyEvent bDown = new KeyEvent(2, 2, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B,
                0, 0, PAD_ID, 0, 0, InputDevice.SOURCE_GAMEPAD);
        assertTrue(activity.dispatchKeyEvent(bDown));

        // Must NOT have emitted BTN_A=0 release onto event0
        byte[] all = Files.readAllBytes(evFile.toPath());
        List<short[]> appended = parseEvents(all, (int) sizeBeforeUnbound);
        assertFalse(hasEvent(appended, FakeInputWriter.EV_KEY, FakeInputWriter.BTN_A, 0));
    }

    @Test
    public void controllerWithZeroBindingsFallsThroughToRawWinHandler() throws Exception {
        // Profile lists the controller but has 0 bindings -> raw passthrough must keep working
        ExternalController controller = profile.addController(padDevice.getDescriptor());
        assertEquals(0, controller.getControllerBindingCount());

        MotionEvent ev = joystickEvent(0.6f, 0f, 0f, 0f);
        try {
            assertFalse(inputControlsView.onGenericMotionEvent(ev));
            assertTrue(activity.dispatchGenericMotionEvent(ev));
        } finally {
            ev.recycle();
        }

        List<short[]> events = readEvents(new File(fakeInputDir, "event0"));
        assertTrue(hasEvent(events, FakeInputWriter.EV_ABS, FakeInputWriter.ABS_X, (int) (0.6f * 32767)));
    }

    @Test
    public void partialAnalogTriggerBindingPreservesSmoothValue() throws Exception {
        ExternalController controller = profile.addController(padDevice.getDescriptor());
        bind(controller, KeyEvent.KEYCODE_BUTTON_L2, Binding.GAMEPAD_BUTTON_L2);

        MotionEvent ev1 = joystickEvent(0f, 0f, 0f, 0.5f);
        MotionEvent ev2 = joystickEvent(0f, 0f, 0f, 0.6f);
        try {
            assertTrue(activity.dispatchGenericMotionEvent(ev1));
            assertEquals(0.5f, controller.remappedState.triggerL, 0.001f);

            File evFile = new File(fakeInputDir, "event0");
            long sizeAfterFirst = evFile.length();

            assertTrue(activity.dispatchGenericMotionEvent(ev2));
            assertEquals(0.6f, controller.remappedState.triggerL, 0.001f);

            byte[] all = Files.readAllBytes(evFile.toPath());
            List<short[]> secondBatch = parseEvents(all, (int) sizeAfterFirst);
            assertTrue(hasEvent(secondBatch, FakeInputWriter.EV_ABS, FakeInputWriter.ABS_BRAKE, (int) (0.6f * 255)));
            assertFalse(hasEvent(secondBatch, FakeInputWriter.EV_ABS, FakeInputWriter.ABS_BRAKE, 0));
        } finally {
            ev1.recycle();
            ev2.recycle();
        }
    }

    private static void bind(ExternalController controller, int keyCode, Binding binding) {
        ExternalControllerBinding b = new ExternalControllerBinding();
        b.setKeyCode(keyCode);
        b.setBinding(binding);
        controller.addControllerBinding(b);
    }

    private MotionEvent joystickEvent(float axisX, float axisY, float hatX, float triggerL) {
        MotionEvent.PointerProperties[] props = new MotionEvent.PointerProperties[]{new MotionEvent.PointerProperties()};
        props[0].id = 0;
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[]{new MotionEvent.PointerCoords()};
        coords[0].setAxisValue(MotionEvent.AXIS_X, axisX);
        coords[0].setAxisValue(MotionEvent.AXIS_Y, axisY);
        coords[0].setAxisValue(MotionEvent.AXIS_HAT_X, hatX);
        coords[0].setAxisValue(MotionEvent.AXIS_LTRIGGER, triggerL);
        MotionEvent ev = MotionEvent.obtain(1, 1, MotionEvent.ACTION_MOVE, 1, props, coords,
                0, 0, 1f, 1f, PAD_ID, 0, InputDevice.SOURCE_JOYSTICK, 0);
        shadowOf(ev).setDevice(padDevice);
        return ev;
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Field f = XServerDisplayActivity.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private static List<short[]> readEvents(File file) throws Exception {
        return parseEvents(Files.readAllBytes(file.toPath()), 0);
    }

    private static List<short[]> parseEvents(byte[] data, int offset) {
        List<short[]> out = new ArrayList<>();
        ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        for (int pos = offset; pos + 24 <= data.length; pos += 24) {
            short type = buf.getShort(pos + 16);
            short code = buf.getShort(pos + 18);
            int value = buf.getInt(pos + 20);
            out.add(new short[]{type, code, (short) value, (short) (value >> 16)});
        }
        return out;
    }

    private static boolean hasEvent(List<short[]> events, short type, short code, int expectedVal) {
        for (short[] e : events) {
            int val = (e[2] & 0xFFFF) | (e[3] << 16);
            if (e[0] == type && e[1] == code && val == expectedVal) return true;
        }
        return false;
    }
}

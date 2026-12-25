package com.winlator.cmod.ui;

import android.content.Context;
import android.widget.SeekBar;
import android.widget.EditText;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.DisplayXPresentModeTest;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = DisplayXPresentModeTest.GpuShadow.class)
public class FpsLimiterPresetsTest {
    private FpsLimiterControl control() {
        Context context = RuntimeEnvironment.getApplication();
        UiStrings.install(context);
        return new FpsLimiterControl(context);
    }

    @Test public void sliderAndInlineCustomValuesUseTheSameEffectiveLimit() {
        FpsLimiterControl control = control();
        SeekBar slider = ReflectionHelpers.getField(control, "slider");
        EditText custom = ReflectionHelpers.getField(control, "customValue");
        for (int[] step : new int[][]{{6,30},{8,40},{12,60},{0,0},{18,90}}) {
            slider.setProgress(step[0]);
            assertEquals(step[1], (int) ReflectionHelpers.callInstanceMethod(control, "getChosenLimit"));
            assertEquals(android.view.View.GONE, custom.getVisibility());
        }
        slider.setProgress(slider.getMax());
        assertEquals(android.view.View.VISIBLE, custom.getVisibility());
        custom.setText("73");
        assertEquals(73, (int) ReflectionHelpers.callInstanceMethod(control, "getChosenLimit"));
        custom.setText("5000");
        assertEquals(1000, (int) ReflectionHelpers.callInstanceMethod(control, "getChosenLimit"));
        slider.setProgress(0);
        assertEquals(0, (int) ReflectionHelpers.callInstanceMethod(control, "getChosenLimit"));
    }

    @Test public void savedCustomLimitAndDisabledStateAreRestored() {
        FpsLimiterControl control = control();
        Container container = new Container(1);
        container.putExtra("nativeFpsLimit", "73");
        ReflectionHelpers.callInstanceMethod(control, "loadState",
                ReflectionHelpers.ClassParameter.from(Container.class, container),
                ReflectionHelpers.ClassParameter.from(com.winlator.cmod.container.Shortcut.class, null));
        assertEquals(73, (int) ReflectionHelpers.callInstanceMethod(control, "getChosenLimit"));
        container.putExtra("nativeFpsLimit", "0");
        ReflectionHelpers.callInstanceMethod(control, "loadState",
                ReflectionHelpers.ClassParameter.from(Container.class, container),
                ReflectionHelpers.ClassParameter.from(com.winlator.cmod.container.Shortcut.class, null));
        assertEquals(0, (int) ReflectionHelpers.callInstanceMethod(control, "getChosenLimit"));
    }
}

package com.winlator.cmod.widget;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.content.Context;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = LudashiHudTest.GpuShadow.class)
public class LudashiHudTest {
    @org.robolectric.annotation.Implements(value = com.winlator.cmod.core.GPUInformation.class, isInAndroidSdk = false)
    public static class GpuShadow {
        @org.robolectric.annotation.Implementation protected static void __staticInitializer__() {}
        @org.robolectric.annotation.Implementation protected static String getRenderer(String driver, Context context) { return "Adreno test"; }
    }

    @Test public void completeLayoutsKeepWidthStableWhenFpsAndSensorsChange() {
        Context context = RuntimeEnvironment.getApplication();
        for (int layout = 0; layout < 3; layout++) {
            context.getSharedPreferences(WinlatorHUD.PREFS, Context.MODE_PRIVATE).edit()
                .putInt("complete_layout", layout).commit();
            WinlatorHUD hud = new WinlatorHUD(context);
            hud.setCompleteStyle(true);
            hud.measure(0, 0);
            int width = hud.getMeasuredWidth();
            hud.layout(0, 0, width, hud.getMeasuredHeight());
            hud.draw(new Canvas(Bitmap.createBitmap(width, hud.getMeasuredHeight(), Bitmap.Config.ARGB_8888)));
            hud.onNativeFrames(9999);
            hud.measure(0, 0);
            assertEquals(width, hud.getMeasuredWidth());
            assertTrue(hud.isCompleteStyle());
            hud.setCompleteStyle(false);
            assertFalse(hud.isCompleteStyle());
        }
    }

    @Test public void completeMetricControlsUseTheCollectedMaskAndWhiteValues() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        com.winlator.cmod.ui.UiStrings.install(context);
        WinlatorHUD hud = new WinlatorHUD(context);
        hud.setCompleteStyle(true);
        hud.setCompleteOption(14, true);
        hud.setCompleteOption(6, false);
        assertTrue(WinlatorHUD.isCompleteOptionEnabled(context, 14));
        assertFalse(WinlatorHUD.isCompleteOptionEnabled(context, 6));
        java.lang.reflect.Field title = WinlatorHUD.class.getDeclaredField("completeTitle");
        title.setAccessible(true);
        assertEquals(android.graphics.Color.WHITE, ((android.graphics.Paint) title.get(hud)).getColor());
        assertEquals("Production", context.getString(com.winlator.cmod.R.string.hud_production));
        com.winlator.cmod.ui.CompleteHudOptions panel = new com.winlator.cmod.ui.CompleteHudOptions(context, hud);
        android.widget.LinearLayout metrics = panel.findViewWithTag("winz-complete-options");
        android.widget.CheckBox gpu = (android.widget.CheckBox) ((android.widget.LinearLayout) metrics.getChildAt(3)).getChildAt(0);
        assertFalse(gpu.isChecked());
        gpu.setChecked(true);
        assertTrue(WinlatorHUD.isCompleteOptionEnabled(context, 6));
    }
    @Test public void legacyPresentationPreferenceUsesMeasuredProductionTiming() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        com.winlator.cmod.ui.UiStrings.install(context);
        context.getSharedPreferences(WinlatorHUD.PREFS, Context.MODE_PRIVATE).edit()
            .clear().putInt("complete_source", 2).commit();
        WinlatorHUD hud = new WinlatorHUD(context);
        hud.setCompleteStyle(true);
        long now = System.nanoTime();
        // These intervals deliberately differ from 1000/FPS. Production events
        // remain the source even with the old Presentation preference saved.
        java.lang.reflect.Field intervals = WinlatorHUD.class.getDeclaredField("productionIntervals");
        intervals.setAccessible(true);
        FrameIntervals measured = (FrameIntervals) intervals.get(hud);
        measured.add(now - 60_000_000L);
        measured.add(now - 40_000_000L);
        measured.add(now);
        java.lang.reflect.Field statsTime = WinlatorHUD.class.getDeclaredField("completeStatsTime");
        statsTime.setAccessible(true);
        statsTime.setLong(hud, 0);
        java.lang.reflect.Method snapshot = WinlatorHUD.class.getDeclaredMethod("snapshotComplete");
        snapshot.setAccessible(true);
        snapshot.invoke(hud);
        assertEquals(30f, measured.mean, .001f);
        assertEquals(40f, measured.p99, .001f);
        assertEquals(10f, measured.jitter, .001f);
        java.lang.reflect.Field average = WinlatorHUD.class.getDeclaredField("completeAverage");
        average.setAccessible(true);
        assertEquals("30.0 ms", average.get(hud));
        java.lang.reflect.Field label = WinlatorHUD.class.getDeclaredField("completeSourceLabel");
        label.setAccessible(true);
        assertEquals("Production", label.get(hud));
        // Layout choices and metric checkboxes stay inline; no source selector.
        com.winlator.cmod.ui.CompleteHudOptions panel = new com.winlator.cmod.ui.CompleteHudOptions(context, hud);
        assertEquals(3, panel.getChildCount());
    }

}

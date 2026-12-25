package com.winlator.cmod.widget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, qualifiers = "w1280dp-h720dp-land-mdpi", shadows = LudashiHudTest.GpuShadow.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LudashiHudLayoutTest {
    private WinlatorHUD sample(int layout, int mask) {
        Context context = RuntimeEnvironment.getApplication();
        com.winlator.cmod.ui.UiStrings.install(context);
        context.getSharedPreferences(WinlatorHUD.PREFS, Context.MODE_PRIVATE).edit().clear()
                .putInt("complete_layout", layout).putInt("complete_mask", mask).commit();
        WinlatorHUD hud = new WinlatorHUD(context);
        hud.setCompleteStyle(true);
        String[][] strings = {{"gpuNameLabel", "Adreno 619"}, {"strRend", "DXVK"}, {"strFps", "59"},
                {"strGpu", "26%"}, {"strCpuUsage", "89%"}, {"cpuFrequency", "1.90 GHz (req.)"},
                {"gpuFrequency", "490 MHz"}, {"strRam", "81%"}, {"strPwr", "0.9 W"},
                {"strCpuTemp", "46 °C"}, {"strTmp", "38 °C"}};
        for (String[] entry : strings) ReflectionHelpers.setField(hud, entry[0], entry[1]);
        ReflectionHelpers.setField(hud, "snapGpu", 26); ReflectionHelpers.setField(hud, "snapCpu", 89);
        ReflectionHelpers.setField(hud, "snapRam", 81);
        FrameIntervals history = ReflectionHelpers.getField(hud, "productionIntervals");
        long start = System.nanoTime() - 121 * 16_700_000L;
        for (int i = 0; i <= 120; i++) history.add(start + i * 16_700_000L + (i % 3) * 200_000L);
        ReflectionHelpers.callInstanceMethod(hud, "snapshotComplete");
        hud.setVisibility(View.VISIBLE);
        hud.measure(0, 0); hud.layout(0, 0, hud.getMeasuredWidth(), hud.getMeasuredHeight());
        return hud;
    }

    private Bitmap render(WinlatorHUD hud, String name) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(hud.getWidth(), hud.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap); canvas.drawColor(Color.rgb(50, 55, 65)); hud.draw(canvas);
        String directory = System.getProperty("hud.preview.dir");
        if (directory != null) {
            File folder = new File(directory); folder.mkdirs();
            try (FileOutputStream output = new FileOutputStream(new File(folder, name + ".png"))) {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
            }
        }
        return bitmap;
    }

    @Test public void horizontalAndVerticalKeepVisibleWhiteValuesAndStableWidth() throws Exception {
        for (int layout = 0; layout < 3; layout++) {
            WinlatorHUD hud = sample(layout, 0x7fff);
            Bitmap bitmap = render(hud, layout == 0 ? "vertical" : layout == 1 ? "horizontal" : "minimal");
            int white = 0;
            for (int y = 0; y < bitmap.getHeight(); y += 2) for (int x = 0; x < bitmap.getWidth(); x += 2)
                if ((bitmap.getPixel(x, y) & 0xffffff) == 0xffffff) white++;
            assertTrue("Numeric values must be drawn, not swallowed by onDraw", white > 30);
            int width = hud.getWidth();
            ReflectionHelpers.setField(hud, "strFps", "9999");
            ReflectionHelpers.setField(hud, "cpuFrequency", "3.90 GHz (req.)");
            hud.measure(0, 0); assertEquals(width, hud.getMeasuredWidth());
            bitmap.recycle();
        }
    }

    @Test public void frequencyOnlyRowsRemainVisibleAndDisabledGroupsCollapse() throws Exception {
        WinlatorHUD complete = sample(0, 0xffff);
        WinlatorHUD frequency = sample(0, 1 << 15);
        assertTrue(frequency.getHeight() < complete.getHeight());
        String[] rows = ReflectionHelpers.getField(frequency, "completeRows");
        String[] values = ReflectionHelpers.getField(frequency, "completeValues");
        assertEquals("GPU", rows[0]); assertEquals("490 MHz", values[0]);
        render(frequency, "frequency-only").recycle();
        WinlatorHUD horizontal = sample(1, 0x7fff);
        WinlatorHUD fpsOnly = sample(1, 1);
        assertTrue(fpsOnly.getHeight() < horizontal.getHeight());
    }
    @Test public void narrowParentsFitAndGeneratedFpsRetainsTheOriginalArrowRepresentation() throws Exception {
        WinlatorHUD hud = sample(1, 0x7fff);
        hud.measure(View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.AT_MOST), 0);
        assertTrue(hud.getMeasuredWidth() <= 640);
        hud.layout(0, 0, hud.getMeasuredWidth(), hud.getMeasuredHeight());
        render(hud, "horizontal-narrow").recycle();
        hud.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.AT_MOST), 0);
        assertFalse(ReflectionHelpers.getField(hud, "completeHorizontal"));
        assertTrue(hud.getMeasuredWidth() <= 320);

        WinlatorHUD generated = sample(0, 7);
        ReflectionHelpers.setField(generated, "strFps", "30");
        ReflectionHelpers.setField(generated, "frameGenerationActive", true);
        ReflectionHelpers.setField(generated, "generatedFpsText", " -> 60");
        ReflectionHelpers.setField(generated, "completeStatsTime", 0L);
        ReflectionHelpers.callInstanceMethod(generated, "snapshotComplete");
        assertEquals(" → 60", ReflectionHelpers.getField(generated, "completeTotalText"));
        render(generated, "generated-fps").recycle();
    }
}

package com.winlator.cmod.widget;

import android.content.Context;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;
import java.io.File;
import java.nio.file.Files;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = RenderCacheSettingsTest.GpuShadow.class)
public class RenderCacheSettingsTest {
    @org.robolectric.annotation.Implements(value = com.winlator.cmod.core.GPUInformation.class, isInAndroidSdk = false)
    public static class GpuShadow {
        @org.robolectric.annotation.Implementation protected static void __staticInitializer__() {}
        @org.robolectric.annotation.Implementation protected static String getRenderer(String driver, Context context) { return "Adreno test"; }
    }

    @Test public void shortcutResetAndFpsSettingsStayScopedToTheGame() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        Container container = new Container(45);
        container.setRootDir(Files.createTempDirectory("hud-cache-test").toFile());
        container.putExtra("nativeFpsLimit", "60");
        File first = new File(container.getRootDir(), "first.desktop");
        File second = new File(container.getRootDir(), "second.desktop");
        Files.write(first.toPath(), "[Desktop Entry]\nName=First\nExec=game.exe\n".getBytes());
        Files.write(second.toPath(), "[Desktop Entry]\nName=Second\nExec=game.exe\n".getBytes());
        Shortcut a = new Shortcut(container, first), b = new Shortcut(container, second);
        assertEquals(60, FpsLimitSettings.read(container, a));
        a.putExtra("nativeFpsLimit", "40");
        assertEquals(40, FpsLimitSettings.read(container, a));
        assertEquals(60, FpsLimitSettings.read(container, b));
        container.putExtra("nativeFpsLimiterEnabled", "0");
        assertEquals(40, FpsLimitSettings.read(container, a));
        assertEquals(0, FpsLimitSettings.read(container, b));
        a.putExtra("nativeFpsLimiterEnabled", "0");
        assertEquals(0, FpsLimitSettings.read(container, a));
        File cacheA = RenderCache.directory(context, container.id, a);
        File cacheB = RenderCache.directory(context, container.id, b);
        assertNotEquals(cacheA, cacheB);
        cacheB.mkdirs();
        RenderCache.reset(context, container.id, a);
        assertTrue(new File(cacheA, "xpp-vulkan.reset").isFile());
        assertFalse(new File(cacheB, "xpp-vulkan.reset").exists());
        RenderCache.reset(context, container.id, null);
        assertTrue(new File(cacheB, "xpp-vulkan.reset").isFile());
    }
}

package com.winlator.cmod;

import android.content.Context;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.GPUInformation;
import com.winlator.cmod.fexcore.FEXCorePreset;
import com.winlator.cmod.box64.Box64Preset;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Implementation;
import java.io.File;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = ShortcutGameSettingsIsolationTest.GpuShadow.class)
public class ShortcutGameSettingsIsolationTest {
    @Implements(value = GPUInformation.class, isInAndroidSdk = false)
    public static class GpuShadow {
        @Implementation protected static void __staticInitializer__() {}
        @Implementation protected static String getRenderer(String driver, Context context) { return "Test GPU"; }
    }

    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private File desktop(Container container, String name, String extras) {
        File dir = container.getDesktopDir();
        assertTrue(dir.isDirectory() || dir.mkdirs());
        File file = new File(dir, name + ".desktop");
        assertTrue(FileUtils.writeString(file, "[Desktop Entry]\nName=" + name +
                "\nExec=wine game.exe\n\n[Extra Data]\n" + extras));
        return file;
    }

    @Test public void migrateBeforeContainerEditAndPreserveOverrides() throws Exception {
        Container container = new Container(1);
        container.setRootDir(temporary.newFolder());
        container.setFEXCorePreset(FEXCorePreset.INTERMEDIATE);
        container.setBox64Preset(Box64Preset.COMPATIBILITY);
        container.setEnvVars("A=1 B=2");
        container.putExtra("hudMode", "2");
        container.setScreenSize("800x600");
        container.putExtra("nativeFpsLimit", "60");

        File old = desktop(container, "Old", "box64Preset=" + Box64Preset.PERFORMANCE +
                "\nenvVars=B=3\nnativeFpsLimit=0\n");
        Shortcut.preserveContainerGameSettings(container);
        container.setFEXCorePreset(FEXCorePreset.PERFORMANCE);
        container.setBox64Preset(Box64Preset.STABILITY);
        container.setEnvVars("A=9 C=4");
        container.setScreenSize("1280x720");
        container.putExtra("nativeFpsLimit", "120");

        Shortcut game = new Shortcut(container, old);
        assertEquals(FEXCorePreset.INTERMEDIATE, game.getExtra("fexcorePreset"));
        assertEquals(Box64Preset.PERFORMANCE, game.getExtra("box64Preset"));
        assertEquals("800x600", game.getExtra("screenSize"));
        assertEquals("0", game.getExtra("nativeFpsLimit"));
        assertEquals("A=1 B=3", game.getEffectiveEnvVars());

        game.putExtra("envVars", "");
        game.putExtra("hudMode", "0");
        game.saveData();
        assertEquals("2", container.getExtra("hudMode"));
        Shortcut reloaded = new Shortcut(container, old);
        assertEquals("", reloaded.getEffectiveEnvVars());
        assertEquals("0", reloaded.getExtra("hudMode"));

        Shortcut newer = new Shortcut(container, desktop(container, "New", ""));
        assertEquals(FEXCorePreset.PERFORMANCE, newer.getExtra("fexcorePreset"));
        assertEquals("1280x720", newer.getExtra("screenSize"));
        assertEquals("A=9 C=4", newer.getEffectiveEnvVars());
        Shortcut.preserveContainerGameSettings(container);
        assertEquals("", new Shortcut(container, old).getEffectiveEnvVars());
    }
}

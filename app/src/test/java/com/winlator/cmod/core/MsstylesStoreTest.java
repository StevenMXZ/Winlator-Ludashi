package com.winlator.cmod.core;

import android.content.Context;
import android.net.Uri;
import com.winlator.cmod.xserver.ScreenInfo;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MsstylesStoreTest {
    private File fixture(String color, String background) throws Exception {
        byte[] sections = ("[ColorScheme." + color + "]\n[Size.NormalSize]\n[SysMetrics]\nWindow=" + background + "\n[Other]\n").getBytes(StandardCharsets.UTF_16LE);
        ByteBuffer data = ByteBuffer.allocate(160 + sections.length).order(ByteOrder.LITTLE_ENDIAN);
        data.put(0, (byte) 'M'); data.put(1, (byte) 'Z'); data.putInt(0x3c, 128);
        data.put(128, (byte) 'P'); data.put(129, (byte) 'E');
        data.position(160); data.put(sections);
        File file = File.createTempFile("style-", ".msstyles");
        Files.write(file.toPath(), data.array()); return file;
    }
    @Test public void invalidImportPreservesPreviousThemeAndValidReplacementRefreshesMetadata() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        File first = fixture("Blue", "1 2 3");
        assertEquals("sample", MsstylesStore.importFrom(context, Uri.fromFile(first), "sample.MSSTYLES"));
        assertArrayEquals(new String[]{"Blue", "NormalSize"}, MsstylesStore.getVariants(context, "sample"));
        assertEquals("1 2 3", MsstylesStore.getSysColors(context, "sample").get("Window"));
        String key = WineThemeManager.getApplyKey(context, "msstyles:sample,COLOR,#123456", new ScreenInfo("1280x720"));
        File invalid = File.createTempFile("invalid-style-", ".msstyles");
        Files.write(invalid.toPath(), new byte[]{'M', 'Z', 'x'});
        assertNull(MsstylesStore.importFrom(context, Uri.fromFile(invalid), "sample.msstyles"));
        assertArrayEquals(Files.readAllBytes(first.toPath()), Files.readAllBytes(MsstylesStore.getFile(context, "sample").toPath()));
        File second = fixture("Pink", "4 5 6");
        assertEquals("sample", MsstylesStore.importFrom(context, Uri.fromFile(second), "sample.msstyles"));
        assertEquals("Pink", MsstylesStore.getVariants(context, "sample")[0]);
        assertEquals("4 5 6", MsstylesStore.getSysColors(context, "sample").get("Window"));
        assertNotEquals(key, WineThemeManager.getApplyKey(context, "msstyles:sample,COLOR,#123456", new ScreenInfo("1280x720")));
        assertFalse(MsstylesStore.exists(context, "../../escape"));
        assertNull(new WineThemeManager.ThemeInfo("msstyles:../../escape,COLOR,#123456").msstyles);
    }
}

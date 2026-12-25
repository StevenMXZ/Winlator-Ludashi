package com.winlator.cmod.container;

import android.graphics.Bitmap;
import android.graphics.Color;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = DisplayXPresentModeTest.GpuShadow.class)
public class ShortcutCoverArtTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private Shortcut shortcut(File cover) throws Exception {
        Container container = new Container(1);
        container.setRootDir(temporary.newFolder());
        File desktop = temporary.newFile("game.desktop");
        Files.write(desktop.toPath(), ("[Desktop Entry]\nName=Game\nExec=wine Game.exe\n"
                + "[Extra Data]\ncustomCoverArtPath=" + cover.getPath() + "\n").getBytes(StandardCharsets.UTF_8));
        return new Shortcut(container, desktop);
    }

    private void writeCover(File file) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(12, 18, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.BLUE);
        try (FileOutputStream out = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        }
    }

    @Test public void constructionDoesNotDecodeCoverAndFirstRequestReusesDecodedBitmap() throws Exception {
        File cover = new File(temporary.getRoot(), "cover.png");
        Shortcut game = shortcut(cover);
        // The art becomes available after metadata loading, before the first art request.
        writeCover(cover);
        Bitmap first = game.getCoverArt();
        assertNotNull(first);
        assertEquals(12, first.getWidth());
        assertEquals(18, first.getHeight());
        assertTrue(cover.delete());
        assertSame(first, game.getCoverArt());
    }

    @Test public void explicitBitmapAndRemovalKeepTheirExistingSemantics() throws Exception {
        File cover = temporary.newFile("cover.png");
        writeCover(cover);
        Shortcut game = shortcut(cover);
        Bitmap manual = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        game.setCoverArt(manual);
        assertSame(manual, game.getCoverArt());
        game.removeCustomCoverArt();
        assertFalse(cover.exists());
        assertNull(game.getCoverArt());
        assertEquals("", game.getExtra("customCoverArtPath"));
    }
}

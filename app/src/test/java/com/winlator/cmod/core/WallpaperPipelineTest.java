package com.winlator.cmod.core;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import com.winlator.cmod.xenvironment.ImageFs;
import com.winlator.cmod.xserver.ScreenInfo;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class WallpaperPipelineTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private File image() throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(3, 2, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(new int[]{Color.RED, Color.GREEN, Color.BLUE, Color.WHITE, Color.BLACK, Color.YELLOW}, 0, 3, 0, 0, 3, 2);
        File image = temporary.newFile("source.png");
        try (FileOutputStream output = new FileOutputStream(image)) { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)); }
        bitmap.recycle(); return image;
    }
    private void generate(Context context, String resolution) {
        ReflectionHelpers.callStaticMethod(WineThemeManager.class, "createWallpaperBMPFile",
                ReflectionHelpers.ClassParameter.from(Context.class, context),
                ReflectionHelpers.ClassParameter.from(ScreenInfo.class, new ScreenInfo(resolution)));
    }
    @Test public void rowWriterPreservesBitmapOrientationChannelsAndOpaqueAlpha() throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(new int[]{Color.RED, Color.GREEN, Color.BLUE, Color.WHITE}, 0, 2, 0, 0, 2, 2);
        File output = temporary.newFile("output.bmp");
        assertTrue(MSBitmap.create(bitmap, output));
        byte[] data = Files.readAllBytes(output.toPath());
        ByteBuffer bytes = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(70, data.length); assertEquals(0x4d42, bytes.getShort(0));
        assertEquals(2, bytes.getInt(18)); assertEquals(2, bytes.getInt(22));
        assertEquals(Color.BLUE, bytes.getInt(54)); assertEquals(Color.WHITE, bytes.getInt(58));
        assertEquals(Color.RED, bytes.getInt(62)); assertEquals(Color.GREEN, bytes.getInt(66));
        bitmap.recycle();
    }
    @Test public void batchedWriterPreservesPixelsAcrossOddBatchBoundaries() throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(17, 33, Bitmap.Config.ARGB_8888);
        for (int y = 0; y < 33; ++y) for (int x = 0; x < 17; ++x)
            bitmap.setPixel(x, y, Color.rgb(x * 13, y * 7, (x + y) * 5));
        File output = temporary.newFile("batched.bmp");
        assertTrue(MSBitmap.create(bitmap, output));
        ByteBuffer bytes = ByteBuffer.wrap(Files.readAllBytes(output.toPath())).order(ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < 33; ++y) for (int x = 0; x < 17; ++x)
            assertEquals(bitmap.getPixel(x, y), bytes.getInt(54 + ((32 - y) * 17 + x) * 4));
        bitmap.recycle();
    }
    @Test public void importsAreAtomicAndUnchangedWallpaperDoesNotRewriteTheBmp() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        File source = image();
        long stamp = WineThemeManager.importWallpaper(context, Uri.fromFile(source));
        File current = WineThemeManager.getUserWallpaperFile(context);
        byte[] original = Files.readAllBytes(current.toPath());
        assertEquals(stamp, current.lastModified());
        File invalid = temporary.newFile("invalid.png"); Files.write(invalid.toPath(), new byte[]{1,2,3});
        try { WineThemeManager.importWallpaper(context, Uri.fromFile(invalid)); fail("Invalid image accepted"); }
        catch (java.io.IOException expected) {}
        assertArrayEquals(original, Files.readAllBytes(current.toPath()));
        File cache = new File(ImageFs.find(context).getRootDir(), ImageFs.CACHE_PATH); cache.mkdirs();
        File bmp = new File(cache, "wallpaper.bmp");
        generate(context, "64x32");
        assertTrue(bmp.isFile());
        assertTrue(bmp.setLastModified(1000));
        generate(context, "64x32"); assertEquals(1000, bmp.lastModified());
        generate(context, "32x16");
        ByteBuffer bytes = ByteBuffer.wrap(Files.readAllBytes(bmp.toPath())).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(32, bytes.getInt(18)); assertEquals(16, bytes.getInt(22));
        String key = WineThemeManager.getApplyKey(context, "DARK,IMAGE,#000000", new ScreenInfo("32x16"));
        assertTrue(bmp.setLastModified(1000));
        assertTrue(WineThemeManager.importWallpaper(context, Uri.fromFile(source)) > stamp);
        assertNotEquals(key, WineThemeManager.getApplyKey(context, "DARK,IMAGE,#000000", new ScreenInfo("32x16")));
        generate(context, "32x16"); assertNotEquals(1000, bmp.lastModified());
        assertTrue(bmp.delete());
        generate(context, "32x16"); assertTrue(bmp.isFile());
    }
}

package com.winlator.cmod.core;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.DisplayMetrics;

import com.winlator.cmod.R;
import com.winlator.cmod.xenvironment.ImageFs;
import com.winlator.cmod.xserver.ScreenInfo;

import java.io.File;
import java.util.Map;

public abstract class WineThemeManager {
    public enum Theme {LIGHT, DARK}
    public enum BackgroundType {IMAGE, COLOR}
    private static final int APPLY_REVISION = 4;
    public static final String MSSTYLES_PREFIX = "msstyles:";
    private static final String THEME_MANAGER_KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\ThemeManager";
    private static final String[][] STYLE_COLOR_NAMES = {
            {"ActiveCaption", "ActiveTitle"}, {"CaptionText", "TitleText"},
            {"InactiveCaption", "InactiveTitle"}, {"InactiveCaptionText", "InactiveTitleText"},
            {"GradientActiveCaption", "GradientActiveTitle"}, {"GradientInactiveCaption", "GradientInactiveTitle"},
            {"Btnface", "ButtonFace"}, {"BtnHighlight", "ButtonHilight"}, {"BtnShadow", "ButtonShadow"},
            {"DkShadow3d", "ButtonDkShadow"}, {"Light3d", "ButtonLight"}, {"GrayText", "GrayText"},
            {"Highlight", "Hilight"}, {"HighlightText", "HilightText"}, {"Menu", "Menu"}, {"MenuBar", "MenuBar"},
            {"MenuHilight", "MenuHilight"}, {"Window", "Window"}
    };
    public static final String DEFAULT_DESKTOP_THEME = Theme.DARK+","+BackgroundType.IMAGE+",#0277bd";

    public static class ThemeInfo {
        public final Theme theme;
        public final String msstyles;
        public final BackgroundType backgroundType;
        public final int backgroundColor;

        public ThemeInfo(String value) {
            String[] values = value.split(",");
            if (values[0].startsWith(MSSTYLES_PREFIX)) {
                String candidate = values[0].substring(MSSTYLES_PREFIX.length());
                msstyles = MsstylesStore.isValidName(candidate) ? candidate : null;
                theme = Theme.LIGHT;
            }
            else {
                msstyles = null;
                theme = Theme.valueOf(values[0]);
            }
            if (values.length < 3) {
                backgroundColor = Color.parseColor(values[1]);
                backgroundType = BackgroundType.IMAGE;
            }
            else {
                backgroundType = BackgroundType.valueOf(values[1]);
                backgroundColor = Color.parseColor(values[2]);
            }
        }
    }

    /** Changes whenever the theme string, the screen size, the apply logic or the imported style file changes. */
    public static String getApplyKey(Context context, String desktopTheme, ScreenInfo screenInfo) {
        String key = desktopTheme + "," + screenInfo + ",r" + APPLY_REVISION;
        ThemeInfo themeInfo = new ThemeInfo(desktopTheme);
        if (themeInfo.msstyles != null) key += "," + MsstylesStore.getFile(context, themeInfo.msstyles).lastModified();
        if (themeInfo.backgroundType == BackgroundType.IMAGE) {
            File wallpaper = getUserWallpaperFile(context);
            key += ",wp=" + wallpaper.length() + ":" + wallpaper.lastModified();
        }
        return key;
    }

    public static void apply(Context context, ThemeInfo themeInfo, ScreenInfo screenInfo) {
        File rootDir = ImageFs.find(context).getRootDir();
        File userRegFile = new File(rootDir, ImageFs.WINEPREFIX+"/user.reg");
        String background = Color.red(themeInfo.backgroundColor)+" "+Color.green(themeInfo.backgroundColor)+" "+Color.blue(themeInfo.backgroundColor);

        if (themeInfo.backgroundType == BackgroundType.IMAGE) createWallpaperBMPFile(context, screenInfo);

        try (WineRegistryEditor registryEditor = new WineRegistryEditor(userRegFile)) {
            if (themeInfo.backgroundType == BackgroundType.IMAGE) {
                registryEditor.setStringValue("Control Panel\\Desktop", "Wallpaper", ImageFs.CACHE_PATH+"/wallpaper.bmp");
            }
            else registryEditor.removeValue("Control Panel\\Desktop", "Wallpaper");

            registryEditor.removeKey("Control Panel\\Colors");
            // the visual style paints dialogs, tabs and edits regardless of the colors below
            boolean customStyle = themeInfo.msstyles != null && installMsstyles(context, themeInfo.msstyles);
            if (customStyle) {
                String name = themeInfo.msstyles;
                registryEditor.setStringValue(THEME_MANAGER_KEY, "DllName", "C:\\windows\\resources\\themes\\"+name+"\\"+name+MsstylesStore.EXTENSION);
                String[] variants = MsstylesStore.getVariants(context, name);
                registryEditor.setStringValue(THEME_MANAGER_KEY, "ColorName", variants[0]);
                registryEditor.setStringValue(THEME_MANAGER_KEY, "SizeName", variants[1]);
            }
            else {
                registryEditor.setStringValue(THEME_MANAGER_KEY, "DllName", "C:\\windows\\resources\\themes\\light\\light.msstyles");
                registryEditor.setStringValue(THEME_MANAGER_KEY, "ColorName", "Blue");
                registryEditor.setStringValue(THEME_MANAGER_KEY, "SizeName", "NormalSize");
            }
            registryEditor.setStringValue(THEME_MANAGER_KEY, "ThemeActive", customStyle || themeInfo.theme == Theme.LIGHT ? "1" : "0");

            if (themeInfo.theme == Theme.LIGHT) {
                registryEditor.setStringValue("Control Panel\\Colors", "ActiveBorder", "245 245 245");
                registryEditor.setStringValue("Control Panel\\Colors", "ActiveTitle", "96 125 139");
                registryEditor.setStringValue("Control Panel\\Colors", "Background", background);
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonAlternateFace", "245 245 245");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonDkShadow", "158 158 158");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonFace", "245 245 245");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonHilight", "224 224 224");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonLight", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonShadow", "158 158 158");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonText", "0 0 0");
                registryEditor.setStringValue("Control Panel\\Colors", "GradientActiveTitle", "96 125 139");
                registryEditor.setStringValue("Control Panel\\Colors", "GradientInactiveTitle", "117 117 117");
                registryEditor.setStringValue("Control Panel\\Colors", "GrayText", "158 158 158");
                registryEditor.setStringValue("Control Panel\\Colors", "Hilight", "2 136 209");
                registryEditor.setStringValue("Control Panel\\Colors", "HilightText", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "HotTrackingColor", "2 136 209");
                registryEditor.setStringValue("Control Panel\\Colors", "InactiveBorder", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "InactiveTitle", "117 117 117");
                registryEditor.setStringValue("Control Panel\\Colors", "InactiveTitleText", "200 200 200");
                registryEditor.setStringValue("Control Panel\\Colors", "InfoText", "0 0 0");
                registryEditor.setStringValue("Control Panel\\Colors", "InfoWindow", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "Menu", "245 245 245");
                registryEditor.setStringValue("Control Panel\\Colors", "MenuBar", "245 245 245");
                registryEditor.setStringValue("Control Panel\\Colors", "MenuHilight", "2 136 209");
                registryEditor.setStringValue("Control Panel\\Colors", "MenuText", "0 0 0");
                registryEditor.setStringValue("Control Panel\\Colors", "Scrollbar", "245 245 245");
                registryEditor.setStringValue("Control Panel\\Colors", "TitleText", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "Window", "245 245 245");
                registryEditor.setStringValue("Control Panel\\Colors", "WindowFrame", "158 158 158");
                registryEditor.setStringValue("Control Panel\\Colors", "WindowText", "0 0 0");
            }
            else if (themeInfo.theme == Theme.DARK) {
                registryEditor.setStringValue("Control Panel\\Colors", "ActiveBorder", "48 48 48");
                registryEditor.setStringValue("Control Panel\\Colors", "ActiveTitle", "33 33 33");
                registryEditor.setStringValue("Control Panel\\Colors", "Background", background);
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonAlternateFace", "33 33 33");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonDkShadow", "0 0 0");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonFace", "33 33 33");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonHilight", "48 48 48");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonLight", "48 48 48");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonShadow", "0 0 0");
                registryEditor.setStringValue("Control Panel\\Colors", "ButtonText", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "GradientActiveTitle", "33 33 33");
                registryEditor.setStringValue("Control Panel\\Colors", "GradientInactiveTitle", "33 33 33");
                registryEditor.setStringValue("Control Panel\\Colors", "GrayText", "117 117 117");
                registryEditor.setStringValue("Control Panel\\Colors", "Hilight", "2 136 209");
                registryEditor.setStringValue("Control Panel\\Colors", "HilightText", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "HotTrackingColor", "2 136 209");
                registryEditor.setStringValue("Control Panel\\Colors", "InactiveBorder", "48 48 48");
                registryEditor.setStringValue("Control Panel\\Colors", "InactiveTitle", "33 33 33");
                registryEditor.setStringValue("Control Panel\\Colors", "InactiveTitleText", "117 117 117");
                registryEditor.setStringValue("Control Panel\\Colors", "InfoText", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "InfoWindow", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "Menu", "33 33 33");
                registryEditor.setStringValue("Control Panel\\Colors", "MenuBar", "48 48 48");
                registryEditor.setStringValue("Control Panel\\Colors", "MenuHilight", "2 136 209");
                registryEditor.setStringValue("Control Panel\\Colors", "MenuText", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "Scrollbar", "48 48 48");
                registryEditor.setStringValue("Control Panel\\Colors", "TitleText", "255 255 255");
                registryEditor.setStringValue("Control Panel\\Colors", "Window", "48 48 48");
                registryEditor.setStringValue("Control Panel\\Colors", "WindowFrame", "0 0 0");
                registryEditor.setStringValue("Control Panel\\Colors", "WindowText", "255 255 255");
            }

            if (customStyle) {
                // after the colors above, which they replace
                Map<String, String> sysColors = MsstylesStore.getSysColors(context, themeInfo.msstyles);
                for (String[] pair : STYLE_COLOR_NAMES) {
                    String color = sysColors.get(pair[0]);
                    if (color != null) registryEditor.setStringValue("Control Panel\\Colors", pair[1], color);
                }
            }
        }
    }

    private static boolean installMsstyles(Context context, String name) {
        File srcFile = MsstylesStore.getFile(context, name);
        if (!srcFile.isFile()) return false;

        File rootDir = ImageFs.find(context).getRootDir();
        File dstFile = new File(rootDir, ImageFs.WINEPREFIX+"/drive_c/windows/resources/themes/"+name+"/"+name+MsstylesStore.EXTENSION);
        dstFile.getParentFile().mkdirs();
        return FileUtils.copy(srcFile, dstFile);
    }

    private static void createWallpaperBMPFile(Context context, ScreenInfo screenInfo) {
        File output = new File(ImageFs.find(context).getRootDir(), ImageFs.CACHE_PATH + "/wallpaper.bmp");
        File keyFile = new File(output.getPath() + ".key");
        File source = getUserWallpaperFile(context);
        String key = "r2," + screenInfo + "," + source.length() + "," + source.lastModified();
        try {
            if (output.isFile() && key.equals(new String(java.nio.file.Files.readAllBytes(keyFile.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8))) return;
        } catch (java.io.IOException ignored) {}
        // Invalidate before replacing the BMP, so failed key writes cannot pair
        // an old key with a newer image after switching containers/themes.
        keyFile.delete();
        Bitmap input = null, outputBitmap = null;
        try {
            if (source.isFile()) {
                BitmapFactory.Options bounds = new BitmapFactory.Options();
                bounds.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(source.getPath(), bounds);
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = 1;
                while (bounds.outWidth / (options.inSampleSize * 2) >= screenInfo.width &&
                        bounds.outHeight / (options.inSampleSize * 2) >= screenInfo.height)
                    options.inSampleSize *= 2;
                long pixelBudget = Math.max(4_194_304L, (long) screenInfo.width * screenInfo.height * 2);
                while ((bounds.outWidth / (long) options.inSampleSize) *
                        (bounds.outHeight / (long) options.inSampleSize) > pixelBudget)
                    options.inSampleSize *= 2;
                input = BitmapFactory.decodeFile(source.getPath(), options);
                if (input == null) source.delete();
            }
            if (input == null) input = BitmapFactory.decodeResource(context.getResources(), R.drawable.wallpaper);
            if (input == null) return;
            outputBitmap = Bitmap.createBitmap(screenInfo.width, screenInfo.height, Bitmap.Config.ARGB_8888);
            new Canvas(outputBitmap).drawBitmap(input, new Rect(0, 0, input.getWidth(), input.getHeight()),
                    new Rect(0, 0, screenInfo.width, screenInfo.height), new Paint(Paint.ANTI_ALIAS_FLAG));
            if (MSBitmap.create(outputBitmap, output)) {
                try { java.nio.file.Files.write(keyFile.toPath(), key.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
                catch (java.io.IOException ignored) { keyFile.delete(); }
            }
        } finally {
            if (input != null) input.recycle();
            if (outputBitmap != null) outputBitmap.recycle();
        }
    }

    /** Worker-thread operation: failed imports preserve the previous wallpaper. */
    public static long importWallpaper(Context context, android.net.Uri uri) throws java.io.IOException {
        File target = getUserWallpaperFile(context);
        File stage = File.createTempFile(".wallpaper-", ".png", target.getParentFile());
        Bitmap bitmap = null;
        try {
            bitmap = ImageUtils.getBitmapFromUri(context, uri, 1280);
            if (bitmap == null || !ImageUtils.save(bitmap, stage, Bitmap.CompressFormat.PNG, 100))
                throw new java.io.IOException("Cannot decode or save wallpaper");
            synchronized (WineThemeManager.class) {
                long stamp = Math.max(System.currentTimeMillis(), target.lastModified() + 1);
                if (!stage.setLastModified(stamp) || !stage.renameTo(target))
                    throw new java.io.IOException("Cannot replace wallpaper");
                return stamp;
            }
        } finally {
            if (bitmap != null) bitmap.recycle();
            stage.delete();
        }
    }

    public static synchronized File getUserWallpaperFile(Context context) {
        File wallpaperDir = new File(context.getFilesDir(), "wallpaper");
        if (!wallpaperDir.isDirectory()) wallpaperDir.mkdirs();
        File target = new File(wallpaperDir, "user-wallpaper.png");
        migrateLegacyWallpaper(context, target);
        return target;
    }

    private static void migrateLegacyWallpaper(Context context, File target) {
        File rootDir = ImageFs.find(context).getRootDir();
        File xuserAlias = new File(rootDir, "home/" + ImageFs.USER);
        File legacy = new File(xuserAlias, ".config/user-wallpaper.png");
        boolean aliasIsSymlink = FileUtils.isSymlink(xuserAlias);

        if (!target.isFile() && legacy.isFile()) {
            File parent = target.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            FileUtils.copy(legacy, target);
            Bitmap migrated = BitmapFactory.decodeFile(target.getPath());
            if (migrated == null) {
                FileUtils.delete(target);
            }
            else migrated.recycle();
        }

        if (!aliasIsSymlink && legacy.isFile()) {
            FileUtils.delete(legacy);
            File configDir = legacy.getParentFile();
            if (configDir != null && configDir.isDirectory() && FileUtils.isEmpty(configDir)) configDir.delete();
            if (xuserAlias.isDirectory() && FileUtils.isEmpty(xuserAlias)) xuserAlias.delete();
        }
    }
}

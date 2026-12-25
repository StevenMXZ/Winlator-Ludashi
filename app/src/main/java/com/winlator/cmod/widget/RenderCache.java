package com.winlator.cmod.widget;

import android.content.Context;
import com.winlator.cmod.container.Shortcut;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Pipeline cache scopes follow the container and shortcut that launch the renderer. */
public final class RenderCache {
    private RenderCache() {}
    public static File directory(Context context, int containerId, Shortcut shortcut) {
        String scope = "desktop";
        if (shortcut != null) {
            try {
                byte[] hash = MessageDigest.getInstance("SHA-256").digest(shortcut.file.getName().getBytes(StandardCharsets.UTF_8));
                StringBuilder name = new StringBuilder();
                for (byte value : hash) name.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
                scope = name.toString();
            } catch (java.security.NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
        }
        return new File(context.getCacheDir(), "render-cache/" + containerId + "/" + scope);
    }
    public static void reset(Context context, int containerId, Shortcut shortcut) throws IOException {
        File directory = directory(context, containerId, shortcut);
        if (shortcut == null) {
            File[] scopes = directory.getParentFile().listFiles();
            if (scopes != null) for (File scope : scopes) if (scope.isDirectory()) mark(scope);
        }
        mark(directory);
    }
    private static void mark(File directory) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create render cache directory");
        File marker = new File(directory, "xpp-vulkan.reset");
        if (!marker.isFile() && !marker.createNewFile()) throw new IOException("Cannot reset render cache");
    }
}

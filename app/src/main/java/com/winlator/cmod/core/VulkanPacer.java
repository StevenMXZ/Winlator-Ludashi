package com.winlator.cmod.core;

import android.content.Context;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.widget.NativeX11View;
import com.winlator.cmod.xenvironment.ImageFs;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class VulkanPacer {
    public static final String EXTRA_ENABLED = "vulkanPacer";
    private static final String ENABLE = "ENABLE_VULKAN_PACER";
    private static final String STATE = "VULKAN_PACER_STATE";
    private static final String IMPLICIT_PATH = "VK_ADD_IMPLICIT_LAYER_PATH";
    private static final String LIBRARY = "libVkLayer_vulkan_pacer.so";
    private static final String MANIFEST = "VulkanPacer.json";
    private static final String DXVK_FRAME_RATE = "DXVK_FRAME_RATE";
    private static final String DXVK_CONFIG = "DXVK_CONFIG";
    private static final Pattern DXVK_LIMIT = Pattern.compile(
            "(?im)(^|;)\\h*(?:dxgi|d3d9)\\.maxFrameRate\\h*=\\h*(\\d+)\\h*(?=;|$)");

    private VulkanPacer() {}

    public static boolean isEnabled(Container container, Shortcut shortcut) {
        String fallback = container == null ? "0" : container.getExtra(EXTRA_ENABLED, "0");
        return "1".equals(shortcut == null ? fallback : shortcut.getExtra(EXTRA_ENABLED, fallback));
    }

    /**
     * Enables the Vulkan Pacer implicit layer for X++ sessions when Frame Pacing is enabled
     * and an FPS limit is configured (either via container/shortcut FPS limiter or DXVK cap).
     * Returns the created state file so the caller can delete it on session teardown, or null if inactive.
     */
    public static File configure(Context context, ImageFs imageFs, Container container, Shortcut shortcut,
                                 NativeX11View view, int fpsLimit, EnvVars env) {
        env.remove(ENABLE);
        env.remove(STATE);
        if (view == null || !isEnabled(container, shortcut)) return null;

        // Transfer a configured DXVK cap to the same limiter as the sidebar cap.
        String config = env.get(DXVK_CONFIG);
        Matcher rates = DXVK_LIMIT.matcher(config);
        int dxvkLimit = positiveLimit(env.get(DXVK_FRAME_RATE));
        if (dxvkLimit == 0) {
            while (rates.find()) {
                int rate = positiveLimit(rates.group(2));
                if (rate > 0) dxvkLimit = dxvkLimit == 0 ? rate : Math.min(dxvkLimit, rate);
            }
        }
        if (fpsLimit <= 0 && dxvkLimit <= 0) return null;

        File layerDir = new File(imageFs.getShareDir(), "vulkan/implicit_layer.d");
        File state = null;
        try {
            installLayer(context, imageFs, layerDir);
            state = File.createTempFile("vulkan-pacer-", ".state", imageFs.getTmpDir());

            if (!view.enableVulkanPacer(state, dxvkLimit)) {
                throw new IOException("Could not initialize the pacing state");
            }

            if (dxvkLimit > 0) {
                env.remove(DXVK_FRAME_RATE);
                String remaining = rates.replaceAll("$1");
                if (remaining.replace(";", "").trim().isEmpty()) env.remove(DXVK_CONFIG);
                else env.put(DXVK_CONFIG, remaining);
            }
            String path = layerDir.getAbsolutePath();
            String current = env.get(IMPLICIT_PATH);
            if (!Arrays.asList(current.split(":")).contains(path)) {
                env.put(IMPLICIT_PATH, current.isEmpty() ? path : current + ":" + path);
            }
            env.put(STATE, state.getAbsolutePath());
            env.put(ENABLE, "1");
            return state;
        } catch (IOException e) {
            if (state != null) state.delete();
            Log.w("VulkanPacer", "Could not enable the Vulkan pacer", e);
            return null;
        }
    }

    private static void installLayer(Context context, ImageFs imageFs, File layerDir) throws IOException {
        File source = new File(context.getApplicationInfo().nativeLibraryDir, LIBRARY);
        File library = new File(imageFs.getLibDir(), LIBRARY);
        File manifestFile = new File(layerDir, MANIFEST);
        boolean libraryUpToDate = library.isFile() && source.isFile()
                && library.length() == source.length()
                && library.lastModified() == source.lastModified();
        if (!libraryUpToDate) {
            Files.createDirectories(library.getParentFile().toPath());
            File staged = File.createTempFile("vulkan-pacer-", ".so", library.getParentFile());
            try {
                Files.copy(source.toPath(), staged.toPath(), StandardCopyOption.REPLACE_EXISTING);
                Files.move(staged.toPath(), library.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                library.setLastModified(source.lastModified());
            } finally {
                staged.delete();
            }
        }

        if (manifestFile.isFile() && manifestFile.length() > 0) return;
        Files.createDirectories(layerDir.toPath());
        String manifest = "{\n" +
                "  \"file_format_version\": \"1.1.2\",\n" +
                "  \"layer\": {\n" +
                "    \"name\": \"VK_LAYER_VULKAN_pacer\",\n" +
                "    \"type\": \"GLOBAL\",\n" +
                "    \"library_path\": \"../../../lib/libVkLayer_vulkan_pacer.so\",\n" +
                "    \"api_version\": \"1.3.0\",\n" +
                "    \"implementation_version\": \"1\",\n" +
                "    \"description\": \"Vulkan Pacer\",\n" +
                "    \"enable_environment\": { \"ENABLE_VULKAN_PACER\": \"1\" },\n" +
                "    \"disable_environment\": { \"DISABLE_VULKAN_PACER\": \"1\" }\n" +
                "  }\n" +
                "}\n";
        if (!FileUtils.writeString(manifestFile, manifest)) {
            throw new IOException("Could not write the Vulkan layer manifest");
        }
    }

    private static int positiveLimit(String value) {
        try {
            return Math.max(0, Math.min(1000, Integer.parseInt(value.trim())));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}

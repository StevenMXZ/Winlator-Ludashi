package com.winlator.cmod.widget;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;

public final class FpsLimitSettings {
    private FpsLimitSettings() {}
    public static int read(Container container, Shortcut shortcut) {
        if (container == null) return 0;
        String enabled = shortcut == null ? "" : shortcut.getExtra("nativeFpsLimiterEnabled", "");
        String limit = shortcut == null ? "" : shortcut.getExtra("nativeFpsLimit", "");
        String preset = shortcut == null ? "" : shortcut.getExtra("graphicsFpsPreset", "");
        // An explicit game limit owns its enabled state too. Only untouched
        // shortcuts inherit the container's complete limiter configuration.
        if (enabled.isEmpty() && limit.isEmpty() && preset.isEmpty()) {
            enabled = container.getExtra("nativeFpsLimiterEnabled", "");
            limit = container.getExtra("nativeFpsLimit", "");
            preset = container.getExtra("graphicsFpsPreset", "");
        }
        if ("0".equals(enabled)) return 0;
        try {
            if (!limit.isEmpty()) return Math.max(0, Math.min(1000, Integer.parseInt(limit)));
            int position = Integer.parseInt(preset);
            int[] legacy = {0, 30, 60, 90, 120};
            return position >= 0 && position < legacy.length ? legacy[position] : 0;
        } catch (NumberFormatException ignored) { return 0; }
    }
}

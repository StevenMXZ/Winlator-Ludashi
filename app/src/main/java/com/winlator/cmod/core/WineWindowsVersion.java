package com.winlator.cmod.core;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;

import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Applies Windows version selection to Wine's user.reg and system.reg,
 * mirroring winecfg's version presets for containers and per-executable AppDefaults.
 */
public final class WineWindowsVersion {
    public static final String EXTRA_KEY = "windowsVersion";
    public static final String DEFAULT_ID = "win10";
    public static final String INHERIT_ID = "default";

    private static final String NT_CURRENT_VERSION_KEY = "Software\\Microsoft\\Windows NT\\CurrentVersion";
    private static final String WIN9X_CURRENT_VERSION_KEY = "Software\\Microsoft\\Windows\\CurrentVersion";
    private static final String CONTROL_WINDOWS_KEY = "System\\CurrentControlSet\\Control\\Windows";

    private static final class Preset {
        final String id;
        final String label;
        final boolean isNt;
        final String currentVersion;
        final String build;
        final Integer major;
        final Integer minor;
        final String csdVersion;
        final int csdDword;
        final String productName;

        Preset(String id, String label, boolean isNt, String currentVersion, String build,
               Integer major, Integer minor, String csdVersion, int csdDword, String productName) {
            this.id = id;
            this.label = label;
            this.isNt = isNt;
            this.currentVersion = currentVersion;
            this.build = build;
            this.major = major;
            this.minor = minor;
            this.csdVersion = csdVersion;
            this.csdDword = csdDword;
            this.productName = productName;
        }
    }

    private static final Map<String, Preset> PRESETS;
    private static final Map<String, String> CONTAINER_LABELS;
    private static final Map<String, String> SHORTCUT_LABELS;

    static {
        LinkedHashMap<String, Preset> map = new LinkedHashMap<>();
        add(map, new Preset("win11", "Windows 11", true, "6.3", "22000", 10, 0, "", 0, "Microsoft Windows 11"));
        add(map, new Preset("win10", "Windows 10", true, "6.3", "19043", 10, 0, "", 0, "Microsoft Windows 10"));
        add(map, new Preset("win81", "Windows 8.1", true, "6.3", "9600", null, null, "", 0, "Microsoft Windows 8.1"));
        add(map, new Preset("win8", "Windows 8", true, "6.2", "9200", null, null, "", 0, "Microsoft Windows 8"));
        add(map, new Preset("win7", "Windows 7", true, "6.1", "7601", null, null, "Service Pack 1", 0x100, "Microsoft Windows 7"));
        add(map, new Preset("vista", "Windows Vista", true, "6.0", "6002", null, null, "Service Pack 2", 0x200, "Microsoft Windows Vista"));
        add(map, new Preset("winxp", "Windows XP", true, "5.1", "2600", null, null, "Service Pack 3", 0x300, "Microsoft Windows XP"));
        add(map, new Preset("win98", "Windows 98", false, "4.10.2222", "2222", null, null, " A ", 0, "Microsoft Windows 98"));
        PRESETS = Collections.unmodifiableMap(map);

        LinkedHashMap<String, String> cLabels = new LinkedHashMap<>();
        LinkedHashMap<String, String> sLabels = new LinkedHashMap<>();
        sLabels.put(INHERIT_ID, "Container Default");
        for (Preset p : map.values()) {
            cLabels.put(p.id, p.label);
            sLabels.put(p.id, p.label);
        }
        CONTAINER_LABELS = Collections.unmodifiableMap(cLabels);
        SHORTCUT_LABELS = Collections.unmodifiableMap(sLabels);
    }

    private static void add(Map<String, Preset> map, Preset preset) {
        map.put(preset.id, preset);
    }

    private WineWindowsVersion() {}

    public static Map<String, String> containerOptions() {
        return CONTAINER_LABELS;
    }

    public static Map<String, String> shortcutOptions() {
        return SHORTCUT_LABELS;
    }

    public static String normalizeContainerVersion(String raw) {
        if (raw == null || raw.isEmpty() || !PRESETS.containsKey(raw)) return DEFAULT_ID;
        return raw;
    }

    public static String normalizeShortcutVersion(String raw) {
        if (raw == null || raw.isEmpty() || INHERIT_ID.equals(raw) || !PRESETS.containsKey(raw)) return INHERIT_ID;
        return raw;
    }

    public static void applyToContainer(File winePrefixDir, String versionId) {
        if (winePrefixDir == null || !winePrefixDir.isDirectory()) return;
        Preset preset = PRESETS.get(normalizeContainerVersion(versionId));
        if (preset == null) return;

        File userReg = new File(winePrefixDir, "user.reg");
        if (userReg.isFile()) {
            try (WineRegistryEditor editor = new WineRegistryEditor(userReg)) {
                editor.setCreateKeyIfNotExist(true);
                editor.setStringValue("Software\\Wine", "Version", preset.id);
            } catch (Exception ignored) {}
        }

        File systemReg = new File(winePrefixDir, "system.reg");
        if (systemReg.isFile()) {
            try (WineRegistryEditor editor = new WineRegistryEditor(systemReg)) {
                editor.setCreateKeyIfNotExist(true);
                if (preset.isNt) {
                    editor.setStringValue(NT_CURRENT_VERSION_KEY, "CurrentVersion", preset.currentVersion);
                    editor.setStringValue(NT_CURRENT_VERSION_KEY, "CurrentBuild", preset.build);
                    editor.setStringValue(NT_CURRENT_VERSION_KEY, "CurrentBuildNumber", preset.build);
                    if (preset.major != null) {
                        editor.setDwordValue(NT_CURRENT_VERSION_KEY, "CurrentMajorVersionNumber", preset.major);
                    } else {
                        editor.removeValue(NT_CURRENT_VERSION_KEY, "CurrentMajorVersionNumber");
                    }
                    if (preset.minor != null) {
                        editor.setDwordValue(NT_CURRENT_VERSION_KEY, "CurrentMinorVersionNumber", preset.minor);
                    } else {
                        editor.removeValue(NT_CURRENT_VERSION_KEY, "CurrentMinorVersionNumber");
                    }
                    editor.setStringValue(NT_CURRENT_VERSION_KEY, "CSDVersion", preset.csdVersion);
                    editor.setStringValue(NT_CURRENT_VERSION_KEY, "ProductName", preset.productName);
                    editor.setDwordValue(CONTROL_WINDOWS_KEY, "CSDVersion", preset.csdDword);
                } else {
                    editor.setStringValue(WIN9X_CURRENT_VERSION_KEY, "VersionNumber", preset.currentVersion);
                    editor.setStringValue(WIN9X_CURRENT_VERSION_KEY, "SubVersionNumber", preset.csdVersion);
                    editor.setStringValue(WIN9X_CURRENT_VERSION_KEY, "ProductName", preset.productName);
                }
            } catch (Exception ignored) {}
        }
        clearAppliedStamp(winePrefixDir);
    }

    public static void applyShortcutOverride(File winePrefixDir, String executableName, String versionId) {
        if (winePrefixDir == null || executableName == null || executableName.isEmpty()) return;
        File userReg = new File(winePrefixDir, "user.reg");
        if (!userReg.isFile()) return;
        String key = "Software\\Wine\\AppDefaults\\" + executableName;
        String normalized = normalizeShortcutVersion(versionId);
        try (WineRegistryEditor editor = new WineRegistryEditor(userReg)) {
            editor.setCreateKeyIfNotExist(!INHERIT_ID.equals(normalized));
            if (INHERIT_ID.equals(normalized)) {
                editor.removeValue(key, "Version");
            } else {
                editor.setStringValue(key, "Version", normalized);
            }
        } catch (Exception ignored) {}
        clearAppliedStamp(winePrefixDir);
    }

    public static void applyForLaunch(File winePrefixDir, Container container, Shortcut shortcut) {
        if (winePrefixDir == null || container == null) return;
        String containerVer = container.getExtra(EXTRA_KEY, "");
        String exeName = (shortcut != null && shortcut.path != null && !shortcut.path.isEmpty())
                ? FileUtils.getName(shortcut.path) : "";
        String shortcutVer = shortcut != null ? shortcut.getExtra(EXTRA_KEY, "") : "";
        if (containerVer.isEmpty() && (exeName.isEmpty() || shortcutVer.isEmpty())) return;

        File stampFile = new File(winePrefixDir, ".winver_applied");
        String signature = containerVer + "\n" + exeName + "\n" + shortcutVer;
        if (stampFile.isFile()) {
            String existing = FileUtils.readString(stampFile);
            if (signature.equals(existing)) return;
        }

        if (!containerVer.isEmpty()) {
            applyToContainer(winePrefixDir, containerVer);
        }
        if (!exeName.isEmpty() && (!shortcutVer.isEmpty() || !containerVer.isEmpty())) {
            applyShortcutOverride(winePrefixDir, exeName, shortcutVer);
        }
        FileUtils.writeString(stampFile, signature);
    }

    private static void clearAppliedStamp(File winePrefixDir) {
        File stampFile = new File(winePrefixDir, ".winver_applied");
        if (stampFile.exists()) stampFile.delete();
    }
}

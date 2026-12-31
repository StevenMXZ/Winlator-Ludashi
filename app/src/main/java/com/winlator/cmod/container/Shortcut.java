package com.winlator.cmod.container;

import com.winlator.cmod.core.VideoDecoderSettings;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Environment;
import android.util.Log;

import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.KeyValueSet;
import com.winlator.cmod.core.StringUtils;

import java.io.IOException;
import java.nio.file.Files;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Shortcut {
    public final Container container;
    public final String name;
    public final String path;
    public Bitmap icon;
    public final File file;
    public File iconFile;
    public final String wmClass;
    private final JSONObject extraData = new JSONObject();
    private Bitmap coverArt;
    private boolean coverArtLoaded;
    private String customCoverArtPath;

    private static final String COVER_ART_DIR = "app_data/cover_arts/";

    public Shortcut(Container container, File file) {
        this.container = container;
        this.file = file;

        String execArgs = "";
        String desktopName = "";
        Bitmap icon = null;
        File iconFile = null;
        String wmClass = "";

        File[] iconDirs = {container.getIconsDir(64), container.getIconsDir(48), container.getIconsDir(32), container.getIconsDir(16)};
        String section = "";

        int index;
        for (String line : FileUtils.readLines(file)) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("[")) {
                section = line.substring(1, line.indexOf("]"));
            }
            else {
                index = line.indexOf("=");
                if (index == -1) continue;
                String key = line.substring(0, index);
                String value = line.substring(index+1);

                if (section.equals("Desktop Entry")) {
                    if (key.equals("Exec")) execArgs = value;
                    if (key.equals("Name")) desktopName = value;
                    if (key.equals("Icon")) {
                        for (File iconDir : iconDirs) {
                            File potentialIcon = new File(iconDir, value+".png");
                            if (!potentialIcon.exists()) potentialIcon = new File(iconDir, value+".ico");

                            if (potentialIcon.isFile()){
                                icon = BitmapFactory.decodeFile(potentialIcon.getPath());
                                iconFile = potentialIcon;
                                break;
                            }
                        }
                    }
                    if (key.equals("StartupWMClass")) wmClass = value;
                }
                else if (section.equals("Extra Data")) {
                    try {
                        extraData.put(key, value);
                    }
                    catch (JSONException e) {}
                }
            }
        }

        try {
            File externalStorage = Environment.getExternalStorageDirectory();
            File customIconsDir = new File(externalStorage, "Winlator/icons");
            String baseName = FileUtils.getBasename(file.getPath());
            File userIcon = new File(customIconsDir, baseName + ".user.png");
            File customIcon = userIcon.isFile() ? userIcon : new File(customIconsDir, baseName + ".png");

            if (customIcon.isFile()) {
                Bitmap customBitmap = BitmapFactory.decodeFile(customIcon.getAbsolutePath());
                if (customBitmap != null) {
                    icon = customBitmap;
                    iconFile = customIcon;
                }
            }
        } catch (Exception e) {}

        this.name = com.winlator.cmod.core.ShortcutNames.resolve(FileUtils.getBasename(file.getPath()), desktopName,
                extraData.has("gogGameId") || extraData.has("ludashiStore"), getExtra("storeDisplayName"));

        this.icon = icon;
        this.iconFile = iconFile;

        if (execArgs.contains("wine ")) {
            this.path = StringUtils.unescape(execArgs.substring(execArgs.lastIndexOf("wine ") + 4));
        } else {
            this.path = execArgs;
        }

        this.wmClass = wmClass;

        this.customCoverArtPath = getExtra("customCoverArtPath");
        try { VideoDecoderSettings.migrateLegacy(extraData, false); }
        catch (JSONException ignored) {}
        Container.checkObsoleteOrMissingProperties(extraData);
        // Snapshot only real internal game shortcuts, not external exports.
        if (!execArgs.isEmpty() && container.getDesktopDir().equals(file.getParentFile())) {
            try { preserveGameSettings(); }
            catch (RuntimeException e) { Log.w("Shortcut", "Unable to preserve game settings", e); }
        }
    }

    private static final String SETTINGS_SNAPSHOT = "gameSettingsSnapshot";

    private static String flag(boolean value) { return value ? "1" : "0"; }

    private void keepSetting(String key, String value) {
        if (!extraData.has(key) && value != null) putExtra(key, value);
    }

    // Migrate existing games before changing their container's defaults.
    public static void preserveContainerGameSettings(Container container) {
        File[] files = container.getDesktopDir().listFiles(f ->
                f.isFile() && f.getName().endsWith(".desktop"));
        if (files == null) return;
        for (File file : files) {
            try {
                boolean migrated = false;
                for (String line : FileUtils.readLines(file)) {
                    if ((SETTINGS_SNAPSHOT + "=1").equals(line.trim())) {
                        migrated = true;
                        break;
                    }
                }
                if (!migrated) new Shortcut(container, file).preserveGameSettings();
            } catch (RuntimeException e) {
                Log.w("Shortcut", "Unable to preserve game settings", e);
            }
        }
    }

    public String getEffectiveEnvVars() {
        if ("1".equals(getExtra(SETTINGS_SNAPSHOT))) return getExtra("envVars", container.getEnvVars());
        EnvVars merged = new EnvVars(com.winlator.cmod.core.OpenGLDriverDefaults.withoutAutomaticMesaOverride(
                container.getEnvVars(), "1".equals(container.getExtra("autoMesaGlVersionOverride"))));
        merged.putAll(com.winlator.cmod.core.OpenGLDriverDefaults.withoutAutomaticMesaOverride(
                getExtra("envVars"), "1".equals(getExtra("autoMesaGlVersionOverride"))));
        return merged.toString();
    }

    public void preserveGameSettings() {
        if ("1".equals(getExtra(SETTINGS_SNAPSHOT)) || !file.isFile()
                || !file.getName().endsWith(".desktop") || path.isEmpty()) return;
        String environment = getEffectiveEnvVars();
        // Evaluate all effective values before writing any aliases.
        String[][] values = {
            {"screenSize", container.getScreenSize()},
            {"graphicsDriver", container.getGraphicsDriver()},
            {"graphicsDriverConfig", container.getGraphicsDriverConfig()},
            {"dxwrapper", container.getDXWrapper()},
            {"dxwrapperConfig", container.getDXWrapperConfig()},
            {"emulator", container.getEmulator()},
            {"fexcoreVersion", container.getFEXCoreVersion()},
            {"fexcorePreset", container.getFEXCorePreset()},
            {"box64Version", container.getBox64Version()},
            {"box64Preset", container.getBox64Preset()},
            {"audioDriver", getAudioDriver()},
            {"builtinDecoder", getBuiltinDecoder()},
            {"softwareDecoding", flag(getSoftwareDecoding())},
            {"wincomponents", container.getWinComponents()},
            {"lc_all", container.getLC_ALL()},
            {"midiSoundFont", container.getMIDISoundFont()},
            {"cpuList", container.getCPUList(true)},
            {"syncCpuTopology", flag(container.isSyncCpuTopology())},
            {"inputType", String.valueOf(container.getInputType())},
            {"exclusiveXInput", flag(container.isExclusiveXInput())},
            {"startupSelection", String.valueOf(container.getStartupSelection())},
            {"fullscreenStretched", flag(container.isFullscreenStretched())},
            {"hudMode", container.getExtra("hudMode").isEmpty()
                    ? (container.isShowFPS() ? "2" : "0") : container.getExtra("hudMode")},
            {"displayServer", container.getExtra("displayServer", "native")},
            {"freedrenoVersion", container.getExtra("freedrenoVersion", "Bundled")},
            {"gladioVersion", container.getExtra("gladioVersion", "Bundled")},
            {"rendererNative", flag(getRendererNative())},
            {"useDisplayX", flag(getUseDisplayX())},
            {"surfaceFormat", getSurfaceFormat()},
            {"trueDisplayX", flag(getTrueDisplayX())},
            {"displayXPerformanceMode", flag(getDisplayXPerformanceMode())},
            {"performanceBoost", flag(getPerformanceBoost())},
            {"displayXPresentAtRefreshRate", flag(getDisplayXPresentAtRefreshRate())},
            {"displayXPresentMode", getDisplayXPresentMode()},
            {"displayXDynamicRange", getDisplayXDynamicRange()},
            {"displayXPrecisePresentation", flag(getDisplayXPrecisePresentation())},
            {"rendererPresentMode", getRendererPresentMode()},
            {"rendererDriverId", getRendererDriverId()},
            {"rendererFilterMode", String.valueOf(getRendererFilterMode())},
            {"rendererSwapRB", flag(getRendererSwapRB())},
            {"graphicsSharpness", container.getExtra("graphicsSharpness", "50")},
            {"graphicsPostFXMode", container.getExtra("graphicsPostFXMode", "0")},
            {"graphicsColorMode", container.getExtra("graphicsColorMode", "0")},
            {"frameGenEngine", container.getExtra("frameGenEngine", "zerofg")},
            {"frameGen", container.getExtra("frameGen", "0")},
            {"frameGenMultiplier", container.getExtra("frameGenMultiplier", "2")},
            {"frameGenTargetRate", container.getExtra("frameGenTargetRate", "-1")},
            {"frameGenFlowScale", container.getExtra("frameGenFlowScale", "70")},
            {"alsaAudioApi", container.getExtra("alsaAudioApi", "auto")},
            {"alsaBufferSize", container.getExtra("alsaBufferSize", "auto")},
            {"pulseLatencyMs", container.getExtra("pulseLatencyMs", "auto")}
        };
        // Do not mix a game-specific limiter with the container's FPS preset.
        if (!extraData.has("nativeFpsLimit") && !extraData.has("nativeFpsLimiterEnabled")
                && !extraData.has("graphicsFpsPreset")) {
            keepSetting("nativeFpsLimit", container.getExtra("nativeFpsLimit", null));
            keepSetting("nativeFpsLimiterEnabled", container.getExtra("nativeFpsLimiterEnabled", null));
            keepSetting("graphicsFpsPreset", container.getExtra("graphicsFpsPreset", "0"));
        }
        for (String[] value : values) keepSetting(value[0], value[1]);
        keepSetting("forceSsbs", flag(container.isForceSsbs()));
        putExtra("envVars", environment);
        putExtra("autoMesaGlVersionOverride", "0");
        putExtra(SETTINGS_SNAPSHOT, "1");
        saveData();
    }



    private void loadCoverArt() {
        if (customCoverArtPath != null && !customCoverArtPath.isEmpty()) {
            File customCoverArtFile = new File(customCoverArtPath);
            if (customCoverArtFile.isFile()) {
                this.coverArt = BitmapFactory.decodeFile(customCoverArtFile.getPath());
                return;
            }
        }
        File defaultCoverArtFile = new File(COVER_ART_DIR, this.name + ".png");
        if (defaultCoverArtFile.isFile()) {
            this.coverArt = BitmapFactory.decodeFile(defaultCoverArtFile.getPath());
        }
    }

    // The Compose library reads artwork by path through its bounded image cache.
    // Keep the legacy bitmap available on demand without decoding every cover on navigation.
    public Bitmap getCoverArt() {
        if (!coverArtLoaded) {
            loadCoverArt();
            coverArtLoaded = true;
        }
        return coverArt;
    }
    public void setCoverArt(Bitmap coverArt) {
        this.coverArt = coverArt;
        coverArtLoaded = true;
    }
    public String getCustomCoverArtPath() { return customCoverArtPath; }

    public void setCustomCoverArtPath(String customCoverArtPath) {
        this.customCoverArtPath = customCoverArtPath;
        putExtra("customCoverArtPath", customCoverArtPath);
        saveData();
    }

    public String getBuiltinDecoder() {
        return VideoDecoderSettings.decoder(getExtra("builtinDecoder", null),
                VideoDecoderSettings.value(getExtra("wincomponents", null), "builtinDecoder", false),
                VideoDecoderSettings.value(getExtra("envVars", null), "WINE_USE_DMO", true),
                container.getBuiltinDecoder());
    }

    public void setBuiltinDecoder(String value) {
        putExtra("builtinDecoder", VideoDecoderSettings.normalizeDecoder(value));
    }

    public boolean getSoftwareDecoding() {
        return VideoDecoderSettings.software(getExtra("softwareDecoding", null),
                VideoDecoderSettings.value(getExtra("wincomponents", null), "softwareDecoding", false),
                VideoDecoderSettings.value(getExtra("envVars", null), "WINE_DO_NOT_CREATE_DXGI_DEVICE_MANAGER", true),
                container.getSoftwareDecoding());
    }

    public void setSoftwareDecoding(boolean value) { putExtra("softwareDecoding", value ? "1" : "0"); }

    public String getAudioDriver() {
        String value = getExtra("audioDriver", null);
        return value == null || value.trim().isEmpty() ? container.getAudioDriver()
                : Container.normalizeAudioDriver(value);
    }

    public String getExtra(String name) { return getExtra(name, ""); }

    public String getExtra(String name, String fallback) {
        try { return extraData.has(name) ? extraData.getString(name) : fallback; }
        catch (JSONException e) { return fallback; }
    }

    public void putExtra(String name, String value) {
        try {
            if (value != null) {
                extraData.put(name, value);
            }
            else extraData.remove(name);
        }
        catch (JSONException e) {}
    }

    public void saveData() {
        if (!file.getName().endsWith(".desktop")) return;

        StringBuilder content = new StringBuilder("[Desktop Entry]\n");
        String containerIdLine = null;
        boolean extraSection = false;
        for (String line : FileUtils.readLines(file)) {
            if (line.startsWith("container_id:")) {
                if (containerIdLine == null) containerIdLine = line;
            } else if (line.contains("[Extra Data]")) {
                extraSection = true;
            } else if (!extraSection && !line.contains("[Desktop Entry]") && !line.isEmpty()) {
                content.append(line).append('\n');
            }
        }

        if (extraData.length() > 0) {
            content.append("\n[Extra Data]\n");
            Iterator<String> keys = extraData.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                try {
                    String value = extraData.getString(key);
                    content.append(key).append('=').append(value).append('\n');
                } catch (JSONException ignored) {}
            }
        }

        // Exported shortcuts launched by a frontend can rely on this instead of an Intent extra.
        if (containerIdLine != null) content.append(containerIdLine).append('\n');
        FileUtils.writeString(file, content.toString());
    }

    public void genUUID() {
        if (getExtra("uuid").equals("")) {
            putExtra("uuid", UUID.randomUUID().toString());
            saveData();
        }
    }

    public void saveCustomCoverArt(Bitmap coverArt) {
        try {
            File coverArtDir = new File(container.getRootDir(), COVER_ART_DIR);
            if (!coverArtDir.exists()) {
                coverArtDir.mkdirs();
            }

            File coverFile = new File(coverArtDir, this.name + ".png");
            if (FileUtils.saveBitmapToFile(coverArt, coverFile)) {
                setCoverArt(coverArt);
                setCustomCoverArtPath(coverFile.getPath());
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void removeCustomCoverArt() {
        if (customCoverArtPath != null && !customCoverArtPath.isEmpty()) {
            File customCoverArtFile = new File(customCoverArtPath);
            if (customCoverArtFile.exists()) customCoverArtFile.delete();
        }

        this.customCoverArtPath = null;
        setCoverArt(null);
        putExtra("customCoverArtPath", null);
        saveData();
    }

    private static final int MAX_CLONE_ATTEMPTS = 1000;

    public File renameTo(String requestedName) {
        if (requestedName == null || this.file == null) return null;
        String clean = requestedName.trim().replaceAll("[\\\\/:*?\"<>|]", "_");
        if (clean.isEmpty()) return null;

        if (!getExtra("gogGameId").isEmpty() || !getExtra("ludashiStore").isEmpty()) {
            if (clean.equals(this.name)) return null;
            putExtra("storeDisplayName", clean);
            saveData();
            return this.file;
        }

        File parent = this.file.getParentFile();
        if (parent == null || !this.file.isFile()) return null;
        String oldBaseName = FileUtils.getBasename(this.file.getPath());
        if (clean.equals(oldBaseName)) return null;

        String ext = getExtension(this.file.getName());
        File target = new File(parent, clean + "." + ext);
        if (target.exists() || !this.file.renameTo(target)) return null;

        File oldLink = new File(parent, oldBaseName + ".lnk");
        boolean renamedLink = false;
        if (oldLink.isFile()) {
            File newLink = new File(parent, clean + ".lnk");
            if (!newLink.exists()) renamedLink = oldLink.renameTo(newLink);
        }

        ArrayList<String> lines = FileUtils.readLines(target);
        String updated = rewriteDesktopLines(lines, oldBaseName, clean, renamedLink, null, false);
        FileUtils.writeString(target, updated);
        return target;
    }

    public boolean cloneToContainer(Container newContainer) {
        if (newContainer == null || this.file == null || !this.file.isFile()) return false;
        try {
            File desktopDir = newContainer.getDesktopDir();
            if (!desktopDir.isDirectory() && !desktopDir.mkdirs()) return false;

            String oldBaseName = FileUtils.getBasename(this.file.getPath());
            String ext = getExtension(this.file.getName());
            File newShortcutFile = allocateCloneFile(desktopDir, oldBaseName, ext);
            if (newShortcutFile == null) return false;

            String newBaseName = FileUtils.getBasename(newShortcutFile.getPath());
            boolean copiedLink = false;
            File sourceParent = this.file.getParentFile();
            if (sourceParent != null) {
                File oldLink = new File(sourceParent, oldBaseName + ".lnk");
                if (oldLink.isFile()) {
                    File newLink = new File(desktopDir, newBaseName + ".lnk");
                    if (!newLink.exists()) copiedLink = FileUtils.copy(oldLink, newLink);
                }
            }

            ArrayList<String> lines = FileUtils.readLines(this.file);
            String updatedContent = rewriteDesktopLines(lines, oldBaseName, newBaseName, copiedLink, newContainer.id, true);
            if (!FileUtils.writeString(newShortcutFile, updatedContent)) return false;

            if (this.iconFile != null && this.iconFile.isFile()) {
                File newIconFile = new File(newContainer.getIconsDir(64), this.iconFile.getName());
                if (!this.iconFile.equals(newIconFile)) FileUtils.copy(this.iconFile, newIconFile);
            }

            return true;
        } catch (Exception e) {
            Log.e("Shortcut", "Failed to clone shortcut to new container", e);
            return false;
        }
    }

    private static String getExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return (dot > 0 && dot + 1 < fileName.length()) ? fileName.substring(dot + 1) : "desktop";
    }

    private static File allocateCloneFile(File desktopDir, String baseName, String ext) {
        File candidate = new File(desktopDir, baseName + "." + ext);
        if (!candidate.exists()) return candidate;
        for (int i = 1; i <= MAX_CLONE_ATTEMPTS; i++) {
            candidate = new File(desktopDir, baseName + " (" + i + ")." + ext);
            if (!candidate.exists()) return candidate;
        }
        return null;
    }

    static String rewriteDesktopLines(List<String> lines, String oldBaseName, String newBaseName,
                                      boolean rewriteLinkExec, Integer newContainerId, boolean dropUuid) {
        StringBuilder out = new StringBuilder();
        String section = "";
        boolean containerIdFound = false;
        boolean nameChanged = !oldBaseName.equals(newBaseName);

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                section = trimmed.substring(1, trimmed.length() - 1);
                out.append(line).append('\n');
                continue;
            }
            if (newContainerId != null && line.startsWith("container_id:")) {
                out.append("container_id:").append(newContainerId).append('\n');
                containerIdFound = true;
                continue;
            }
            if (dropUuid && "Extra Data".equals(section) && line.startsWith("uuid=")) {
                continue;
            }
            if ("Desktop Entry".equals(section) && nameChanged) {
                if (line.startsWith("Name=")) {
                    out.append("Name=").append(newBaseName).append('\n');
                    continue;
                }
                if (rewriteLinkExec && line.startsWith("Exec=")) {
                    out.append("Exec=").append(rewriteExecLinkFilename(line.substring(5), oldBaseName, newBaseName)).append('\n');
                    continue;
                }
            }
            out.append(line).append('\n');
        }

        if (newContainerId != null && !containerIdFound) {
            out.append("container_id:").append(newContainerId).append('\n');
        }
        return out.toString();
    }

    static String rewriteExecLinkFilename(String execValue, String oldBaseName, String newBaseName) {
        if (execValue == null || oldBaseName == null || oldBaseName.isEmpty() || newBaseName == null || newBaseName.isEmpty()) {
            return execValue;
        }
        String[] parts = oldBaseName.split(" ", -1);
        StringBuilder baseRegex = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) baseRegex.append("(?:\\\\\\\\ |\\\\ | )");
            baseRegex.append(Pattern.quote(parts[i]));
        }
        Pattern pattern = Pattern.compile("(?i)(^|[\\\\/\"\\s])" + baseRegex + "(\\.lnk)(?=$|[\"\\s])");
        Matcher matcher = pattern.matcher(execValue);
        StringBuffer sb = new StringBuffer();
        while (matcher.find()) {
            boolean quoted = matcher.end() < execValue.length() && execValue.charAt(matcher.end()) == '"';
            String replacementName = quoted ? newBaseName : newBaseName.replace(" ", "\\ ");
            String replacement = Matcher.quoteReplacement(matcher.group(1) + replacementName + matcher.group(2));
            matcher.appendReplacement(sb, replacement);
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    public int getContainerId() {
        return container.id;
    }

    public String getExecutable() {
        String exe = "";
        try {
            List<String> lines = Files.readAllLines(file.toPath());
            for (String line : lines) {
                if (line.startsWith("Exec")) {
                    exe = line.substring(line.lastIndexOf("\\") + 1, line.length()).replaceAll("\\s+$", "");
                    break;
                }
            }
        }
        catch (IOException e) {
            throw new RuntimeException(e);
        }

        return exe;
    }

    public boolean getRendererNative() {
        String v = getExtra("rendererNative", null);
        return v != null ? v.equals("1") : container.isRendererNative();
    }
    public void setRendererNative(boolean v) { putExtra("rendererNative", v ? "1" : "0"); }

    public boolean getUseDisplayX() {
        String v = getExtra("useDisplayX", null);
        if (v != null) return v.equals("1");
        String legacyDriver = getExtra("displayDriver", null);
        if (legacyDriver != null) return legacyDriver.equalsIgnoreCase("displayx");
        return container.getUseDisplayX();
    }
    public void setUseDisplayX(boolean v) { putExtra("useDisplayX", v ? "1" : "0"); }

    public boolean getTrueDisplayX() {
        String v = getExtra("trueDisplayX", null);
        if (v != null) return v.equals("1");
        v = getLegacyDisplayXValue("backend");
        if (v != null) return "displayx".equalsIgnoreCase(v);
        v = getLegacyDisplayXValue("trueDisplayX");
        return v != null ? v.equals("1") : container.getTrueDisplayX();
    }
    public void setTrueDisplayX(boolean v) { putExtra("trueDisplayX", v ? "1" : "0"); }

    public String getSurfaceFormat() {
        String v = getExtra("surfaceFormat", null);
        if (v == null || v.isEmpty()) v = getLegacyDisplayXValue("surfaceFormat");
        if (v == null || v.isEmpty()) {
            boolean overridesRenderer = getExtra("rendererNative", null) != null
                    || getExtra("useDisplayX", null) != null
                    || getExtra("displayDriver", null) != null;
            if (!overridesRenderer) return container.getSurfaceFormat();
            return getUseDisplayX() ? "rgba8" : "bgra8";
        }
        return "bgra8".equalsIgnoreCase(v) ? "bgra8" : "rgba8";
    }
    public void setSurfaceFormat(String value) {
        putExtra("surfaceFormat", "bgra8".equalsIgnoreCase(value) ? "bgra8" : "rgba8");
    }

    public boolean getDisplayXPerformanceMode() {
        String v = getExtra("displayXPerformanceMode", null);
        if (v == null) v = getLegacyDisplayXValue("performanceMode");
        return v != null ? v.equals("1") : container.getDisplayXPerformanceMode();
    }
    public void setDisplayXPerformanceMode(boolean v) {
        putExtra("displayXPerformanceMode", v ? "1" : "0");
    }

    public boolean getPerformanceBoost() {
        String v = getExtra(com.winlator.cmod.core.GamePerformanceBooster.EXTRA_ENABLED, null);
        return v != null ? v.equals("1") : container.getPerformanceBoost();
    }
    public void setPerformanceBoost(boolean v) {
        putExtra(com.winlator.cmod.core.GamePerformanceBooster.EXTRA_ENABLED, v ? "1" : "0");
    }

    public boolean getDisplayXPresentAtRefreshRate() {
        String v = getExtra("displayXPresentAtRefreshRate", null);
        if (v == null) v = getLegacyDisplayXValue("presentRR");
        return v != null ? v.equals("1") : container.getDisplayXPresentAtRefreshRate();
    }
    public void setDisplayXPresentAtRefreshRate(boolean v) {
        putExtra("displayXPresentAtRefreshRate", v ? "1" : "0");
    }

    public boolean getDisplayXBackPressure() {
        String v = getExtra("displayXBackPressure", null);
        if (v == null) v = getLegacyDisplayXValue("backPressure");
        return v != null ? v.equals("1") : container.getDisplayXBackPressure();
    }

    public String getDisplayXPresentMode() {
        String value = getExtra("displayXPresentMode", null);
        if (value == null || value.isEmpty()) value = getLegacyDisplayXValue("presentMode");
        if (value == null || value.isEmpty()) {
            String previous = getExtra("displayXBackPressure", null);
            if (previous == null) previous = getLegacyDisplayXValue("backPressure");
            return previous != null ? (previous.equals("1") ? "fifo" : "mailbox")
                    : container.getDisplayXPresentMode();
        }
        return Container.normalizeDisplayXPresentMode(value);
    }

    public void setDisplayXPresentMode(String value) {
        putExtra("displayXPresentMode", Container.normalizeDisplayXPresentMode(value));
    }
    public void setDisplayXBackPressure(boolean v) {
        putExtra("displayXBackPressure", v ? "1" : "0");
    }

    public boolean getDisplayXPrecisePresentation() {
        String v = getExtra("displayXPrecisePresentation", null);
        if (v == null) v = getLegacyDisplayXValue("precisePresentation");
        return v != null ? v.equals("1") : container.getDisplayXPrecisePresentation();
    }
    public void setDisplayXPrecisePresentation(boolean v) {
        putExtra("displayXPrecisePresentation", v ? "1" : "0");
    }

    public String getDisplayXDynamicRange() {
        String value = getExtra("displayXDynamicRange", null);
        if (value == null) value = getLegacyDisplayXValue("dynamicRange");
        return value != null ? ("hdr".equalsIgnoreCase(value) ? "hdr" : "sdr") : container.getDisplayXDynamicRange();
    }
    public void setDisplayXDynamicRange(String value) {
        putExtra("displayXDynamicRange", "hdr".equalsIgnoreCase(value) ? "hdr" : "sdr");
    }

    private String getLegacyDisplayXValue(String key) {
        return Container.legacyDisplayXValue(getExtra("displayxConfig", null), key);
    }

    public String getRendererPresentMode() {
        String v = getExtra("rendererPresentMode", null);
        return v != null && !v.isEmpty() ? v : container.getRendererPresentMode();
    }
    public void setRendererPresentMode(String v) { putExtra("rendererPresentMode", v != null ? v : "fifo"); }

    public String getRendererDriverId() {
        String v = getExtra("rendererDriverId", null);
        return v != null ? v : container.getRendererDriverId();
    }
    public void setRendererDriverId(String v) { putExtra("rendererDriverId", v != null ? v : ""); }

    public int getRendererFilterMode() {
        String v = getExtra("graphicsFilterMode", getExtra("rendererFilterMode", null));
        try { return v != null && !v.isEmpty() ? Integer.parseInt(v) : container.getRendererFilterMode(); }
        catch (NumberFormatException e) { return 0; }
    }
    public void setRendererFilterMode(int v) { putExtra("graphicsFilterMode", null); putExtra("rendererFilterMode", String.valueOf(v)); }

    public boolean getRendererSwapRB() {
        String v = getExtra("rendererSwapRB", null);
        return v != null ? v.equals("1") : container.getRendererSwapRB();
    }
    public void setRendererSwapRB(boolean v) { putExtra("rendererSwapRB", v ? "1" : "0"); }
}

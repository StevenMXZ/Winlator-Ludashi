package com.winlator.cmod.inputcontrols;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Environment;
import android.util.JsonReader;

import androidx.preference.PreferenceManager;

import com.winlator.cmod.SettingsFragment;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.FileUtils;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;

public class InputControlsManager {
    private final Context context;
    private ArrayList<ControlsProfile> profiles;
    private int maxProfileId;
    private boolean profilesLoaded = false;

    public InputControlsManager(Context context) {
        this.context = context;
    }

    public static File getProfilesDir(Context context) {
        File profilesDir = new File(context.getFilesDir(), "profiles");
        if (!profilesDir.isDirectory()) profilesDir.mkdir();
        return profilesDir;
    }

    public ArrayList<ControlsProfile> getProfiles() {
        return getProfiles(false);
    }

    public ArrayList<ControlsProfile> getProfiles(boolean ignoreTemplates) {
        if (!profilesLoaded) loadProfiles(ignoreTemplates);
        return profiles;
    }

    private void copyAssetProfilesIfNeeded() {
        File profilesDir = InputControlsManager.getProfilesDir(context);
        if (FileUtils.isEmpty(profilesDir)) {
            FileUtils.copy(context, "inputcontrols/profiles", profilesDir);
            return;
        }

        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);

        int newVersion = AppUtils.getVersionCode(context);
        int oldVersion = preferences.getInt("inputcontrols_app_version", 0);
        if (oldVersion == newVersion) return;
        preferences.edit().putInt("inputcontrols_app_version", newVersion).apply();

        File[] files = profilesDir.listFiles();
        if (files == null) return;

        try {
            AssetManager assetManager = context.getAssets();
            String[] assetFiles = assetManager.list("inputcontrols/profiles");
            for (String assetFile : assetFiles) {
                String assetPath = "inputcontrols/profiles/"+assetFile;
                ControlsProfile originProfile = loadProfile(context, assetManager.open(assetPath));

                File targetFile = null;
                for (File file : files) {
                    ControlsProfile targetProfile = loadProfile(context, file);
                    if (originProfile.id == targetProfile.id && originProfile.getName().equals(targetProfile.getName())) {
                        targetFile = file;
                        break;
                    }
                }

                if (targetFile != null) {
                    FileUtils.copy(context, assetPath, targetFile);
                }
            }
        }
        catch (IOException e) {}
    }

    public void loadProfiles(boolean ignoreTemplates) {
        File profilesDir = InputControlsManager.getProfilesDir(context);
        copyAssetProfilesIfNeeded();

        ArrayList<ControlsProfile> profiles = new ArrayList<>();
        File[] files = profilesDir.listFiles();
        if (files != null) {
            for (File file : files) {
                ControlsProfile profile = loadProfile(context, file);
                if (!(ignoreTemplates && profile.isTemplate())) profiles.add(profile);
                maxProfileId = Math.max(maxProfileId, profile.id);
            }
        }

        sortAlphabetically(profiles);
        this.profiles = profiles;
        profilesLoaded = true;
    }

    private static void sortAlphabetically(ArrayList<ControlsProfile> list) {
        Collections.sort(list, (a, b) -> {
            String nameA = a.getName() != null ? a.getName() : "";
            String nameB = b.getName() != null ? b.getName() : "";
            int result = nameA.compareToIgnoreCase(nameB);
            return result != 0 ? result : Integer.compare(a.id, b.id);
        });
    }

    public void renameProfile(ControlsProfile profile, String name) {
        profile.setName(name);
        profile.save();
        sortAlphabetically(profiles);
    }

    public ControlsProfile createProfile(String name) {
        ControlsProfile profile = new ControlsProfile(context, ++maxProfileId);
        profile.setName(name);
        profile.save();
        profiles.add(profile);
        sortAlphabetically(profiles);
        return profile;
    }

    public ControlsProfile duplicateProfile(ControlsProfile source) {
        String newName;
        for (int i = 1;;i++) {
            newName = source.getName() + " ("+i+")";
            boolean found = false;
            for (ControlsProfile profile : profiles) {
                if (profile.getName().equals(newName)) {
                    found = true;
                    break;
                }
            }
            if (!found) break;
        }

        int newId = ++maxProfileId;
        File newFile = ControlsProfile.getProfileFile(context, newId);

        try {
            JSONObject data = new JSONObject(FileUtils.readString(ControlsProfile.getProfileFile(context, source.id)));
            data.put("id", newId);
            data.put("name", newName);
            if (data.has("template")) data.remove("template");
            FileUtils.writeString(newFile, data.toString());
        }
        catch (JSONException e) {}

        ControlsProfile profile = loadProfile(context, newFile);
        profiles.add(profile);
        sortAlphabetically(profiles);
        return profile;
    }

    public void removeProfile(ControlsProfile profile) {
        File file = ControlsProfile.getProfileFile(context, profile.id);
        if (file.isFile() && file.delete()) profiles.remove(profile);
    }

    private static final String EMBEDDED_PREFIX = "embedded://";

    private static File getCustomIconsDir() {
        File dir = new File(Environment.getExternalStorageDirectory(), "winlator/custom_icons");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private static String shortContentHash(byte[] bytes) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(bytes);
            StringBuilder sb = new StringBuilder(16);
            for (int i = 0; i < 8; i++) sb.append(String.format("%02x", digest[i] & 0xff));
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(java.util.Arrays.hashCode(bytes) & 0x7fffffff);
        }
    }

    private static void extractEmbeddedImages(JSONObject data) {
        JSONObject embedded = data.optJSONObject("customImages");
        if (embedded == null || embedded.length() == 0) return;

        java.util.HashMap<String, String> extractedPaths = new java.util.HashMap<>();
        File iconsDir = getCustomIconsDir();
        java.util.Iterator<String> keys = embedded.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            String b64 = embedded.optString(key, "");
            if (b64.isEmpty()) continue;
            try {
                byte[] bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
                if (bytes == null || bytes.length == 0) continue;
                File outFile = new File(iconsDir, "imported_" + shortContentHash(bytes) + ".png");
                if (!outFile.isFile() || outFile.length() == 0) {
                    try (java.io.FileOutputStream fos = new java.io.FileOutputStream(outFile)) {
                        fos.write(bytes);
                    }
                }
                extractedPaths.put(key, outFile.getAbsolutePath());
            } catch (Exception ignored) {}
        }

        org.json.JSONArray elements = data.optJSONArray("elements");
        if (elements != null) {
            for (int i = 0; i < elements.length(); i++) {
                JSONObject el = elements.optJSONObject(i);
                if (el == null) continue;
                remapEmbeddedPath(el, "customIconPath", extractedPaths);
                remapEmbeddedPath(el, "customThumbPath", extractedPaths);
            }
        }
        data.remove("customImages");
    }

    private static void remapEmbeddedPath(JSONObject el, String field, java.util.HashMap<String, String> map) {
        String val = el.optString(field, "");
        if (val.startsWith(EMBEDDED_PREFIX)) {
            String key = val.substring(EMBEDDED_PREFIX.length());
            String localPath = map.get(key);
            try {
                if (localPath != null) el.put(field, localPath);
                else el.remove(field);
            } catch (JSONException ignored) {}
        }
    }

    public ControlsProfile importProfile(JSONObject data) {
        try {
            if (!data.has("id") || !data.has("name")) return null;
            extractEmbeddedImages(data);
            int newId = ++maxProfileId;
            File newFile = ControlsProfile.getProfileFile(context, newId);
            data.put("id", newId);
            FileUtils.writeString(newFile, data.toString());
            ControlsProfile newProfile = loadProfile(context, newFile);

            int foundIndex = -1;
            for (int i = 0; i < profiles.size(); i++) {
                ControlsProfile profile = profiles.get(i);
                if (profile.getName().equals(newProfile.getName())) {
                    foundIndex = i;
                    break;
                }
            }

            if (foundIndex != -1) {
                profiles.set(foundIndex, newProfile);
            }
            else profiles.add(newProfile);
            sortAlphabetically(profiles);
            return newProfile;
        }
        catch (JSONException e) {
            return null;
        }
    }

    private static void maybeEmbedPath(
            JSONObject el,
            String field,
            java.util.HashMap<String, String> pathToKey,
            JSONObject customImages
    ) {
        String rawPath = el.optString(field, "");
        if (rawPath.isEmpty() || rawPath.startsWith(EMBEDDED_PREFIX)) return;
        File file = new File(rawPath);
        if (!file.isFile() || file.length() <= 0 || file.length() > 4 * 1024 * 1024) return;
        try {
            String key = pathToKey.get(rawPath);
            if (key == null) {
                byte[] bytes = FileUtils.read(file);
                if (bytes == null || bytes.length == 0) return;
                key = "img_" + pathToKey.size() + ".png";
                pathToKey.put(rawPath, key);
                customImages.put(key, android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP));
            }
            el.put(field, EMBEDDED_PREFIX + key);
        } catch (Exception ignored) {}
    }

    public File exportProfile(ControlsProfile profile) {
        File destination;
        SharedPreferences sp = PreferenceManager.getDefaultSharedPreferences(context);
        String winlatorPath = sp.getString("winlator_path_uri", null);
        if (winlatorPath != null) {
            Uri winlatorUri = Uri.parse(winlatorPath);
            destination = new File(FileUtils.getFilePathFromUri(context, winlatorUri), "profiles/" + profile.getName() + ".icp");
        }
        else {
            destination = new File(SettingsFragment.DEFAULT_WINLATOR_PATH, "profiles/" + profile.getName() + ".icp");
        }

        File sourceFile = ControlsProfile.getProfileFile(context, profile.id);
        boolean wroteBundled = false;
        try {
            String raw = FileUtils.readString(sourceFile);
            if (raw != null && !raw.isEmpty()) {
                JSONObject data = new JSONObject(raw);
                org.json.JSONArray elements = data.optJSONArray("elements");
                if (elements != null) {
                    JSONObject customImages = new JSONObject();
                    java.util.HashMap<String, String> pathToKey = new java.util.HashMap<>();
                    for (int i = 0; i < elements.length(); i++) {
                        JSONObject el = elements.optJSONObject(i);
                        if (el == null) continue;
                        maybeEmbedPath(el, "customIconPath", pathToKey, customImages);
                        maybeEmbedPath(el, "customThumbPath", pathToKey, customImages);
                    }
                    if (customImages.length() > 0) {
                        data.put("customImages", customImages);
                        if (destination.getParentFile() != null && !destination.getParentFile().exists()) {
                            destination.getParentFile().mkdirs();
                        }
                        FileUtils.writeString(destination, data.toString());
                        wroteBundled = true;
                    }
                }
            }
        } catch (Exception ignored) {}

        if (!wroteBundled) {
            FileUtils.copy(sourceFile, destination);
        }
        MediaScannerConnection.scanFile(context, new String[]{destination.getAbsolutePath()}, null, null);
        return destination.isFile() ? destination : null;
    }

    public static ControlsProfile loadProfile(Context context, File file) {
        try {
            return loadProfile(context, new FileInputStream(file));
        }
        catch (FileNotFoundException e) {
            return null;
        }
    }

    public static ControlsProfile loadProfile(Context context, InputStream inStream) {
        try (JsonReader reader = new JsonReader(new InputStreamReader(inStream, StandardCharsets.UTF_8))) {
            int profileId = 0;
            String profileName = null;
            float cursorSpeed = Float.NaN;
            int themeColor = 0;
            int fieldsRead = 0;

            reader.beginObject();
            while (reader.hasNext()) {
                String name = reader.nextName();

                if (name.equals("id")) {
                    profileId = reader.nextInt();
                    fieldsRead++;
                }
                else if (name.equals("name")) {
                    profileName = reader.nextString();
                    fieldsRead++;
                }
                else if (name.equals("cursorSpeed")) {
                    cursorSpeed = (float) reader.nextDouble();
                    fieldsRead++;
                }
                else if (name.equals("themeColor")) {
                    themeColor = reader.nextInt();
                    fieldsRead++;
                }
                else {
                    if (fieldsRead == 4) break;
                    reader.skipValue();
                }
            }

            ControlsProfile profile = new ControlsProfile(context, profileId);
            profile.setName(profileName);
            profile.setCursorSpeed(cursorSpeed);
            profile.setThemeColor(themeColor);
            return profile;
        }
        catch (IOException e) {
            return null;
        }
    }

    public ControlsProfile getProfile(int id) {
        for (ControlsProfile profile : getProfiles()) if (profile.id == id) return profile;
        return null;
    }
}

package com.winlator.cmod.core;

import com.winlator.cmod.math.Mathf;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Locale;

public class WineRegistryEditor implements Closeable {
    private final File file;
    private final StringBuilder content;
    private boolean modified = false;
    private boolean createKeyIfNotExist = true;
    private int lastParentKeyPosition = 0;
    private String lastParentKey = "";

    public static class Location {
        public final int offset;
        public final int start;
        public final int end;

        public Location(int offset, int start, int end) {
            this.offset = offset;
            this.start = start;
            this.end = end;
        }

        public int length() {
            return end - start;
        }
    }

    public WineRegistryEditor(File file) {
        this.file = file;
        StringBuilder sb = new StringBuilder();
        if (file.isFile()) {
            long fileLen = file.length();
            if (fileLen > 0 && fileLen < Integer.MAX_VALUE) {
                sb = new StringBuilder((int) fileLen + 256);
            }
            char[] buffer = new char[StreamUtils.BUFFER_SIZE];
            try (BufferedReader reader = new BufferedReader(new FileReader(file), StreamUtils.BUFFER_SIZE)) {
                int n;
                while ((n = reader.read(buffer)) != -1) sb.append(buffer, 0, n);
            } catch (IOException ignored) {
            }
        }
        this.content = sb;
    }

    private static String escape(String str) {
        return str.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String unescape(String str) {
        return str.replace("\\\"", "\"").replace("\\\\", "\\");
    }

    private static boolean lineHasName(String line) {
        int index;
        return (index = line.indexOf('"')) != -1 &&
                (index = line.indexOf('"', index)) != -1 &&
                (index = line.indexOf('=', index)) != -1;
    }

    @Override
    public void close() {
        if (!modified) return;
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        File tempFile = FileUtils.createTempFile(parent, FileUtils.getBasename(file.getPath()));
        boolean success = false;
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(tempFile), StreamUtils.BUFFER_SIZE)) {
            int len = content.length();
            char[] buf = new char[StreamUtils.BUFFER_SIZE];
            for (int pos = 0; pos < len; pos += buf.length) {
                int end = Math.min(len, pos + buf.length);
                content.getChars(pos, end, buf, 0);
                writer.write(buf, 0, end - pos);
            }
            success = true;
        } catch (IOException ignored) {
        }
        if (success) {
            if (!tempFile.renameTo(file)) {
                FileUtils.copy(tempFile, file);
                tempFile.delete();
            }
        } else {
            tempFile.delete();
        }
    }

    private void resetLastParentKeyPositionIfNeed(String newKey) {
        int lastIndex = newKey.lastIndexOf("\\");
        if (lastIndex == -1) {
            lastParentKeyPosition = 0;
            lastParentKey = "";
            return;
        }

        String parentKey = newKey.substring(0, lastIndex);
        if (!parentKey.equals(lastParentKey)) lastParentKeyPosition = 0;
        lastParentKey = parentKey;
    }

    public void setCreateKeyIfNotExist(boolean createKeyIfNotExist) {
        this.createKeyIfNotExist = createKeyIfNotExist;
    }

    private Location createKey(String key) {
        lastParentKeyPosition = 0;
        Location location = getParentKeyLocation(key);
        int insertPos = location != null ? Math.min(content.length(), location.end + 1) : content.length();

        long ticks1601To1970 = 86400L * (369 * 365 + 89) * 10000000;
        long currentTime = System.currentTimeMillis() + ticks1601To1970;
        String entry = "\n[" + escape(key) + "] " + ((currentTime - ticks1601To1970) / 1000) +
                String.format(Locale.ENGLISH, "\n#time=%x%08x", currentTime >> 32, (int) currentTime) + "\n";

        content.insert(insertPos, entry);
        modified = true;
        int endPos = insertPos + entry.length() - 1;
        return new Location(insertPos, endPos, endPos);
    }

    public String getStringValue(String key, String name) {
        return getStringValue(key, name, null);
    }

    public String getStringValue(String key, String name, String fallback) {
        String value = getRawValue(key, name);
        return value != null && value.length() >= 2 ? value.substring(1, value.length() - 1) : fallback;
    }

    public void setStringValue(String key, String name, String value) {
        setRawValue(key, name, value != null ? "\"" + escape(value) + "\"" : "\"\"");
    }

    public Integer getDwordValue(String key, String name) {
        return getDwordValue(key, name, null);
    }

    public Integer getDwordValue(String key, String name, Integer fallback) {
        String value = getRawValue(key, name);
        return value != null && value.length() > 6 ? Integer.decode("0x" + value.substring(6)) : fallback;
    }

    public void setDwordValue(String key, String name, int value) {
        setRawValue(key, name, "dword:" + String.format("%08x", value));
    }

    public void setHexValue(String key, String name, String value) {
        int start = (int) Mathf.roundTo(name.length(), 2) + 7;
        StringBuilder lines = new StringBuilder();
        for (int i = 0, j = start; i < value.length(); i++) {
            if (i > 0 && (i % 2) == 0) lines.append(",");
            if (j++ > 56) {
                lines.append("\\\n  ");
                j = 8;
            }
            lines.append(value.charAt(i));
        }
        setRawValue(key, name, "hex:" + lines);
    }

    public void setHexValue(String key, String name, byte[] bytes) {
        StringBuilder data = new StringBuilder();
        for (byte b : bytes)
            data.append(String.format(Locale.ENGLISH, "%02x", Byte.toUnsignedInt(b)));
        setHexValue(key, name, data.toString());
    }

    private String getRawValue(String key, String name) {
        lastParentKeyPosition = 0;
        Location keyLocation = getKeyLocation(key);
        if (keyLocation == null) return null;

        Location valueLocation = getValueLocation(keyLocation, name);
        if (valueLocation == null) return null;
        if (valueLocation.start < 0 || valueLocation.end > content.length() || valueLocation.start > valueLocation.end) {
            return null;
        }
        return unescape(content.substring(valueLocation.start, valueLocation.end));
    }

    private void setRawValue(String key, String name, String value) {
        resetLastParentKeyPositionIfNeed(key);

        Location keyLocation = getKeyLocation(key);
        if (keyLocation == null) {
            if (createKeyIfNotExist) {
                keyLocation = createKey(key);
            } else return;
        }

        Location valueLocation = getValueLocation(keyLocation, name);
        if (valueLocation == null) {
            int insertPos = Math.min(content.length(), Math.max(0, keyLocation.end));
            content.insert(insertPos, "\n" + (name != null ? "\"" + escape(name) + "\"" : "@") + "=" + value);
        } else {
            int start = Math.max(0, Math.min(content.length(), valueLocation.start));
            int end = Math.max(start, Math.min(content.length(), valueLocation.end));
            if (end - start == value.length() && content.substring(start, end).equals(value)) {
                return;
            }
            content.replace(start, end, value);
        }
        modified = true;
    }

    public void removeValue(String key, String name) {
        lastParentKeyPosition = 0;
        Location keyLocation = getKeyLocation(key);
        if (keyLocation == null) return;

        Location valueLocation = getValueLocation(keyLocation, name);
        if (valueLocation == null) return;
        removeRegion(valueLocation);
    }

    public boolean removeKey(String key) {
        return removeKey(key, false);
    }

    public boolean removeKey(String key, boolean removeTree) {
        lastParentKeyPosition = 0;
        boolean removed = false;
        if (removeTree) {
            Location location;
            while ((location = getKeyLocation(key, true)) != null) {
                if (removeRegion(location)) removed = true;
            }
        } else {
            Location location = getKeyLocation(key, false);
            if (location != null && removeRegion(location)) removed = true;
        }
        return removed;
    }

    private boolean removeRegion(Location location) {
        int offset = Math.max(0, Math.min(content.length(), location.offset));
        boolean skipLine = offset > 0 && content.charAt(offset - 1) == '\n';
        int end = Math.max(offset, Math.min(content.length(), location.end + (skipLine ? 1 : 0)));
        if (end <= offset) return false;
        content.delete(offset, end);
        modified = true;
        return true;
    }

    private Location getKeyLocation(String key) {
        return getKeyLocation(key, false);
    }

    private Location getKeyLocation(String key, boolean keyAsPrefix) {
        int len = content.length();
        int lastIndex = key.lastIndexOf("\\");
        String parentKey = lastParentKeyPosition == 0 && lastIndex != -1 ? "[" + escape(key.substring(0, lastIndex)) : null;

        int pos = Math.min(len, Math.max(0, lastParentKeyPosition));
        key = "[" + escape(key) + (!keyAsPrefix ? "]" : "");
        int start = -1;
        int end = -1;
        int emptyLines = 0;
        int offset = 0;

        while (pos < len) {
            int nl = content.indexOf("\n", pos);
            int lineEnd = nl != -1 ? nl : len;
            int lineLen = lineEnd - pos;
            boolean hasCr = lineLen > 0 && content.charAt(lineEnd - 1) == '\r';
            int trimmedEnd = hasCr ? lineEnd - 1 : lineEnd;
            int trimmedLen = trimmedEnd - pos;

            if (start == -1) {
                if (parentKey != null && regionStartsWith(pos, trimmedLen, parentKey)) {
                    lastParentKeyPosition = pos;
                    parentKey = null;
                }

                if (parentKey == null && regionStartsWith(pos, trimmedLen, key)) {
                    offset = pos - 1;
                    start = lineEnd + (nl != -1 ? 1 : 0);
                }
            } else {
                if (trimmedLen > 0 && content.charAt(pos) == '[') {
                    end = Math.max(-1, pos - emptyLines - 1);
                    break;
                } else emptyLines = trimmedLen == 0 ? emptyLines + 1 : 0;
            }
            pos = nl != -1 ? nl + 1 : len;
        }

        if (end == -1) end = len - 1;
        return start != -1 ? new Location(offset, start, Math.max(start, end)) : null;
    }

    private boolean regionStartsWith(int pos, int lineLen, String prefix) {
        int pLen = prefix.length();
        if (lineLen < pLen) return false;
        for (int i = 0; i < pLen; i++) {
            if (content.charAt(pos + i) != prefix.charAt(i)) return false;
        }
        return true;
    }

    private Location getParentKeyLocation(String key) {
        String[] parts = key.split("\\\\");
        ArrayList<String> stack = new ArrayList<>(Arrays.asList(parts).subList(0, parts.length - 1));

        while (!stack.isEmpty()) {
            String currentKey = String.join("\\", stack);
            Location location = getKeyLocation(currentKey, true);
            if (location != null) return location;
            stack.remove(stack.size() - 1);
        }

        return null;
    }

    private Location getValueLocation(Location keyLocation, String name) {
        if (keyLocation.start >= keyLocation.end) return null;
        int len = content.length();
        int base = Math.min(len, keyLocation.start);
        int limit = Math.min(len, keyLocation.end);
        String prefix = name != null ? "\"" + escape(name) + "\"=" : "@=";
        int pos = base;
        int start = -1;
        int end = -1;
        int offset = 0;

        while (pos < limit) {
            int nl = content.indexOf("\n", pos);
            int lineEnd = (nl != -1 && nl < limit) ? nl : limit;
            int lineLen = lineEnd - pos;
            boolean hasCr = lineLen > 0 && content.charAt(lineEnd - 1) == '\r';
            int trimmedEnd = hasCr ? lineEnd - 1 : lineEnd;
            int trimmedLen = trimmedEnd - pos;

            if (start == -1) {
                if (regionStartsWith(pos, trimmedLen, prefix)) {
                    offset = (pos - base) - 1;
                    start = (pos - base) + prefix.length();
                }
            } else {
                if (trimmedLen == 0 || lineHasName(content.substring(pos, trimmedEnd))) {
                    end = (pos - base) - 1;
                    break;
                }
            }
            if (nl == -1 || nl >= limit) {
                pos = limit;
                break;
            }
            pos = nl + 1;
        }

        if (end == -1) end = pos - base;
        return start != -1 ? new Location(base + offset, base + start, base + end) : null;
    }

    public void importReg(String regFile) {
        try {
            JSONObject jobj = new JSONObject(regFile);
            Iterator<String> iterator = jobj.keys();
            while (iterator.hasNext()) {
                String key = iterator.next();
                JSONArray entries = jobj.getJSONArray(key);
                for (int i = 0; i < entries.length(); i++) {
                    JSONObject entry = entries.getJSONObject(i);
                    String type = entry.getString("type");
                    String name = (entry.getString("name").isEmpty()) ? null : entry.getString("name");
                    String value = entry.getString("value");
                    switch (type) {
                        case "String":
                            setStringValue(key, name, value);
                            break;
                        case "Dword":
                            setDwordValue(key, name, Integer.parseInt(value));
                            break;
                        default:
                            break;
                    }
                }
            }
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
    }
}

package com.winlator.cmod.core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Fast path for the small set of plain string values managed at launch. */
public final class StartupRegistry {
    private StartupRegistry() {}

    public static boolean apply(File registry, Map<String, Map<String, String>> changes) {
        if (!registry.isFile()) return false;
        Path path = registry.toPath();
        Path temporary = null;
        try {
            String original = new String(Files.readAllBytes(path), StandardCharsets.ISO_8859_1);
            String updated = rewrite(original, changes);
            if (updated == null) return false;
            if (original.equals(updated)) return true;
            temporary = Files.createTempFile(path.getParent(), ".startup-", ".reg");
            Files.write(temporary, updated.getBytes(StandardCharsets.ISO_8859_1));
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException error) {
            return false;
        } finally {
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); } catch (IOException ignored) {}
            }
        }
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    // Null means use WineRegistryEditor (missing keys, unusual types or duplicate entries).
    // The byte-preserving mapping is safe because all startup names and values are ASCII.
    static String rewrite(String original, Map<String, Map<String, String>> changes) {
        Map<String, Map<String, String>> headers = new HashMap<>();
        Map<String, Set<String>> seen = new HashMap<>();
        for (Map.Entry<String, Map<String, String>> section : changes.entrySet()) {
            headers.put("[" + escape(section.getKey()) + "]", section.getValue());
        }
        StringBuilder output = new StringBuilder(original.length());
        String current = null;
        Map<String, String> values = null;
        for (String line : original.split("(?<=\\n)", -1)) {
            if (line.startsWith("[")) {
                current = null;
                values = null;
                for (String header : headers.keySet()) {
                    if (line.startsWith(header)) {
                        if (seen.containsKey(header)) return null;
                        current = header;
                        values = headers.get(header);
                        seen.put(header, new HashSet<>());
                        break;
                    }
                }
            }
            boolean handled = false;
            if (values != null && line.startsWith("\"")) {
                for (Map.Entry<String, String> entry : values.entrySet()) {
                    String prefix = "\"" + escape(entry.getKey()) + "\"=";
                    if (!line.startsWith(prefix)) continue;
                    if (!seen.get(current).add(entry.getKey())) return null;
                    String raw = line.substring(prefix.length());
                    if (raw.endsWith("\n")) raw = raw.substring(0, raw.length() - 1);
                    if (raw.endsWith("\r")) raw = raw.substring(0, raw.length() - 1);
                    if (!raw.matches("\"(?:[^\"\\\\]|\\\\.)*\"")) return null;
                    if (entry.getValue() != null) {
                        output.append(prefix).append("\"").append(escape(entry.getValue())).append("\"")
                                .append(line.substring(prefix.length() + raw.length()));
                    }
                    handled = true;
                    break;
                }
            }
            if (!handled) output.append(line);
        }
        for (Map.Entry<String, Map<String, String>> section : headers.entrySet()) {
            Set<String> found = seen.get(section.getKey());
            for (Map.Entry<String, String> entry : section.getValue().entrySet()) {
                if (entry.getValue() != null && (found == null || !found.contains(entry.getKey())))
                    return null;
            }
        }
        return output.toString();
    }
}

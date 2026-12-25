package com.winlator.cmod.core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Batch-edit service Start values without repeatedly scanning or copying system.reg. */
final class WineServiceRegistry {
    private static final String[] CONTROL_SETS = {"CurrentControlSet", "ControlSet001", "ControlSet002"};
    private static final Pattern SECTION = Pattern.compile("(?m)^\\[([^\\r\\n]*)\\][^\\r\\n]*(?:\\r?\\n|$)");
    private static final Pattern START = Pattern.compile("(?im)^\"Start\"[ \\t]*=[ \\t]*[^\\r\\n]*");

    private WineServiceRegistry() {}

    static void apply(File file, Map<String, Integer> services) throws IOException {
        if (!file.isFile()) return;
        Path registry = file.toPath();
        // ISO-8859-1 is a reversible byte mapping; only ASCII service keys and
        // DWORD values are edited, preserving all unrelated registry bytes.
        String original = new String(Files.readAllBytes(registry), StandardCharsets.ISO_8859_1);
        String updated = rewrite(original, services);
        if (original.equals(updated)) return;

        Path temporary = Files.createTempFile(registry.getParent(), ".services-", ".reg");
        try {
            Files.write(temporary, updated.getBytes(StandardCharsets.ISO_8859_1));
            try {
                Files.move(temporary, registry, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, registry, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    static String rewrite(String original, Map<String, Integer> services) {
        Map<String, String> desired = new HashMap<>();
        for (Map.Entry<String, Integer> service : services.entrySet()) {
            String value = String.format(Locale.ROOT, "dword:%08x", service.getValue());
            for (String controlSet : CONTROL_SETS) {
                String key = "System\\\\" + controlSet + "\\\\Services\\\\" + service.getKey();
                desired.put(key.toLowerCase(Locale.ROOT), value);
            }
        }

        Matcher sections = SECTION.matcher(original);
        Matcher starts = START.matcher(original);
        if (!sections.find()) return original;
        StringBuilder result = new StringBuilder(original.length());
        int copied = 0;
        do {
            String value = desired.get(sections.group(1).toLowerCase(Locale.ROOT));
            int bodyStart = sections.end();
            String newline = bodyStart >= 2 && original.charAt(bodyStart - 2) == '\r'
                    && original.charAt(bodyStart - 1) == '\n' ? "\r\n" : "\n";
            boolean next = sections.find();
            int bodyEnd = next ? sections.start() : original.length();
            if (value != null) {
                starts.region(bodyStart, bodyEnd);
                boolean found = false;
                while (starts.find()) {
                    found = true;
                    String line = starts.group();
                    if (line.substring(line.indexOf('=') + 1).trim().equalsIgnoreCase(value)) continue;
                    result.append(original, copied, starts.start()).append("\"Start\"=").append(value);
                    copied = starts.end();
                }
                if (!found) {
                    // Add a missing value only to an existing service section.
                    // Keep header metadata and trailing blank lines intact.
                    int insertion = bodyEnd;
                    while (insertion > bodyStart && (original.charAt(insertion - 1) == '\n'
                            || original.charAt(insertion - 1) == '\r')) insertion--;
                    result.append(original, copied, insertion);
                    if (insertion > 0 && original.charAt(insertion - 1) != '\n') result.append(newline);
                    result.append("\"Start\"=").append(value);
                    if (insertion == bodyEnd) result.append(newline);
                    copied = insertion;
                }
            }
            if (!next) break;
        } while (true);
        if (copied == 0) return original;
        return result.append(original, copied, original.length()).toString();
    }
}

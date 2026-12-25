package com.winlator.cmod.core;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Reads the first variant from Wine's UTF-16 COLORNAMES / SIZENAMES PE resources. */
final class MsstylesResources {
    private MsstylesResources() {}

    static String firstName(byte[] image, String type) {
        try {
            ByteBuffer data = ByteBuffer.wrap(image).order(ByteOrder.LITTLE_ENDIAN);
            int pe = data.getInt(0x3c);
            if (pe < 64 || data.getInt(pe) != 0x4550) return null;
            int sections = Short.toUnsignedInt(data.getShort(pe + 6));
            int optionalSize = Short.toUnsignedInt(data.getShort(pe + 20));
            int optional = pe + 24;
            int magic = Short.toUnsignedInt(data.getShort(optional));
            if (magic != 0x10b && magic != 0x20b) return null;
            int directories = optional + (magic == 0x20b ? 112 : 96);
            if (directories + 24 > optional + optionalSize) return null;
            int resourceRva = data.getInt(directories + 16);
            int table = optional + optionalSize;
            int root = offset(data, table, sections, resourceRva);
            int directory = root;
            // Type -> resource name -> language. Resolve relative resource offsets only.
            for (int depth = 0; depth < 3; depth++) {
                int count = Short.toUnsignedInt(data.getShort(directory + 12))
                    + Short.toUnsignedInt(data.getShort(directory + 14));
                boolean found = false;
                for (int i = 0; i < count; i++) {
                    int entry = directory + 16 + i * 8;
                    int name = data.getInt(entry);
                    if (depth == 0) {
                        if (name >= 0) continue;
                        int text = Math.addExact(root, name & 0x7fffffff);
                        int length = Short.toUnsignedInt(data.getShort(text));
                        if (length != type.length() || !type.equals(new String(image, text + 2, length * 2, StandardCharsets.UTF_16LE))) continue;
                    }
                    int target = data.getInt(entry + 4);
                    directory = Math.addExact(root, target & 0x7fffffff);
                    if (target >= 0) {
                        int start = offset(data, table, sections, data.getInt(directory));
                        int bytes = data.getInt(directory + 4);
                        if (bytes < 2 || bytes > image.length - start) return null;
                        int end = start;
                        while (end - start < bytes - 1 && data.getShort(end) != 0) end += 2;
                        if (end == start || end - start > 128) return null;
                        return new String(image, start, end - start, StandardCharsets.UTF_16LE);
                    }
                    found = true;
                    break;
                }
                if (!found) return null;
            }
        } catch (IndexOutOfBoundsException | IllegalArgumentException | ArithmeticException ignored) {
            // Imported files can be truncated or have invalid resource offsets.
        }
        return null;
    }

    private static int offset(ByteBuffer data, int table, int count, int rva) {
        for (int i = 0; i < count; i++) {
            int section = table + i * 40;
            long delta = Integer.toUnsignedLong(rva) - Integer.toUnsignedLong(data.getInt(section + 12));
            long rawSize = Integer.toUnsignedLong(data.getInt(section + 16));
            if (delta >= 0 && delta < rawSize) {
                long result = Integer.toUnsignedLong(data.getInt(section + 20)) + delta;
                if (result < data.limit()) return (int) result;
            }
        }
        throw new IllegalArgumentException("Unmapped resource RVA");
    }
}

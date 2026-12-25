package com.winlator.cmod.core;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Collections;
import java.util.Locale;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public abstract class MsstylesStore {
    public static final String EXTENSION = ".msstyles";
    private static final Pattern INVALID_NAME_CHARS = Pattern.compile("[^A-Za-z0-9_.-]");

    private static File getDir(Context context) {
        return new File(context.getFilesDir(), "msstyles");
    }

    public static boolean isValidName(String name) {
        return name != null && !name.isEmpty() && !name.equals(".") && !name.equals("..") && !INVALID_NAME_CHARS.matcher(name).find();
    }

    public static File getFile(Context context, String name) {
        if (!isValidName(name)) throw new IllegalArgumentException("Invalid theme name");
        return new File(getDir(context), name + EXTENSION);
    }

    public static boolean exists(Context context, String name) {
        return isValidName(name) && getFile(context, name).isFile();
    }

    public static List<String> list(Context context) {
        List<String> names = new ArrayList<>();
        File[] files = getDir(context).listFiles((dir, fileName) -> fileName.endsWith(EXTENSION));
        if (files != null) {
            Arrays.sort(files);
            for (File file : files) {
                String fileName = file.getName();
                names.add(fileName.substring(0, fileName.length() - EXTENSION.length()));
            }
        }
        return names;
    }

    public static String importFrom(Context context, Uri uri, String displayName) {
        String name = displayName != null ? displayName : "theme";
        if (name.toLowerCase(Locale.ROOT).endsWith(EXTENSION)) name = name.substring(0, name.length() - EXTENSION.length());
        name = INVALID_NAME_CHARS.matcher(name).replaceAll("_");
        if (!isValidName(name)) name = "theme";

        File dir = getDir(context);
        File stage = null;
        try {
            if (!dir.isDirectory() && !dir.mkdirs()) return null;
            stage = File.createTempFile(".import-", ".tmp", dir);
            if (!FileUtils.copy(context, uri, stage) || !isPeImage(stage)) return null;
            // Same-directory rename replaces a valid theme only after validation.
            File destination = getFile(context, name);
            synchronized (MsstylesStore.class) {
                long modified = Math.max(System.currentTimeMillis(), destination.lastModified() + 1);
                if (!stage.setLastModified(modified)) return null;
                if (!stage.renameTo(destination)) return null;
                cached = null;
            }
            return name;
        } catch (IOException error) {
            return null;
        } finally {
            if (stage != null) stage.delete();
        }
    }

    private static final class Metadata {
        final String path;
        final long size, modified;
        String color = "NormalColor", variantSize = "NormalSize";
        final Map<String, String> colors = new HashMap<>();
        Metadata(File file) { path = file.getAbsolutePath(); size = file.length(); modified = file.lastModified(); }
    }
    // One immutable parsed theme is retained between the two apply-time queries.
    private static Metadata cached;
    private static synchronized Metadata metadata(Context context, String name) {
        File file = getFile(context, name);
        if (cached != null && cached.path.equals(file.getAbsolutePath()) && cached.size == file.length() && cached.modified == file.lastModified()) return cached;
        Metadata next = new Metadata(file);
        try {
            byte[] data = Files.readAllBytes(file.toPath());
            String resourceColor = MsstylesResources.firstName(data, "COLORNAMES");
            String resourceSize = MsstylesResources.firstName(data, "SIZENAMES");
            if (resourceColor != null) next.color = resourceColor;
            if (resourceSize != null) next.variantSize = resourceSize;
            boolean foundVariant = resourceColor != null && resourceSize != null, foundColors = false;
            for (Charset charset : new Charset[]{StandardCharsets.UTF_16LE, StandardCharsets.ISO_8859_1}) {
                String text = new String(data, charset);
                if (!foundVariant) {
                    String color = findSection(text, "[ColorScheme."), size = findSection(text, "[Size.");
                    if (resourceColor == null && color != null) next.color = color;
                    if (resourceSize == null && size != null) next.variantSize = size;
                    foundVariant = color != null || size != null;
                }
                int start = text.indexOf("[SysMetrics]");
                if (!foundColors && start >= 0) {
                    int end = text.indexOf("\n[", start + 1);
                    for (String line : text.substring(start, end != -1 ? end : text.length()).split("\r?\n")) {
                        int comment = line.indexOf(';');
                        if (comment >= 0) line = line.substring(0, comment);
                        int equals = line.indexOf('=');
                        if (equals < 0) continue;
                        String value = line.substring(equals + 1).trim();
                        if (value.matches("\\d+ \\d+ \\d+")) next.colors.put(line.substring(0, equals).trim(), value);
                    }
                    foundColors = true;
                }
                if (foundVariant && foundColors) break;
            }
        } catch (IOException ignored) { return next; }
        cached = next;
        return next;
    }

    public static String[] getVariants(Context context, String name) {
        Metadata info = metadata(context, name);
        return new String[]{info.color, info.variantSize};
    }
    public static Map<String, String> getSysColors(Context context, String name) {
        return Collections.unmodifiableMap(metadata(context, name).colors);
    }

    private static String findSection(String text, String prefix) {
        int index = 0;
        while ((index = text.indexOf(prefix, index)) != -1) {
            int start = index + prefix.length();
            int end = text.indexOf(']', start);
            boolean commented = index > 0 && text.charAt(index - 1) == ';';
            if (!commented && end != -1 && end - start < 40) return text.substring(start, end);
            index = start;
        }
        return null;
    }

    public static boolean delete(Context context, String name) {
        return FileUtils.delete(getFile(context, name));
    }

    private static boolean isPeImage(File file) {
        try (RandomAccessFile data = new RandomAccessFile(file, "r")) {
            if (data.length() < 64 || data.read() != 'M' || data.read() != 'Z') return false;
            data.seek(0x3c);
            long header = Integer.toUnsignedLong(Integer.reverseBytes(data.readInt()));
            if (header < 64 || header > data.length() - 4) return false;
            data.seek(header);
            return data.readInt() == 0x50450000;
        } catch (IOException error) { return false; }
    }
}

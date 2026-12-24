package com.winlator.cmod.contents;

import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Installs one APK-provided ELF without replacing the ImageFS default driver. */
public final class GladioDriverInstaller {
    private GladioDriverInstaller() {}

    @FunctionalInterface
    public interface AssetSource {
        InputStream open() throws IOException;
    }

    /** APK metadata identifies the immutable asset; verify bytes only on cache miss. */
    public static synchronized File installBundled(File builtins, String expectedSha,
                                                   AssetSource source) throws IOException {
        if (expectedSha == null || !expectedSha.matches("[0-9a-f]{64}"))
            throw new IOException("Invalid bundled Gladio checksum");
        File destination = new File(builtins, "gladio-" + expectedSha);
        if (new File(destination, "libGL.so.1").isFile()
                && new File(destination, "libGL.so.1").length() > 0
                && new File(destination, "libGL.so").isFile()) return destination;

        Files.createDirectories(builtins.toPath());
        Path temp = Files.createTempFile(builtins.toPath(), ".gladio-source-", ".so");
        try {
            try (InputStream input = source.open()) {
                Files.copy(input, temp, StandardCopyOption.REPLACE_EXISTING);
            }
            return install(temp.toFile(), builtins, expectedSha);
        } finally { Files.deleteIfExists(temp); }
    }

    public static synchronized File install(File source, File builtins) throws IOException {
        return install(source, builtins, null);
    }

    private static File install(File source, File builtins, String expectedSha) throws IOException {
        if (!source.isFile() || source.length() == 0)
            throw new IOException("Packaged Gladio library missing");
        ElfLibrary.dependencies(source);
        MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
        try (InputStream input = new FileInputStream(source)) {
            byte[] buffer = new byte[32768]; int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        StringBuilder version = new StringBuilder();
        for (byte b : digest.digest()) version.append(String.format(Locale.ROOT, "%02x", b & 255));
        if (expectedSha != null && !expectedSha.equals(version.toString()))
            throw new IOException("Bundled Gladio checksum mismatch");
        Files.createDirectories(builtins.toPath());
        File destination = new File(builtins, "gladio-" + version);
        if (new File(destination, "libGL.so.1").isFile()
                && new File(destination, "libGL.so").isFile()) return destination;
        Path stage = Files.createTempDirectory(builtins.toPath(), ".gladio-");
        try {
            Files.copy(source.toPath(), stage.resolve("libGL.so.1"));
            Files.createSymbolicLink(stage.resolve("libGL.so"), Paths.get("libGL.so.1"));
            if (destination.exists()) {
                try (var walk = Files.walk(destination.toPath())) {
                    List<Path> entries = new ArrayList<>();
                    walk.sorted(Comparator.reverseOrder()).forEach(entries::add);
                    for (Path entry : entries) Files.deleteIfExists(entry);
                }
            }
            Files.move(stage, destination.toPath());
            return destination;
        } finally {
            // Only these two files can exist in the private staging directory.
            Files.deleteIfExists(stage.resolve("libGL.so"));
            Files.deleteIfExists(stage.resolve("libGL.so.1"));
            Files.deleteIfExists(stage);
        }
    }
}

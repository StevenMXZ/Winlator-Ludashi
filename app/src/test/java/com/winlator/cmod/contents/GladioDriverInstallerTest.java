package com.winlator.cmod.contents;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public class GladioDriverInstallerTest {
    private static byte[] library() {
        ByteBuffer b = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0,0x464c457f); b.put(4,(byte)2); b.put(5,(byte)1);
        b.putShort(16,(short)3); b.putShort(18,(short)183);
        b.putLong(32,64); b.putShort(54,(short)56); b.putShort(56,(short)2);
        b.putInt(64,1); b.putLong(96,512);
        b.putInt(120,2); b.putLong(128,200); b.putLong(152,48);
        b.putLong(200,1); b.putLong(208,0);
        b.putLong(216,5); b.putLong(224,300);
        b.position(300); b.put(new byte[]{'l','i','b','c','.','s','o',0});
        return b.array();
    }
    private static void clean(Path root) throws IOException {
        try (var files = Files.walk(root)) {
            for (Path p : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }
    @Test public void updatesByContentAndKeepsThePreviousBinaryAndOtherDrivers() throws Exception {
        Path root = Files.createTempDirectory("gladio-install");
        try {
            Path source = root.resolve("libgladio.so"), builtins = root.resolve("drivers");
            Files.createDirectories(builtins.resolve("zink"));
            Files.write(builtins.resolve("zink/keep"), "unchanged".getBytes(StandardCharsets.UTF_8));
            byte[] first = library(); Files.write(source, first);
            File one = GladioDriverInstaller.install(source.toFile(),builtins.toFile());
            assertArrayEquals(first,Files.readAllBytes(one.toPath().resolve("libGL.so.1")));
            assertTrue(Files.isSymbolicLink(one.toPath().resolve("libGL.so")));
            assertEquals(one,GladioDriverInstaller.install(source.toFile(),builtins.toFile()));
            byte[] second = first.clone(); second[511] = 1; Files.write(source,second);
            File two = GladioDriverInstaller.install(source.toFile(),builtins.toFile());
            assertNotEquals(one,two);
            assertArrayEquals(first,Files.readAllBytes(one.toPath().resolve("libGL.so.1")));
            assertArrayEquals(second,Files.readAllBytes(two.toPath().resolve("libGL.so")));
            assertEquals("unchanged", new String(Files.readAllBytes(builtins.resolve("zink/keep")), StandardCharsets.UTF_8));
            try (var files = Files.list(builtins)) { assertFalse(files.anyMatch(p -> p.getFileName().toString().startsWith(".gladio-"))); }
        } finally { clean(root); }
    }
    @Test public void bundledAssetIsOpenedOnlyOnCacheMissAndVerifiedBeforeInstall() throws Exception {
        Path root = Files.createTempDirectory("gladio-bundled");
        try {
            byte[] first = library();
            StringBuilder hash = new StringBuilder();
            for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(first))
                hash.append(String.format(Locale.ROOT, "%02x", b & 255));
            File builtins = root.toFile();
            File one = GladioDriverInstaller.installBundled(builtins, hash.toString(),
                    () -> new ByteArrayInputStream(first));
            assertArrayEquals(first, Files.readAllBytes(one.toPath().resolve("libGL.so.1")));
            assertEquals(one, GladioDriverInstaller.installBundled(builtins, hash.toString(),
                    () -> { throw new IOException("Cached asset must not be opened"); }));
            String wrong = String.join("", Collections.nCopies(64, "0"));
            try {
                GladioDriverInstaller.installBundled(builtins, wrong, () -> new ByteArrayInputStream(first));
                fail("Expected checksum rejection");
            } catch (IOException expected) {}
            assertFalse(new File(builtins, "gladio-" + wrong).exists());
            try (var files = Files.list(root)) {
                assertFalse(files.anyMatch(p -> p.getFileName().toString().startsWith(".gladio-")));
            }
        } finally { clean(root); }
    }

    @Test public void bundledRepoAssetMatchesSourceJsonAndInstallsCleanly() throws Exception {
        Path assetDir = Files.exists(Paths.get("app/src/main/assets/graphics_driver/gladio/source.json"))
                ? Paths.get("app/src/main/assets/graphics_driver/gladio")
                : Paths.get("src/main/assets/graphics_driver/gladio");
        assertTrue("Expected bundled Gladio asset directory at " + assetDir.toAbsolutePath(),
                Files.isRegularFile(assetDir.resolve("source.json")));
        JSONObject meta = new JSONObject(new String(Files.readAllBytes(assetDir.resolve("source.json")), StandardCharsets.UTF_8));
        String expectedSha = meta.getString("sha256");
        Path lib = assetDir.resolve("libGL.so.1");
        assertTrue(Files.isRegularFile(lib));
        Set<String> platform = new HashSet<>(Arrays.asList("libc.so", "libm.so", "libdl.so", "liblog.so", "libandroid.so"));
        assertTrue(platform.containsAll(ElfLibrary.dependencies(lib.toFile())));
        Path root = Files.createTempDirectory("gladio-real-asset");
        try {
            File installed = GladioDriverInstaller.installBundled(root.toFile(), expectedSha, () -> Files.newInputStream(lib));
            assertEquals("gladio-" + expectedSha, installed.getName());
            assertTrue(new File(installed, "libGL.so.1").isFile());
            assertTrue(Files.isSymbolicLink(installed.toPath().resolve("libGL.so")));
            assertArrayEquals(Files.readAllBytes(lib), Files.readAllBytes(installed.toPath().resolve("libGL.so.1")));
        } finally { clean(root); }
    }

    @Test public void rejectsMissingAndWrongArchitectureWithoutInstallingAnything() throws Exception {
        Path root = Files.createTempDirectory("gladio-reject");
        try {
            File source = root.resolve("libgladio.so").toFile(), target = root.resolve("drivers").toFile();
            try { GladioDriverInstaller.install(source,target); fail(); } catch (IOException expected) {}
            byte[] wrong = library(); wrong[18] = 62; Files.write(source.toPath(),wrong);
            try { GladioDriverInstaller.install(source,target); fail(); } catch (IOException expected) {}
            assertFalse(target.exists());
        } finally { clean(root); }
    }
}

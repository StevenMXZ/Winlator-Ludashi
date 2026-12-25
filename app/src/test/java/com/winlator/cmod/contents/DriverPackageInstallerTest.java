package com.winlator.cmod.contents;

import android.content.Context;
import android.net.Uri;
import com.winlator.cmod.core.FileUtils;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class DriverPackageInstallerTest {
    private byte[] library(String dependency) {
        ByteBuffer b=ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0,0x464c457f); b.put(4,(byte)2); b.put(5,(byte)1);
        b.putShort(16,(short)3); b.putShort(18,(short)183);
        b.putLong(32,64); b.putShort(54,(short)56); b.putShort(56,(short)2);
        b.putInt(64,1); b.putLong(96,512);
        b.putInt(120,2); b.putLong(128,200); b.putLong(152,48);
        b.putLong(200,1); b.putLong(216,5); b.putLong(224,300);
        b.position(300); b.put((dependency+"\0").getBytes(StandardCharsets.UTF_8));
        return b.array();
    }
    private void entry(ZipOutputStream zip,String name,byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name)); zip.write(bytes); zip.closeEntry();
    }
    private static String sha256(byte[] data) throws Exception {
        StringBuilder hash = new StringBuilder();
        for (byte b : MessageDigest.getInstance("SHA-256").digest(data))
            hash.append(String.format(Locale.ROOT, "%02x", b & 255));
        return hash.toString();
    }
    private File packGladio(Context context, String version, byte[] libBytes) throws Exception {
        File archive = File.createTempFile("gladio-" + version + "-", ".zip", context.getCacheDir());
        JSONObject meta = new JSONObject().put("schemaVersion", 1).put("type", "gladio")
                .put("name", "Gladio").put("packageVersion", version).put("driverVersion", version)
                .put("libraryName", "libGL.so.1").put("sha256", sha256(libBytes))
                .put("description", "Gladio Direct " + version + " for Android ARM64");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(archive))) {
            entry(zip, "meta.json", meta.toString().getBytes(StandardCharsets.UTF_8));
            entry(zip, "libGL.so.1", libBytes);
        }
        return archive;
    }
    @Test public void sharedPickerDispatchesFreedrenoToItsOwnComponentCategory() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        String name="OpenGL-test-"+UUID.randomUUID();
        File archive=File.createTempFile("freedreno", ".zip",context.getCacheDir());
        File installed=null;
        try {
            JSONObject meta=new JSONObject().put("schemaVersion",1).put("type","freedreno")
                    .put("name",name).put("packageVersion","1").put("driverVersion","Mesa-27.0.0-devel")
                    .put("libraryName","libGL.so.1");
            try(ZipOutputStream zip=new ZipOutputStream(new FileOutputStream(archive))) {
                entry(zip,"meta.json",meta.toString().getBytes(StandardCharsets.UTF_8));
                entry(zip,"libGL.so.1",library("libgallium-test.so"));
                entry(zip,"libgallium-test.so",library("libc.so"));
            }
            DriverPackageInstaller.Result result=DriverPackageInstaller.install(context,Uri.fromFile(archive));
            assertTrue(result.freedreno);
            OpenGLDriverManager driverManager = new OpenGLDriverManager(context);
            assertEquals("26.3.0", driverManager.versionLabel(OpenGLDriverManager.BUNDLED));
            assertEquals("27.0.0", driverManager.versionLabel(result.id));
            assertEquals("27.0.0", driverManager.versionLabels(result.id).get(result.id));
            installed=new OpenGLDriverManager(context).resolve("freedreno",result.id);
            assertEquals(ContentsManager.getContentTypeDir(context,ContentProfile.ContentType.CONTENT_TYPE_FREEDRENO), installed.getParentFile());
            assertTrue(new File(installed,"libGL.so").isFile());
            JSONObject profile=new JSONObject(FileUtils.readString(new File(installed,"profile.json")));
            assertEquals("Freedreno",profile.getString("type"));
        } finally { archive.delete(); if(installed!=null)FileUtils.delete(installed); }
    }
    @Test public void sharedPickerDispatchesGladioSortsNewestFirstAndResolvesBundled() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        byte[] libBytes = library("libc.so");
        File archiveV11 = packGladio(context, "v11", libBytes);
        File archiveV2 = packGladio(context, "v2", libBytes);
        File gladioDir = ContentsManager.getContentTypeDir(context, ContentProfile.ContentType.CONTENT_TYPE_GLADIO);
        File bundledInstalled = null;
        try {
            assertEquals("", new AdrenotoolsManager(context).installDriver(Uri.fromFile(archiveV11)));

            DriverPackageInstaller.Result r11 = DriverPackageInstaller.install(context, Uri.fromFile(archiveV11));
            assertTrue(r11.gladio);
            assertFalse(r11.freedreno);
            assertEquals("v11-1", r11.id);

            DriverPackageInstaller.Result r2 = DriverPackageInstaller.install(context, Uri.fromFile(archiveV2));
            assertTrue(r2.gladio);
            assertEquals("v2-1", r2.id);

            Map<String, String> labels = new GladioPackageManager(context).versionLabels(null);
            assertEquals(Arrays.asList(OpenGLDriverManager.BUNDLED, "v11-1", "v2-1"), new ArrayList<>(labels.keySet()));
            assertEquals("Gladio", labels.get(OpenGLDriverManager.BUNDLED));
            assertEquals("v11", labels.get("v11-1"));
            assertEquals("v2", labels.get("v2-1"));

            OpenGLDriverManager driverManager = new OpenGLDriverManager(context);
            File resolvedV11 = driverManager.resolve("gladio", r11.id);
            assertEquals(gladioDir, resolvedV11.getParentFile());
            assertEquals("v11-1", resolvedV11.getName());
            assertTrue(new File(resolvedV11, "libGL.so.1").isFile());
            assertTrue(new File(resolvedV11, "libGL.so").isFile());
            JSONObject profile = new JSONObject(FileUtils.readString(new File(resolvedV11, "profile.json")));
            assertEquals("Gladio", profile.getString("type"));
            assertEquals("v11", profile.getString("versionName"));
            assertEquals(1, profile.getInt("versionCode"));

            ContentsManager contentsManager = new ContentsManager(context);
            contentsManager.syncContents();
            List<ContentProfile> discovered = contentsManager.getInstalledProfiles(ContentProfile.ContentType.CONTENT_TYPE_GLADIO);
            assertEquals(2, discovered.size());

            bundledInstalled = driverManager.resolve("gladio", OpenGLDriverManager.BUNDLED);
            String expectedSha;
            try (InputStream metaIn = context.getAssets().open("graphics_driver/gladio/source.json")) {
                expectedSha = new JSONObject(new String(metaIn.readAllBytes(), StandardCharsets.UTF_8)).getString("sha256");
            }
            assertEquals("gladio-" + expectedSha, bundledInstalled.getName());
            assertTrue(new File(bundledInstalled, "libGL.so.1").isFile());
            assertTrue(new File(bundledInstalled, "libGL.so").isFile());
            assertEquals(expectedSha, sha256(java.nio.file.Files.readAllBytes(new File(bundledInstalled, "libGL.so.1").toPath())));
        } finally {
            archiveV11.delete();
            archiveV2.delete();
            FileUtils.delete(gladioDir);
            if (bundledInstalled != null) FileUtils.delete(bundledInstalled);
        }
    }
}

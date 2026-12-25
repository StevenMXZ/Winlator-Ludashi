package com.winlator.cmod.contents;
import org.junit.Test;
import org.json.JSONObject;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;
import static org.junit.Assert.*;

public class GladioArchiveTest {
    private static byte[] library() {
        ByteBuffer b=ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0,0x464c457f);b.put(4,(byte)2);b.put(5,(byte)1);
        b.putShort(16,(short)3);b.putShort(18,(short)183);
        b.putLong(32,64);b.putShort(54,(short)56);b.putShort(56,(short)2);
        b.putInt(64,1);b.putLong(96,512);b.putInt(120,2);b.putLong(128,200);b.putLong(152,48);
        b.putLong(200,1);b.putLong(208,0);b.putLong(216,5);b.putLong(224,300);
        b.position(300);b.put(new byte[]{'l','i','b','c','.','s','o',0});return b.array();
    }
    private static JSONObject meta(byte[] library) throws Exception {
        StringBuilder hash=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(library))hash.append(String.format(Locale.ROOT,"%02x",b&255));
        return new JSONObject().put("type","gladio").put("schemaVersion",1).put("packageVersion","v1")
                .put("libraryName","libGL.so.1").put("sha256",hash.toString());
    }
    private static byte[] pack(byte[] library,JSONObject meta,String entry) throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(ZipOutputStream zip=new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("meta.json"));zip.write(meta.toString().getBytes("UTF-8"));zip.closeEntry();
            zip.putNextEntry(new ZipEntry(entry));zip.write(library);zip.closeEntry();
        }
        return out.toByteArray();
    }
    private static void extract(byte[] zip, boolean success) throws Exception {
        Path root=Files.createTempDirectory("gladio-archive");
        try {
            try {GladioArchive.extract(new ByteArrayInputStream(zip),root.toFile());assertTrue(success);}
            catch(IOException expected){if(success)throw expected;}
        } finally {try(var files=Files.walk(root)){for(Path p:files.sorted(Comparator.reverseOrder()).toList())Files.delete(p);}}
    }
    @Test public void acceptsVersionedArm64Package() throws Exception {byte[] b=library();extract(pack(b,meta(b),"libGL.so.1"),true);}
    @Test public void rejectsChangedLibraryAndWrongArchitecture() throws Exception {
        byte[] b=library();JSONObject m=meta(b);b[511]=1;extract(pack(b,m,"libGL.so.1"),false);
        b[18]=62;extract(pack(b,meta(b),"libGL.so.1"),false);
    }
    @Test public void rejectsForeignTypesAndUnsafeVersions() throws Exception {
        byte[] b=library();extract(pack(b,meta(b).put("type","freedreno"),"libGL.so.1"),false);
        for(String v:new String[]{"../v1","Bundled","v0","v1-1","v9999999999"})extract(pack(b,meta(b).put("packageVersion",v),"libGL.so.1"),false);
    }
    @Test public void rejectsUnexpectedPaths() throws Exception {
        byte[] b=library();for(String path:new String[]{"../libGL.so.1","nested/libGL.so.1","/libGL.so.1"})extract(pack(b,meta(b),path),false);
    }
}

package com.winlator.cmod.contents;
import org.json.JSONObject;
import java.io.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** Validates a standalone ARM64 Gladio ZIP before atomic installation. */
public final class GladioArchive {
    private GladioArchive() {}
    public static JSONObject extract(InputStream input,File stage) throws Exception {
        if(input==null)throw new IOException("Cannot open Gladio package");
        Set<String> names=new HashSet<>();long total=0;
        try(ZipInputStream zip=new ZipInputStream(input)) {
            ZipEntry entry;byte[] buffer=new byte[16384];int n;
            while((entry=zip.getNextEntry())!=null) {
                String name=entry.getName();
                if(entry.isDirectory()||!names.add(name)||!("meta.json".equals(name)||"libGL.so.1".equals(name)))
                    throw new IOException("Unexpected Gladio package entry: "+name);
                try(OutputStream out=new FileOutputStream(LocalDriverArchive.resolveEntry(stage,name))) {
                    long size=0;
                    while((n=zip.read(buffer))!=-1) {
                        size+=n;total+=n;
                        if(total>32L*1024*1024 || (name.equals("meta.json")&&size>65536))throw new IOException("Gladio package too large");
                        out.write(buffer,0,n);
                    }
                }
            }
        }
        if(names.size()!=2)throw new IOException("Incomplete Gladio package");
        JSONObject meta=new JSONObject(new String(Files.readAllBytes(new File(stage,"meta.json").toPath()), java.nio.charset.StandardCharsets.UTF_8));
        String version=meta.optString("packageVersion");
        if(!"gladio".equalsIgnoreCase(meta.optString("type"))||meta.optInt("schemaVersion")!=1
                ||!"libGL.so.1".equals(meta.optString("libraryName"))||!version.matches("v[1-9][0-9]{0,8}"))
            throw new IOException("Invalid Gladio package metadata");
        File library=new File(stage,"libGL.so.1");
        Set<String> platform=new HashSet<>(Arrays.asList("libc.so","libm.so","libdl.so","liblog.so","libandroid.so"));
        if(!platform.containsAll(ElfLibrary.dependencies(library)))throw new IOException("Gladio has unpackaged dependencies");
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        try(InputStream data=new FileInputStream(library)){byte[] buffer=new byte[16384];int n;while((n=data.read(buffer))!=-1)sha.update(buffer,0,n);}
        StringBuilder hash=new StringBuilder();for(byte b:sha.digest())hash.append(String.format(Locale.ROOT,"%02x",b&255));
        if(!hash.toString().equals(meta.optString("sha256")))throw new IOException("Gladio checksum mismatch");
        return meta;
    }
}

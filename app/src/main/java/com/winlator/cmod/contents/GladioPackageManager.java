package com.winlator.cmod.contents;

import android.content.Context;
import android.net.Uri;
import com.winlator.cmod.core.FileUtils;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;

/** Versioned standalone Gladio packages; the APK copy is always selectable. */
public final class GladioPackageManager {
    private final Context context;
    public GladioPackageManager(Context context) { this.context = context.getApplicationContext(); }
    private File root() { return ContentsManager.getContentTypeDir(context, ContentProfile.ContentType.CONTENT_TYPE_GLADIO); }
    public static boolean isGladio(Context context, Uri uri) throws Exception {
        InputStream raw = context.getContentResolver().openInputStream(uri);
        if (raw == null) throw new IOException("Cannot open Gladio package");
        try (ZipInputStream zip = new ZipInputStream(raw)) {
            ZipEntry entry;
            for (int count=0; count<8 && (entry=zip.getNextEntry())!=null; count++) {
                if (!"meta.json".equals(entry.getName())) continue;
                ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] buffer=new byte[4096]; int n;
                while ((n=zip.read(buffer))!=-1) {
                    if(out.size()+n>65536)throw new IOException("Gladio metadata too large");
                    out.write(buffer,0,n);
                }
                return "gladio".equalsIgnoreCase(new JSONObject(out.toString("UTF-8")).optString("type"));
            }
        }
        return false;
    }
    public Map<String,String> versionLabels(String selected) {
        Map<String,String> result=new LinkedHashMap<>();result.put(OpenGLDriverManager.BUNDLED,"Gladio");
        File[] dirs=root().listFiles();List<String> ids=new ArrayList<>();
        if(dirs!=null)for(File dir:dirs)
            if(dir.getName().matches("v[1-9][0-9]{0,8}-1") && new File(dir,"profile.json").isFile()
                    && new File(dir,"libGL.so.1").isFile() && new File(dir,"libGL.so").isFile())ids.add(dir.getName());
        ids.sort(Comparator.comparingInt((String id) -> Integer.parseInt(id.substring(1,id.length()-2))).reversed());
        for(String id:ids)result.put(id,id.substring(0,id.length()-2));
        if(selected!=null&&!selected.isEmpty()&&!result.containsKey(selected))result.put(selected,selected.matches("v[1-9][0-9]{0,8}-1")?selected.substring(0,selected.length()-2):selected);
        return result;
    }
    public String install(Uri uri) throws Exception {
        root().mkdirs();File stage=Files.createTempDirectory(root().toPath(),".import-").toFile();
        try {
            JSONObject meta=GladioArchive.extract(context.getContentResolver().openInputStream(uri),stage);
            String version=meta.getString("packageVersion");
            JSONObject profile=new JSONObject().put("type","Gladio").put("versionName",version).put("versionCode",1)
                    .put("description",meta.optString("description","Gladio "+version)).put("files",new JSONArray());
            FileUtils.writeString(new File(stage,"profile.json"),profile.toString());
            Files.createSymbolicLink(new File(stage,"libGL.so").toPath(),java.nio.file.Paths.get("libGL.so.1"));
            String id=version+"-1";File destination=new File(root(),id);
            if(destination.exists())throw new IOException("Gladio version already installed");
            if(!stage.renameTo(destination))throw new IOException("Cannot finalize Gladio installation");
            return id;
        } finally { FileUtils.delete(stage); }
    }
    public File resolve(String selected) throws IOException {
        if(selected==null||!selected.matches("v[1-9][0-9]{0,8}-1"))throw new IOException("Invalid Gladio version");
        File dir=new File(root(),selected);
        if(!new File(dir,"profile.json").isFile()||!new File(dir,"libGL.so.1").isFile()||!new File(dir,"libGL.so").isFile())
            throw new IOException("Selected Gladio version is not installed: "+selected);
        return dir;
    }
}

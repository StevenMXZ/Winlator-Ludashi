package com.winlator.cmod.contents;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import org.json.JSONArray;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** Shared, bounded remote metadata cache. All refreshes must run off the UI thread. */
public final class ComponentCatalogCache {
    private static final long TTL_MS = 60_000L;
    private static final long RETRY_MS = 15_000L;
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final Object[] LOCKS = new Object[16];
    private static final ConcurrentHashMap<String, Long> failedAt = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, String> memoryCache = new ConcurrentHashMap<>();
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .callTimeout(15, TimeUnit.SECONDS).build();

    static {
        for (int i = 0; i < LOCKS.length; i++) LOCKS[i] = new Object();
    }

    private ComponentCatalogCache() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences("component_catalog_cache", Context.MODE_PRIVATE);
    }

    private static File cacheFile(Context context, String key) {
        File dir = new File(context.getApplicationContext().getCacheDir(), "catalog_cache");
        if (!dir.exists()) dir.mkdirs();
        String safe = key.replaceAll("[^a-zA-Z0-9._-]", "_");
        return new File(dir, safe + ".json");
    }

    private static String readDiskPayload(Context context, SharedPreferences p, String key) {
        File file = cacheFile(context, key);
        if (file.isFile() && file.length() > 0 && file.length() <= MAX_BYTES) {
            try {
                return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            } catch (Exception ignored) {}
        }
        // Migrate legacy SharedPreferences payload if present.
        String legacy = p.getString(key, null);
        if (legacy != null && legacy.length() <= MAX_BYTES) {
            writeDiskPayload(context, key, legacy);
            p.edit().remove(key).apply();
            return legacy;
        }
        return null;
    }

    private static void writeDiskPayload(Context context, String key, String json) {
        File target = cacheFile(context, key);
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(json.getBytes(StandardCharsets.UTF_8));
            out.flush();
            if (!tmp.renameTo(target)) {
                tmp.delete();
            }
        } catch (Exception ignored) {
            tmp.delete();
        }
    }

    public static String read(Context context, String key, String url) {
        if (url == null || url.isEmpty()) return null;
        String memKey = key + "\n" + url;
        String mem = memoryCache.get(memKey);
        if (mem != null) return mem;
        SharedPreferences p = prefs(context);
        if (!url.equals(p.getString(key + "_url", ""))) return null;
        String json = readDiskPayload(context, p, key);
        if (json != null && json.length() <= MAX_BYTES) {
            memoryCache.put(memKey, json);
            return json;
        }
        return null;
    }

    public static String refresh(Context context, String key, String url) {
        if (url == null || url.isEmpty()) return null;
        Object lock = LOCKS[(key.hashCode() & Integer.MAX_VALUE) % LOCKS.length];
        synchronized (lock) {
            SharedPreferences p = prefs(context);
            String cached = read(context, key, url);
            long age = System.currentTimeMillis() - p.getLong(key + "_fetched", 0L);
            if (cached != null && age >= 0 && age < TTL_MS) return cached;
            String requestKey = key + "\n" + url;
            Long failure = failedAt.get(requestKey);
            if (failure != null && SystemClock.elapsedRealtime() - failure < RETRY_MS) return cached;
            try (Response response = HTTP.newCall(new Request.Builder().url(url).build()).execute()) {
                if (!response.isSuccessful() || response.body() == null)
                    throw new java.io.IOException("Catalog unavailable");
                if (response.body().contentLength() > MAX_BYTES)
                    throw new java.io.IOException("Catalog too large");
                okio.BufferedSource source = response.body().source();
                if (source.request(MAX_BYTES + 1L))
                    throw new java.io.IOException("Catalog too large");
                String json = source.readUtf8();
                new JSONArray(json);
                writeDiskPayload(context, key, json);
                memoryCache.put(requestKey, json);
                p.edit().putString(key + "_url", url)
                        .remove(key)
                        .putLong(key + "_fetched", System.currentTimeMillis()).apply();
                failedAt.remove(requestKey);
                return json;
            } catch (Exception error) {
                if (failedAt.size() >= 128) failedAt.clear();
                failedAt.put(requestKey, SystemClock.elapsedRealtime());
                return cached;
            }
        }
    }
}

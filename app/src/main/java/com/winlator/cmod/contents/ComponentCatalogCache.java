package com.winlator.cmod.contents;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import org.json.JSONArray;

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
    private static final java.util.concurrent.ConcurrentHashMap<String, Long> failedAt =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .callTimeout(15, TimeUnit.SECONDS).build();

    static {
        for (int i = 0; i < LOCKS.length; i++) LOCKS[i] = new Object();
    }

    private ComponentCatalogCache() {}

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences("component_catalog_cache", Context.MODE_PRIVATE);
    }

    public static String read(Context context, String key, String url) {
        if (url == null || url.isEmpty()) return null;
        SharedPreferences p = prefs(context);
        if (!url.equals(p.getString(key + "_url", ""))) return null;
        String json = p.getString(key, null);
        return json != null && json.length() <= MAX_BYTES ? json : null;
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
                p.edit().putString(key + "_url", url).putString(key, json)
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

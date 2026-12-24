package com.winlator.cmod.contents;

import android.content.Context;
import android.net.Uri;

import com.winlator.cmod.contentdialog.DriverRepo;
import com.winlator.cmod.contentdialog.RepositoryManagerDialog;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public final class RemoteDriverCatalog {
    private RemoteDriverCatalog() {}

    public static final class Entry {
        public final String repository;
        public final String name;
        public final String url;

        Entry(String repository, String name, String url) {
            this.repository = repository;
            this.name = name;
            this.url = url;
        }
    }

    private static final java.util.concurrent.ConcurrentHashMap<String, List<Entry>> PARSED_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ExecutorService REFRESH_POOL =
            java.util.concurrent.Executors.newFixedThreadPool(4);

    public static List<Entry> load(Context context) { return load(context, true); }

    public static List<Entry> load(Context context, boolean refreshRemote) {
        List<DriverRepo> repos = RepositoryManagerDialog.loadDriverRepos(context, 0);
        if (repos.isEmpty()) return new ArrayList<>();
        if (refreshRemote && repos.size() > 1) {
            ArrayList<java.util.concurrent.Future<List<Entry>>> futures = new ArrayList<>(repos.size());
            for (DriverRepo repo : repos) {
                futures.add(REFRESH_POOL.submit(() -> loadSingleRepo(context, repo, true)));
            }
            ArrayList<Entry> result = new ArrayList<>();
            for (java.util.concurrent.Future<List<Entry>> future : futures) {
                try {
                    result.addAll(future.get());
                } catch (Exception ignored) {}
            }
            return result;
        }
        ArrayList<Entry> result = new ArrayList<>();
        for (DriverRepo repo : repos) {
            result.addAll(loadSingleRepo(context, repo, refreshRemote));
        }
        return result;
    }

    private static List<Entry> loadSingleRepo(Context context, DriverRepo repo, boolean refreshRemote) {
        if (repo == null || repo.apiUrl == null || repo.apiUrl.isEmpty()) return java.util.Collections.emptyList();
        try {
            String key = "driver_" + Integer.toHexString(repo.apiUrl.hashCode());
            String json = refreshRemote ? ComponentCatalogCache.refresh(context, key, repo.apiUrl)
                    : ComponentCatalogCache.read(context, key, repo.apiUrl);
            if (json == null) return java.util.Collections.emptyList();
            String cacheKey = repo.name + "\n" + json.hashCode() + "\n" + json.length();
            List<Entry> cached = PARSED_CACHE.get(cacheKey);
            if (cached != null) return cached;

            ArrayList<Entry> result = new ArrayList<>();
            JSONArray releases = new JSONArray(json);
            int accepted = 0;
            for (int i = 0; i < releases.length() && accepted < 40; i++) {
                JSONObject release = releases.optJSONObject(i);
                if (release == null) continue;
                JSONArray assets = release.optJSONArray("assets");
                if (assets == null) continue;

                String releaseName = release.optString("name", release.optString("tag_name", "")).trim();
                ArrayList<JSONObject> zipAssets = new ArrayList<>();
                for (int j = 0; j < assets.length(); j++) {
                    JSONObject asset = assets.optJSONObject(j);
                    if (asset == null) continue;
                    String url = asset.optString("browser_download_url", "");
                    String assetName = asset.optString("name", "");
                    if (!url.isEmpty() && assetName.toLowerCase(Locale.ENGLISH).endsWith(".zip")) {
                        zipAssets.add(asset);
                    }
                }

                for (JSONObject asset : zipAssets) {
                    if (accepted >= 40) break;
                    String url = asset.optString("browser_download_url", "");
                    String assetName = asset.optString("name", "");
                    String assetLabel = assetName.replaceFirst("(?i)\\.zip$", "").trim();

                    String name;
                    if (zipAssets.size() > 1) {
                        name = assetLabel.isEmpty() ? releaseName : assetLabel;
                    } else {
                        name = releaseName.isEmpty() ? assetLabel : releaseName;
                    }
                    if (name.isEmpty()) continue;

                    result.add(new Entry(repo.name, name, url));
                    accepted++;
                }
            }
            if (PARSED_CACHE.size() >= 32) PARSED_CACHE.clear();
            PARSED_CACHE.put(cacheKey, result);
            return result;
        } catch (Exception ignored) {
            return java.util.Collections.emptyList();
        }
    }

    private static final OkHttpClient HTTP = new OkHttpClient();

    public static String install(Context context, String url) {
        File archive = new File(context.getCacheDir(), "winz-driver-" + System.nanoTime() + ".zip");
        try (Response response = HTTP.newCall(new Request.Builder().url(url).build()).execute()) {
            if (!response.isSuccessful() || response.body() == null) return "";
            try (InputStream input = response.body().byteStream(); FileOutputStream output = new FileOutputStream(archive)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) output.write(buffer, 0, read);
            }
            return new AdrenotoolsManager(context).installDriver(Uri.fromFile(archive));
        } catch (Exception ignored) {
            return "";
        } finally {
            archive.delete();
        }
    }
}

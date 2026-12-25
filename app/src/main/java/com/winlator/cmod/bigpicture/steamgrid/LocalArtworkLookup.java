package com.winlator.cmod.bigpicture.steamgrid;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import android.util.LruCache;

import com.google.gson.GsonBuilder;
import com.winlator.cmod.stores.StoreSessions;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.ResponseBody;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/** Local shortcut artwork. Runs only on the caller's bounded artwork worker. */
public final class LocalArtworkLookup {
    private static final int MAX_BYTES = 12 * 1024 * 1024;
    private static final long MISS_DELAY = TimeUnit.MINUTES.toMillis(10);
    private static final long ERROR_DELAY = TimeUnit.MINUTES.toMillis(2);
    private static final Object ID_LOCK = new Object();
    private static final ThreadLocal<java.util.function.BooleanSupplier> requestGuard = new ThreadLocal<>();
    // Cross-store fallback and local requests share the same limit.
    private static final java.util.concurrent.Semaphore requestSlots = new java.util.concurrent.Semaphore(2, true);
    private static final LruCache<String, Long> failures = new LruCache<>(256);
    private static final LruCache<String, Integer> identities = new LruCache<>(512);
    private static volatile OkHttpClient activeTransport;
    private static final class Network {
        static final OkHttpClient HTTP = new OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
                .callTimeout(25, TimeUnit.SECONDS)
                .addInterceptor(chain -> {
                    checkActive();
                    return chain.proceed(chain.request());
                }).build();
        static final SteamGridDBApi API = new Retrofit.Builder()
                .baseUrl("https://www.steamgriddb.com/api/v2/")
                .client(HTTP)
                .addConverterFactory(GsonConverterFactory.create(new GsonBuilder()
                        .registerTypeAdapter(SteamGridGridsResponse.class, new SteamGridGridsResponseDeserializer())
                        .create()))
                .build().create(SteamGridDBApi.class);
        static { activeTransport = HTTP; }
    }

    /** Interrupt active artwork requests without starting a network client on game launch. */
    public static void cancelPending() {
        OkHttpClient client = activeTransport;
        if (client != null) client.dispatcher().cancelAll();
    }

    private LocalArtworkLookup() {}

    static String normalized(String title) {
        if (title == null) return "";
        return Normalizer.normalize(title, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}+", "")
                .replace("'", "").replace("’", "")
                .replaceAll("(?<=[a-z])(?=[A-Z])", " ")
                .replaceAll("(?<=\\p{L})(?=\\p{N})|(?<=\\p{N})(?=\\p{L})", " ")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ").trim().replaceAll(" +", " ");
    }

    // Exact normalized titles first. Reject mismatched sequel numbers and edition/tool suffixes.
    // Do not silently pick a loosely related title from autocomplete.
    static int matchScore(String query, String title) {
        String a = normalized(query), b = normalized(title);
        if (a.isEmpty() || b.isEmpty()) return 0;
        if (a.equals(b)) return 100;
        if (a.replace(" ", "").equals(b.replace(" ", ""))) return 98;
        if (canonicalSequel(a).equals(canonicalSequel(b))) return 95;
        // A reordered title can describe a different game; only accept an exact
        // ordered normalized match. Users can provide an explicit alternate title.
        return 0;
    }

    private static String canonicalSequel(String title) {
        int split = title.lastIndexOf(' ');
        if (split < 0) return title;
        String suffix = title.substring(split + 1);
        String[] numerals = {"ii", "iii", "iv", "v", "vi", "vii", "viii", "ix"};
        for (int i = 0; i < numerals.length; i++) {
            if (suffix.equals(numerals[i])) return title.substring(0, split + 1) + (i + 2);
        }
        return title;
    }

    private static void checkActive() throws IOException {
        java.util.function.BooleanSupplier guard = requestGuard.get();
        if (Thread.currentThread().isInterrupted() || StoreSessions.INSTANCE.getPaused()
                || (guard != null && !guard.getAsBoolean()))
            throw new IOException("Artwork paused");
    }

    private static <T> T checked(Response<T> response) throws IOException {
        if (!response.isSuccessful()) {
            if (response.errorBody() != null) response.errorBody().close();
            throw new IOException("Artwork HTTP " + response.code());
        }
        return response.body();
    }

    private static int identify(Context context, String auth, String title, boolean retryMiss) throws IOException {
        String normalized = normalized(title);
        if (normalized.isEmpty()) return 0;
        String key = "title:" + normalized;
        synchronized (ID_LOCK) {
            checkActive();
            SharedPreferences prefs = context.getSharedPreferences("local-artwork-identities-v1", Context.MODE_PRIVATE);
            Integer memory = identities.get(key);
            if (memory != null) return memory;
            int saved = prefs.getInt(key, 0);
            if (saved > 0) { identities.put(key, saved); return saved; }
            Long until = failures.get(key);
            if (!retryMiss && until != null && until > SystemClock.elapsedRealtime()) return 0;
            int best = 0, score = 0;
            boolean ambiguous = false;
            // A second, normalized lookup helps with joined names and punctuation only
            // when the original search cannot confidently identify the game.
            String[] queries = {title, normalized};
            for (int queryIndex = 0; queryIndex < queries.length; queryIndex++) {
                if (queryIndex > 0 && (score == 100 && !ambiguous || title.equalsIgnoreCase(normalized))) break;
                checkActive();
                SteamGridSearchResponse response = checked(Network.API.searchGame(auth, queries[queryIndex]).execute());
                if (response != null && response.data != null) for (SteamGridSearchResponse.GameData game : response.data) {
                    if (game == null || game.id <= 0) continue;
                    int value = matchScore(title, game.name);
                    if (value > score) { best = game.id; score = value; ambiguous = false; }
                    else if (value > 0 && value == score && game.id != best) ambiguous = true;
                }
            }
            if (best == 0 || ambiguous) {
                failures.put(key, SystemClock.elapsedRealtime() + MISS_DELAY);
                return 0;
            }
            identities.put(key, best);
            // Keep persisted lookup size bounded; no credentials or artwork bytes in this cache.
            if (prefs.getAll().size() >= 512 && !prefs.contains(key)) prefs.edit().clear().apply();
            prefs.edit().putInt(key, best).apply();
            failures.remove(key);
            return best;
        }
    }

    static double rank(int width, int height, int score, String style, boolean background, double screenRatio) {
        if (width <= 0 || height <= 0) return -100;
        double ratio = (double) width / height;
        double desired = background ? screenRatio : 206.0 / 322.0;
        double fit = Math.min(ratio / desired, desired / ratio);
        int target = background ? 1600 : 900;
        double pixels = Math.min(1.0, (double) Math.max(width, height) / target);
        double community = .5 + Math.atan(score / 8.0) / Math.PI;
        double visual = "alternate".equalsIgnoreCase(style) ? 1.0 : .65;
        return 35 * fit + 30 * pixels + 25 * community + 10 * visual;
    }

    private static List<SteamGridGridsResponse.Grid> ranked(SteamGridGridsResponse result,
                                                            boolean background, double screenRatio) {
        if (result == null || result.data == null) return Collections.emptyList();
        List<SteamGridGridsResponse.Grid> candidates = new ArrayList<>();
        for (SteamGridGridsResponse.Grid grid : result.data) {
            if (grid == null || grid.nsfw || grid.humor || grid.url == null || !grid.url.startsWith("https://")) continue;
            if (grid.width > 0 && grid.height > 0 && (background ? grid.width <= grid.height : grid.width >= grid.height)) continue;
            candidates.add(grid);
        }
        Collections.sort(candidates, Comparator.comparingDouble((SteamGridGridsResponse.Grid g) ->
                rank(g.width, g.height, g.score, g.style, background, screenRatio)).reversed());
        return candidates;
    }

    private static boolean choose(SteamGridGridsResponse result, File dest, boolean background,
                                  double screenRatio, boolean replace, boolean manual) throws IOException {
        List<SteamGridGridsResponse.Grid> candidates = ranked(result, background, screenRatio);
        for (int i = 0; i < Math.min(3, candidates.size()); i++) {
            checkActive();
            if (save(candidates.get(i).url, dest, background, replace, manual)) return true;
        }
        return false;
    }

    public static boolean fetch(Context context, String key, String title, File dest,
                                boolean background, boolean replace, boolean manual) {
        return guardedFetch(context, key, title, 0, dest, background, replace, manual, () -> true);
    }

    /** Official store assets must be attempted first. Known Steam IDs never use title matching. */
    public static boolean storeFallback(Context context, String key, String title, int steamAppId,
                                        File dest, boolean background, java.util.function.BooleanSupplier allowed) {
        return guardedFetch(context, key, title, steamAppId, dest, background, false, false, allowed);
    }

    private static boolean guardedFetch(Context context, String key, String title, int steamAppId,
                                        File dest, boolean background, boolean replace, boolean manual,
                                        java.util.function.BooleanSupplier allowed) {
        boolean acquired = false;
        try {
            requestSlots.acquire();
            acquired = true;
            requestGuard.set(allowed);
            return fetchInternal(context, key, title, steamAppId, dest, background, replace, manual);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            requestGuard.remove();
            if (acquired) requestSlots.release();
        }
    }

    private static boolean fetchInternal(Context context, String key, String title, int steamAppId,
                                         File dest, boolean background, boolean replace, boolean manual) {
        if (key == null || key.trim().isEmpty()) return false;
        String failureKey = dest.getAbsolutePath() + (background ? ":background" : ":cover");
        Long until = failures.get(failureKey);
        if (!manual && until != null && until > SystemClock.elapsedRealtime()) return false;
        try {
            checkActive();
            if (!replace && dest.isFile()) return true;
            String auth = "Bearer " + key.trim();
            int id = steamAppId > 0 ? steamAppId : identify(context, auth, title, manual);
            if (id == 0) {
                failures.put(failureKey, SystemClock.elapsedRealtime() + MISS_DELAY);
                return false;
            }
            android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
            double ratio = (double) Math.max(metrics.widthPixels, metrics.heightPixels) /
                    Math.max(1, Math.min(metrics.widthPixels, metrics.heightPixels));
            if (background) {
                // A hero is the actual backdrop asset. Keep horizontal grids as compatibility fallback.
                Response<SteamGridGridsResponse> heroes = (steamAppId > 0
                        ? Network.API.getSteamHeroes(auth, id, "static", "false", "false")
                        : Network.API.getHeroes(auth, id, "static", "false", "false")).execute();
                if (heroes.isSuccessful()) {
                    if (choose(heroes.body(), dest, true, ratio, replace, manual)) return true;
                } else if (heroes.errorBody() != null) heroes.errorBody().close();
            }
            String dimensions = background ? "920x430,460x215" : "600x900,660x930,342x482";
            Response<SteamGridGridsResponse> grids = (steamAppId > 0
                    ? Network.API.getSteamGrids(auth, id, null, dimensions, "static")
                    : Network.API.getGridsByGameId(auth, id, null, dimensions, "static")).execute();
            if (choose(checked(grids), dest, background, ratio, replace, manual)) return true;
            // Same original request as the legacy downloader, if broad lookup produced no usable art.
            String old = background ? "920x430" : "600x900";
            if (choose(checked((steamAppId > 0
                    ? Network.API.getSteamGrids(auth, id, "alternate", old, "static")
                    : Network.API.getGridsByGameId(auth, id, "alternate", old, "static")).execute()),
                    dest, background, ratio, replace, manual)) return true;
            failures.put(failureKey, SystemClock.elapsedRealtime() + MISS_DELAY);
        } catch (Exception ignored) {
            if (!StoreSessions.INSTANCE.getPaused())
                failures.put(failureKey, SystemClock.elapsedRealtime() + ERROR_DELAY);
        }
        return false;
    }

    // Existing filenames remain PNG for compatibility with launcher icons and other consumers.
    // Download to disk first; validate before replacing the existing file.
    private static boolean save(String url, File dest, boolean background, boolean replace, boolean manual) {
        File raw = null, encoded = null;
        Bitmap bitmap = null;
        try {
            checkActive();
            File parent = dest.getParentFile();
            if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) return false;
            raw = File.createTempFile("art-", ".part", parent);
            try (okhttp3.Response response = Network.HTTP.newCall(new Request.Builder().url(url).build()).execute()) {
                ResponseBody body = response.body();
                if (!response.isSuccessful() || body == null || body.contentLength() > MAX_BYTES) return false;
                try (InputStream input = body.byteStream(); FileOutputStream output = new FileOutputStream(raw)) {
                    byte[] buffer = new byte[16384];
                    int count, total = 0;
                    while ((count = input.read(buffer)) != -1) {
                        checkActive();
                        total += count;
                        if (total > MAX_BYTES) return false;
                        output.write(buffer, 0, count);
                    }
                }
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(raw.getPath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false;
            if (background ? bounds.outWidth <= bounds.outHeight : bounds.outWidth >= bounds.outHeight) return false;
            // Automatic legacy-banner upgrades must improve resolution, never replace a
            // good existing file with an equivalent low-resolution fallback.
            if (!manual && dest.isFile()) {
                BitmapFactory.Options previous = new BitmapFactory.Options();
                previous.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(dest.getPath(), previous);
                if ((long) bounds.outWidth * bounds.outHeight <= (long) previous.outWidth * previous.outHeight) return false;
            }
            int sample = 1, max = background ? 2048 : 1280;
            while (Math.max(bounds.outWidth, bounds.outHeight) / sample > max * 2
                    || (long) (bounds.outWidth / sample) * (bounds.outHeight / sample) > 4_194_304L) sample *= 2;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            bitmap = BitmapFactory.decodeFile(raw.getPath(), options);
            if (bitmap == null) return false;
            checkActive();
            File ready = raw;
            if (sample != 1 || (dest.getName().endsWith(".png") && !"image/png".equals(bounds.outMimeType))) {
                encoded = File.createTempFile("art-", ".png", parent);
                try (FileOutputStream output = new FileOutputStream(encoded)) {
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) return false;
                }
                ready = encoded;
            }
            checkActive();
            if (!replace && dest.isFile()) return true;
            return ready.renameTo(dest);
        } catch (Exception ignored) {
            return false;
        } finally {
            if (bitmap != null) bitmap.recycle();
            if (raw != null) raw.delete();
            if (encoded != null) encoded.delete();
        }
    }
}

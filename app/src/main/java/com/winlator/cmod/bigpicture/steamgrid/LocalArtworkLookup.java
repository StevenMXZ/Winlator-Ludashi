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

    private static final double AUTO_MATCH_THRESHOLD = 0.6;
    private static final double EARLY_STOP_SCORE = 0.98;
    private static final int MAX_QUERIES = 5;

    private static final java.util.Set<String> GENERIC_NAMES = new java.util.HashSet<>(java.util.Arrays.asList(
            "game", "games", "launcher", "setup", "installer", "start", "run", "update", "patch", "loader",
            "client", "app", "main", "boot", "play", "application", "shipping", "x64", "x86", "win64",
            "win32", "binaries", "bin", "bin32", "bin64", "system", "system32", "release", "retail",
            "common", "steamapps", "steam", "program files", "program files x86", "users", "storage",
            "sdcard", "emulated", "download", "downloads", "drive c", "windows", "data", "content",
            "engine", "exe", "wine", "z", "c", "d", "e", "f", "g", "gog games"));

    private static final java.util.Set<String> STOP_TOKENS = new java.util.HashSet<>(java.util.Arrays.asList(
            "the", "a", "an", "of", "and"));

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

    static String cleanQuery(String raw) {
        if (raw == null) return "";
        String n = raw;
        n = n.replaceAll("\\[[^\\]]*\\]|\\([^)]*\\)", " ");
        n = n.replaceAll("(?i)\\bv?\\d+(?:\\.\\d+)+\\b", " ");
        n = n.replaceAll("(?i)\\bv\\d+\\b", " ");
        n = n.replace('_', ' ').replace('-', ' ').replace('.', ' ');
        n = n.replaceAll("(?i)\\b(repack|setup|installer|portable|goty|gog|fitgirl|dodi|codex|skidrow|win64|win32|x64|x86|shipping|dx11|dx12|vulkan|benchmark|performance|test|launcher|demo|retail)\\b", " ");
        n = n.replaceAll("[^\\p{L}\\p{N}' ]+", " ");
        return n.replaceAll("\\s+", " ").trim();
    }

    static String splitCamel(String s) {
        if (s == null) return "";
        return s.replaceAll("(?<=\\p{Ll})(?=\\p{Lu})", " ")
                .replaceAll("(?<=\\p{Lu})(?=\\p{Lu}\\p{Ll})", " ")
                .replaceAll("(?<=\\p{L})(?=\\p{N})", " ")
                .replaceAll("(?<=\\p{N})(?=\\p{L})", " ")
                .replaceAll("\\s+", " ").trim();
    }

    private static boolean isGeneric(String text) {
        if (text == null) return true;
        String key = text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
        return key.isEmpty() || GENERIC_NAMES.contains(key);
    }

    private static void addQuery(java.util.Map<String, String> out, String query) {
        if (query == null) return;
        String trimmed = query.trim();
        if (trimmed.length() < 2 || isGeneric(trimmed)) return;
        if (trimmed.matches("^[\\p{N} ]+$")) return;
        String key = trimmed.toLowerCase(Locale.ROOT);
        if (!out.containsKey(key)) out.put(key, trimmed);
    }

    static List<String> buildQueries(String name, String windowsPath) {
        java.util.LinkedHashMap<String, String> out = new java.util.LinkedHashMap<>();
        String cleanedName = cleanQuery(name);
        addQuery(out, cleanedName);
        addQuery(out, splitCamel(cleanedName));
        if (name != null) {
            String rawSplit = splitCamel(name.replace('_', ' ').replace('-', ' ').trim());
            addQuery(out, rawSplit);
        }

        if (windowsPath != null && !windowsPath.isEmpty()) {
            String norm = windowsPath.replace('"', ' ').trim().replace('\\', '/');
            String[] parts = norm.split("/+");
            int taken = 0;
            for (int i = parts.length - 2; i >= 0 && taken < 4; i--) {
                String segment = parts[i].trim();
                if (segment.isEmpty()) continue;
                String cleaned = cleanQuery(segment);
                if (isGeneric(cleaned)) continue;
                taken++;
                addQuery(out, cleaned);
                addQuery(out, splitCamel(cleaned));
            }
            if (parts.length > 0) {
                String exe = parts[parts.length - 1].trim();
                int dot = exe.lastIndexOf('.');
                if (dot > 0) exe = exe.substring(0, dot);
                addQuery(out, splitCamel(cleanQuery(exe)));
            }
        }

        List<String> list = new ArrayList<>(out.values());
        return list.size() > MAX_QUERIES ? new ArrayList<>(list.subList(0, MAX_QUERIES)) : list;
    }

    private static List<String> tokens(String text) {
        String n = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .replace("'", "").replace("’", "")
                .toLowerCase(Locale.ROOT);
        List<String> list = new ArrayList<>();
        for (String token : n.split("[^\\p{L}\\p{N}]+")) {
            if (!token.isEmpty()) list.add(token);
        }
        for (int i = 0; i < list.size(); i++) {
            String number = romanToDigits(list.get(i), i == list.size() - 1 && list.size() >= 2);
            if (number != null) list.set(i, number);
        }
        return list;
    }

    private static String romanToDigits(String token, boolean lastWord) {
        if (token.length() == 1) {
            if (!lastWord) return null;
            switch (token.charAt(0)) {
                case 'i': return "1";
                case 'v': return "5";
                case 'x': return "10";
                default: return null;
            }
        }
        if (token.length() > 4 || !token.matches("[ivx]+")) return null;
        int total = 0, previous = 0;
        for (int i = token.length() - 1; i >= 0; i--) {
            int value = token.charAt(i) == 'i' ? 1 : token.charAt(i) == 'v' ? 5 : 10;
            total += value < previous ? -value : value;
            previous = Math.max(previous, value);
        }
        return total >= 2 && total <= 20 ? String.valueOf(total) : null;
    }

    private static String joinTokens(List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String t : list) sb.append(t);
        return sb.toString();
    }

    static double similarity(String query, String title) {
        List<String> a = tokens(splitCamel(query));
        List<String> b = tokens(splitCamel(title));
        if (a.isEmpty() || b.isEmpty()) return 0.0;
        String compactA = joinTokens(a);
        String compactB = joinTokens(b);
        if (compactA.equals(compactB)) return 1.0;
        int shorter = Math.min(compactA.length(), compactB.length());
        int longer = Math.max(compactA.length(), compactB.length());
        if (shorter >= 4 && (compactA.contains(compactB) || compactB.contains(compactA))) {
            return 0.6 + 0.3 * shorter / longer;
        }
        java.util.Set<String> setA = new java.util.HashSet<>(a);
        java.util.Set<String> setB = new java.util.HashSet<>(b);
        setA.removeAll(STOP_TOKENS);
        setB.removeAll(STOP_TOKENS);
        if (setA.isEmpty() || setB.isEmpty()) return 0.0;
        java.util.Set<String> intersection = new java.util.HashSet<>(setA);
        intersection.retainAll(setB);
        java.util.Set<String> union = new java.util.HashSet<>(setA);
        union.addAll(setB);
        return (double) intersection.size() / union.size();
    }

    static int matchScore(String query, String title) {
        return (int) Math.round(similarity(query, title) * 100.0);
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

    private static int identify(Context context, String auth, String title, String windowsPath, boolean retryMiss) throws IOException {
        String normalized = normalized(title);
        if (normalized.isEmpty() && (windowsPath == null || windowsPath.trim().isEmpty())) return 0;
        String key = "title:" + normalized + (windowsPath != null ? "|" + windowsPath.hashCode() : "");
        synchronized (ID_LOCK) {
            checkActive();
            SharedPreferences prefs = context.getSharedPreferences("local-artwork-identities-v2", Context.MODE_PRIVATE);
            Integer memory = identities.get(key);
            if (memory != null) return memory;
            int saved = prefs.getInt(key, 0);
            if (saved > 0) { identities.put(key, saved); return saved; }
            Long until = failures.get(key);
            if (!retryMiss && until != null && until > SystemClock.elapsedRealtime()) return 0;

            List<String> queries = buildQueries(title, windowsPath);
            if (queries.isEmpty() && title != null && !title.trim().isEmpty()) {
                queries = Collections.singletonList(title.trim());
            }
            int bestId = 0;
            double bestScore = -1.0;
            double threshold = retryMiss ? 0.0 : AUTO_MATCH_THRESHOLD;

            for (String query : queries) {
                if (query.isEmpty()) continue;
                checkActive();
                SteamGridSearchResponse response = checked(Network.API.searchGame(auth, query).execute());
                if (response != null && response.data != null) {
                    for (SteamGridSearchResponse.GameData game : response.data) {
                        if (game == null || game.id <= 0) continue;
                        double score = similarity(query, game.name == null ? "" : game.name);
                        if (score > bestScore) {
                            bestScore = score;
                            bestId = game.id;
                        }
                    }
                }
                if (bestId > 0 && bestScore >= EARLY_STOP_SCORE) break;
            }

            if (bestId == 0 || bestScore < threshold) {
                failures.put(key, SystemClock.elapsedRealtime() + MISS_DELAY);
                return 0;
            }
            identities.put(key, bestId);
            if (prefs.getAll().size() >= 512 && !prefs.contains(key)) prefs.edit().clear().apply();
            prefs.edit().putInt(key, bestId).apply();
            failures.remove(key);
            return bestId;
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
        return guardedFetch(context, key, title, null, 0, dest, background, replace, manual, () -> true);
    }

    public static boolean fetch(Context context, String key, String title, String windowsPath, File dest,
                                boolean background, boolean replace, boolean manual) {
        return guardedFetch(context, key, title, windowsPath, 0, dest, background, replace, manual, () -> true);
    }

    /** Official store assets must be attempted first. Known Steam IDs never use title matching. */
    public static boolean storeFallback(Context context, String key, String title, int steamAppId,
                                        File dest, boolean background, java.util.function.BooleanSupplier allowed) {
        return guardedFetch(context, key, title, null, steamAppId, dest, background, false, false, allowed);
    }

    private static boolean guardedFetch(Context context, String key, String title, String windowsPath, int steamAppId,
                                        File dest, boolean background, boolean replace, boolean manual,
                                        java.util.function.BooleanSupplier allowed) {
        boolean acquired = false;
        try {
            requestSlots.acquire();
            acquired = true;
            requestGuard.set(allowed);
            return fetchInternal(context, key, title, windowsPath, steamAppId, dest, background, replace, manual);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
            return false;
        } finally {
            requestGuard.remove();
            if (acquired) requestSlots.release();
        }
    }

    private static boolean fetchInternal(Context context, String key, String title, String windowsPath, int steamAppId,
                                         File dest, boolean background, boolean replace, boolean manual) {
        if (key == null || key.trim().isEmpty()) return false;
        String failureKey = dest.getAbsolutePath() + (background ? ":background" : ":cover");
        Long until = failures.get(failureKey);
        if (!manual && until != null && until > SystemClock.elapsedRealtime()) return false;
        try {
            checkActive();
            if (!replace && dest.isFile()) return true;
            String auth = "Bearer " + key.trim();
            int id = steamAppId > 0 ? steamAppId : identify(context, auth, title, windowsPath, manual);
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

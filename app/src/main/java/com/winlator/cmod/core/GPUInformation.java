package com.winlator.cmod.core;

import android.content.Context;

public abstract class GPUInformation {

    public static boolean isAdrenoGPU(Context context) {
        return getRenderer(null, context).toLowerCase().contains("adreno");
    }

    public static boolean isDriverSupported(String driverName, Context context) {
        if (!isAdrenoGPU(context) && !driverName.equals("System"))
            return false;

        String renderer = getRenderer(driverName, context);

        return !renderer.toLowerCase().contains("unknown");
    }
    // Only startup callers use these process-local caches. Explicit diagnostics remain live.
    private static final Object STARTUP_CACHE_LOCK = new Object();
    private static final java.util.Map<String, String> STARTUP_VERSIONS = new java.util.LinkedHashMap<>();
    private static long startupGeneration;
    private static volatile int startupSystemVendor;
    private static volatile String startupSystemRenderer;

    public static void invalidateStartupDriverCache() {
        synchronized (STARTUP_CACHE_LOCK) {
            startupGeneration++;
            STARTUP_VERSIONS.clear();
        }
    }

    public static String getStartupVulkanVersion(String driver, Context context, java.io.File library) {
        String key;
        if (library == null) {
            if (!"System".equalsIgnoreCase(driver)) return getVulkanVersion(driver, context);
            key = "System";
        } else {
            try {
                java.io.File canonical = library.getCanonicalFile();
                android.system.StructStat stat = android.system.Os.stat(canonical.getPath());
                key = driver + "|" + canonical.getPath() + "|" + stat.st_dev + "|" + stat.st_ino
                        + "|" + stat.st_size + "|" + stat.st_mtime + "|" + stat.st_ctime;
            } catch (java.io.IOException | android.system.ErrnoException error) {
                return getVulkanVersion(driver, context);
            }
        }
        long generation;
        synchronized (STARTUP_CACHE_LOCK) {
            String cached = STARTUP_VERSIONS.get(key);
            if (cached != null) return cached;
            generation = startupGeneration;
        }
        // Do not hold the cache lock across JNI or driver manager callbacks.
        String result = getVulkanVersion(driver, context);
        if (result != null && result.matches("[0-9]+[.][0-9]+[.][0-9]+")) {
            synchronized (STARTUP_CACHE_LOCK) {
                if (generation == startupGeneration) {
                    if (STARTUP_VERSIONS.size() >= 32) STARTUP_VERSIONS.clear();
                    STARTUP_VERSIONS.put(key, result);
                }
            }
        }
        return result;
    }

    public static int getStartupSystemVendorID() {
        int cached = startupSystemVendor;
        if (cached != 0) return cached;
        int result = getVendorID(null, null);
        if (result > 0) startupSystemVendor = result;
        return result;
    }

    public static String getStartupSystemRenderer() {
        String cached = startupSystemRenderer;
        if (cached != null) return cached;
        String result = getRenderer(null, null);
        if (result != null && !result.trim().isEmpty()
                && !result.toLowerCase(java.util.Locale.ROOT).contains("unknown"))
            startupSystemRenderer = result;
        return result;
    }

    public static synchronized native String getVulkanVersion(String driverName, Context context);
    public static synchronized native int getVendorID(String driverName, Context context);
    public static synchronized native String getRenderer(String driverName, Context context);
    public static synchronized native String[] enumerateExtensions(String driverName, Context context);
    /** Offscreen real 3D cube. Runs only in the separate GPU test service process. */
    public static synchronized native String runGpuCubeBenchmark(String driverName, Context context, Object previewReporter);

    /** Offscreen transfer smoke/throughput test. Use only in the separate GPU test process. */
    public static synchronized native String runGpuTransferTest(String driverName, Context context, boolean preflight);

    /** Read-only Vulkan capabilities (tab-separated rows). */
    public static synchronized native String[] queryCapabilities(String driverName, Context context);


    static {
        System.loadLibrary("winlator");
    }
}

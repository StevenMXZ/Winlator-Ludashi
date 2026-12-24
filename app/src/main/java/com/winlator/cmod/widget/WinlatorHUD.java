package com.winlator.cmod.widget;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import com.winlator.cmod.XServerDisplayActivity;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.core.CPUStatus;
import com.winlator.cmod.core.GPUInformation;
import com.winlator.cmod.widget.gpu.KgslLoadFallback;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

public class WinlatorHUD extends View {
    public static final String PREFS = "winlator_hud";
    private static final String KEY_X = "hud_x";
    private static final String KEY_Y = "hud_y";
    private static final String KEY_VIS = "hud_vis";
    public static final String KEY_SHOW = "hud_show";
    private static final String KEY_SHOW_V2 = "hud_show_v2";
    private static final String KEY_SCALE = "hud_scale";
    private static final String KEY_ALPHA = "hud_alpha_int";
    private static final String KEY_VERT = "hud_vertical";
    public static final String KEY_DUAL_CELL = "hud_dual_cell_correction";

    public static final int SHOW_FPS = 1;
    public static final int SHOW_GPU_USAGE = 1 << 1;
    public static final int SHOW_CPU_USAGE = 1 << 2;
    public static final int SHOW_POWER = 1 << 3;
    public static final int SHOW_RENDERER = 1 << 5;
    public static final int SHOW_RAM = 1 << 6;
    public static final int SHOW_GPU_NAME = 1 << 7;
    public static final int SHOW_CPU_TEMP = 1 << 8;
    public static final int SHOW_BATTERY_TEMP = 1 << 9;
    public static final int SHOW_CHARGE_STATE = 1 << 10;
    public static final int SHOW_BATTERY_LEVEL = 1 << 11;

    public static final int SHOW_GPU = SHOW_GPU_USAGE;
    public static final int SHOW_CPU = SHOW_CPU_USAGE;
    public static final int SHOW_BATT = SHOW_POWER;

    private static final int LEGACY_SHOW_DEFAULT = 0x6F;
    private static final int SHOW_DEFAULT = SHOW_FPS | SHOW_GPU_USAGE | SHOW_CPU_USAGE
            | SHOW_POWER | SHOW_RENDERER | SHOW_RAM | SHOW_GPU_NAME | SHOW_CPU_TEMP
            | SHOW_BATTERY_TEMP | SHOW_CHARGE_STATE;

    private static final int C_BG = Color.argb(180, 0, 0, 0);
    private static final int C_WHITE = Color.WHITE;
    private static final int C_GPU_NAME = Color.rgb(0xA9, 0xD6, 0xFF);
    private static final int C_GPU_USAGE = Color.rgb(0xE0, 0x40, 0xFB);
    private static final int C_CPU = Color.rgb(0x00, 0xE5, 0xFF);
    private static final int C_BATT = Color.rgb(0xFF, 0x80, 0x00);
    private static final int C_CHG = Color.rgb(0x40, 0xC4, 0x40);
    private static final int C_TEMP = Color.rgb(0xEF, 0x53, 0x50);
    private static final int C_FPS = Color.rgb(0x76, 0xFF, 0x03);
    private static final int C_FPS_FG = Color.rgb(0x00, 0xE6, 0x76);
    private static final int C_REND = Color.rgb(0xFF, 0xEA, 0x00);
    private static final int C_RAM = Color.rgb(0xB0, 0xFF, 0xB0);
    private static final int C_SEP = Color.rgb(0x60, 0x60, 0x60);

    private static final int TEXT_FLAGS = Paint.ANTI_ALIAS_FLAG
            | Paint.SUBPIXEL_TEXT_FLAG | Paint.LINEAR_TEXT_FLAG;
    private static final long STATS_INTERVAL_MS = 1500L;
    private static final long BATT_REGISTER_INTERVAL_NS = 5_000_000_000L;
    private static final float DRAG_THRESH = 10f;

    private static final String[] GPU_STATIC_PATHS = {
            "/sys/class/kgsl/kgsl-3d0/gpubusy",
            "/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage",
            "/sys/class/kgsl/kgsl-3d0/devfreq/gpu_load",
            "/sys/class/misc/mali0/device/utilisation",
            "/sys/class/misc/mali0/device/utilization",
            "/sys/class/misc/mali0/device/gpuinfo",
            "/sys/devices/platform/mali/utilization",
            "/sys/kernel/gpu/gpu_busy",
            "/sys/devices/platform/gpusysfs/gpu_busy",
            "/sys/class/misc/pvrsrvkm/device/utilisation",
            "/sys/class/pvr/utilisation",
            "/sys/class/pvr/gpu_utilisation",
            "/sys/class/drm/card0/device/gpu_busy_percent",
            "/sys/class/devfreq/gpu/load",
            "/sys/kernel/ged/hal/gpu_utilization",
            "/sys/module/ged/parameters/gpu_loading",
            "/proc/mtk_mali/utilization"
    };

    private static final String[] GPU_USAGE_FILES = {
            "gpu_busy_percentage", "gpu_busy_percent", "gpu_load", "utilisation",
            "utilization", "load", "gpu_busy", "gpuinfo"
    };

    private static final String[] GPU_NODE_TOKENS = {
            "gpu", "mali", "g3d", "kgsl", "panfrost", "pvr", "powervr", "xclipse", "sgpu"
    };

    private static final String[] CURRENT_CHANNELS = {
            "/sys/class/power_supply/battery/current_now",
            "/sys/class/power_supply/bms/current_now",
            "/sys/class/power_supply/main/current_now"
    };

    private static final String[] VOLTAGE_CHANNELS = {
            "/sys/class/power_supply/battery/voltage_now",
            "/sys/class/power_supply/bms/voltage_now",
            "/sys/class/power_supply/main/voltage_now"
    };

    private static final String[] POWER_CHANNELS = {
            "/sys/class/power_supply/battery/power_now",
            "/sys/class/power_supply/bms/power_now",
            "/sys/class/power_supply/main/power_now"
    };

    private float TS, TSR, PAD, CORNER;

    private final Paint pBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pVal = new Paint(TEXT_FLAGS);
    private final Paint pGpuName = new Paint(TEXT_FLAGS);
    private final Paint pGpuUsage = new Paint(TEXT_FLAGS);
    private final Paint pCpu = new Paint(TEXT_FLAGS);
    private final Paint pBat = new Paint(TEXT_FLAGS);
    private final Paint pTmp = new Paint(TEXT_FLAGS);
    private final Paint pFps = new Paint(TEXT_FLAGS);
    private final Paint pRend = new Paint(TEXT_FLAGS);
    private final Paint pRam = new Paint(TEXT_FLAGS);
    private final Paint pSep = new Paint(TEXT_FLAGS);
    private final Paint pChg = new Paint(TEXT_FLAGS);
    private final RectF bgRect = new RectF();

    private float wLabelGpu, wLabelCpu, wLabelRam, wLabelPwr, wLabelTmp, wLabelBattPct, wLabelFps, wSep;
    private float wVal100pct, wValCpuTemp, wValFps, wValWatt, wValTemp, wChg, wChgStandalone;
    private float wInnerSpace;

    private volatile String strGpu = "N/A", strCpuUsage = "N/A", strCpuTemp = "";
    private volatile String strRam = "N/A", strPwr = "N/A", strTmp = "", strBattPct = "N/A", strFps = "0";
    private volatile String strRend = "Vulkan", gpuNameLabel = "";

    private volatile float wDynGpu, wDynCpuUsage, wDynCpuTemp, wDynRam, wDynPwr;
    private volatile float wDynTmp, wDynBattPct, wDynFps, wDynRend, wDynGpuName;

    private int lastBgAlpha = -1;
    private volatile int showMask = SHOW_DEFAULT;
    private float hudAlpha = 1f;
    private volatile boolean userEnabled = false;
    private volatile boolean rendererActive = false;
    private boolean vertical = false;

    private final SharedPreferences prefs;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener =
            (sharedPreferences, key) -> {
                if (!KEY_SHOW.equals(key)) return;
                uiHandler.post(() -> {
                    // Read the latest value: several toggles may change before this runs.
                    int newMask = sharedPreferences.getInt(KEY_SHOW, SHOW_DEFAULT);
                    if (showMask == newMask) return;
                    showMask = newMask;
                    if ((newMask & SHOW_GPU_USAGE) == 0) stopGpuSampling();
                    requestRelayout();
                });
            };

    private volatile boolean completeStyle;
    private final FrameIntervals productionIntervals = new FrameIntervals();
    private final float[] completeGraph = new float[120];
    private java.nio.ByteBuffer historyBuffer;
    private final HudFrequencyReader frequencies = new HudFrequencyReader();
    private volatile String cpuFrequency = "—", gpuFrequency = "—";
    private int completeLayout, completeMeasuredLayout = -1, completeCount;
    private boolean completeHorizontal;
    private float completeUnit;
    private String completeGpuName = "", completeGpuOriginal;
    private static final int DEFAULT_COMPLETE_MASK = 0x13fff;
    private static final int DEFAULT_MINIMAL_MASK = (1 << 0) | (1 << 1) | (1 << 2) | (1 << 5);
    private volatile int completeMask = DEFAULT_COMPLETE_MASK;
    private String completeSourceLabel = "";
    private long completeStatsTime;
    private final Paint completeMuted = new Paint(TEXT_FLAGS);
    private String completeTotalText = "";
    private String completeAverage = "—", completeP99 = "—", completeJitter = "—";
    private final Paint completeTitle = new Paint(TEXT_FLAGS);
    private final Paint completeBar = new Paint(TEXT_FLAGS);
    private final Paint completeText = new Paint(TEXT_FLAGS);
    private final Paint completeLabel = new Paint(TEXT_FLAGS);
    private final Paint completeDetailText = new Paint(TEXT_FLAGS);
    private final Paint completeDetailLabel = new Paint(TEXT_FLAGS);
    private final Paint completeDivider = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint completeGraphFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint completeGraphLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.Path completeGraphPath = new android.graphics.Path();
    private final android.graphics.Path completeGraphSpikePath = new android.graphics.Path();
    private final android.graphics.Path completeGraphFillPath = new android.graphics.Path();
    private float lastGraphTop = -1f, lastGraphBottom = -1f;
    private int lastGraphAlpha = -1;
    private final int[] completeKinds = new int[10];
    private final String[] completeRows = new String[10];
    private final String[] completeValues = new String[10];
    private final Paint[] completeColors = new Paint[10];
    private final float[] completePercent = new float[10];
    private int completeRowsCount;
    private volatile String strBattEta = "—";
    private int snapEtaMin = Integer.MIN_VALUE;
    // Keep original WinlatorHUD colors for Complete HUD.
    private static final int CC_BG = Color.argb(180, 0, 0, 0);
    private static final int CC_BORDER = 0x22FFFFFF;
    private static final int CC_SUB_BG = 0x16FFFFFF;
    private static final int CC_SUB_BORDER = 0x22FFFFFF;
    private static final int CC_FPS = C_FPS;
    private static final int CC_SPIKE = C_BATT;
    private static final int CC_GPU_NAME = C_GPU_NAME;
    private static final int CC_REND = C_REND;
    private static final int CC_GPU = C_GPU_USAGE;
    private static final int CC_CPU = C_CPU;
    private static final int CC_RAM = C_RAM;
    private static final int CC_PWR = C_BATT;
    private static final int CC_TEMP = C_TEMP;
    private static final int CC_BATT = C_CHG;
    private static final int CC_ETA = C_GPU_NAME;
    private static final int CC_MUTED = Color.LTGRAY;
    private static final int CC_PACING = 0xFFE6EDF3;
    private static final int CC_PACING_ALT = 0xFFD7C2A1;
    private static final int[] COMPLETE_METRICS_ALL = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17};
    public static int[] completeMetricsForLayout(int layout) {
        return COMPLETE_METRICS_ALL;
    }
    public static final int[] COMPLETE_LABELS = {com.winlator.cmod.R.string.hud_original_fps, com.winlator.cmod.R.string.hud_total_fps,
        com.winlator.cmod.R.string.hud_average, com.winlator.cmod.R.string.hud_p99, com.winlator.cmod.R.string.hud_jitter,
        com.winlator.cmod.R.string.hud_history, com.winlator.cmod.R.string.hud_gpu_usage, com.winlator.cmod.R.string.hud_cpu_usage,
        com.winlator.cmod.R.string.hud_ram_usage, com.winlator.cmod.R.string.hud_power, com.winlator.cmod.R.string.hud_cpu_temp,
        com.winlator.cmod.R.string.hud_battery_temp, com.winlator.cmod.R.string.hud_gpu_name, com.winlator.cmod.R.string.hud_renderer,
        com.winlator.cmod.R.string.hud_cpu_frequency, com.winlator.cmod.R.string.hud_gpu_frequency, com.winlator.cmod.R.string.hud_battery_level,
        com.winlator.cmod.R.string.hud_battery_eta};
    private final AtomicInteger frameAccum = new AtomicInteger(0);
    private long lastFpsNs = 0;
    private float snapFps = 0;
    private String generatedFpsText = "";
    private final Paint pGenerated = new Paint(TEXT_FLAGS);
    private VulkanRendererControls frameGenerationSource = null;
    private long lastGeneratedFrames = 0;
    private boolean generatedCounterPrimed = false;
    private boolean frameGenerationActive = false;

    private int snapGpu = -1, snapCpu = -1, snapCpuTemp = -1, snapMw = -1;
    private int snapTmp = -1, snapPct = -1, snapRam = -1;
    private volatile boolean snapCharging = false;

    private volatile String rendererLabel = "Vulkan";
    private boolean isNative = false;
    private boolean mesaRendererActive = false;

    private float touchX, touchY, startX, startY;
    private boolean dragging = false;
    private long touchDownMs = 0;
    private boolean redrawScheduled = false;

    private HandlerThread statsThread = null;
    private Handler statsHandler = null;
    private final Runnable statsRunnable = this::doStats;

    private final BatteryManager batteryManager;
    private final IntentFilter batteryIntentFilter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
    private Intent cachedBatteryIntent = null;
    private long lastBatteryRegisterNs = 0;

    private String[] gpuPaths = new String[0];
    private boolean gpuUnavailable;
    private int gpuConsecutiveFailures;
    private Long lastMaliGpuInfoMs;
    private long lastMaliGpuInfoWallMs;
    private boolean battFailed = false;

    private final Runnable redrawRunnable = () -> {
        redrawScheduled = false;
        try {
            snapshot();
            if (completeStyle) snapshotComplete();
            invalidate();
        } catch (Exception ignored) {}
        if (getVisibility() == VISIBLE) scheduleRedraw();
    };

    public WinlatorHUD(Context context) {
        this(context, null);
    }

    public WinlatorHUD(Context context, AttributeSet attrs) {
        super(context, attrs);
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        batteryManager = (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);

        float density = context.getResources().getDisplayMetrics().density;
        TS = 12f * density;
        TSR = 11f * density;
        PAD = 6f * density;
        CORNER = 5f * density;

        initPaints(density);
        detectGpuPathsOnce();
        detectGpuNameOnce();
        loadPrefs();
        completeTitle.set(pVal);
        completeTitle.setColor(C_WHITE);
        completeTitle.setTextSize(TS * 1.85f);
        completeTitle.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        completeTitle.setFontFeatureSettings("tnum");
        completeText.set(pVal);
        completeText.setColor(0xFFF1F5F9);
        completeText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        completeText.setTextSize(TS * 0.95f);
        completeText.setFontFeatureSettings("tnum");
        completeLabel.set(completeText);
        completeLabel.setFontFeatureSettings(null);
        completeDetailText.set(completeText);
        completeDetailLabel.set(completeLabel);
        completeDivider.setColor(CC_BORDER);
        completeDivider.setStrokeWidth(Math.max(1f, density * 0.65f));
        completeGraphFill.setStyle(Paint.Style.FILL);
        completeGraphLine.setStyle(Paint.Style.STROKE);
        completeGraphLine.setStrokeCap(Paint.Cap.ROUND);
        completeGraphLine.setStrokeJoin(Paint.Join.ROUND);
        completeMuted.set(pVal);
        completeMuted.setColor(CC_MUTED);
        completeMuted.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        completeMuted.setTextSize(TSR);
        completeLayout = prefs.getInt("complete_layout", 0);
        completeMask = loadCompleteMask(prefs, completeLayout);
        refreshBackendRenderer(false);
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    private static int loadCompleteMask(SharedPreferences prefs) {
        return loadCompleteMask(prefs, prefs.getInt("complete_layout", 0));
    }

    private static int loadCompleteMask(SharedPreferences prefs, int layout) {
        if (layout == 2) {
            return prefs.getInt("complete_mask_minimal", DEFAULT_MINIMAL_MASK);
        }
        if (!prefs.contains("complete_mask")) return DEFAULT_COMPLETE_MASK;
        int mask = prefs.getInt("complete_mask", DEFAULT_COMPLETE_MASK);
        if (!prefs.getBoolean("complete_batt_pct_migrated", false)) {
            mask |= (1 << 16);
            prefs.edit().putInt("complete_mask", mask).putBoolean("complete_batt_pct_migrated", true).apply();
        }
        return mask;
    }

    private void initPaints(float density) {
        Typeface mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);
        pBg.setStyle(Paint.Style.FILL);

        pVal.setTextSize(TS); pVal.setTypeface(mono); pVal.setColor(C_WHITE);
        pGpuName.setTextSize(TS); pGpuName.setTypeface(mono); pGpuName.setColor(C_GPU_NAME);
        pGpuUsage.setTextSize(TS); pGpuUsage.setTypeface(mono); pGpuUsage.setColor(C_GPU_USAGE);
        pCpu.setTextSize(TS); pCpu.setTypeface(mono); pCpu.setColor(C_CPU);
        pBat.setTextSize(TS); pBat.setTypeface(mono); pBat.setColor(C_BATT);
        pTmp.setTextSize(TS); pTmp.setTypeface(mono); pTmp.setColor(C_TEMP);
        pFps.setTextSize(TS); pFps.setTypeface(mono); pFps.setColor(C_FPS);
        pRend.setTextSize(TSR); pRend.setTypeface(mono); pRend.setColor(C_REND);
        pRam.setTextSize(TS); pRam.setTypeface(mono); pRam.setColor(C_RAM);
        pSep.setTextSize(TS); pSep.setTypeface(mono); pSep.setColor(C_SEP);
        pChg.setTextSize(TS); pChg.setTypeface(mono); pChg.setColor(C_CHG);

        wLabelGpu = pGpuUsage.measureText("GPU ");
        wLabelCpu = pCpu.measureText("CPU ");
        wLabelRam = pRam.measureText("RAM ");
        wLabelPwr = pBat.measureText("PWR ");
        wLabelTmp = pTmp.measureText("BAT ");
        wLabelBattPct = pChg.measureText("LVL ");
        wLabelFps = pFps.measureText("FPS ");
        wSep = pSep.measureText(" | ");
        wInnerSpace = pVal.measureText(" ");

        wVal100pct = pVal.measureText("100%");
        wValCpuTemp = pVal.measureText("150°C");
        wValFps = pVal.measureText("9999") + 2f * density;
        wValWatt = pVal.measureText("99.9W");
        wValTemp = pVal.measureText("150°C");
        wChg = pChg.measureText(" CHG");
        wChgStandalone = pChg.measureText("CHG");

        wDynGpu = pVal.measureText(strGpu);
        wDynCpuUsage = pVal.measureText(strCpuUsage);
        wDynCpuTemp = pVal.measureText(strCpuTemp);
        wDynRam = pVal.measureText(strRam);
        wDynPwr = pVal.measureText(strPwr);
        wDynTmp = pVal.measureText(strTmp);
        wDynBattPct = pVal.measureText(strBattPct);
        wDynFps = pVal.measureText(strFps);
        wDynRend = pRend.measureText(strRend);
        wDynGpuName = 0f;
    }

    private void detectGpuNameOnce() {
        try {
            String name = sanitizeGpuName(GPUInformation.getRenderer(null, getContext()));
            if (isUsefulGpuName(name)) {
                gpuNameLabel = name;
                wDynGpuName = pGpuName.measureText(gpuNameLabel);
            }
        } catch (Throwable ignored) {}
    }

    private String sanitizeGpuName(String name) {
        if (name == null) return "";
        return name.trim().replaceFirst("(?i)^wrapper\\s*[:\\-]?\\s*", "").trim();
    }

    private boolean isUsefulGpuName(String name) {
        if (name == null) return false;
        String value = name.trim();
        if (value.isEmpty()) return false;
        String lower = value.toLowerCase(Locale.US);
        return !"unknown".equals(lower) && !"device".equals(lower) && !"n/a".equals(lower);
    }

    private String resolveBackendRenderer() {
        try {
            Context context = getContext();
            if (context instanceof XServerDisplayActivity) {
                XServerDisplayActivity activity = (XServerDisplayActivity) context;
                XServerRendererView view = activity.getXServerView();

                if (view != null) return activity.getHudGraphicsFallback();
            }
        } catch (Throwable ignored) {}
        return "Vulkan";
    }

    private String readShortcutExtra(String path, String key) {
        if (path == null || path.isEmpty()) return null;
        File file = new File(path);
        if (!file.isFile()) return null;

        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            boolean inExtraData = false;
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.startsWith("[") && line.endsWith("]")) {
                    inExtraData = "[Extra Data]".equals(line);
                    continue;
                }
                if (!inExtraData) continue;
                String prefix = key + "=";
                if (line.startsWith(prefix)) return line.substring(prefix.length()).trim();
            }
        } catch (Exception ignored) {}
        return null;
    }
    private void refreshBackendRenderer(boolean relayout) {
        if (mesaRendererActive) return;
        rendererLabel = resolveBackendRenderer();
        strRend = rendererLabel;
        wDynRend = pRend.measureText(strRend);
        if (relayout) requestRelayout();
    }

    private void detectGpuPathsOnce() {
        LinkedHashSet<String> found = new LinkedHashSet<>();
        for (String path : GPU_STATIC_PATHS) {
            try {
                if (new File(path).canRead()) found.add(path);
            } catch (Exception ignored) {}
        }

        scanGpuNodesOnce(new File("/sys/class/devfreq"), found);
        scanGpuNodesOnce(new File("/sys/devices/virtual/devfreq"), found);
        scanPlatformGpuNodesOnce(new File("/sys/devices/platform"), found);

        gpuPaths = found.toArray(new String[0]);
        gpuUnavailable = gpuPaths.length == 0;
    }

    private void scanGpuNodesOnce(File root, LinkedHashSet<String> found) {
        try {
            if (!root.isDirectory()) return;
            File[] nodes = root.listFiles(File::isDirectory);
            if (nodes == null) return;
            for (File node : nodes) {
                if (!looksLikeGpuNode(node.getPath())) continue;
                addGpuUsageFiles(node, found);
            }
        } catch (Exception ignored) {}
    }

    private void scanPlatformGpuNodesOnce(File root, LinkedHashSet<String> found) {
        try {
            if (!root.isDirectory()) return;
            File[] nodes = root.listFiles(File::isDirectory);
            if (nodes == null) return;
            for (File node : nodes) {
                if (!looksLikeGpuNode(node.getName())) continue;
                addGpuUsageFiles(node, found);
            }
        } catch (Exception ignored) {}
    }

    private void addGpuUsageFiles(File node, LinkedHashSet<String> found) {
        for (String fileName : GPU_USAGE_FILES) {
            File candidate = new File(node, fileName);
            if (candidate.canRead()) found.add(candidate.getPath());
        }
    }

    private boolean looksLikeGpuNode(String path) {
        String lower = path.toLowerCase(Locale.US);
        for (String token : GPU_NODE_TOKENS) {
            if (lower.contains(token)) return true;
        }
        return false;
    }

    public void onFrame() {
        if (!rendererActive && !userEnabled) return;
        frameAccum.incrementAndGet();
        if (completeStyle && userEnabled && (completeMask & 60) != 0) productionIntervals.add(System.nanoTime());
    }

    public void onNativeFrames(long count) {
        if (userEnabled && count > 0) frameAccum.addAndGet((int) Math.min(count, Integer.MAX_VALUE));
    }

    public void update() {
        onFrame();
    }

    public void setIsNative(boolean n) {
        isNative = n;
        if (!mesaRendererActive) uiHandler.post(() -> refreshBackendRenderer(true));
    }

    private void doStats() {
        try {
            readStats();
        } catch (Exception ignored) {}

        if (userEnabled && statsHandler != null) {
            statsHandler.postDelayed(statsRunnable, STATS_INTERVAL_MS);
        }
        uiHandler.post(this::invalidate);
    }

    private void readStats() {
        int mask = showMask;
        if (completeStyle) {
            mask = (completeEnabled(6) ? SHOW_GPU_USAGE : 0) | (completeEnabled(7) ? SHOW_CPU_USAGE : 0)
                | (completeEnabled(8) ? SHOW_RAM : 0) | (completeEnabled(9) ? SHOW_POWER : 0)
                | (completeEnabled(10) ? SHOW_CPU_TEMP : 0) | (completeEnabled(11) ? SHOW_BATTERY_TEMP : 0)
                | ((completeEnabled(16) || completeEnabled(17)) ? SHOW_BATTERY_LEVEL : 0);
        }
        if ((mask & SHOW_GPU_USAGE) != 0 && userEnabled && isShown()) readGpu();
        else KgslLoadFallback.stop();
        if ((mask & (SHOW_CPU_USAGE | SHOW_CPU_TEMP)) != 0) readCpu();
        if ((mask & SHOW_RAM) != 0) readRam();
        if ((mask & (SHOW_POWER | SHOW_BATTERY_TEMP | SHOW_CHARGE_STATE | SHOW_BATTERY_LEVEL)) != 0) readBattery();
        if (completeStyle) {
            if (completeEnabled(14)) {
                long khz = frequencies.cpuKhz();
                cpuFrequency = khz > 0 ? String.format(Locale.US, frequencies.cpuRequested ? "%.2f GHz (req.)" : "%.2f GHz", khz / 1e6) : "—";
            }
            if (completeEnabled(15)) {
                long hz = frequencies.gpuHz();
                gpuFrequency = hz > 0 ? (hz / 1_000_000) + " MHz" : "—";
            }
        }
    }

    private void readGpu() {
        int value = -1;
        boolean fromSysfs = false;
        if (!gpuUnavailable) {
            for (String path : gpuPaths) {
                value = readGpuSample(path);
                if (value >= 0) break;
            }
            fromSysfs = value >= 0;
            if (fromSysfs) gpuConsecutiveFailures = 0;
            else if (++gpuConsecutiveFailures >= 3) gpuUnavailable = true;
        }
        if (fromSysfs) KgslLoadFallback.stop();
        else {
            Integer fallback = KgslLoadFallback.busyPercent();
            if (fallback != null) value = fallback;
        }

        if (value >= 0) {
            if (value != snapGpu) {
                snapGpu = value;
                strGpu = value + "%";
                wDynGpu = pVal.measureText(strGpu);
            }
            return;
        }

        snapGpu = -1;
        strGpu = "N/A";
        wDynGpu = pVal.measureText(strGpu);
    }

    private int readGpuSample(String path) {
        try {
            if (path.endsWith("/gpubusy")) {
                String line = readFirstLine(path);
                if (line == null) return -1;
                String[] parts = line.trim().split("\\s+");
                if (parts.length < 2) return -1;
                long busy = Long.parseLong(parts[0]);
                long total = Long.parseLong(parts[1]);
                return total > 0L ? clampPercent((int) ((busy * 100L) / total)) : -1;
            }

            if (path.endsWith("/gpuinfo")) {
                String line = readFirstLine(path);
                if (line == null) return -1;
                String[] parts = line.trim().split("\\s+");
                long gpuMs = Long.parseLong(parts[parts.length - 1]);
                long nowMs = SystemClock.elapsedRealtime();
                Long oldGpuMs = lastMaliGpuInfoMs;
                long oldWallMs = lastMaliGpuInfoWallMs;
                lastMaliGpuInfoMs = gpuMs;
                lastMaliGpuInfoWallMs = nowMs;
                if (oldGpuMs == null || oldWallMs <= 0L) return -1;
                long wallDelta = nowMs - oldWallMs;
                long gpuDelta = Math.max(0L, gpuMs - oldGpuMs);
                return wallDelta > 0L
                        ? clampPercent((int) ((gpuDelta * 100L) / wallDelta)) : -1;
            }

            if (path.endsWith("/proc/mtk_mali/utilization")) {
                try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        int idx = line.indexOf("ACTIVE=");
                        if (idx < 0) continue;
                        int start = idx + 7;
                        int end = line.indexOf(' ', start);
                        String token = end > start
                                ? line.substring(start, end) : line.substring(start);
                        token = token.replaceAll("[^0-9]", "");
                        if (!token.isEmpty()) {
                            return clampPercent(Integer.parseInt(token));
                        }
                    }
                }
                return -1;
            }

            return readPercent(path);
        } catch (Exception ignored) {
            return -1;
        }
    }

    private int readPercent(String path) {
        String line = readFirstLine(path);
        if (line == null) return -1;
        for (String token : line.trim().split("\\s+")) {
            String digits = token.replaceAll("[^0-9]", "");
            if (!digits.isEmpty()) {
                try {
                    return clampPercent(Integer.parseInt(digits));
                } catch (Exception ignored) {
                    return -1;
                }
            }
        }
        return -1;
    }

    private String readFirstLine(String path) {
        try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
            return reader.readLine();
        } catch (Exception ignored) {
            return null;
        }
    }

    private int clampPercent(int value) {
        return Math.max(0, Math.min(100, value));
    }

    private void readCpu() {
        int usage = CPUStatus.getCpuUsagePercent();
        int temp = CPUStatus.getCpuTempC();
        if (usage == snapCpu && temp == snapCpuTemp) return;

        snapCpu = usage;
        snapCpuTemp = temp;
        strCpuUsage = usage >= 0 ? usage + "%" : "N/A";
        strCpuTemp = temp > 0 ? temp + "°C" : "N/A";
        wDynCpuUsage = pVal.measureText(strCpuUsage);
        wDynCpuTemp = pVal.measureText(strCpuTemp);
    }

    private void readRam() {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/meminfo"))) {
            long total = -1;
            long avail = -1;
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("MemTotal:")) {
                    total = parseMeminfoKb(line);
                } else if (line.startsWith("MemAvailable:")) {
                    avail = parseMeminfoKb(line);
                    break;
                }
            }

            int value = (total > 0 && avail >= 0)
                    ? (int) (100L * (total - avail) / total) : -1;
            if (value != snapRam) {
                snapRam = value;
                strRam = value >= 0 ? value + "%" : "N/A";
                wDynRam = pVal.measureText(strRam);
            }
        } catch (Exception e) {
            if (snapRam != -1) {
                snapRam = -1;
                strRam = "N/A";
                wDynRam = pVal.measureText(strRam);
            }
        }
    }

    private long parseMeminfoKb(String line) {
        try {
            return Long.parseLong(line.trim().split("\\s+")[1]);
        } catch (Exception e) {
            return -1;
        }
    }

    private void readBattery() {
        if (battFailed) return;

        try {
            long now = System.nanoTime();
            if (cachedBatteryIntent == null
                    || now - lastBatteryRegisterNs >= BATT_REGISTER_INTERVAL_NS) {
                cachedBatteryIntent = getContext().registerReceiver(null, batteryIntentFilter);
                lastBatteryRegisterNs = now;
            }

            Intent batt = cachedBatteryIntent;
            if (batt == null) return;

            int rawTemp = batt.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
            int tempC = rawTemp > 0 ? Math.round(rawTemp / 10f) : -1;
            if (tempC != snapTmp) {
                snapTmp = tempC;
                strTmp = tempC > 0 ? tempC + "°C" : "N/A";
                wDynTmp = pVal.measureText(strTmp);
            }

            int rawLevel = batt.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int rawScale = batt.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int pct = (rawLevel >= 0 && rawScale > 0) ? Math.min(100, Math.round(rawLevel * 100f / rawScale)) : rawLevel;
            if (pct != snapPct) {
                snapPct = pct;
                strBattPct = pct >= 0 ? pct + "%" : "N/A";
                wDynBattPct = pVal.measureText(strBattPct);
            }
            int status = batt.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                    || status == BatteryManager.BATTERY_STATUS_FULL;

            int voltageMv = batt.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            if (voltageMv <= 0) {
                long voltageUv = readFirstSysFsLong(VOLTAGE_CHANNELS);
                if (voltageUv != 0L) {
                    voltageMv = (int) (Math.abs(voltageUv) / 1000L);
                }
            }

            float amps = getBatteryCurrentAmps();
            float watts = (amps > 0f && voltageMv > 0)
                    ? (voltageMv / 1000f) * amps : -1f;

            if (watts <= 0f) {
                long powerUw = readFirstSysFsLong(POWER_CHANNELS);
                if (powerUw != 0L) watts = Math.abs(powerUw) / 1_000_000f;
            }

            if (watts > 0f && prefs.getBoolean(KEY_DUAL_CELL, false)) {
                watts *= 2f;
            }

            int mw = watts > 0f ? Math.round(watts * 1000f) : -1;
            boolean chargingChanged = charging != snapCharging;
            snapCharging = charging;

            if (mw != snapMw || chargingChanged) {
                snapMw = mw;
                strPwr = mw > 0
                        ? String.format(Locale.US, "%.1fW", mw / 1000f) : "N/A";
                wDynPwr = pVal.measureText(strPwr);
            }

            if (completeStyle && completeEnabled(17)) {
                int etaMin = -1;
                if (charging) {
                    etaMin = -2;
                } else if (batteryManager != null && amps > 0.01f) {
                    long chargeUah = batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
                    if (chargeUah > 0L && chargeUah != Long.MIN_VALUE) {
                        double hours = (chargeUah / 1_000_000.0) / amps;
                        int mins = (int) Math.round(hours * 60.0);
                        if (mins > 0 && mins <= 99 * 60) etaMin = mins;
                    }
                }
                if (etaMin != snapEtaMin) {
                    snapEtaMin = etaMin;
                    if (etaMin == -2) strBattEta = "CHG";
                    else if (etaMin <= 0) strBattEta = "—";
                    else if (etaMin >= 60) strBattEta = (etaMin / 60) + "h" + String.format(Locale.US, "%02dm", etaMin % 60);
                    else strBattEta = etaMin + "m";
                }
            }
        } catch (Exception e) {
            battFailed = true;
        }
    }

    private float getBatteryCurrentAmps() {
        long raw = 0L;
        if (batteryManager != null) {
            raw = batteryManager.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        }
        if (raw == 0L || raw == Long.MIN_VALUE) raw = readFirstSysFsLong(CURRENT_CHANNELS);
        if (raw == 0L || raw == Long.MIN_VALUE) return -1f;

        long magnitude = Math.abs(raw);
        return magnitude < 20000L ? magnitude / 1000f : magnitude / 1_000_000f;
    }

    private long readFirstSysFsLong(String[] paths) {
        for (String path : paths) {
            long value = readSysFsLong(path);
            if (value != 0L && value != Long.MIN_VALUE) return value;
        }
        return 0L;
    }

    private long readSysFsLong(String path) {
        try (BufferedReader reader = new BufferedReader(new FileReader(path))) {
            String line = reader.readLine();
            return line != null ? Long.parseLong(line.trim()) : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    private void snapshot() {
        long now = System.nanoTime();
        if (lastFpsNs == 0) lastFpsNs = now;
        long dt = now - lastFpsNs;
        if (dt < 350_000_000L) return;

        int frames = frameAccum.getAndSet(0);
        long generated = sampleGeneratedFrames();
        snapFps = frames * 1_000_000_000f / dt;
        generatedFpsText = frameGenerationActive ? " -> " + Math.round((frames + generated) * 1_000_000_000f / dt) : "";
        lastFpsNs = now;

        strFps = Integer.toString(Math.max(0, Math.round(snapFps)));
        if (completeStyle) return;
        float width = pVal.measureText(strFps + generatedFpsText);
        if (width != wDynFps) {
            wDynFps = width;
            requestRelayout();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (getVisibility() != VISIBLE) return;

        try {
            int targetAlpha = (int) (180 * hudAlpha);
            if (targetAlpha != lastBgAlpha) {
                pBg.setAlpha(targetAlpha);
                lastBgAlpha = targetAlpha;
            }

            if (completeStyle) { drawComplete(canvas); return; }
            if (vertical) drawVertical(canvas);
            else drawHorizontal(canvas);
        } catch (Exception ignored) {}
    }

    private void drawHorizontal(Canvas canvas) {
        float x = PAD;
        float rowH = TS + PAD * 2;
        float baseline = PAD + TS;
        float contentWidth = Math.min(getWidth(), measureHorizontalContent());

        bgRect.set(0, 0, contentWidth, getHeight());
        canvas.drawRoundRect(bgRect, CORNER, CORNER, pBg);

        boolean hasGroup = false;

        if ((showMask & SHOW_RENDERER) != 0) {
            canvas.drawText(strRend, x, baseline, pRend);
            x += wDynRend;
            hasGroup = true;
        }

        if ((showMask & SHOW_GPU_NAME) != 0 && !gpuNameLabel.isEmpty()) {
            if (hasGroup) x += drawSep(canvas, x, baseline);
            canvas.drawText(gpuNameLabel, x, baseline, pGpuName);
            x += wDynGpuName;
            hasGroup = true;
        }

        if ((showMask & SHOW_GPU_USAGE) != 0) {
            if (hasGroup) x += drawSep(canvas, x, baseline);
            canvas.drawText("GPU ", x, baseline, pGpuUsage);
            x += wLabelGpu;
            canvas.drawText(strGpu, x, baseline, pVal);
            x += wDynGpu;
            hasGroup = true;
        }

        if ((showMask & (SHOW_CPU_USAGE | SHOW_CPU_TEMP)) != 0) {
            if (hasGroup) x += drawSep(canvas, x, baseline);
            canvas.drawText("CPU ", x, baseline, pCpu);
            x += wLabelCpu;

            if ((showMask & SHOW_CPU_USAGE) != 0) {
                canvas.drawText(strCpuUsage, x, baseline, pVal);
                x += wDynCpuUsage;
            }

            if ((showMask & SHOW_CPU_TEMP) != 0) {
                if ((showMask & SHOW_CPU_USAGE) != 0) x += wInnerSpace;
                canvas.drawText(strCpuTemp, x, baseline, pVal);
                x += wDynCpuTemp;
            }
            hasGroup = true;
        }

        if ((showMask & SHOW_RAM) != 0) {
            if (hasGroup) x += drawSep(canvas, x, baseline);
            canvas.drawText("RAM ", x, baseline, pRam);
            x += wLabelRam;
            canvas.drawText(strRam, x, baseline, pVal);
            x += wDynRam;
            hasGroup = true;
        }

        if ((showMask & SHOW_POWER) != 0) {
            if (hasGroup) x += drawSep(canvas, x, baseline);
            canvas.drawText("PWR ", x, baseline, pBat);
            x += wLabelPwr;
            canvas.drawText(strPwr, x, baseline, pVal);
            x += wDynPwr;

            if ((showMask & SHOW_CHARGE_STATE) != 0 && snapCharging) {
                canvas.drawText(" CHG", x, baseline, pChg);
                x += wChg;
            }
            hasGroup = true;
        } else if ((showMask & SHOW_CHARGE_STATE) != 0 && snapCharging) {
            if (hasGroup) x += drawSep(canvas, x, baseline);
            canvas.drawText("CHG", x, baseline, pChg);
            x += wChgStandalone;
            hasGroup = true;
        }

        if ((showMask & SHOW_BATTERY_TEMP) != 0) {
            if (hasGroup) x += drawSep(canvas, x, baseline);
            canvas.drawText("BAT ", x, baseline, pTmp);
            x += wLabelTmp;
            canvas.drawText(strTmp, x, baseline, pVal);
            x += wDynTmp;
            hasGroup = true;
        }

        if ((showMask & SHOW_BATTERY_LEVEL) != 0) {
            if (hasGroup) x += drawSep(canvas, x, baseline);
            canvas.drawText("LVL ", x, baseline, pChg);
            x += wLabelBattPct;
            canvas.drawText(strBattPct, x, baseline, pVal);
            x += wDynBattPct;
            hasGroup = true;
        }

        if ((showMask & SHOW_FPS) != 0) {
            if (hasGroup) x += drawSep(canvas, x, baseline);
            canvas.drawText("FPS ", x, baseline, pFps);
            x += wLabelFps;
            drawFps(canvas, x, baseline);
        }
    }

    private void drawVertical(Canvas canvas) {
        float lineH = TS + PAD * 2;
        float rows = countVerticalRows();
        float width = Math.min(getWidth(), measureVerticalContent());
        float height = rows * lineH + PAD;

        bgRect.set(0, 0, width, height);
        canvas.drawRoundRect(bgRect, CORNER, CORNER, pBg);

        float y = PAD;

        if ((showMask & SHOW_RENDERER) != 0) {
            canvas.drawText(strRend, PAD, y + TS, pRend);
            y += lineH;
        }

        if ((showMask & SHOW_GPU_NAME) != 0 && !gpuNameLabel.isEmpty()) {
            canvas.drawText(gpuNameLabel, PAD, y + TS, pGpuName);
            y += lineH;
        }

        if ((showMask & SHOW_GPU_USAGE) != 0) {
            canvas.drawText("GPU ", PAD, y + TS, pGpuUsage);
            canvas.drawText(strGpu, PAD + wLabelGpu, y + TS, pVal);
            y += lineH;
        }

        if ((showMask & (SHOW_CPU_USAGE | SHOW_CPU_TEMP)) != 0) {
            float x = PAD;
            canvas.drawText("CPU ", x, y + TS, pCpu);
            x += wLabelCpu;

            if ((showMask & SHOW_CPU_USAGE) != 0) {
                canvas.drawText(strCpuUsage, x, y + TS, pVal);
                x += wDynCpuUsage;
            }

            if ((showMask & SHOW_CPU_TEMP) != 0) {
                if ((showMask & SHOW_CPU_USAGE) != 0) x += wInnerSpace;
                canvas.drawText(strCpuTemp, x, y + TS, pVal);
            }
            y += lineH;
        }

        if ((showMask & SHOW_RAM) != 0) {
            canvas.drawText("RAM ", PAD, y + TS, pRam);
            canvas.drawText(strRam, PAD + wLabelRam, y + TS, pVal);
            y += lineH;
        }

        if ((showMask & SHOW_POWER) != 0) {
            canvas.drawText("PWR ", PAD, y + TS, pBat);
            float x = PAD + wLabelPwr;
            canvas.drawText(strPwr, x, y + TS, pVal);
            x += wDynPwr;
            if ((showMask & SHOW_CHARGE_STATE) != 0 && snapCharging) {
                canvas.drawText(" CHG", x, y + TS, pChg);
            }
            y += lineH;
        } else if ((showMask & SHOW_CHARGE_STATE) != 0 && snapCharging) {
            canvas.drawText("CHG", PAD, y + TS, pChg);
            y += lineH;
        }

        if ((showMask & SHOW_BATTERY_TEMP) != 0) {
            canvas.drawText("BAT ", PAD, y + TS, pTmp);
            canvas.drawText(strTmp, PAD + wLabelTmp, y + TS, pVal);
            y += lineH;
        }

        if ((showMask & SHOW_BATTERY_LEVEL) != 0) {
            canvas.drawText("LVL ", PAD, y + TS, pChg);
            canvas.drawText(strBattPct, PAD + wLabelBattPct, y + TS, pVal);
            y += lineH;
        }

        if ((showMask & SHOW_FPS) != 0) {
            canvas.drawText("FPS ", PAD, y + TS, pFps);
            drawFps(canvas, PAD + wLabelFps, y + TS);
        }
    }

    private void drawFps(Canvas canvas, float x, float y) {
        canvas.drawText(strFps, x, y, pVal);
        pGenerated.set(pVal);
        pGenerated.setColor(Color.rgb(176, 255, 176));
        canvas.drawText(generatedFpsText, x + pVal.measureText(strFps), y, pGenerated);
    }

    private float drawSep(Canvas canvas, float x, float baseline) {
        canvas.drawText(" | ", x, baseline, pSep);
        return wSep;
    }

    private float measureHorizontalContent() {
        float width = PAD * 2;
        int groups = 0;

        if ((showMask & SHOW_RENDERER) != 0) {
            width += wDynRend;
            groups++;
        }
        if ((showMask & SHOW_GPU_NAME) != 0 && !gpuNameLabel.isEmpty()) {
            width += wDynGpuName;
            groups++;
        }
        if ((showMask & SHOW_GPU_USAGE) != 0) {
            width += wLabelGpu + wDynGpu;
            groups++;
        }
        if ((showMask & (SHOW_CPU_USAGE | SHOW_CPU_TEMP)) != 0) {
            width += wLabelCpu;
            if ((showMask & SHOW_CPU_USAGE) != 0) width += wDynCpuUsage;
            if ((showMask & SHOW_CPU_TEMP) != 0) {
                if ((showMask & SHOW_CPU_USAGE) != 0) width += wInnerSpace;
                width += wDynCpuTemp;
            }
            groups++;
        }
        if ((showMask & SHOW_RAM) != 0) {
            width += wLabelRam + wDynRam;
            groups++;
        }
        if ((showMask & SHOW_POWER) != 0) {
            width += wLabelPwr + wDynPwr;
            if ((showMask & SHOW_CHARGE_STATE) != 0 && snapCharging) width += wChg;
            groups++;
        } else if ((showMask & SHOW_CHARGE_STATE) != 0 && snapCharging) {
            width += wChgStandalone;
            groups++;
        }
        if ((showMask & SHOW_BATTERY_TEMP) != 0) {
            width += wLabelTmp + wDynTmp;
            groups++;
        }
        if ((showMask & SHOW_BATTERY_LEVEL) != 0) {
            width += wLabelBattPct + wDynBattPct;
            groups++;
        }
        if ((showMask & SHOW_FPS) != 0) {
            width += wLabelFps + wDynFps;
            groups++;
        }

        if (groups > 1) width += (groups - 1) * wSep;
        return width;
    }

    private float measureHorizontalReserved() {
        float width = PAD * 2;
        int groups = 0;

        if ((showMask & SHOW_RENDERER) != 0) {
            width += wDynRend;
            groups++;
        }
        if ((showMask & SHOW_GPU_NAME) != 0 && !gpuNameLabel.isEmpty()) {
            width += wDynGpuName;
            groups++;
        }
        if ((showMask & SHOW_GPU_USAGE) != 0) {
            width += wLabelGpu + Math.max(wVal100pct, wDynGpu);
            groups++;
        }
        if ((showMask & (SHOW_CPU_USAGE | SHOW_CPU_TEMP)) != 0) {
            width += wLabelCpu;
            if ((showMask & SHOW_CPU_USAGE) != 0) {
                width += Math.max(wVal100pct, wDynCpuUsage);
            }
            if ((showMask & SHOW_CPU_TEMP) != 0) {
                if ((showMask & SHOW_CPU_USAGE) != 0) width += wInnerSpace;
                width += Math.max(wValCpuTemp, wDynCpuTemp);
            }
            groups++;
        }
        if ((showMask & SHOW_RAM) != 0) {
            width += wLabelRam + Math.max(wVal100pct, wDynRam);
            groups++;
        }
        if ((showMask & SHOW_POWER) != 0) {
            width += wLabelPwr + Math.max(wValWatt, wDynPwr);
            if ((showMask & SHOW_CHARGE_STATE) != 0) width += wChg;
            groups++;
        } else if ((showMask & SHOW_CHARGE_STATE) != 0) {
            width += wChgStandalone;
            groups++;
        }
        if ((showMask & SHOW_BATTERY_TEMP) != 0) {
            width += wLabelTmp + Math.max(wValTemp, wDynTmp);
            groups++;
        }
        if ((showMask & SHOW_BATTERY_LEVEL) != 0) {
            width += wLabelBattPct + Math.max(wVal100pct, wDynBattPct);
            groups++;
        }
        if ((showMask & SHOW_FPS) != 0) {
            width += wLabelFps + Math.max(wValFps, wDynFps);
            groups++;
        }

        if (groups > 1) width += (groups - 1) * wSep;
        return width;
    }

    private float measureVerticalContent() {
        float width = PAD * 2;

        if ((showMask & SHOW_RENDERER) != 0) {
            width = Math.max(width, PAD * 2 + wDynRend);
        }
        if ((showMask & SHOW_GPU_NAME) != 0 && !gpuNameLabel.isEmpty()) {
            width = Math.max(width, PAD * 2 + wDynGpuName);
        }
        if ((showMask & SHOW_GPU_USAGE) != 0) {
            width = Math.max(width, PAD * 2 + wLabelGpu + wDynGpu);
        }
        if ((showMask & (SHOW_CPU_USAGE | SHOW_CPU_TEMP)) != 0) {
            float row = wLabelCpu;
            if ((showMask & SHOW_CPU_USAGE) != 0) row += wDynCpuUsage;
            if ((showMask & SHOW_CPU_TEMP) != 0) {
                if ((showMask & SHOW_CPU_USAGE) != 0) row += wInnerSpace;
                row += wDynCpuTemp;
            }
            width = Math.max(width, PAD * 2 + row);
        }
        if ((showMask & SHOW_RAM) != 0) {
            width = Math.max(width, PAD * 2 + wLabelRam + wDynRam);
        }
        if ((showMask & SHOW_POWER) != 0) {
            float row = wLabelPwr + wDynPwr;
            if ((showMask & SHOW_CHARGE_STATE) != 0 && snapCharging) row += wChg;
            width = Math.max(width, PAD * 2 + row);
        } else if ((showMask & SHOW_CHARGE_STATE) != 0 && snapCharging) {
            width = Math.max(width, PAD * 2 + wChgStandalone);
        }
        if ((showMask & SHOW_BATTERY_TEMP) != 0) {
            width = Math.max(width, PAD * 2 + wLabelTmp + wDynTmp);
        }
        if ((showMask & SHOW_BATTERY_LEVEL) != 0) {
            width = Math.max(width, PAD * 2 + wLabelBattPct + wDynBattPct);
        }
        if ((showMask & SHOW_FPS) != 0) {
            width = Math.max(width, PAD * 2 + wLabelFps + wDynFps);
        }
        return width;
    }

    private float measureVerticalReserved() {
        float width = PAD * 2;

        if ((showMask & SHOW_RENDERER) != 0) {
            width = Math.max(width, PAD * 2 + wDynRend);
        }
        if ((showMask & SHOW_GPU_NAME) != 0 && !gpuNameLabel.isEmpty()) {
            width = Math.max(width, PAD * 2 + wDynGpuName);
        }
        if ((showMask & SHOW_GPU_USAGE) != 0) {
            width = Math.max(width,
                    PAD * 2 + wLabelGpu + Math.max(wVal100pct, wDynGpu));
        }
        if ((showMask & (SHOW_CPU_USAGE | SHOW_CPU_TEMP)) != 0) {
            float row = wLabelCpu;
            if ((showMask & SHOW_CPU_USAGE) != 0) {
                row += Math.max(wVal100pct, wDynCpuUsage);
            }
            if ((showMask & SHOW_CPU_TEMP) != 0) {
                if ((showMask & SHOW_CPU_USAGE) != 0) row += wInnerSpace;
                row += Math.max(wValCpuTemp, wDynCpuTemp);
            }
            width = Math.max(width, PAD * 2 + row);
        }
        if ((showMask & SHOW_RAM) != 0) {
            width = Math.max(width,
                    PAD * 2 + wLabelRam + Math.max(wVal100pct, wDynRam));
        }
        if ((showMask & SHOW_POWER) != 0) {
            float row = wLabelPwr + Math.max(wValWatt, wDynPwr);
            if ((showMask & SHOW_CHARGE_STATE) != 0) row += wChg;
            width = Math.max(width, PAD * 2 + row);
        } else if ((showMask & SHOW_CHARGE_STATE) != 0) {
            width = Math.max(width, PAD * 2 + wChgStandalone);
        }
        if ((showMask & SHOW_BATTERY_TEMP) != 0) {
            width = Math.max(width,
                    PAD * 2 + wLabelTmp + Math.max(wValTemp, wDynTmp));
        }
        if ((showMask & SHOW_BATTERY_LEVEL) != 0) {
            width = Math.max(width,
                    PAD * 2 + wLabelBattPct + Math.max(wVal100pct, wDynBattPct));
        }
        if ((showMask & SHOW_FPS) != 0) {
            width = Math.max(width,
                    PAD * 2 + wLabelFps + Math.max(wValFps, wDynFps));
        }
        return width;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (completeStyle) {
            int available = getResources().getDisplayMetrics().widthPixels;
            if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED)
                available = Math.min(available, MeasureSpec.getSize(widthMeasureSpec));
            boolean previousHorizontal = completeHorizontal;
            int previousLayout = completeMeasuredLayout;
            float completeBase = TS * 0.48f;
            float horizUnits = computeCompleteHorizontalUnits();
            completeHorizontal = completeLayout == 1 && available >= completeBase * Math.min(38f, horizUnits);
            boolean hasClocks = completeEnabled(14) || completeEnabled(15);
            float vertUnits = computeCompleteVerticalUnits(hasClocks);
            float targetUnits = completeHorizontal ? horizUnits : vertUnits;
            int width = Math.min(available, (int) Math.ceil(completeBase * targetUnits));
            float unit = Math.min(completeBase, width / targetUnits);
            boolean textGeometryChanged = unit != completeUnit || previousHorizontal != completeHorizontal || previousLayout != completeLayout;
            completeUnit = unit;
            completeMeasuredLayout = completeLayout;
            if (textGeometryChanged) {
                completeText.setTextSize(completeUnit * (completeHorizontal ? 1.55f : 1.72f));
                completeLabel.setTextSize(completeText.getTextSize());
                completeDetailText.setTextSize(completeUnit * (completeHorizontal ? 1.38f : 1.48f));
                completeDetailLabel.setTextSize(completeDetailText.getTextSize());
                completeTitle.setTextSize(completeUnit * (completeHorizontal ? 2.45f : 2.65f));
                completeMuted.setTextSize(completeUnit * 1.15f);
                completeDivider.setStrokeWidth(Math.max(1f, completeUnit * 0.12f));
                completeGraphLine.setStrokeWidth(Math.max(1.25f, completeUnit * 0.17f));
                lastGraphTop = -1f;
            }
            float height = completeHorizontal ? measureCompleteHorizontalHeight() : measureCompleteVerticalHeight();
            setMeasuredDimension(width, (int) Math.ceil(height));
            return;
        }
        float lineH = TS + PAD * 2;
        float width = vertical ? measureVerticalReserved() : measureHorizontalReserved();
        float height = vertical ? (countVerticalRows() * lineH + PAD) : lineH;
        setMeasuredDimension((int) Math.ceil(width), (int) Math.ceil(height));
    }

    private float countVerticalRows() {
        float rows = 0;
        if ((showMask & SHOW_RENDERER) != 0) rows++;
        if ((showMask & SHOW_GPU_NAME) != 0 && !gpuNameLabel.isEmpty()) rows++;
        if ((showMask & SHOW_GPU_USAGE) != 0) rows++;
        if ((showMask & (SHOW_CPU_USAGE | SHOW_CPU_TEMP)) != 0) rows++;
        if ((showMask & SHOW_RAM) != 0) rows++;
        if ((showMask & SHOW_POWER) != 0) rows++;
        else if ((showMask & SHOW_CHARGE_STATE) != 0 && snapCharging) rows++;
        if ((showMask & SHOW_BATTERY_TEMP) != 0) rows++;
        if ((showMask & SHOW_BATTERY_LEVEL) != 0) rows++;
        if ((showMask & SHOW_FPS) != 0) rows++;
        return Math.max(1, rows);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (event.getPointerCount() > 1) return true;
                touchX = event.getRawX();
                touchY = event.getRawY();
                startX = getX();
                startY = getY();
                dragging = false;
                touchDownMs = System.currentTimeMillis();
                return true;

            case MotionEvent.ACTION_MOVE:
                float dx = event.getRawX() - touchX;
                float dy = event.getRawY() - touchY;
                if (!dragging && Math.hypot(dx, dy) > DRAG_THRESH) dragging = true;
                if (dragging) {
                    setX(startX + dx);
                    setY(startY + dy);
                }
                return true;

            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                touchDownMs = 0;
                return true;

            case MotionEvent.ACTION_UP:
                if (event.getPointerCount() > 1) {
                    dragging = false;
                    return true;
                }

                if (dragging) {
                    savePosition();
                } else if (touchDownMs > 0
                        && System.currentTimeMillis() - touchDownMs < 300) {
                    if (completeStyle) {
                        completeLayout = (completeLayout + 1) % 3;
                        completeMask = loadCompleteMask(prefs, completeLayout);
                        prefs.edit().putInt("complete_layout", completeLayout).apply();
                        completeStatsTime = 0;
                        snapshotComplete();
                        requestRelayout();
                        return true;
                    }
                    vertical = !vertical;
                    prefs.edit().putBoolean(KEY_VERT, vertical).apply();
                    requestRelayout();
                    uiHandler.postDelayed(this::ensureVisible, 250);
                }
                dragging = false;
                return true;

            default:
                return false;
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        if (userEnabled) {
            uiHandler.removeCallbacks(redrawRunnable);
            redrawScheduled = false;
            setVisibility(VISIBLE);
            scheduleRedraw();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
        uiHandler.removeCallbacks(redrawRunnable);
        stopStatsThread();
        redrawScheduled = false;
    }

    private void startStatsThread() {
        if (statsThread == null) {
            statsThread = new HandlerThread("WinlatorHUD-stats", Process.THREAD_PRIORITY_BACKGROUND);
            statsThread.start();
            statsHandler = new Handler(statsThread.getLooper());
        }
        statsHandler.removeCallbacks(statsRunnable);
        statsHandler.post(statsRunnable);
    }

    private void stopGpuSampling() {
        if (statsHandler != null) statsHandler.post(KgslLoadFallback::stop);
        else KgslLoadFallback.stop();
    }

    private void stopStatsThread() {
        if (statsHandler != null) {
            statsHandler.post(frequencies::close);
            statsHandler.removeCallbacks(statsRunnable);
            statsHandler.post(KgslLoadFallback::stop);
        } else KgslLoadFallback.stop();
        if (statsThread != null) {
            statsThread.quitSafely();
            statsThread = null;
            statsHandler = null;
        }
    }

    private void ensureVisible() {
        if (userEnabled) {
            if (getVisibility() != VISIBLE) setVisibility(VISIBLE);
            scheduleRedraw();
        }
    }

    private void savePosition() {
        prefs.edit().putFloat(KEY_X, getX()).putFloat(KEY_Y, getY()).apply();
    }

    private void scheduleRedraw() {
        if (!redrawScheduled) {
            redrawScheduled = true;
            uiHandler.postDelayed(redrawRunnable, completeStyle && completeEnabled(5) && completeCount > 0 ? 100 : 400);
        }
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && userEnabled) {
            scheduleRedraw();
        } else {
            if (completeStyle && frameGenerationSource != null) frameGenerationSource.readFrameHistory(null, false);
            if (statsHandler != null) statsHandler.post(KgslLoadFallback::stop);
            uiHandler.removeCallbacks(redrawRunnable);
            redrawScheduled = false;
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != VISIBLE && completeStyle && frameGenerationSource != null)
            frameGenerationSource.readFrameHistory(null, false);
        if (visibility == VISIBLE && userEnabled) {
            uiHandler.removeCallbacks(redrawRunnable);
            redrawScheduled = false;
            uiHandler.postDelayed(this::ensureVisible, 150);
        }
    }

    private void loadPrefs() {
        showMask = readShowMask(prefs);
        hudAlpha = prefs.getInt(KEY_ALPHA, 100) / 100f;
        vertical = prefs.getBoolean(KEY_VERT, false);
        float scale = prefs.getFloat(KEY_SCALE, 1f);
        setScaleX(scale);
        setScaleY(scale);
        setX(prefs.getFloat(KEY_X, 16f));
        setY(prefs.getFloat(KEY_Y, 16f));
        userEnabled = false;
        setVisibility(GONE);
    }

    private static int readShowMask(SharedPreferences prefs) {
        int mask;
        if (!prefs.getBoolean(KEY_SHOW_V2, false)) {
            if (prefs.contains(KEY_SHOW)) {
                int legacy = prefs.getInt(KEY_SHOW, LEGACY_SHOW_DEFAULT);
                mask = legacy;
                if ((legacy & SHOW_GPU_USAGE) != 0) mask |= SHOW_GPU_NAME;
                if ((legacy & SHOW_CPU_USAGE) != 0) mask |= SHOW_CPU_TEMP;
                if ((legacy & SHOW_POWER) != 0) {
                    mask |= SHOW_BATTERY_TEMP | SHOW_CHARGE_STATE;
                }
            } else {
                mask = SHOW_DEFAULT;
            }

            prefs.edit()
                    .putInt(KEY_SHOW, mask)
                    .putBoolean(KEY_SHOW_V2, true)
                    .apply();
        } else {
            mask = prefs.getInt(KEY_SHOW, SHOW_DEFAULT);
        }

        return mask & SHOW_DEFAULT;
    }

    public static boolean isOptionEnabled(Context context, int bit) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return (readShowMask(prefs) & bit) != 0;
    }

    public static void setOptionPreference(Context context, int bit, boolean enabled) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int mask = readShowMask(prefs);
        mask = enabled ? (mask | bit) : (mask & ~bit);
        prefs.edit().putInt(KEY_SHOW, mask).apply();
    }

    public boolean hasSavedPref() {
        return prefs.contains(KEY_VIS);
    }

    public boolean isSavedVisible() {
        return prefs.getBoolean(KEY_VIS, false);
    }

    public boolean isUserEnabled() {
        return userEnabled;
    }

    public void enableByUser() {
        userEnabled = true;
        rendererActive = true;
        prefs.edit().putBoolean(KEY_VIS, true).apply();
        uiHandler.removeCallbacks(redrawRunnable);
        redrawScheduled = false;
        if (!mesaRendererActive) refreshBackendRenderer(true);
        startStatsThread();
        setVisibility(VISIBLE);
        scheduleRedraw();
    }

    public void disableByUser() {
        disableByUser(true);
    }

    public void disableByUser(boolean savePrefs) {
        userEnabled = false;
        if (completeStyle && frameGenerationSource != null) frameGenerationSource.readFrameHistory(null, false);
        stopStatsThread();
        if (savePrefs) prefs.edit().putBoolean(KEY_VIS, false).apply();
        uiHandler.removeCallbacks(redrawRunnable);
        redrawScheduled = false;
        setVisibility(GONE);
    }

    public void resetFromContainer() {
        uiHandler.post(() -> {
            uiHandler.removeCallbacks(redrawRunnable);
            redrawScheduled = false;
            resetFpsTracking();
            mesaRendererActive = false;
            refreshBackendRenderer(true);

            if (userEnabled) {
                setVisibility(VISIBLE);
                scheduleRedraw();
                startStatsThread();
            } else {
                setVisibility(GONE);
                stopStatsThread();
            }
        });
    }

    public void onRendererDetected(String name) {
        rendererActive = true;
        uiHandler.post(() -> {
            if (name != null && !name.trim().isEmpty()) {
                mesaRendererActive = true;
                rendererLabel = name.trim();
                strRend = rendererLabel;
                wDynRend = pRend.measureText(strRend);
                requestRelayout();
            } else {
                mesaRendererActive = false;
                refreshBackendRenderer(true);
            }

            if (userEnabled) {
                startStatsThread();
                setVisibility(VISIBLE);
                scheduleRedraw();
            }
        });
    }

    public void onRendererGone() {
        rendererActive = false;
        uiHandler.post(() -> {
            mesaRendererActive = false;
            refreshBackendRenderer(true);
        });

        uiHandler.postDelayed(() -> {
            if (rendererActive) return;
            resetFpsTracking();
            if (!"0".equals(strFps)) {
                strFps = "0";
                wDynFps = pVal.measureText("0");
            }

            if (userEnabled) {
                invalidate();
                return;
            }

            uiHandler.removeCallbacks(redrawRunnable);
            redrawScheduled = false;
            stopStatsThread();
            setVisibility(GONE);
        }, 400);
    }

    public void setRenderer(String name) {
        if (name == null || name.trim().isEmpty()) return;

        rendererActive = true;
        String clean = name.trim();
        uiHandler.post(() -> {
            mesaRendererActive = true;
            rendererLabel = clean;
            strRend = rendererLabel;
            wDynRend = pRend.measureText(strRend);
            requestRelayout();

            if (userEnabled) {
                startStatsThread();
                if (getVisibility() != VISIBLE) {
                    setVisibility(VISIBLE);
                    scheduleRedraw();
                }
            }
        });
    }

    public void setGpuName(String name) {
        String clean = sanitizeGpuName(name);
        if (!isUsefulGpuName(clean) || clean.equals(gpuNameLabel)) return;

        gpuNameLabel = clean;
        uiHandler.post(() -> {
            wDynGpuName = pGpuName.measureText(gpuNameLabel);
            requestRelayout();
        });
    }

    public void toggleElement(int idx, boolean on) {
        int bit = idxToMask(idx);
        if (bit == 0) return;
        showMask = readShowMask(prefs);
        if (on) showMask |= bit;
        else showMask &= ~bit;
        if (bit == SHOW_GPU_USAGE && !on && statsHandler != null)
            statsHandler.post(KgslLoadFallback::stop);
        prefs.edit().putInt(KEY_SHOW, showMask).apply();
        requestRelayout();
    }

    public float getHudAlpha() {
        return hudAlpha;
    }

    public float getHudScale() {
        return getScaleX();
    }

    public void syncCheckboxes(android.widget.CheckBox cbFps,
            android.widget.CheckBox cbGpu,
            android.widget.CheckBox cbCpuRam,
            android.widget.CheckBox cbBattTemp,
            android.widget.CheckBox cbRenderer,
            android.widget.CheckBox cbRam) {
        showMask = readShowMask(prefs);
        if (cbFps != null) cbFps.setChecked((showMask & SHOW_FPS) != 0);
        if (cbGpu != null) cbGpu.setChecked((showMask & SHOW_GPU_USAGE) != 0);
        if (cbCpuRam != null) cbCpuRam.setChecked((showMask & SHOW_CPU_USAGE) != 0);
        if (cbBattTemp != null) cbBattTemp.setChecked((showMask & SHOW_POWER) != 0);
        if (cbRenderer != null) cbRenderer.setChecked((showMask & SHOW_RENDERER) != 0);
        if (cbRam != null) cbRam.setChecked((showMask & SHOW_RAM) != 0);
    }

    public void setDataSource(Object dataSource) {}

    public void setFrameGenerationSource(VulkanRendererControls source) {
        frameGenerationSource = source;
        generatedCounterPrimed = false;
        lastGeneratedFrames = 0;
    }

    public void setHudScale(float scale, boolean isFinalInput) {
        setScaleX(scale);
        setScaleY(scale);
        if (isFinalInput) prefs.edit().putFloat(KEY_SCALE, scale).apply();
    }

    public void setHudAlpha(float alpha, boolean isFinalInput) {
        hudAlpha = Math.max(0f, Math.min(1f, alpha));
        if (isFinalInput) prefs.edit().putInt(KEY_ALPHA, (int) (hudAlpha * 100)).apply();
        invalidate();
    }

    public void reset() {
        resetFpsTracking();
        mesaRendererActive = false;
        refreshBackendRenderer(true);
    }

    public void forceReset() {
        if (completeStyle) {
            completeLayout = 0; completeMask = DEFAULT_COMPLETE_MASK;
            prefs.edit().remove("complete_layout").remove("complete_mask").remove("complete_mask_minimal").remove("complete_source").apply();
        }
        showMask = SHOW_DEFAULT;
        hudAlpha = 1.0f;
        vertical = false;
        setScaleX(1.0f);
        setScaleY(1.0f);
        setX(16f);
        setY(16f);
        uiHandler.post(() -> {
            uiHandler.removeCallbacks(redrawRunnable);
            redrawScheduled = false;
            resetFpsTracking();
            dragging = false;
            touchDownMs = 0;
            rendererActive = true;
            userEnabled = true;
            prefs.edit()
                    .putInt(KEY_SHOW, SHOW_DEFAULT)
                    .putInt(KEY_ALPHA, 100)
                    .putBoolean(KEY_VERT, false)
                    .putFloat(KEY_SCALE, 1.0f)
                    .putFloat(KEY_X, 16f)
                    .putFloat(KEY_Y, 16f)
                    .putBoolean(KEY_VIS, true)
                    .putBoolean(KEY_DUAL_CELL, false)
                    .apply();
            if (!mesaRendererActive) refreshBackendRenderer(true);
            startStatsThread();
            setVisibility(VISIBLE);
            scheduleRedraw();
            requestRelayout();
        });
    }

    private void requestRelayout() {
        try {
            requestLayout();
            invalidate();
        } catch (Exception ignored) {}
    }

    private long sampleGeneratedFrames() {
        VulkanRendererControls source = frameGenerationSource;
        boolean active = source != null && source.isFrameGenerationEnabled();
        if (active != frameGenerationActive) {
            frameGenerationActive = active;
            pFps.setColor(C_FPS);
            generatedCounterPrimed = false;
            productionIntervals.reset();
        }

        if (!active) {
            lastGeneratedFrames = 0;
            return 0;
        }

        long current = source.getGeneratedFrameCount();
        if (!generatedCounterPrimed || current < lastGeneratedFrames) {
            lastGeneratedFrames = current;
            generatedCounterPrimed = true;
            return 0;
        }

        long delta = current - lastGeneratedFrames;
        lastGeneratedFrames = current;

        return Math.max(0L, delta);
    }

    private void resetFpsTracking() {
        productionIntervals.reset();
        frameAccum.set(0);
        snapFps = 0;
        generatedFpsText = "";
        lastFpsNs = 0;
        lastGeneratedFrames = 0;
        generatedCounterPrimed = false;
        frameGenerationActive = false;
        pFps.setColor(C_FPS);
    }

    private int idxToMask(int idx) {
        switch (idx) {
            case 0:
                return SHOW_FPS;
            case 2:
                return SHOW_GPU_USAGE;
            case 3:
                return SHOW_CPU_USAGE;
            case 4:
                return SHOW_POWER;
            case 6:
                return SHOW_RENDERER;
            case 7:
                return SHOW_RAM;
            default:
                return 0;
        }
    }

    public boolean isCompleteStyle() { return completeStyle; }
    public void setCompleteStyle(boolean enabled) {
        if (completeStyle && !enabled && frameGenerationSource != null) frameGenerationSource.readFrameHistory(null, false);
        if (completeStyle != enabled) { productionIntervals.reset(); }
        completeStyle = enabled;
        if (enabled && historyBuffer == null) historyBuffer = java.nio.ByteBuffer.allocateDirect(513 * Long.BYTES)
                .order(java.nio.ByteOrder.nativeOrder());
        requestRelayout();
    }
    private boolean completeEnabled(int index) { return (completeMask & (1 << index)) != 0; }
    public static boolean isCompleteOptionEnabled(Context context, int index) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return (loadCompleteMask(prefs, prefs.getInt("complete_layout", 0)) & (1 << index)) != 0;
    }
    public static boolean isCompleteOptionEnabled(Context context, int layout, int index) {
        return (loadCompleteMask(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE), layout) & (1 << index)) != 0;
    }
    public void setCompleteOption(int index, boolean enabled) {
        completeMask = enabled ? completeMask | (1 << index) : completeMask & ~(1 << index);
        if (completeLayout == 2) {
            prefs.edit().putInt("complete_mask_minimal", completeMask).apply();
        } else {
            prefs.edit().putInt("complete_mask", completeMask).putBoolean("complete_batt_pct_migrated", true).apply();
        }
        if ((completeMask & 60) == 0 && frameGenerationSource != null) frameGenerationSource.readFrameHistory(null, false);
        completeStatsTime = 0;
        snapshotComplete(); requestRelayout();
    }
    public int getCompleteLayout() { return completeLayout; }
    public void setCompleteLayout(int value) {
        completeLayout = value;
        completeMask = loadCompleteMask(prefs, value);
        prefs.edit().putInt("complete_layout", value).apply();
        if ((completeMask & 60) == 0 && frameGenerationSource != null) frameGenerationSource.readFrameHistory(null, false);
        completeStatsTime = 0;
        snapshotComplete();
        requestRelayout();
    }
    private void snapshotComplete() {
        if (historyBuffer != null && frameGenerationSource != null && (completeMask & 60) != 0) {
            historyBuffer.clear();
            historyBuffer.putLong(0, 0);
            frameGenerationSource.readFrameHistory(historyBuffer, userEnabled && (completeMask & 60) != 0);
            long reported = historyBuffer.getLong(0);
            if (reported < 0) productionIntervals.reset();
            int count = (int) Math.min(512, Math.abs(reported));
            for (int i = 0; i < count; i++) {
                productionIntervals.add(historyBuffer.getLong((1 + i) * 8));
            }
        }
        long now = System.nanoTime();
        FrameIntervals selected = productionIntervals;
        completeCount = selected.snapshot(completeGraph, now);
        if (now - completeStatsTime < 400_000_000L) return;
        completeStatsTime = now;
        completeSourceLabel = com.winlator.cmod.ui.UiStrings.get(com.winlator.cmod.R.string.hud_production);
        completeTotalText = frameGenerationActive ? (completeEnabled(0) ? generatedFpsText.replace(" -> ", " → ") : "Total " + generatedFpsText.replace(" -> ", "")) : "";
        if (completeCount > 0 && !Float.isFinite(selected.mean)) completeSourceLabel += " · " +
            com.winlator.cmod.ui.UiStrings.get(com.winlator.cmod.R.string.hud_incomplete);
        boolean measured = completeCount > 0 && Float.isFinite(selected.mean);
        completeAverage = measured ? String.format(Locale.US, "%.1f ms", selected.mean) : "—";
        completeP99 = measured ? String.format(Locale.US, "%.1f ms", selected.p99) : "—";
        completeJitter = measured ? String.format(Locale.US, "%.2f ms", selected.jitter) : "—";
        if (!gpuNameLabel.equals(completeGpuOriginal)) {
            completeGpuOriginal = gpuNameLabel;
            String name = gpuNameLabel.replace("(TM)", "").replace("(R)", "").replace("  ", " ").trim();
            if (name.startsWith("(Turnip ")) {
                name = name.substring(8);
                if (name.endsWith(")")) name = name.substring(0, name.length() - 1);
            } else if (name.startsWith("Turnip ")) name = name.substring(7);
            completeGpuName = name.trim();
        }
        completeRowsCount = 0;
        if (completeEnabled(6) || completeEnabled(15)) completeRow(6, "GPU", completeUsageValue(6, 15, strGpu, gpuFrequency), pGpuUsage, completeEnabled(6) ? snapGpu : -1);
        if (completeEnabled(7) || completeEnabled(14)) completeRow(7, "CPU", completeUsageValue(7, 14, strCpuUsage, cpuFrequency), pCpu, completeEnabled(7) ? snapCpu : -1);
        if (completeEnabled(8)) completeRow(8, "RAM", strRam, pRam, snapRam);
        if (completeEnabled(9)) completeRow(9, "PWR", strPwr, pBat, -1);
        if (completeEnabled(10)) completeRow(10, "CPU °C", strCpuTemp, pTmp, -1);
        if (completeEnabled(11)) completeRow(11, "BAT", strTmp, pTmp, -1);
        if (completeEnabled(16)) completeRow(16, "LVL", strBattPct, pChg, -1);
        if (completeEnabled(17)) completeRow(17, "ETA", strBattEta, pGpuName, -1);
    }
    private String completeUsageValue(int usage, int frequency, String value, String clock) {
        return completeEnabled(usage) ? (completeEnabled(frequency) ? value + " · " + clock : value) : clock;
    }
    private void completeRow(int kind, String label, String value, Paint color, int percent) {
        completeKinds[completeRowsCount] = kind;
        completeRows[completeRowsCount] = label;
        completeValues[completeRowsCount] = value;
        completeColors[completeRowsCount] = color;
        completePercent[completeRowsCount++] = percent;
    }
    private static int completeAccentColor(int kind) {
        switch (kind) {
            case 6: return CC_GPU;
            case 7: return CC_CPU;
            case 8: return CC_RAM;
            case 9: return CC_PWR;
            case 10:
            case 11: return CC_TEMP;
            case 16: return CC_BATT;
            case 17: return CC_ETA;
            default: return CC_PACING;
        }
    }
    private float completeGap() { return Math.max(2f, completeUnit * 0.62f); }
    private float completePad() { return completeUnit * 1.05f; }
    private boolean completeHeaderVisible() {
        return (completeMask & ((7 << 6) | (15 << 12))) != 0;
    }
    private int completeLoadRowCount() {
        int count = 0;
        if (completeEnabled(6) || completeEnabled(15)) count++;
        if (completeEnabled(7) || completeEnabled(14)) count++;
        if (completeEnabled(8)) count++;
        return count;
    }
    private int completeFooterCount() {
        return Integer.bitCount(completeMask & ((7 << 9) | (1 << 16) | (1 << 17)));
    }
    private boolean completeVerticalHeaderVisible() {
        return completeEnabled(12) || completeEnabled(13);
    }
    private boolean completeVerticalFpsRowVisible() {
        return completeEnabled(0) || completeEnabled(1) || completeEnabled(2);
    }
    private boolean completeVerticalGraphVisible() {
        return completeEnabled(5);
    }
    private boolean completeVerticalPacingVisible() {
        return completeEnabled(3) || completeEnabled(4);
    }
    private float computeCompleteHorizontalUnits() {
        boolean showGpu = completeEnabled(12);
        boolean showRend = completeEnabled(13);
        int loads = completeLoadRowCount();
        boolean hasClocks = completeEnabled(14) || completeEnabled(15);
        float headerUnits = 0f;
        if (showGpu || showRend) headerUnits += (showGpu && showRend) ? 18f : 11f;
        if (loads > 0) headerUnits += loads * (hasClocks ? 12.5f : 10.5f);
        if ((showGpu || showRend) && loads > 0) headerUnits += 1.5f;

        boolean fps = completeFpsVisible();
        boolean hasPacing = completeEnabled(2) || completeEnabled(3) || completeEnabled(4);
        boolean hasGraph = completeEnabled(5);
        float midUnits = 0f;
        if (fps) midUnits += frameGenerationActive ? 16f : 10.5f;
        if (hasPacing) midUnits += 11f;
        if (hasGraph) midUnits += 26f;
        int midParts = (fps ? 1 : 0) + (hasPacing ? 1 : 0) + (hasGraph ? 1 : 0);
        if (midParts > 1) midUnits += (midParts - 1) * 1.2f;

        int footerCount = completeFooterCount();
        float footerUnits = footerCount > 0 ? footerCount * 10.5f : 0f;

        float maxUnits = Math.max(headerUnits, Math.max(midUnits, footerUnits));
        return Math.max(12f, Math.min(56f, maxUnits + 2.5f));
    }
    private float computeCompleteVerticalUnits(boolean hasClocks) {
        if (hasClocks) return 29f;
        boolean hasHeader = completeVerticalHeaderVisible();
        boolean hasGraph = completeVerticalGraphVisible();
        boolean hasPacing = completeVerticalPacingVisible();
        int loads = completeLoadRowCount();
        int footer = completeFooterCount();
        if (hasHeader || hasPacing || loads > 0 || footer > 1) return 24f;
        if (hasGraph) return 20f;
        if (completeEnabled(2) && completeFpsVisible()) return 20f;
        if (footer == 1) return 15f;
        return frameGenerationActive ? 16f : 11f;
    }
    private float completeHorizHeaderHeight() { return completeHeaderVisible() ? completeUnit * 2.55f : 0f; }
    private float completeMiddleHeight() { return (completeMask & 63) != 0 ? completeUnit * 3.55f : 0f; }
    private float completeHorizFooterHeight() { return completeFooterCount() > 0 ? completeUnit * 2.15f : 0f; }

    private float measureCompleteHorizontalHeight() {
        float pad = completePad();
        float gap = completeGap();
        float h = pad * 2f;
        float hh = completeHorizHeaderHeight();
        float mh = completeMiddleHeight();
        float fh = completeHorizFooterHeight();
        int sections = 0;
        if (hh > 0) { h += hh; sections++; }
        if (mh > 0) { h += mh; sections++; }
        if (fh > 0) { h += fh; sections++; }
        if (sections > 1) h += (sections - 1) * gap * 0.72f;
        return Math.max(completeUnit * 4f, h);
    }

    private float measureCompleteVerticalHeight() {
        float pad = completePad();
        float gap = completeGap();
        float h = pad * 2f;
        boolean first = true;
        if (completeVerticalHeaderVisible()) {
            h += completeUnit * 2.1f;
            first = false;
        }
        if (completeVerticalFpsRowVisible()) {
            if (!first) h += gap * 0.5f;
            h += completeUnit * 3.05f;
            first = false;
        }
        if (completeVerticalGraphVisible()) {
            if (!first) h += gap * 0.45f;
            h += completeUnit * (completeLayout == 2 ? 2.55f : 2.75f);
            first = false;
        }
        if (completeVerticalPacingVisible()) {
            if (!first) h += gap * 0.45f;
            h += completeUnit * 2.15f;
            first = false;
        }
        // Load rows (GPU, CPU, RAM) with thin pill bars.
        int loadRows = 0;
        for (int i = 6; i <= 8; i++) {
            boolean hasFreq = (i == 6 && completeEnabled(15)) || (i == 7 && completeEnabled(14));
            if (completeEnabled(i) || hasFreq) {
                if (!first && loadRows == 0) h += gap * 0.45f;
                h += completeUnit * (completeEnabled(i) ? 2.65f : 2.0f);
                loadRows++;
                first = false;
            }
        }
        // Compact 2-column footer grid for PWR / CPU °C / BAT / LVL / ETA.
        int footerCount = completeFooterCount();
        if (footerCount > 0) {
            int footerRows = (footerCount + 1) / 2;
            if (!first) h += gap * 0.5f;
            h += footerRows * completeUnit * 1.95f + completeUnit * 0.35f;
        }
        return Math.max(completeUnit * 3.6f, h);
    }

    private int scaleHudAlpha(int argb) {
        int a = Math.round(((argb >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, hudAlpha)));
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    private void completeRule(Canvas canvas, float left, float right, float y) {
        if (hudAlpha <= 0.01f) return;
        completeDivider.setColor(scaleHudAlpha(0x1DFFFFFF));
        canvas.drawLine(left, y, right, y, completeDivider);
    }

    private void completeSplit(Canvas canvas, float x, float top, float height) {
        if (hudAlpha <= 0.01f) return;
        completeDivider.setColor(scaleHudAlpha(0x20FFFFFF));
        canvas.drawLine(x, top + completeUnit * .38f, x, top + height - completeUnit * .38f, completeDivider);
    }

    private void drawCompleteSubBox(Canvas canvas, float left, float top, float right, float bottom) {
        if (hudAlpha <= 0.01f || right <= left || bottom <= top) return;
        float r = completeUnit * 0.52f;
        completeBar.setStyle(Paint.Style.FILL);
        completeBar.setColor(scaleHudAlpha(CC_SUB_BG));
        canvas.drawRoundRect(left, top, right, bottom, r, r, completeBar);
        completeBar.setStyle(Paint.Style.STROKE);
        completeBar.setStrokeWidth(Math.max(0.75f, completeUnit * 0.08f));
        completeBar.setColor(scaleHudAlpha(CC_SUB_BORDER));
        canvas.drawRoundRect(left, top, right, bottom, r, r, completeBar);
        completeBar.setStyle(Paint.Style.FILL);
    }

    private void drawFittedText(Canvas canvas, String text, float x, float maxWidth, float baseline,
                                Paint paint, boolean rightAligned) {
        if (text == null || text.isEmpty() || maxWidth <= 1f) return;
        float origSize = paint.getTextSize();
        float measured = paint.measureText(text);
        if (measured > maxWidth) {
            float scale = Math.max(0.70f, maxWidth / measured);
            paint.setTextSize(origSize * scale);
            measured = paint.measureText(text);
        }
        String toDraw = text;
        if (measured > maxWidth && text.length() > 3) {
            int count = paint.breakText(text, true, Math.max(1f, maxWidth - paint.measureText("…")), null);
            toDraw = text.substring(0, Math.max(1, count)).trim() + "…";
            measured = paint.measureText(toDraw);
        }
        float drawX = rightAligned ? (x + maxWidth - measured) : x;
        canvas.drawText(toDraw, drawX, baseline, paint);
        if (paint.getTextSize() != origSize) paint.setTextSize(origSize);
    }

    private void completeCell(Canvas canvas, String label, String value, int color,
                              float left, float right, float baseline, boolean rightAligned) {
        completeCell(canvas, label, value, color, left, right, baseline, rightAligned, completeText, completeLabel);
    }
    private void completeDetailCell(Canvas canvas, String label, String value, int color,
                                    float left, float right, float baseline, boolean rightAligned) {
        completeCell(canvas, label, value, color, left, right, baseline, rightAligned, completeDetailText, completeDetailLabel);
    }
    private void completeCell(Canvas canvas, String label, String value, int color,
                              float left, float right, float baseline, boolean rightAligned, Paint textPaint, Paint labelPaint) {
        float avail = right - left;
        if (avail <= 2f) return;
        labelPaint.setColor(color);
        if (value == null) {
            drawFittedText(canvas, label, left, avail, baseline, labelPaint, rightAligned);
            return;
        }
        float labelW = labelPaint.measureText(label);
        float gap = completeGap() * 0.7f;
        canvas.drawText(label, left, baseline, labelPaint);
        float valLeft = left + labelW + gap;
        float valMaxW = right - valLeft;
        if (valMaxW > 4f) {
            textPaint.setColor(0xFFF1F5F9);
            drawFittedText(canvas, value, valLeft, valMaxW, baseline, textPaint, rightAligned);
        }
    }

    private boolean completeFpsVisible() { return completeEnabled(0) || completeEnabled(1); }

    private void completeFps(Canvas canvas, float left, float right, float top, float height) {
        float avail = right - left;
        if (avail <= 4f || !completeFpsVisible()) return;
        String numText;
        if (completeEnabled(0) && completeEnabled(1) && frameGenerationActive) {
            numText = strFps + completeTotalText;
        } else if (completeEnabled(0)) {
            numText = strFps;
        } else if (frameGenerationActive) {
            numText = completeTotalText;
        } else {
            numText = "—";
        }
        float baseline = top + height * 0.52f - (completeTitle.ascent() + completeTitle.descent()) * 0.5f;
        float origTitle = completeTitle.getTextSize();
        float unitW = completeDetailLabel.measureText("FPS");
        float gap = completeGap() * 0.5f;
        float numW = completeTitle.measureText(numText);
        if (numW + gap + unitW > avail) {
            float scale = Math.max(0.62f, (avail - gap - unitW) / Math.max(1f, numW));
            completeTitle.setTextSize(origTitle * scale);
            numW = completeTitle.measureText(numText);
            baseline = top + height * 0.52f - (completeTitle.ascent() + completeTitle.descent()) * 0.5f;
        }
        completeTitle.setColor(C_WHITE);
        canvas.drawText(numText, left, baseline, completeTitle);
        completeDetailLabel.setColor(CC_FPS);
        canvas.drawText("FPS", left + numW + gap, baseline, completeDetailLabel);
        if (completeTitle.getTextSize() != origTitle) completeTitle.setTextSize(origTitle);
    }

    private void completeHistory(Canvas canvas, float left, float right, float top, float height) {
        drawCompleteSubBox(canvas, left, top, right, top + height);
        float innerPad = completeGap() * 0.6f;
        float gLeft = left + innerPad;
        float gRight = right - innerPad;
        float gTop = top + innerPad * 0.75f;
        float gBottom = top + height - innerPad * 0.65f;
        float graphHeight = Math.max(completeUnit * 0.7f, gBottom - gTop);

        if (completeEnabled(5) && gRight > gLeft) {
            // Subtle 16.6ms (60 FPS) and 33.3ms (30 FPS) guides.
            if (hudAlpha > 0.01f) {
                completeDivider.setColor(scaleHudAlpha(0x16FFFFFF));
                float y16 = gBottom - (16.667f / 50f) * graphHeight;
                float y33 = gBottom - (33.333f / 50f) * graphHeight;
                canvas.drawLine(gLeft, y16, gRight, y16, completeDivider);
                canvas.drawLine(gLeft, y33, gRight, y33, completeDivider);
            }

            if (completeCount > 1) {
                int alphaBucket = Math.round(Math.max(0f, Math.min(1f, hudAlpha)) * 20f);
                if (Math.abs(gTop - lastGraphTop) > 0.5f || Math.abs(gBottom - lastGraphBottom) > 0.5f || alphaBucket != lastGraphAlpha) {
                    lastGraphTop = gTop;
                    lastGraphBottom = gBottom;
                    lastGraphAlpha = alphaBucket;
                    completeGraphFill.setShader(new android.graphics.LinearGradient(
                            0f, gTop, 0f, gBottom,
                            scaleHudAlpha((0x38 << 24) | (CC_FPS & 0x00FFFFFF)),
                            scaleHudAlpha((0x04 << 24) | (CC_FPS & 0x00FFFFFF)),
                            android.graphics.Shader.TileMode.CLAMP));
                }

                float step = (gRight - gLeft) / (completeGraph.length - 1f);
                float mean = productionIntervals.mean;
                float threshold = Float.isFinite(mean) ? Math.max(1f, mean) * 1.5f : 33.333f;

                completeGraphFillPath.reset();
                completeGraphPath.reset();
                completeGraphSpikePath.reset();
                float lastX = gLeft;
                float previousX = 0f, previousY = 0f;
                boolean started = false;
                boolean connected = false;
                boolean hasNormal = false;
                boolean hasSpike = false;
                for (int i = 0; i < completeCount; i++) {
                    float sample = completeGraph[i];
                    if (!Float.isFinite(sample)) { connected = false; continue; }
                    float x = gLeft + (i + completeGraph.length - completeCount) * step;
                    float y = gBottom - Math.min(1f, sample / 50f) * graphHeight;
                    if (!started) {
                        completeGraphFillPath.moveTo(x, gBottom);
                        completeGraphFillPath.lineTo(x, y);
                        started = true;
                    } else {
                        completeGraphFillPath.lineTo(x, y);
                    }
                    if (connected) {
                        android.graphics.Path target = sample > threshold ? completeGraphSpikePath : completeGraphPath;
                        target.moveTo(previousX, previousY);
                        target.lineTo(x, y);
                        if (sample > threshold) hasSpike = true;
                        else hasNormal = true;
                    }
                    previousX = x; previousY = y; lastX = x; connected = true;
                }
                if (started) {
                    completeGraphFillPath.lineTo(lastX, gBottom);
                    completeGraphFillPath.close();
                    canvas.drawPath(completeGraphFillPath, completeGraphFill);
                }
                if (hasNormal) {
                    completeGraphLine.setColor(CC_FPS);
                    canvas.drawPath(completeGraphPath, completeGraphLine);
                }
                if (hasSpike) {
                    completeGraphLine.setColor(CC_SPIKE);
                    canvas.drawPath(completeGraphSpikePath, completeGraphLine);
                }
            }
        }
    }

    private void drawCompleteHorizontal(Canvas canvas, float pad, float right) {
        float top = pad;
        float gap = completeGap();
        float innerWidth = right - pad;

        // Band 1: Hardware Identity + Utilization Strip (with slim pill bars)
        float headerHeight = completeHorizHeaderHeight();
        if (headerHeight > 0) {
            boolean showGpu = completeEnabled(12);
            boolean showRend = completeEnabled(13);
            int loadCount = 0;
            for (int i = 0; i < completeRowsCount; i++) if (completeKinds[i] <= 8) loadCount++;

            float x = pad;
            if (showGpu || showRend) {
                float desiredGpu = showGpu ? completeLabel.measureText(completeGpuName) : 0f;
                float desiredSep = (showGpu && showRend) ? completeMuted.measureText(" · ") : 0f;
                float desiredRend = showRend ? completeLabel.measureText(strRend) : 0f;
                float hwDesired = desiredGpu + desiredSep + desiredRend + gap * 2.0f;
                float hwMax = loadCount > 0 ? innerWidth * 0.44f : innerWidth;
                float hwW = Math.min(hwMax, Math.max(completeUnit * 7f, hwDesired));
                drawCompleteSubBox(canvas, x, top, x + hwW, top + headerHeight);
                float baseY = top + headerHeight * 0.50f - (completeLabel.ascent() + completeLabel.descent()) * 0.5f;
                float availHw = hwW - gap * 1.6f;
                float tx = x + gap * 0.8f;
                if (showGpu && showRend) {
                    float total = desiredGpu + desiredSep + desiredRend;
                    float scale = total > availHw ? Math.max(0.70f, availHw / Math.max(1f, total)) : 1f;
                    float orig = completeLabel.getTextSize();
                    float origM = completeMuted.getTextSize();
                    completeLabel.setTextSize(orig * scale);
                    completeMuted.setTextSize(origM * scale);
                    float maxGpu = Math.max(1f, availHw - completeMuted.measureText(" · ") - completeLabel.measureText(strRend));
                    completeLabel.setColor(CC_GPU_NAME);
                    drawFittedText(canvas, completeGpuName, tx, maxGpu, baseY, completeLabel, false);
                    tx += Math.min(completeLabel.measureText(completeGpuName), maxGpu);
                    completeMuted.setColor(CC_MUTED);
                    canvas.drawText(" · ", tx, baseY, completeMuted);
                    tx += completeMuted.measureText(" · ");
                    completeLabel.setColor(CC_REND);
                    drawFittedText(canvas, strRend, tx, Math.max(1f, x + hwW - gap * 0.8f - tx), baseY, completeLabel, false);
                    completeLabel.setTextSize(orig);
                    completeMuted.setTextSize(origM);
                } else if (showGpu) {
                    completeLabel.setColor(CC_GPU_NAME);
                    drawFittedText(canvas, completeGpuName, tx, availHw, baseY, completeLabel, false);
                } else {
                    completeLabel.setColor(CC_REND);
                    drawFittedText(canvas, strRend, tx, availHw, baseY, completeLabel, false);
                }
                x += hwW + gap;
            }

            if (loadCount > 0 && right > x) {
                float loadWeights = 0f;
                for (int i = 0; i < completeRowsCount; i++) if (completeKinds[i] <= 8)
                    loadWeights += ((completeKinds[i] == 7 && completeEnabled(14)) || (completeKinds[i] == 6 && completeEnabled(15))) ? 1.65f : 1.0f;
                float loadUnit = loadWeights > 0 ? (right - x) / loadWeights : 0;
                drawCompleteSubBox(canvas, x, top, right, top + headerHeight);
                float lx = x;
                boolean firstLoad = true;
                for (int i = 0; i < completeRowsCount; i++) if (completeKinds[i] <= 8) {
                    float w = ((completeKinds[i] == 7 && completeEnabled(14)) || (completeKinds[i] == 6 && completeEnabled(15))) ? 1.65f : 1.0f;
                    float cellW = loadUnit * w;
                    if (!firstLoad) completeSplit(canvas, lx, top, headerHeight);
                    firstLoad = false;
                    float cLeft = lx + gap * 0.7f;
                    float cRight = lx + cellW - gap * 0.7f;
                    int accent = completeAccentColor(completeKinds[i]);
                    boolean hasBar = completePercent[i] >= 0;
                    float textY = top + headerHeight * (hasBar ? 0.56f : 0.67f);
                    completeCell(canvas, completeRows[i], completeValues[i], accent, cLeft, cRight, textY, true);
                    if (hasBar && cRight > cLeft) {
                        float barY = top + headerHeight - completeUnit * 0.48f;
                        float barH = Math.max(1.5f, completeUnit * 0.16f);
                        float barR = barH * 0.5f;
                        if (hudAlpha > 0.01f) {
                            completeBar.setColor(scaleHudAlpha(0x22FFFFFF));
                            canvas.drawRoundRect(cLeft, barY, cRight, barY + barH, barR, barR, completeBar);
                        }
                        float fillW = (cRight - cLeft) * Math.max(0f, Math.min(100, completePercent[i])) / 100f;
                        if (fillW > 0.5f) {
                            completeBar.setColor(accent);
                            canvas.drawRoundRect(cLeft, barY, cLeft + fillW, barY + barH, barR, barR, completeBar);
                        }
                    }
                    lx += cellW;
                }
            }
            top += headerHeight + gap * 0.72f;
        }

        // Band 2: Hero FPS + Grouped Frame Pacing + Gradient Sparkline
        float middleHeight = completeMiddleHeight();
        if (middleHeight > 0) {
            boolean fps = completeFpsVisible();
            boolean hasPacing = completeEnabled(2) || completeEnabled(3) || completeEnabled(4);
            boolean hasGraph = completeEnabled(5);
            float x = pad;

            if (fps) {
                float fpsW = (hasPacing || hasGraph) ? innerWidth * (frameGenerationActive ? 0.28f : 0.20f) : innerWidth;
                drawCompleteSubBox(canvas, x, top, x + fpsW, top + middleHeight);
                completeFps(canvas, x + gap * 0.8f, x + fpsW - gap * 0.65f, top, middleHeight);
                x += fpsW + gap;
            }

            if (hasPacing) {
                float pacingW = hasGraph ? innerWidth * 0.21f : Math.min(innerWidth * 0.36f, right - x);
                drawCompleteSubBox(canvas, x, top, x + pacingW, top + middleHeight);
                int rows = (completeEnabled(2) ? 1 : 0) + (completeEnabled(3) ? 1 : 0) + (completeEnabled(4) ? 1 : 0);
                float rowH = middleHeight / Math.max(1, rows);
                float py = top;
                float pLeft = x + gap * 0.7f;
                float pRight = x + pacingW - gap * 0.7f;
                if (completeEnabled(2)) {
                    completeDetailCell(canvas, "AVG", completeAverage, CC_PACING, pLeft, pRight, py + rowH * 0.5f - (completeDetailLabel.ascent() + completeDetailLabel.descent()) * 0.5f, true);
                    py += rowH;
                }
                if (completeEnabled(3)) {
                    completeDetailCell(canvas, "P99", completeP99, CC_PACING_ALT, pLeft, pRight, py + rowH * 0.5f - (completeDetailLabel.ascent() + completeDetailLabel.descent()) * 0.5f, true);
                    py += rowH;
                }
                if (completeEnabled(4)) {
                    completeDetailCell(canvas, "JIT", completeJitter, CC_PACING_ALT, pLeft, pRight, py + rowH * 0.5f - (completeDetailLabel.ascent() + completeDetailLabel.descent()) * 0.5f, true);
                }
                x += pacingW + gap;
            }

            if (hasGraph && right > x) {
                completeHistory(canvas, x, right, top, middleHeight);
            }
            top += middleHeight + gap * 0.72f;
        }

        // Band 3: Slim Power & Thermals Footer
        int footerCount = completeFooterCount();
        if (footerCount > 0) {
            float footerH = completeHorizFooterHeight();
            drawCompleteSubBox(canvas, pad, top, right, top + footerH);
            float cellW = innerWidth / footerCount;
            float fx = pad;
            boolean firstFooter = true;
            for (int i = 0; i < completeRowsCount; i++) if (completeKinds[i] > 8) {
                if (!firstFooter) completeSplit(canvas, fx, top, footerH);
                firstFooter = false;
                String fLabel = completeKinds[i] == 10 ? "CPU" : completeRows[i];
                String fValue = completeValues[i];
                int fColor = completeAccentColor(completeKinds[i]);
                float dotR = Math.max(1.8f, completeUnit * 0.21f);
                float dotBlock = dotR * 2f + gap * 0.4f;
                float labelW = completeDetailLabel.measureText(fLabel);
                float valGap = gap * 0.45f;
                float valW = fValue != null ? completeDetailText.measureText(fValue) : 0f;
                float groupW = dotBlock + labelW + (fValue != null ? valGap + valW : 0f);
                float gx = fx + Math.max(gap * 0.5f, (cellW - groupW) * 0.5f);
                float midY = top + footerH * 0.50f;
                float baseY = midY - (completeDetailLabel.ascent() + completeDetailLabel.descent()) * 0.5f;
                completeBar.setColor(fColor);
                canvas.drawCircle(gx + dotR, midY, dotR, completeBar);
                completeDetailLabel.setColor(fColor);
                canvas.drawText(fLabel, gx + dotBlock, baseY, completeDetailLabel);
                if (fValue != null) {
                    completeDetailText.setColor(0xFFF1F5F9);
                    drawFittedText(canvas, fValue, gx + dotBlock + labelW + valGap,
                            Math.max(1f, fx + cellW - gap * 0.45f - (gx + dotBlock + labelW + valGap)),
                            baseY, completeDetailText, false);
                }
                fx += cellW;
            }
        }
    }

    private void drawComplete(Canvas canvas) {
        float pad = completePad(), right = getWidth() - pad, gap = completeGap();
        float radius = completeUnit * 0.95f;
        bgRect.set(0, 0, getWidth(), getHeight());
        completeBar.setStyle(Paint.Style.FILL);
        completeBar.setColor(scaleHudAlpha(CC_BG));
        canvas.drawRoundRect(bgRect, radius, radius, completeBar);
        if (hudAlpha > 0.01f) {
            completeBar.setStyle(Paint.Style.STROKE);
            completeBar.setStrokeWidth(Math.max(1f, completeUnit * 0.11f));
            completeBar.setColor(scaleHudAlpha(CC_BORDER));
            float inset = completeBar.getStrokeWidth() * 0.5f;
            bgRect.set(inset, inset, getWidth() - inset, getHeight() - inset);
            canvas.drawRoundRect(bgRect, radius, radius, completeBar);
            completeBar.setStyle(Paint.Style.FILL);
        }

        if (completeHorizontal) { drawCompleteHorizontal(canvas, pad, right); return; }

        float y = pad;
        float innerW = right - pad;
        boolean first = true;

        // Header: GPU name + renderer with dynamic split (never clips "freedreno").
        if (completeVerticalHeaderVisible()) {
            float hh = completeUnit * 2.1f;
            boolean showGpu = completeEnabled(12);
            boolean showRend = completeEnabled(13);
            float baseY = y + hh * 0.50f - (completeDetailLabel.ascent() + completeDetailLabel.descent()) * 0.5f;
            if (showGpu && showRend) {
                float wGpu = completeDetailLabel.measureText(completeGpuName);
                float wRend = completeDetailLabel.measureText(strRend);
                float availText = Math.max(4f, innerW - gap * 1.4f);
                float gpuShare = (wGpu + wRend) > 0f ? wGpu / (wGpu + wRend) : 0.55f;
                // Keep enough room for short renderer names like "freedreno" or "Vulkan".
                float rendW = Math.min(availText * 0.52f, Math.max(Math.min(wRend, availText * 0.48f), availText * (1f - gpuShare)));
                float gpuW = Math.max(1f, availText - rendW);
                float splitX = pad + gpuW + gap * 0.7f;
                completeDetailLabel.setColor(CC_GPU_NAME);
                drawFittedText(canvas, completeGpuName, pad, gpuW, baseY, completeDetailLabel, false);
                completeSplit(canvas, splitX, y, hh);
                completeDetailLabel.setColor(CC_REND);
                drawFittedText(canvas, strRend, splitX + gap * 0.7f, Math.max(1f, right - (splitX + gap * 0.7f)), baseY, completeDetailLabel, true);
            } else if (showGpu) {
                completeDetailLabel.setColor(CC_GPU_NAME);
                drawFittedText(canvas, completeGpuName, pad, innerW, baseY, completeDetailLabel, false);
            } else {
                completeDetailLabel.setColor(CC_REND);
                drawFittedText(canvas, strRend, pad, innerW, baseY, completeDetailLabel, false);
            }
            y += hh;
            completeRule(canvas, pad, right, y);
            first = false;
        }

        // Hero FPS + AVG row.
        if (completeVerticalFpsRowVisible()) {
            if (!first) y += gap * 0.5f;
            float fh = completeUnit * 3.05f;
            boolean fps = completeFpsVisible();
            boolean avg = completeEnabled(2);
            if (fps && avg) {
                float split = pad + innerW * (frameGenerationActive ? 0.62f : 0.50f);
                completeFps(canvas, pad, split - gap * 0.55f, y, fh);
                completeSplit(canvas, split, y, fh);
                float baseY = y + fh * 0.52f - (completeDetailLabel.ascent() + completeDetailLabel.descent()) * 0.5f;
                completeDetailCell(canvas, "AVG", completeAverage, CC_PACING, split + gap * 0.65f, right, baseY, true);
            } else if (fps) {
                completeFps(canvas, pad, right, y, fh);
            } else {
                float baseY = y + fh * 0.52f - (completeDetailLabel.ascent() + completeDetailLabel.descent()) * 0.5f;
                completeDetailCell(canvas, "AVG", completeAverage, CC_PACING, pad, right, baseY, true);
            }
            y += fh;
            first = false;
        }

        // Frametime sparkline graph.
        if (completeVerticalGraphVisible()) {
            if (!first) y += gap * 0.45f;
            float gh = completeUnit * (completeLayout == 2 ? 2.55f : 2.75f);
            completeHistory(canvas, pad, right, y, gh);
            y += gh;
            first = false;
        }

        // P99 / JIT pacing strip.
        if (completeVerticalPacingVisible()) {
            if (!first) y += gap * 0.45f;
            float ph = completeUnit * 2.15f;
            drawCompleteSubBox(canvas, pad, y, right, y + ph);
            float baseY = y + ph * 0.52f - (completeDetailLabel.ascent() + completeDetailLabel.descent()) * 0.5f;
            boolean hasP99 = completeEnabled(3);
            boolean hasJit = completeEnabled(4);
            if (hasP99 && hasJit) {
                float split = pad + innerW * 0.5f;
                completeDetailCell(canvas, "P99", completeP99, CC_PACING_ALT, pad + gap * 0.6f, split - gap * 0.5f, baseY, true);
                completeSplit(canvas, split, y, ph);
                completeDetailCell(canvas, "JIT", completeJitter, CC_PACING_ALT, split + gap * 0.5f, right - gap * 0.6f, baseY, true);
            } else if (hasP99) {
                completeDetailCell(canvas, "P99", completeP99, CC_PACING_ALT, pad + gap * 0.6f, right - gap * 0.6f, baseY, true);
            } else {
                completeDetailCell(canvas, "JIT", completeJitter, CC_PACING_ALT, pad + gap * 0.6f, right - gap * 0.6f, baseY, true);
            }
            y += ph;
            first = false;
        }

        // Utilization rows (GPU, CPU, RAM) with thin rounded pill bars.
        int loadDrawn = 0;
        for (int i = 0; i < completeRowsCount; i++) {
            int kind = completeKinds[i];
            if (kind > 8) continue;
            if (!first && loadDrawn == 0) y += gap * 0.45f;
            boolean bar = completeEnabled(kind);
            float rowH = completeUnit * (bar ? 2.65f : 2.0f);
            int accent = completeAccentColor(kind);
            float textY = y + completeUnit * (bar ? 1.55f : 1.38f);
            completeCell(canvas, completeRows[i], completeValues[i], accent, pad, right, textY, true);
            if (bar) {
                float barY = y + rowH - completeUnit * 0.52f;
                float barH = Math.max(1.5f, completeUnit * 0.16f);
                float barR = barH * 0.5f;
                if (hudAlpha > 0.01f) {
                    completeBar.setColor(scaleHudAlpha(0x22FFFFFF));
                    canvas.drawRoundRect(pad, barY, right, barY + barH, barR, barR, completeBar);
                }
                if (completePercent[i] >= 0) {
                    float fillW = innerW * Math.min(100, completePercent[i]) / 100f;
                    if (fillW > 0.5f) {
                        completeBar.setColor(accent);
                        canvas.drawRoundRect(pad, barY, pad + fillW, barY + barH, barR, barR, completeBar);
                    }
                }
            }
            y += rowH;
            loadDrawn++;
            first = false;
        }

        // Compact 2-column footer grid for PWR / CPU °C / BAT / LVL (never clipped).
        int footerCount = completeFooterCount();
        if (footerCount > 0) {
            if (!first) y += gap * 0.5f;
            int footerRows = (footerCount + 1) / 2;
            float cellH = completeUnit * 1.95f;
            float gridH = footerRows * cellH + completeUnit * 0.35f;
            drawCompleteSubBox(canvas, pad, y, right, y + gridH);
            float innerTop = y + completeUnit * 0.175f;
            float colW = innerW * 0.5f;
            int idx = 0;
            for (int i = 0; i < completeRowsCount; i++) {
                int kind = completeKinds[i];
                if (kind <= 8) continue;
                int row = idx / 2;
                int col = idx % 2;
                float cLeft = pad + col * colW + gap * 0.55f;
                float cRight = (col == 1 || idx == footerCount - 1 && col == 0)
                        ? (right - gap * 0.55f)
                        : (pad + colW - gap * 0.45f);
                float cTop = innerTop + row * cellH;
                float midY = cTop + cellH * 0.50f;
                float baseY = midY - (completeDetailLabel.ascent() + completeDetailLabel.descent()) * 0.5f;
                if (col == 1) completeSplit(canvas, pad + colW, cTop, cellH);
                int accent = completeAccentColor(kind);
                float dotR = Math.max(1.6f, completeUnit * 0.18f);
                completeBar.setColor(accent);
                canvas.drawCircle(cLeft + dotR, midY, dotR, completeBar);
                String label = (kind == 10 && footerCount > 1) ? "CPU°" : completeRows[i];
                completeDetailCell(canvas, label, completeValues[i], accent, cLeft + dotR * 2f + gap * 0.38f, cRight, baseY, true);
                idx++;
            }
        }
    }
}

package com.winlator.cmod;

import static com.winlator.cmod.core.AppUtils.showToast;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.graphics.Rect;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.Rational;
import android.util.TypedValue;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.KeyEvent;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.preference.PreferenceManager;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.contentdialog.ContentDialog;
import com.winlator.cmod.contentdialog.DXVKConfigDialog;
import com.winlator.cmod.contentdialog.DebugDialog;
import com.winlator.cmod.contentdialog.GraphicsDriverConfigDialog;
import com.winlator.cmod.contentdialog.WineD3DConfigDialog;
import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.contents.AdrenotoolsManager;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.CursorTintStore;
import com.winlator.cmod.core.DefaultVersion;
import com.winlator.cmod.core.AudioOutputSettings;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.GameSaveManager;
import com.winlator.cmod.core.GPUInformation;
import com.winlator.cmod.core.KeyValueSet;
import com.winlator.cmod.core.OnExtractFileListener;
import com.winlator.cmod.core.PreloaderDialog;
import com.winlator.cmod.core.ProcessHelper;
import com.winlator.cmod.core.StringUtils;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.core.WineInfo;
import com.winlator.cmod.core.WineRegistryEditor;
import com.winlator.cmod.core.WineRequestHandler;
import com.winlator.cmod.core.WineStartMenuCreator;
import com.winlator.cmod.core.WineThemeManager;
import com.winlator.cmod.core.WineUtils;
import com.winlator.cmod.core.WinlatorLogcatLogger;
import com.winlator.cmod.inputcontrols.ControlsProfile;
import com.winlator.cmod.inputcontrols.ExternalController;
import com.winlator.cmod.inputcontrols.InputControlsManager;
import com.winlator.cmod.lsfg.LosslessScaling;
import com.winlator.cmod.math.Mathf;
import com.winlator.cmod.math.XForm;
import com.winlator.cmod.midi.MidiHandler;
import com.winlator.cmod.midi.MidiManager;
import com.winlator.cmod.widget.FrameRating;
import com.winlator.cmod.widget.SeekBar;
import com.winlator.cmod.widget.WinlatorHUD;
import com.winlator.cmod.widget.InputControlsView;
import com.winlator.cmod.widget.LogView;
import com.winlator.cmod.widget.MagnifierView;
import com.winlator.cmod.widget.TouchpadView;
import com.winlator.cmod.widget.XServerRendererView;
import com.winlator.cmod.widget.XServerView;
import com.winlator.cmod.widget.VulkanXServerView;
import com.winlator.cmod.widget.VulkanRendererControls;
import com.winlator.cmod.winhandler.MouseEventFlags;
import com.winlator.cmod.winhandler.TaskManagerSidebar;
import com.winlator.cmod.winhandler.WinHandler;
import com.winlator.cmod.xconnector.UnixSocketConfig;
import com.winlator.cmod.xenvironment.ImageFs;
import com.winlator.cmod.xenvironment.XEnvironment;
import com.winlator.cmod.xenvironment.components.ALSAComponent;
import com.winlator.cmod.xenvironment.components.GuestProgramLauncherComponent;
import com.winlator.cmod.xenvironment.components.PulseAudioComponent;
import com.winlator.cmod.xenvironment.components.SysVSharedMemoryComponent;
import com.winlator.cmod.xenvironment.components.XServerComponent;
import com.winlator.cmod.xserver.Atom;
import com.winlator.cmod.xserver.Drawable;
import com.winlator.cmod.xserver.Pointer;
import com.winlator.cmod.xserver.Property;
import com.winlator.cmod.xserver.ScreenInfo;
import com.winlator.cmod.xserver.Window;
import com.winlator.cmod.xserver.WindowManager;
import com.winlator.cmod.xserver.XServer;
import com.winlator.cmod.xserver.extensions.RandrExtension;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import cn.sherlock.com.sun.media.sound.SF2Soundbank;

public class XServerDisplayActivity extends AppCompatActivity {

    private static final boolean DISABLE_TOUCHSCREEN_AUTO_HIDE = true;
    private static final HashMap<String, Boolean> WINE_XRANDR_SUPPORT_CACHE = new HashMap<>();
    private final AtomicBoolean exiting = new AtomicBoolean(false);
    private final Object startupLock = new Object();
    private boolean launchCancelled;

    public static String NOTIFICATION_CHANNEL_ID = "Winlator";
    public static int NOTIFICATION_ID = -1;
    private XServerRendererView xServerView;
    private InputControlsView inputControlsView;
    private TouchpadView touchpadView;
    private XEnvironment environment;
    private DrawerLayout drawerLayout;
    private ContainerManager containerManager;
    protected Container container;
    private XServer xServer;
    private InputControlsManager inputControlsManager;
    private ImageFs imageFs;
    private FrameRating classicHud = null;
    private WinlatorHUD modernHud = null;
    private boolean graphicsControlsReady;
    private Runnable editInputControlsCallback;
    private Shortcut shortcut;
    private String graphicsDriver = Container.DEFAULT_GRAPHICS_DRIVER;
    private HashMap<String, String> graphicsDriverConfig;
    private String audioDriver = Container.DEFAULT_AUDIO_DRIVER;
    private String emulator = Container.DEFAULT_EMULATOR;
    private String dxwrapper = Container.DEFAULT_DXWRAPPER;
    private KeyValueSet dxwrapperConfig;
    private String startupSelection;
    private WineInfo wineInfo;
    private final EnvVars envVars = new EnvVars();
    private boolean firstTimeBoot = false;
    private SharedPreferences preferences;
    private OnExtractFileListener onExtractFileListener;
    private WinHandler winHandler;
    private TaskManagerSidebar taskManagerSidebar;
    private com.winlator.cmod.ui.ModernSidebarController modernSidebar;
    private WineRequestHandler wineRequestHandler;
    private float globalCursorSpeed = 1.0f;
    private float refreshRate = 60.0f;
    private MagnifierView magnifierView;
    private boolean softStretchEnabled = false;
    private volatile com.winlator.cmod.core.RuntimeBackendProbe.FexMode runtimeFexMode = com.winlator.cmod.core.RuntimeBackendProbe.FexMode.NA;
    private volatile boolean runtimeStatusProbeRunning;
    private volatile boolean runtimeStatusProbeStopped;
    private Thread runtimeStatusProbeThread;
    private DebugDialog debugDialog;
    private WinlatorLogcatLogger winlatorLogcatLogger;
    private String rendererLogPath;
    private KeyValueSet displayxConfig;
    public boolean performanceMode;
    public boolean presentRR;
    public boolean precisePresentation;
    public int textureFilter;
    private short taskAffinityMask = 0;
    private short taskAffinityMaskWoW64 = 0;
    private String wineCpuTopologyValue = "";
    private volatile int frameRatingWindowId = -1;
    private long lastHudFrameNs;
    private long lastHudPresentNs;
    private int hudMarkerAtom = -1, hudEngineAtom = -1, hudGpuAtom = -1;

    private volatile int activeRendererWindowId = -1;
    private volatile String lastRendererName = null;
    private boolean cursorLock;
    private final float[] xform = XForm.getInstance();
    private ContentsManager contentsManager;
    private boolean navigationFocused = false;
    private MidiHandler midiHandler;
    private String midiSoundFont = "";
    private String lc_all = "";
    private String vkbasaltConfig = "";
    private File vulkanPacerStateFile = null;
    private com.winlator.cmod.core.GamePerformanceBooster performanceBooster = null;
    private final java.util.concurrent.atomic.AtomicLong javaFrameCounter = new java.util.concurrent.atomic.AtomicLong(0L);
    private volatile int activeGameWindowPid = -1;
    PreloaderDialog preloaderDialog = null;
    private Runnable configChangedCallback = null;
    private android.os.LocaleList sidebarLocales;
    private boolean isPaused = false;
    private boolean isRelativeMouseMovement = false;
    private boolean isMouseDisabled = false;
    private boolean isCursorHidden = false;
    private boolean simulateTouchScreen = false;

    private SensorManager sensorManager;

    private long startTime;
    private SharedPreferences playtimePrefs;
    private String shortcutName;
    private Handler handler;
    private volatile boolean ownsSteamSessionPause;
    public void markSteamSessionPaused() { ownsSteamSessionPause = true; }
    private Runnable savePlaytimeRunnable;
    private static final long SAVE_INTERVAL_MS = 60000;

    private Handler timeoutHandler = new Handler(Looper.getMainLooper());
    private Runnable hideControlsRunnable;

    private boolean isDarkMode;

    private String screenEffectProfile;

    private GuestProgramLauncherComponent guestProgramLauncherComponent;
    private EnvVars overrideEnvVars;

    private void createNotifcationChannel() {
        String name = "Winlator";
        String description = com.winlator.cmod.ui.UiStrings.get(com.winlator.cmod.R.string.ui_winlator_xserver_messages);
        int importance = NotificationManager.IMPORTANCE_HIGH;
        NotificationChannel channel = new NotificationChannel(NOTIFICATION_CHANNEL_ID, name, importance);
        channel.setDescription(description);
        NotificationManager notificationManager = getSystemService(NotificationManager.class);
        notificationManager.createNotificationChannel(channel);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (sidebarLocales != null && !sidebarLocales.equals(newConfig.getLocales())) {
            sidebarLocales = newConfig.getLocales();
            com.winlator.cmod.ui.UiStrings.invalidate();
            com.winlator.cmod.ui.SidebarLocalization.refresh(findViewById(R.id.IngameSidebarRoot));
            bindCompleteHudOptions(getHudMode());
            if (modernSidebar != null) modernSidebar.onLocaleChanged();
        }
        if (configChangedCallback != null) {
            configChangedCallback.run();
            configChangedCallback = null;
        }
    }

    private void advertisePanelRefreshRates() {
        RandrExtension randr = xServer.getExtension(RandrExtension.MAJOR_OPCODE);
        if (randr == null) return;

        android.view.Display display = getWindowManager().getDefaultDisplay();
        android.view.Display.Mode[] modes = display.getSupportedModes();
        if (modes == null || modes.length == 0) return;

        java.util.TreeSet<Short> distinct =
                new java.util.TreeSet<>(java.util.Collections.reverseOrder());
        for (android.view.Display.Mode mode : modes) {
            short hz = (short)Math.round(mode.getRefreshRate());
            if (hz > 0) distinct.add(hz);
        }
        if (distinct.isEmpty()) return;

        short[] rates = new short[distinct.size()];
        int index = 0;
        for (short hz : distinct) rates[index++] = hz;

        short activeRate = (short)Math.round(display.getRefreshRate());
        randr.setRefreshRates(rates, activeRate);
        Log.d("XServerDisplayActivity", "RandR advertising refresh rates "
                + java.util.Arrays.toString(rates) + ", active=" + activeRate);
    }

    private float pickHighestRefreshRate() {
        android.view.Display display = getWindowManager().getDefaultDisplay();
        android.view.Display.Mode[] modes = display.getSupportedModes();

        float maxRefresh = 0f;

        for (android.view.Display.Mode mode : modes) {
            if (mode.getRefreshRate() > maxRefresh)
                maxRefresh = mode.getRefreshRate();
        }

        Log.d("XServerDisplayActivity", "Picking refresh rate " + maxRefresh);

        return maxRefresh;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppUtils.hideSystemUI(this);
        AppUtils.keepScreenOn(this);

        setContentView(R.layout.xserver_display_activity);
        sidebarLocales = getResources().getConfiguration().getLocales();

        preloaderDialog = new PreloaderDialog(this);
        preferences = PreferenceManager.getDefaultSharedPreferences(this);

        if (preferences.getBoolean("high_refresh_rate_mode", false)) {
            android.view.WindowManager.LayoutParams params = getWindow().getAttributes();
            params.preferredRefreshRate = pickHighestRefreshRate();
            refreshRate = params.preferredRefreshRate;
            getWindow().setAttributes(params);
        } else {
            android.view.Display display = getWindowManager().getDefaultDisplay();
            refreshRate = display.getRefreshRate();
        }

        cursorLock = preferences.getBoolean("cursor_lock", true);

        isDarkMode = preferences.getBoolean("dark_mode", false);

        boolean isOpenWithAndroidBrowser = preferences.getBoolean("open_with_android_browser", false);
        boolean isShareAndroidClipboard = preferences.getBoolean("share_android_clipboard", false);

        boolean xinputDisabledFromShortcut = false;

        startTime = System.currentTimeMillis();

        handler = new Handler(Looper.getMainLooper());
        savePlaytimeRunnable = new Runnable() {
            @Override
            public void run() {
                savePlaytimeData();
                handler.postDelayed(this, SAVE_INTERVAL_MS);
            }
        };
        // onResume owns the single playtime schedule.

        hideControlsRunnable = () -> {
            if (DISABLE_TOUCHSCREEN_AUTO_HIDE) {
                return;
            }

            if (preferences.getBoolean("touchscreen_timeout_enabled", false)
                    && inputControlsView != null
                    && inputControlsView.getProfile() != null) {
                inputControlsView.setVisibility(View.GONE);
                Log.d("XServerDisplayActivity", "Touchscreen controls hidden after timeout.");
            }
        };

        contentsManager = new ContentsManager(this);
        contentsManager.syncContents();

        drawerLayout = findViewById(R.id.DrawerLayout);
        drawerLayout.setOnApplyWindowInsetsListener(
                (view, windowInsets) -> windowInsets.replaceSystemWindowInsets(0, 0, 0, 0));
        drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
        drawerLayout.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
            @Override
            public void onDrawerSlide(View drawerView, float slideOffset) {
                if (slideOffset > 0f) {
                    releasePointerForSidebar();
                    if (modernSidebar != null) modernSidebar.prepareOpening();
                }
            }

            @Override
            public void onDrawerOpened(View drawerView) {
                releasePointerForSidebar();
                bindCompleteHudOptions(getHudMode());
                if (modernSidebar != null) modernSidebar.onOpened(isPaused);
                else openSidebarPanel(activeSidebarItemId, activeSidebarPanelId);
            }

            @Override
            public void onDrawerClosed(View drawerView) {
                if (modernSidebar != null) modernSidebar.onClosed();
                hideAllSidebarPanels();
                restorePointerAfterSidebar();
            }
        });

        boolean enableLogs = preferences.getBoolean("enable_wine_debug", false)
                || preferences.getBoolean("enable_box64_logs", false);
        boolean enableWinlatorLogs = preferences.getBoolean("enable_winlator_logs", false);

        wireSidebarListeners(enableLogs);
        modernSidebar = com.winlator.cmod.ui.ModernSidebarHost.attach(this);

        imageFs = ImageFs.find(this);

        File devInputDir = new File(imageFs.getRootDir(), "dev/input");
        if (devInputDir.exists() || devInputDir.mkdirs()) {
            for (int i = 0; i < 4; i++) {
                File eventFile = new File(devInputDir, "event" + i);
                if (eventFile.exists())
                    eventFile.delete();
            }
        }

        winHandler = new WinHandler(this);
        wineRequestHandler = new WineRequestHandler(this);
        winHandler.setFakeInputPath(devInputDir.getAbsolutePath());

        String screenSize = Container.DEFAULT_SCREEN_SIZE;
        containerManager = new ContainerManager(this);
        container = containerManager.getContainerById(getIntent().getIntExtra("container_id", 0));

        String shortcutPath = getIntent().getStringExtra("shortcut_path");
        Log.d("XServerDisplayActivity", "Shortcut Path: " + shortcutPath);

        int containerId = getIntent().getIntExtra("container_id", 0);
        Log.d("XServerDisplayActivity", "Container ID from Intent: " + containerId);
        if (containerId == 0) {
            Log.d("XServerDisplayActivity", "Container ID is 0, attempting to parse from .desktop file");

        }

        if (containerId == 0 && shortcutPath != null && !shortcutPath.isEmpty()) {
            File shortcutFile = new File(shortcutPath);
            containerId = parseContainerIdFromDesktopFile(shortcutFile);
            Log.d("XServerDisplayActivity", "Parsed Container ID from .desktop file: " + containerId);
        }

        playtimePrefs = getSharedPreferences("playtime_stats", MODE_PRIVATE);
        shortcutName = getIntent().getStringExtra("shortcut_name");

        if (shortcutPath != null && !shortcutPath.isEmpty()) {
            if (shortcutName == null || shortcutName.isEmpty()) {
                shortcutName = parseShortcutNameFromDesktopFile(new File(shortcutPath));
                Log.d("XServerDisplayActivity", "Parsed Shortcut Name from .desktop file: " + shortcutName);
            }
        } else {
            Log.d("XServerDisplayActivity", "No shortcut path provided, skipping shortcut parsing.");
        }

        incrementPlayCount();

        Log.d("XServerDisplayActivity", "Final Container ID: " + containerId);

        container = containerManager.getContainerById(containerId);

        if (container == null) {
            Log.e("XServerDisplayActivity", "Failed to retrieve container with ID: " + containerId);
            finish();
            return;
        }

        if (!com.winlator.cmod.core.ContainerSessionGate.start(container.id)) {
            android.widget.Toast.makeText(this, "This container is busy applying components.", android.widget.Toast.LENGTH_LONG).show();
            finish(); return;
        }
        ownsPrefixLease = true;
        com.winlator.cmod.stores.StoreSessions.pauseForGame();
        containerManager.activateContainer(container);

        if (shortcutPath != null && !shortcutPath.isEmpty()) {
            shortcut = new Shortcut(container, new File(shortcutPath));
            if (!com.winlator.cmod.steam.SteamLaunch.canLaunch(this, shortcut)) {
                android.widget.Toast.makeText(this, "Configure the Steam game first, then enable Steam and sign in if required.", android.widget.Toast.LENGTH_LONG).show();
                finish(); return;
            }
        }

        if (shortcut == null) Shortcut.preserveContainerGameSettings(container);

        taskAffinityMask = (short) ProcessHelper.getAffinityMask(container.getCPUList(true));
        taskAffinityMaskWoW64 = (short) ProcessHelper.getAffinityMask(container.getCPUListWoW64(true));

        String affinityCpuList = container.getCPUList(true);

        if (shortcut != null) {
            affinityCpuList = shortcut.getExtra("cpuList", container.getCPUList(true));
            taskAffinityMask = (short) ProcessHelper.getAffinityMask(affinityCpuList);
            taskAffinityMaskWoW64 = taskAffinityMask;
        }

        boolean syncCpuTopology = shortcut != null
                ? shortcut.getExtra("syncCpuTopology", container.isSyncCpuTopology() ? "1" : "").equals("1")
                : container.isSyncCpuTopology();

        wineCpuTopologyValue = "";
        if (syncCpuTopology && affinityCpuList != null && !affinityCpuList.isEmpty()) {
            int coreCount = affinityCpuList.split(",").length;
            wineCpuTopologyValue = coreCount + ":" + affinityCpuList;
        }

        String wmClass = shortcut != null ? shortcut.getExtra("wmClass", "") : "";
        Log.d("XServerDisplayActivity", "Startup wmClass: " + wmClass);

        firstTimeBoot = container.getExtra("imgVersion").isEmpty();

        String wineVersion = container.getWineVersion();
        wineInfo = WineInfo.fromIdentifier(this, contentsManager, wineVersion);

        imageFs.setWinePath(wineInfo.path);

        ProcessHelper.removeAllDebugCallbacks();
        if (enableLogs || enableWinlatorLogs) LogView.setFilename(getExecutable());
        if (enableLogs) {
            ProcessHelper.addDebugCallback(debugDialog = new DebugDialog(this));
        }
        if (enableWinlatorLogs) {
            winlatorLogcatLogger = WinlatorLogcatLogger.startGameSession(this);
            ProcessHelper.addDebugCallback(winlatorLogcatLogger);
        }

        graphicsDriver = container.getGraphicsDriver();
        String graphicsDriverConfig = container.getGraphicsDriverConfig();
        audioDriver = Container.normalizeAudioDriver(container.getAudioDriver());
        emulator = container.getEmulator();
        midiSoundFont = container.getMIDISoundFont();
        dxwrapper = container.getDXWrapper();
        String dxwrapperConfig = container.getDXWrapperConfig();
        screenSize = container.getScreenSize();
        winHandler.setInputType((byte) container.getInputType());
        lc_all = container.getLC_ALL();

        Intent intent = getIntent();
        Log.d("XServerDisplayActivity", "Intent Extras: " + intent.getExtras());

        if (shortcut != null) {
            shortcut.putExtra("lastRunAt", String.valueOf(System.currentTimeMillis()));
            shortcut.saveData();

            graphicsDriver = shortcut.getExtra("graphicsDriver", container.getGraphicsDriver());
            graphicsDriverConfig = shortcut.getExtra("graphicsDriverConfig", container.getGraphicsDriverConfig());
            audioDriver = shortcut.getAudioDriver();
            emulator = shortcut.getExtra("emulator", container.getEmulator());
            dxwrapper = shortcut.getExtra("dxwrapper", container.getDXWrapper());
            dxwrapperConfig = shortcut.getExtra("dxwrapperConfig", container.getDXWrapperConfig());
            screenSize = shortcut.getExtra("screenSize", container.getScreenSize());
            lc_all = shortcut.getExtra("lc_all", container.getLC_ALL());
            midiSoundFont = shortcut.getExtra("midiSoundFont", container.getMIDISoundFont());
            String inputType = shortcut.getExtra("inputType");
            if (!inputType.isEmpty())
                winHandler.setInputType(Byte.parseByte(inputType));
            String xinputDisabledString = shortcut.getExtra("disableXinput", "false");
            xinputDisabledFromShortcut = parseBoolean(xinputDisabledString);

            winHandler.setXInputDisabled(xinputDisabledFromShortcut);
            String sharpnessEffect = shortcut.getExtra("sharpnessEffect", "None");
            if (!sharpnessEffect.equals("None")) {
                double sharpnessLevel = Double.parseDouble(shortcut.getExtra("sharpnessLevel", "100"));
                double sharpnessDenoise = Double.parseDouble(shortcut.getExtra("sharpnessDenoise", "100"));
                vkbasaltConfig = "effects=" + sharpnessEffect.toLowerCase() + ";" + "casSharpness="
                        + sharpnessLevel / 100 + ";" + "dlsSharpness=" + sharpnessLevel / 100 + ";" + "dlsDenoise="
                        + sharpnessDenoise / 100 + ";" + "enableOnLaunch=True";
            }
            Log.d("XServerDisplayActivity", "XInput Disabled from Shortcut: " + xinputDisabledFromShortcut);

            simulateTouchScreen = shortcut.getExtra("simTouchScreen").equals("1");
            isCursorHidden = shortcut.getExtra("hideCursor").equals("1");
            isRelativeMouseMovement = shortcut.getExtra("enableRelativeMouse").equals("1");
            isMouseDisabled = shortcut.getExtra("disableMouse").equals("1");
        }

        this.graphicsDriverConfig = GraphicsDriverConfigDialog.parseGraphicsDriverConfig(graphicsDriverConfig);
        this.dxwrapperConfig = DXVKConfigDialog.parseConfig(dxwrapperConfig);

        if (!wineInfo.isWin64()) {
            onExtractFileListener = (file, size) -> {
                String path = file.getPath();
                if (path.contains("system32/"))
                    return null;
                return new File(path.replace("syswow64/", "system32/"));
            };
        }

        boolean removeLoadingBarWhenBootingGames = PreferenceManager.getDefaultSharedPreferences(this)
                .getBoolean("remove_loading_bar_when_booting_games", false);
        preloaderDialog.setLaunchCancel(() -> {
            if (exiting.get()) return;
            launchCancelled = true;
            preloaderDialog.close();
            exit();
        });
        preloaderDialog.setLaunchSummary(buildCompactLaunchSummary());
        preloaderDialog.updateLaunchStage(getString(R.string.starting_up), 15);
        if (!removeLoadingBarWhenBootingGames) preloaderDialog.show(R.string.starting_up);

        inputControlsManager = new InputControlsManager(this);
        boolean useDisplayX = isDisplayXEnabled();
        performanceMode = shortcut != null
                ? shortcut.getDisplayXPerformanceMode() : container.getDisplayXPerformanceMode();
        presentRR = shortcut != null
                ? shortcut.getDisplayXPresentAtRefreshRate() : container.getDisplayXPresentAtRefreshRate();
        precisePresentation = false; // Choreographer frame timelines are selected automatically.
        textureFilter = shortcut != null
                ? shortcut.getRendererFilterMode() : container.getRendererFilterMode();
        if (textureFilter != 1) textureFilter = 0;
        displayxConfig = new KeyValueSet();
        displayxConfig.put("backend", (shortcut != null
                ? shortcut.getTrueDisplayX() : container.getTrueDisplayX()) ? "displayx" : "x11");
        displayxConfig.put("dynamicRange", shortcut != null ? shortcut.getDisplayXDynamicRange() : container.getDisplayXDynamicRange());
        displayxConfig.put("performanceMode", performanceMode ? "1" : "0");
        displayxConfig.put("surfaceFormat", getSelectedSurfaceFormat());
        displayxConfig.put("presentRR", presentRR ? "1" : "0");
        displayxConfig.put("presentMode", shortcut != null
                ? shortcut.getDisplayXPresentMode() : container.getDisplayXPresentMode());
        displayxConfig.put("precisePresentation", precisePresentation ? "1" : "0");
        xServer = isNativeX11Enabled()
                ? new com.winlator.cmod.widget.NativeX11InputProxy(new ScreenInfo(screenSize), displayxConfig)
                : new XServer(new ScreenInfo(screenSize), useDisplayX ? "displayx" : "egl", displayxConfig);
        if (isNativeX11Enabled() && useDisplayX) xServer.setDisplayDriver("displayx");
        xServer.setWinHandler(winHandler);
        int[] cursorColors = CursorTintStore.get(container);
        boolean defaultCursorColors = cursorColors[0] == CursorTintStore.DEFAULT_INSIDE && cursorColors[1] == CursorTintStore.DEFAULT_OUTLINE;
        xServer.cursorManager.setCursorColors(defaultCursorColors ? -1 : cursorColors[0], defaultCursorColors ? -1 : cursorColors[1]);
        xServer.setRelativeMouseMovement(isRelativeMouseMovement);
        advertisePanelRefreshRates();

        boolean[] winStarted = { false };

        xServer.windowManager.addOnWindowModificationListener(new WindowManager.OnWindowModificationListener() {
            @Override
            public void onUpdateWindowContent(Window window) {
                if (!winStarted[0] && window.isApplicationWindow()) {
                    applyCursorVisibility();
                    preloaderDialog.closeOnUiThread();
                    winStarted[0] = true;
                }

                selectHudFrame(window, false);
            }

            @Override
            public void onPresentWindow(Window window) {
                selectHudFrame(window, true);
            }

            @Override
            public void onMapWindow(Window window) {
                assignTaskAffinity(window);
            }

            @Override
            public void onModifyWindowProperty(Window window, Property property) {
                changeFrameRatingVisibility(window, property);
            }

            @Override
            public void onDestroyWindow(Window window) {
                changeFrameRatingVisibility(window, null);
            }
        });

        if (!midiSoundFont.equals("")) {
            try {
                final InputStream in;
                if (midiSoundFont.equals(MidiManager.DEFAULT_SF2_FILE)) {
                    in = getAssets().open(MidiManager.SF2_ASSETS_DIR + "/" + midiSoundFont);
                } else {
                    in = null;
                }
                MidiManager.OnMidiLoadedCallback callback = new MidiManager.OnMidiLoadedCallback() {
                    @Override
                    public void onSuccess(SF2Soundbank soundbank) {
                        midiHandler = new MidiHandler();
                        midiHandler.setSoundBank(soundbank);
                        midiHandler.start();
                    }

                    @Override
                    public void onFailed(Exception e) {
                        if (in != null) {
                            try {
                                in.close();
                            } catch (Exception e2) {
                            }
                        }
                    }
                };
                if (midiSoundFont.equals(MidiManager.DEFAULT_SF2_FILE)) {
                    MidiManager.load(in, callback);
                } else {
                    MidiManager.load(new File(MidiManager.getSoundFontDir(this), midiSoundFont), callback);
                }
            } catch (Exception e) {
            }
        }

        String controlsProfile = shortcut != null ? shortcut.getExtra("controlsProfile", "") : "";

        createNotifcationChannel();

        Intent notificationIntent = new Intent(this, XServerDisplayActivity.class);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, notificationIntent,
                PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_ab_gear_0011)
                .setContentTitle("Winlator")
                .setContentText("Winlator is running, do not kill or swipe this notification")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pendingIntent)
                .setAutoCancel(false)
                .setOngoing(true)
                .addAction(R.drawable.icon_exit, "Exit", com.winlator.cmod.services.NotificationService.exitPendingIntent(this));

        NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, builder.build());

        Runnable runnable = () -> {
            if (exiting.get()) return;
            setupUI();
            setupSidebarInputControls();
            if (controlsProfile.isEmpty()) {

                simulateConfirmInputControlsDialog();
            }
            Executors.newSingleThreadExecutor().execute(() -> {
                synchronized (startupLock) {
                    if (exiting.get()) return;
                    setupWineSystemFiles();
                    try {
                        extractGraphicsDriverFiles();
                    } catch (IllegalStateException error) {
                        Log.e("OpenGLDriver", "Driver startup failed", error);
                        runOnUiThread(() -> {
                            android.widget.Toast.makeText(this, error.getMessage(), android.widget.Toast.LENGTH_LONG).show();
                            exit();
                        });
                        return;
                    }
                    applyStartupUserRegistry();
                    try {
                        setupXEnvironment();
                    } catch (PackageManager.NameNotFoundException e) {
                        throw new RuntimeException(e);
                    } catch (IllegalStateException e) {
                        Log.e("LudashiX11", "Display startup failed", e);
                        runOnUiThread(() -> {
                            android.widget.Toast.makeText(this, e.getMessage(), android.widget.Toast.LENGTH_LONG).show();
                            exit();
                        });
                    }
                }
            });
        };

        if (xServer.screenInfo.height > xServer.screenInfo.width) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            if (getResources().getConfiguration().orientation != android.content.res.Configuration.ORIENTATION_PORTRAIT) {
                configChangedCallback = runnable;
            } else {
                runnable.run();
            }
        } else
            runnable.run();
    }

    private int parseContainerIdFromDesktopFile(File desktopFile) {
        int containerId = 0;
        if (desktopFile.exists()) {
            try (BufferedReader reader = new BufferedReader(new FileReader(desktopFile))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("container_id:")) {
                        containerId = Integer.parseInt(line.split(":")[1].trim());
                        break;
                    }
                }
            } catch (IOException | NumberFormatException e) {
                Log.e("XServerDisplayActivity", "Error parsing container_id from .desktop file", e);
            }
        }
        return containerId;
    }

    private boolean parseBoolean(String value) {

        if ("true".equalsIgnoreCase(value) || "1".equals(value) || "yes".equalsIgnoreCase(value)) {
            return true;
        }

        return false;
    }

    private void handleCapturedPointer(MotionEvent event) {
        switch (event.getAction()) {
            case MotionEvent.ACTION_BUTTON_PRESS: {
                int button = event.getActionButton();
                if (button == MotionEvent.BUTTON_PRIMARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.LEFTDOWN, 0, 0, 0);
                    else xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
                } else if (button == MotionEvent.BUTTON_SECONDARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.RIGHTDOWN, 0, 0, 0);
                    else xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
                } else if (button == MotionEvent.BUTTON_TERTIARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.MIDDLEDOWN, 0, 0, 0);
                    else xServer.injectPointerButtonPress(Pointer.Button.BUTTON_MIDDLE);
                }
                break;
            }
            case MotionEvent.ACTION_BUTTON_RELEASE: {
                int button = event.getActionButton();
                if (button == MotionEvent.BUTTON_PRIMARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.LEFTUP, 0, 0, 0);
                    else xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
                } else if (button == MotionEvent.BUTTON_SECONDARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.RIGHTUP, 0, 0, 0);
                    else xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
                } else if (button == MotionEvent.BUTTON_TERTIARY) {
                    if (xServer.isRelativeMouseMovement()) winHandler.mouseEvent(MouseEventFlags.MIDDLEUP, 0, 0, 0);
                    else xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_MIDDLE);
                }
                break;
            }
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_HOVER_MOVE: {
                float[] p = XForm.transformPoint(xform, event.getX(), event.getY());
                int dx = (int) p[0];
                int dy = (int) p[1];
                if (xServer.isRelativeMouseMovement())
                    winHandler.mouseEvent(MouseEventFlags.MOVE, dx, dy, 0);
                else
                    xServer.injectPointerMoveDelta(dx, dy);
                break;
            }
            case MotionEvent.ACTION_SCROLL: {
                float scrollY = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                if (scrollY <= -1.0f) {
                    if (xServer.isRelativeMouseMovement()) {
                        winHandler.mouseEvent(MouseEventFlags.WHEEL, 0, 0, (int) scrollY * 270);
                    } else {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_DOWN);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_DOWN);
                    }
                } else if (scrollY >= 1.0f) {
                    if (xServer.isRelativeMouseMovement()) {
                        winHandler.mouseEvent(MouseEventFlags.WHEEL, 0, 0, (int) scrollY * 270);
                    } else {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_UP);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_UP);
                    }
                }
                break;
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == MainActivity.EDIT_INPUT_CONTROLS_REQUEST_CODE && resultCode == Activity.RESULT_OK) {
            if (editInputControlsCallback != null) {
                editInputControlsCallback.run();
                editInputControlsCallback = null;
            }
        }
    }

    static boolean shouldSuspendGuestOnPause(Shortcut shortcut) {
        return shortcut == null || shortcut.getExtra("steamAppId").isEmpty()
                || !"RealSteam".equals(shortcut.getExtra("steamLaunchMode", "RealSteam"));
    }

    @Override
    public void onResume() {
        super.onResume();

        if (!isInPictureInPictureMode()) {
            if (shouldSuspendGuestOnPause(shortcut)) {
                ProcessHelper.resumeAllWineProcesses();
                if (environment != null) environment.onResume();
            }
            if (xServerView != null) xServerView.onResume();
        }
        if (performanceBooster != null) performanceBooster.resume();
        startTime = System.currentTimeMillis();
        handler.removeCallbacks(savePlaytimeRunnable);
        handler.postDelayed(savePlaytimeRunnable, SAVE_INTERVAL_MS);
    }

    @Override
    public void onPause() {
        if (taskManagerSidebar != null) taskManagerSidebar.stop();
        if (performanceBooster != null) performanceBooster.pause();
        super.onPause();

        if (!isInPictureInPictureMode()) {
            boolean suspendGuest = shouldSuspendGuestOnPause(shortcut);
            if (environment != null) {
                if (xServerView != null) xServerView.onPause();
                // The Steam client needs to keep exchanging heartbeats while the app is backgrounded.
                if (suspendGuest) environment.onPause();
            }

            if (suspendGuest) ProcessHelper.pauseAllWineProcesses();
        }

        savePlaytimeData();
        handler.removeCallbacks(savePlaytimeRunnable);
    }

    private void enterPipMode() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        int w = xServer.screenInfo.width;
        int h = xServer.screenInfo.height;
        PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder()
                .setAspectRatio(new Rational(w, h));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && xServerView != null) {
            int[] loc = new int[2];
            xServerView.getLocationOnScreen(loc);
            Rect hint = new Rect(loc[0], loc[1],
                    loc[0] + xServerView.getWidth(), loc[1] + xServerView.getHeight());
            builder.setSourceRectHint(hint);
        }
        enterPictureInPictureMode(builder.build());
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode,
            Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        if (xServerView == null) return;
        xServerView.setPipMode(isInPictureInPictureMode);
        if (!isInPictureInPictureMode) {
            xServerView.post(() -> {
                if (xServerView == null) return;
                int w = xServerView.getWidth();
                int h = xServerView.getHeight();
                if (w > 0 && h > 0) xServerView.onSurfaceChanged(w, h);
            });
        }
    }

    private void savePlaytimeData() {
        long endTime = System.currentTimeMillis();
        long playtime = endTime - startTime;

        if (playtime < 0) {
            playtime = 0;
        }

        SharedPreferences.Editor editor = playtimePrefs.edit();
        String playtimeKey = shortcutName + "_playtime";

        long totalPlaytime = playtimePrefs.getLong(playtimeKey, 0) + playtime;
        editor.putLong(playtimeKey, totalPlaytime);
        editor.apply();

        startTime = System.currentTimeMillis();
    }

    private void incrementPlayCount() {
        SharedPreferences.Editor editor = playtimePrefs.edit();
        String playCountKey = shortcutName + "_play_count";
        int playCount = playtimePrefs.getInt(playCountKey, 0) + 1;
        editor.putInt(playCountKey, playCount);
        editor.apply();
    }

    public void exitSteamLaunchFailure() { exit(); }

    private void exit() {
        if (!exiting.compareAndSet(false, true)) return;
        saveSidebarGraphicsState();
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID);
        boolean removeLoadingBar = PreferenceManager.getDefaultSharedPreferences(this)
                .getBoolean("remove_loading_bar_when_booting_games", false);
        if (!removeLoadingBar) preloaderDialog.showOnUiThread(R.string.shutdown);

        savePlaytimeData();
        handler.removeCallbacks(savePlaytimeRunnable);

        if (launchCancelled || environment == null) {
            new Thread(() -> {
                synchronized (startupLock) { }
                runOnUiThread(this::finishExitAfterSteam);
            }, "CancelGameLaunch").start();
        } else if (shortcut != null && "RealSteam".equals(shortcut.getExtra("steamLaunchMode")) && !shortcut.getExtra("steamAppId").isEmpty()) {
            new Thread(() -> {
                com.winlator.cmod.steam.SteamCloud.awaitShutdown(this, shortcut);
                runOnUiThread(this::finishExitAfterSteam);
            }, "SteamCloudShutdown").start();
        } else finishExitAfterSteam();
    }

    private void finishExitAfterSteam() {
        if (midiHandler != null)
            midiHandler.stop();

        if (environment != null) {
            GuestProgramLauncherComponent launcher = environment.getComponent(GuestProgramLauncherComponent.class);
            if (launcher != null) launcher.stop();
            environment.stopEnvironmentComponents();
        }
        if (winHandler != null)
            winHandler.stop();
        if (wineRequestHandler != null)
            wineRequestHandler.stop();
        if (ownsPrefixLease) {
            com.winlator.cmod.core.ContainerSessionGate.stop(container.id);
            ownsPrefixLease = false;
        }

        new Thread(() -> {
            ProcessHelper.terminateAllWineProcesses();

            java.util.List<String> initialPids = ProcessHelper.listRunningWineProcesses();
            java.util.ArrayList<Integer> remaining = new java.util.ArrayList<>(initialPids.size());
            for (String pidStr : initialPids) {
                try {
                    remaining.add(Integer.parseInt(pidStr));
                } catch (NumberFormatException ignored) {}
            }

            long start = System.currentTimeMillis();
            while (!remaining.isEmpty()) {
                java.util.Iterator<Integer> it = remaining.iterator();
                while (it.hasNext()) {
                    int pid = it.next();
                    try {
                        android.system.Os.kill(pid, 0);
                    } catch (android.system.ErrnoException e) {
                        if (e.errno == android.system.OsConstants.ESRCH) {
                            it.remove();
                        }
                    }
                }
                if (remaining.isEmpty()) break;
                if (System.currentTimeMillis() - start >= 1500) {
                    for (int pid : remaining) {
                        ProcessHelper.killProcess(pid);
                    }
                    break;
                }
                try {
                    Thread.sleep(25);
                } catch (InterruptedException ignored) {
                    break;
                }
            }
            if (xServerView != null) xServerView.forceCleanup();
            if (shortcut != null && GameSaveManager.shouldAutoBackup(this, shortcut)) {
                GameSaveManager.BackupResult saveResult = GameSaveManager.backup(shortcut, true);
                if (saveResult.ok) {
                    Log.i("GameSaveManager", "Auto backup completed: " + saveResult.fileCount + " files");
                } else {
                    Log.w("GameSaveManager", "Auto backup skipped/failed: " + saveResult.error);
                }
            }

            preloaderDialog.closeOnUiThread();
            runOnUiThread(this::finishGameActivity);
        }, "GameExitShutdown").start();
    }

    private void finishGameActivity() {
        Uri referrer = getReferrer();
        boolean externalLaunch = referrer != null
                && "android-app".equals(referrer.getScheme())
                && referrer.getHost() != null
                && !getPackageName().equals(referrer.getHost());
        if (isTaskRoot()) {
            finishAndRemoveTask();
        } else if (externalLaunch) {
            // A singleTask launch can reuse a Ludashi task with MainActivity below it.
            moveTaskToBack(true);
            finish();
        } else {
            AppUtils.restartApplication(getApplicationContext());
        }
    }

    @Override
    protected void onDestroy() {
        NotificationManagerCompat.from(this).cancel(NOTIFICATION_ID);
        if (vulkanPacerStateFile != null) {
            vulkanPacerStateFile.delete();
            vulkanPacerStateFile = null;
        }
        if (performanceBooster != null) {
            performanceBooster.stop();
            performanceBooster = null;
        }
        runtimeStatusProbeStopped = true;
        if (runtimeStatusProbeThread != null) runtimeStatusProbeThread.interrupt();
        if (winlatorLogcatLogger != null) {
            ProcessHelper.removeDebugCallback(winlatorLogcatLogger);
            WinlatorLogcatLogger.stopGameSession(winlatorLogcatLogger, getApplicationContext());
            winlatorLogcatLogger = null;
        }
        if (taskManagerSidebar != null) taskManagerSidebar.stop();
        if (winHandler != null) winHandler.stop();
        if (wineRequestHandler != null) wineRequestHandler.stop();
        if (ownsPrefixLease && container != null) {
            com.winlator.cmod.core.ContainerSessionGate.stop(container.id);
            ownsPrefixLease = false;
        }
        if (ownsSteamSessionPause) {
            ownsSteamSessionPause = false;
            if (shortcut != null && !shortcut.getExtra("steamAppId").isEmpty()) {
                com.winlator.cmod.steam.SteamSocial.closeGuest();
                com.winlator.cmod.steam.SteamAchievements.stop();
            }
            com.winlator.cmod.steam.SteamSession.endGame(getApplicationContext());
        }
        super.onDestroy();
    }

    @Override
    protected void onStop() {
        super.onStop();
        savePlaytimeData();
        handler.removeCallbacks(savePlaytimeRunnable);
    }

    @Override
    public void onBackPressed() {
        if (environment != null) {
            if (!drawerLayout.isDrawerOpen(GravityCompat.START)) {
                drawerLayout.openDrawer(GravityCompat.START);
            } else
                drawerLayout.closeDrawers();
        }
    }

    private boolean ownsPrefixLease;
    private void showVibrationDialog() {
        if (winHandler == null)
            return;

        Context context = this;
        int maxControllers = winHandler.getMaxControllers();
        boolean[] checkedItems = new boolean[maxControllers];
        String[] items = new String[maxControllers];

        for (int i = 0; i < maxControllers; i++) {
            items[i] = getString(R.string.vibration_slot, i + 1);
            checkedItems[i] = winHandler.isVibrationEnabledForSlot(i);
        }

        new androidx.appcompat.app.AlertDialog.Builder(context)
                .setTitle(R.string.vibration)
                .setMultiChoiceItems(items, checkedItems, (dialog, which, isChecked) -> {
                    winHandler.setVibrationEnabledForSlot(which, isChecked);
                })
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    private boolean isSidebarOpen() {
        return drawerLayout != null
                && (drawerLayout.isDrawerOpen(GravityCompat.START) || drawerLayout.isDrawerVisible(GravityCompat.START));
    }

    private void releasePointerForSidebar() {
        PointerIcon defaultIcon = PointerIcon.getSystemIcon(this, PointerIcon.TYPE_ARROW);
        if (touchpadView != null) {
            touchpadView.releasePointerCapture();
            touchpadView.clearFocus();
            touchpadView.setPointerIcon(defaultIcon);
        }
        if (inputControlsView != null) {
            inputControlsView.setPointerIcon(defaultIcon);
        }
    }

    private void restorePointerAfterSidebar() {
        PointerIcon hiddenIcon = PointerIcon.load(getResources(), R.drawable.hidden_pointer_arrow);
        if (touchpadView != null) {
            touchpadView.setPointerIcon(hiddenIcon);
        }
        if (inputControlsView != null) {
            inputControlsView.setPointerIcon(hiddenIcon);
        }
        if (cursorLock && touchpadView != null && hasWindowFocus() && !isSidebarOpen()) {
            touchpadView.requestFocus();
            touchpadView.requestPointerCapture();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (touchpadView == null) return;
        if (isSidebarOpen()) {
            releasePointerForSidebar();
            return;
        }
        if (hasFocus && cursorLock) {
            touchpadView.requestFocus();
            touchpadView.requestPointerCapture();
            touchpadView.postDelayed(() -> {
                if (cursorLock && touchpadView != null && hasWindowFocus() && !touchpadView.hasPointerCapture()
                        && !isSidebarOpen()) {
                    touchpadView.requestFocus();
                    touchpadView.requestPointerCapture();
                }
            }, 100);
        }
        else if (!hasFocus)
            touchpadView.releasePointerCapture();
    }

    private void setupWineSystemFiles() {
        String imgVersion = String.valueOf(imageFs.getVersion());
        boolean containerDataChanged = false;

        if (!container.getExtra("imgVersion").equals(imgVersion)) {
            applyGeneralPatches(container);
            container.putExtra("imgVersion", imgVersion);
            containerDataChanged = true;
        }

        String dxwrapper = this.dxwrapper;

        if (dxwrapper.contains("dxvk")) {
            // These optional DXVK variants are no longer bundled with the APK.
            // Keep user-installed versions working, but migrate legacy selections at launch
            // to their bundled base version instead of attempting extraction of a missing asset.
            String selectedDXVK = dxwrapperConfig.get("version");
            String bundledFallback = null;
            if ("1.10.3-arm64ec-async".equals(selectedDXVK) || "1.11.1-sarek".equals(selectedDXVK)) {
                bundledFallback = "1.10.3";
            } else if ("2.3.1-arm64ec-gplasync".equals(selectedDXVK)) {
                bundledFallback = "2.3.1";
            }
            if (bundledFallback != null
                    && contentsManager.getProfileByEntryName("dxvk-" + selectedDXVK) == null) {
                Log.w(TAG, "DXVK " + selectedDXVK + " is no longer bundled; using " + bundledFallback);
                dxwrapperConfig.put("version", bundledFallback);
                // An old async-specific selection must not leave async-specific switches enabled.
                dxwrapperConfig.put("async", "0");
                dxwrapperConfig.put("asyncCache", "0");
            }
            String dxvkWrapper = "dxvk-" + dxwrapperConfig.get("version");
            String vkd3dWrapper = "vkd3d-" + dxwrapperConfig.get("vkd3dVersion");
            String ddrawrapper = dxwrapperConfig.get("ddrawrapper");
            dxwrapper = dxvkWrapper + ";" + vkd3dWrapper + ";" + ddrawrapper;
        }

        if (!dxwrapper.equals(container.getExtra("dxwrapper"))) {
            extractDXWrapperFiles(dxwrapper);
            container.putExtra("dxwrapper", dxwrapper);
            containerDataChanged = true;
        }

        String wincomponents = shortcut != null ? shortcut.getExtra("wincomponents", container.getWinComponents())
                : container.getWinComponents();
        if (!wincomponents.equals(container.getExtra("wincomponents"))) {
            extractWinComponentFiles();
            container.putExtra("wincomponents", wincomponents);
            containerDataChanged = true;
        }

        String desktopTheme = container.getDesktopTheme();
        String desktopThemeKey = WineThemeManager.getApplyKey(this, desktopTheme, xServer.screenInfo);
        if (!desktopThemeKey.equals(container.getExtra("desktopTheme"))) {
            WineThemeManager.apply(this, new WineThemeManager.ThemeInfo(desktopTheme), xServer.screenInfo);
            container.putExtra("desktopTheme", desktopThemeKey);
            containerDataChanged = true;
        }

        WineStartMenuCreator.create(this, container);
        WineUtils.createDosdevicesSymlinks(container);

        if (shortcut != null)
            startupSelection = shortcut.getExtra("startupSelection", String.valueOf(container.getStartupSelection()));
        else
            startupSelection = String.valueOf(container.getStartupSelection());

        containerDataChanged |= WineUtils.applyStartupSelection(container, startupSelection);
        if (containerDataChanged)
            container.saveData();
    }

    private String buildCompactLaunchSummary() {
        java.util.ArrayList<String> parts = new java.util.ArrayList<>(4);
        if (wineInfo != null && wineInfo.version != null && !wineInfo.version.isEmpty()) {
            String runtime = ("proton".equalsIgnoreCase(wineInfo.type) ? "Proton " : "Wine ") + wineInfo.version;
            parts.add(runtime);
        }
        String emulator = (wineInfo != null && wineInfo.isArm64EC()) ? "FEXCore" : "Box64";
        parts.add(emulator);
        if (graphicsDriver != null && !graphicsDriver.isEmpty()) {
            String driverLabel = graphicsDriver;
            if ("wrapper".equalsIgnoreCase(driverLabel) && graphicsDriverConfig != null) {
                String v = graphicsDriverConfig.get("version");
                if (v != null && !v.isEmpty()) driverLabel = v;
            }
            if (driverLabel.length() > 18) driverLabel = driverLabel.substring(0, 18);
            parts.add(driverLabel);
        }
        if (dxwrapper != null && !dxwrapper.isEmpty()) {
            String dx = dxwrapper.contains(";") ? dxwrapper.substring(0, dxwrapper.indexOf(';')) : dxwrapper;
            if (!dx.isEmpty()) parts.add(dx.toUpperCase(java.util.Locale.ENGLISH));
        }
        return String.join("  ·  ", parts);
    }

    private void setupXEnvironment() throws PackageManager.NameNotFoundException {
        preloaderDialog.updateLaunchStage(getString(R.string.starting_up), 60);

        envVars.put("LC_ALL", lc_all);
        envVars.put("WINEPREFIX", imageFs.wineprefix);

        boolean enableWineDebug = preferences.getBoolean("enable_wine_debug", false);
        String wineDebugChannels = preferences.getString("wine_debug_channels",
                SettingsFragment.DEFAULT_WINE_DEBUG_CHANNELS);
        envVars.put("WINEDEBUG", enableWineDebug && !wineDebugChannels.isEmpty()
                ? "+" + wineDebugChannels.replace(",", ",+")
                : "-all");

        String rootPath = imageFs.getRootDir().getPath();
        FileUtils.clear(imageFs.getTmpDir());

        guestProgramLauncherComponent = new GuestProgramLauncherComponent(
                contentsManager,
                contentsManager.getProfileByEntryName(container.getWineVersion()),
                shortcut);

        if (container != null) {
            if (Byte.parseByte(startupSelection) == Container.STARTUP_SELECTION_AGGRESSIVE) {

            }
            guestProgramLauncherComponent.setContainer(this.container);
            guestProgramLauncherComponent.setWineInfo(this.wineInfo);

            String guestExecutable = "wine explorer /desktop=shell," + xServer.screenInfo + " " + getWineStartCommand();

            guestProgramLauncherComponent.setGuestExecutable(guestExecutable);

            com.winlator.cmod.core.OpenGLDriverDefaults.migrateAutomaticMesaOverride(container);
            if (shortcut != null)
                com.winlator.cmod.core.OpenGLDriverDefaults.migrateAutomaticMesaOverride(shortcut);
            envVars.putAll(shortcut != null ? shortcut.getEffectiveEnvVars() : container.getEnvVars());

            applyOpenGLDriverEnvVars();

            if (!wineCpuTopologyValue.isEmpty()) {
                envVars.put("WINE_CPU_TOPOLOGY", wineCpuTopologyValue);
            }

            if (!envVars.has("WINEESYNC")) {
                envVars.put("WINEESYNC", "1");
            }

            ArrayList<String> bindingPaths = new ArrayList<>();
            for (String[] drive : container.drivesIterator()) {
                bindingPaths.add(drive[1]);
            }

            guestProgramLauncherComponent.setBindingPaths(bindingPaths.toArray(new String[0]));

            guestProgramLauncherComponent.setBox64Preset(
                    shortcut != null
                            ? shortcut.getExtra("box64Preset", container.getBox64Preset())
                            : container.getBox64Preset());

            guestProgramLauncherComponent.setFEXCorePreset(
                    shortcut != null
                            ? shortcut.getExtra("fexcorePreset", container.getFEXCorePreset())
                            : container.getFEXCorePreset());
        }

        if (overrideEnvVars != null) {
            envVars.putAll(overrideEnvVars);
            overrideEnvVars.clear();
        }

        // Enable the offscreen check cache for all runtimes unless overridden by user/container.
        if (!envVars.has("WINE_OFFSCREEN_CHECK_MS")) {
            envVars.put("WINE_OFFSCREEN_CHECK_MS", "100");
        }
        // Keep shader caches on fast internal storage rather than Android FUSE (/storage/emulated).
        File internalShaderCacheDir = new File(imageFs.getRootDir(), ImageFs.CACHE_PATH);
        if (!internalShaderCacheDir.isDirectory()) internalShaderCacheDir.mkdirs();
        String shaderCachePath = internalShaderCacheDir.getAbsolutePath();
        if (!envVars.has("DXVK_STATE_CACHE_PATH")) envVars.put("DXVK_STATE_CACHE_PATH", shaderCachePath);
        if (!envVars.has("VKD3D_SHADER_CACHE_PATH")) envVars.put("VKD3D_SHADER_CACHE_PATH", shaderCachePath);
        if (!envVars.has("MESA_SHADER_CACHE_DIR")) envVars.put("MESA_SHADER_CACHE_DIR", shaderCachePath);

        environment = new XEnvironment(this, imageFs);
        environment.addComponent(
                new SysVSharedMemoryComponent(
                        xServer,
                        UnixSocketConfig.createSocket(rootPath, UnixSocketConfig.SYSVSHM_SERVER_PATH)));
        if (isNativeX11Enabled()) {
            com.winlator.cmod.widget.NativeX11View nativeView = (com.winlator.cmod.widget.NativeX11View) xServerView;
            nativeView.setDiagnosticsEnabled(
                    "1".equals(envVars.get("WINLATOR_X11")),
                    !"0".equals(envVars.get("WINLATOR_X11_CMD_CACHE")));
            int initialFpsLimit = com.winlator.cmod.widget.FpsLimitSettings.read(container, shortcut);
            vulkanPacerStateFile = com.winlator.cmod.core.VulkanPacer.configure(
                    this, imageFs, container, shortcut, nativeView, initialFpsLimit, envVars);
            if (vulkanPacerStateFile != null) {
                runOnUiThread(() -> com.winlator.cmod.widget.UnbufferedInput.install(
                        this, nativeView, touchpadView, inputControlsView));
            }
            environment.addComponent(new com.winlator.cmod.xenvironment.components.NativeX11Component(nativeView));
            envVars.put("WINLATOR_NATIVE_X11", "1");
        } else {
            environment.addComponent(new XServerComponent(xServer,
                    UnixSocketConfig.createSocket(rootPath, UnixSocketConfig.XSERVER_PATH)));
        }

        if (container != null) {
            String api = container.getExtra(AudioOutputSettings.API, AudioOutputSettings.AUTO);
            String buffer = container.getExtra(AudioOutputSettings.BUFFER, AudioOutputSettings.AUTO);
            String latency = container.getExtra(AudioOutputSettings.LATENCY, AudioOutputSettings.AUTO);
            AudioOutputSettings.apply(envVars, audioDriver,
                    shortcut != null ? shortcut.getExtra(AudioOutputSettings.API, api) : api,
                    shortcut != null ? shortcut.getExtra(AudioOutputSettings.BUFFER, buffer) : buffer,
                    shortcut != null ? shortcut.getExtra(AudioOutputSettings.LATENCY, latency) : latency);
        }
        if (audioDriver.equals("alsa-oboe")) {
            environment.addComponent(new ALSAComponent(this, imageFs));
        } else if (audioDriver.equals("pulse-audio-gn")) {
            envVars.put("PULSE_SERVER", rootPath + UnixSocketConfig.PULSE_SERVER_PATH);
            environment.addComponent(
                    new PulseAudioComponent(
                            UnixSocketConfig.createSocket(rootPath, UnixSocketConfig.PULSE_SERVER_PATH), envVars));
        }

        if (exiting.get()) return;
        com.winlator.cmod.steam.SteamLaunch.apply(this, shortcut, envVars);
        if (shortcut != null && "epic".equalsIgnoreCase(shortcut.getExtra("ludashiStore"))) {
            envVars.put("WINE_OPEN_WITH_ANDROID_BROWSER", "1");
        }
        guestProgramLauncherComponent.setEnvVars(envVars);
        guestProgramLauncherComponent.setTerminationCallback((status) -> runOnUiThread(this::exit));

        environment.addComponent(guestProgramLauncherComponent);

        File devInputDir = new File(imageFs.getRootDir(), "dev/input");
        if (devInputDir.exists() || devInputDir.mkdirs()) {

        }

        if (exiting.get()) return;
        preloaderDialog.updateLaunchStage(getString(R.string.starting_up), 85);
        environment.startEnvironmentComponents();

        winHandler.start();

        if (wineRequestHandler != null)
            wineRequestHandler.start();

        boolean userPerfBoost = shortcut != null
                ? shortcut.getPerformanceBoost()
                : (container == null || container.getPerformanceBoost());
        boolean enablePerfBoost = !isDisplayXEnabled() && userPerfBoost;
        final int dxvkFpsLimit;
        {
            int parsed = 0;
            try {
                String raw = envVars.get("DXVK_FRAME_RATE");
                if (raw != null && !raw.trim().isEmpty()) {
                    parsed = Math.max(0, Math.min(1000, Integer.parseInt(raw.trim())));
                }
            } catch (NumberFormatException ignored) {}
            dxvkFpsLimit = parsed;
        }
        if (enablePerfBoost) {
            if (performanceBooster != null) performanceBooster.stop();
            Log.i("GamePerfBooster", "Enabling Performance mode (x11=" + (isNativeX11Enabled() ? "X++" : "Java")
                    + ", refresh=" + Math.round(refreshRate) + "Hz, dxvkCap=" + dxvkFpsLimit + ")");
            performanceBooster = new com.winlator.cmod.core.GamePerformanceBooster(
                    this,
                    new com.winlator.cmod.core.GamePerformanceBooster.TelemetrySource() {
                        @Override
                        public long getFrameCount() {
                            if (xServerView instanceof com.winlator.cmod.widget.NativeX11View) {
                                return ((com.winlator.cmod.widget.NativeX11View) xServerView).getHudFrameCount();
                            }
                            return javaFrameCounter.get();
                        }

                        @Override
                        public float getRefreshRateHz() {
                            return refreshRate;
                        }

                        @Override
                        public int getFpsLimit() {
                            int limit = com.winlator.cmod.widget.FpsLimitSettings.read(container, shortcut);
                            return limit > 0 ? limit : dxvkFpsLimit;
                        }

                        @Override
                        public int getActiveWindowPid() {
                            return activeGameWindowPid;
                        }
                    });
            performanceBooster.start();
        } else {
            Log.i("GamePerfBooster", "Not starting global Performance mode ("
                    + (isDisplayXEnabled() ? "DisplayX active - using DisplayX perf mode" : "disabled in settings") + ")");
        }

        dxwrapperConfig = null;

    }

    private void createWrapperScript(String path, String content) {
        File scriptFile = new File(path);
        FileUtils.writeString(scriptFile, content);
        scriptFile.setExecutable(true);
    }

    private boolean isNativeX11Enabled() {
        String base = container != null ? container.getExtra("displayServer", "native") : "native";
        return "native".equals(shortcut != null ? shortcut.getExtra("displayServer", base) : base);
    }

    private boolean isDisplayXEnabled() {
        if (shortcut != null) return shortcut.getUseDisplayX();
        return container != null && container.getUseDisplayX();
    }

    private String getSelectedSurfaceFormat() {
        if (shortcut != null) return shortcut.getSurfaceFormat();
        return container != null ? container.getSurfaceFormat() : "rgba8";
    }

    private void setupUI() {
        FrameLayout rootView = findViewById(R.id.FLXServerDisplay);

        boolean useDisplayX = isDisplayXEnabled();

        boolean useEGL = !useDisplayX && (shortcut != null ? shortcut.getRendererNative()
                : (container != null && container.getRendererNative()));

        if (isNativeX11Enabled()) {
            EnvVars nativeStartupVars = new EnvVars();
            if (shortcut != null) nativeStartupVars.putAll(shortcut.getEffectiveEnvVars());
            else if (container != null) nativeStartupVars.putAll(container.getEnvVars());
            String nativeValidation = nativeStartupVars.get("WINLATOR_VULKAN_VALIDATION");
            boolean validationEnabled = "1".equals(nativeValidation)
                    || "true".equalsIgnoreCase(nativeValidation)
                    || "yes".equalsIgnoreCase(nativeValidation);
            String driverId = shortcut != null ? shortcut.getRendererDriverId()
                    : (container != null ? container.getRendererDriverId() : "system");
            String driverPath = "", libraryName = "";
            if (!useEGL && driverId != null && !driverId.isEmpty() && !"system".equalsIgnoreCase(driverId)) {
                AdrenotoolsManager manager = new AdrenotoolsManager(this);
                driverPath = manager.getDriverPath(driverId);
                libraryName = manager.ensureDriverLibrary(driverId);
                if (libraryName.isEmpty()) {
                    Log.w("LudashiX11", "Selected renderer driver is unavailable: " + driverId);
                    driverPath = "";
                }
            }
            String presentMode = shortcut != null ? shortcut.getRendererPresentMode()
                    : (container != null ? container.getRendererPresentMode() : "fifo");
            if (useDisplayX) presentMode = shortcut != null ? shortcut.getDisplayXPresentMode() : container.getDisplayXPresentMode();
            int displayXFlags = ((shortcut != null ? shortcut.getTrueDisplayX() : container.getTrueDisplayX()) ? 1 : 0)
                    | ((shortcut != null ? shortcut.getDisplayXPerformanceMode() : container.getDisplayXPerformanceMode()) ? 2 : 0)
                    | ((shortcut != null ? shortcut.getDisplayXPresentAtRefreshRate() : container.getDisplayXPresentAtRefreshRate()) ? 4 : 0);
            com.winlator.cmod.widget.NativeX11View nativeView =
                    new com.winlator.cmod.widget.NativeX11View(this, xServer, validationEnabled,
                            driverPath, libraryName, AppUtils.getNativeLibDir(this),
                            useDisplayX && "auto".equals(presentMode) ? 1 : com.winlator.cmod.contentdialog.RendererOptionsDialog.toVkPresentMode(presentMode),
                            shortcut != null ? shortcut.getRendererSwapRB()
                                    : container != null && container.getRendererSwapRB(),
                            useDisplayX ? 2 : useEGL ? 1 : 0, displayXFlags);
            nativeView.setFilterMode(shortcut != null ? shortcut.getRendererFilterMode()
                    : (container != null ? container.getRendererFilterMode() : 0));
            int[] nativeCursorColors = CursorTintStore.get(container);
            // Always tinted, even with the defaults: untinted, X++ shows Wine's cursors with fill and outline swapped.
            nativeView.setCursorColors(nativeCursorColors[0], nativeCursorColors[1]);
            nativeView.setReadyCallback(() -> {
                preloaderDialog.closeOnUiThread();
                applyCursorVisibility();
            });
            xServerView = nativeView;
        } else if (useDisplayX || useEGL) {
            XServerView javaView = new XServerView(this, xServer);
            javaView.setDiagnosticsEnabled("1".equals(envVars.get("WINLATOR_X11")));
            if (useDisplayX) {
                String dxDriverId = shortcut != null ? shortcut.getRendererDriverId()
                        : (container != null ? container.getRendererDriverId() : "system");
                if (dxDriverId != null && !dxDriverId.isEmpty() && !"system".equalsIgnoreCase(dxDriverId)) {
                    try {
                        AdrenotoolsManager manager = new AdrenotoolsManager(this);
                        String dp = manager.getDriverPath(dxDriverId);
                        String lib = manager.ensureDriverLibrary(dxDriverId);
                        if (!lib.isEmpty()) {
                            javaView.setDisplayXRendererDriver(dp, lib, AppUtils.getNativeLibDir(this));
                        }
                    } catch (Exception ignored) {
                    }
                }
            }
            xServerView = javaView;
        } else {
            VulkanXServerView.loadNativeLibrary();
            VulkanXServerView vkView = new VulkanXServerView(this, xServer);
            vkView.setDiagnosticsEnabled("1".equals(envVars.get("WINLATOR_X11")));
            xServerView = vkView;
        }
        final XServerRendererView renderer = xServerView;
        renderer.setCursorVisible(false);

        if (renderer instanceof VulkanXServerView) {
            VulkanXServerView vkRenderer = (VulkanXServerView) renderer;

            EnvVars vulkanStartupVars = new EnvVars();
            if (shortcut != null) vulkanStartupVars.putAll(shortcut.getEffectiveEnvVars());
            else if (container != null) vulkanStartupVars.putAll(container.getEnvVars());
            String validationValue = vulkanStartupVars.get("WINLATOR_VULKAN_VALIDATION");
            boolean validationEnabled = "1".equals(validationValue)
                    || "true".equalsIgnoreCase(validationValue)
                    || "yes".equalsIgnoreCase(validationValue);
            vkRenderer.setValidationEnabled(validationEnabled, AppUtils.getNativeLibDir(this));

            String rendererDriverId = shortcut != null ? shortcut.getRendererDriverId()
                    : (container != null ? container.getRendererDriverId() : "");
            if (rendererDriverId == null || rendererDriverId.isEmpty()) {
                rendererDriverId = graphicsDriverConfig != null ? graphicsDriverConfig.get("version") : null;
            }
            if (rendererDriverId != null && !rendererDriverId.isEmpty() && !rendererDriverId.equalsIgnoreCase("system")) {
                try {
                    AdrenotoolsManager adrenotoolsManager = new AdrenotoolsManager(this);
                    String driverPath = adrenotoolsManager.getDriverPath(rendererDriverId);
                    String libraryName = adrenotoolsManager.ensureDriverLibrary(rendererDriverId);
                    String nativeLibDir = AppUtils.getNativeLibDir(this);
                    if (!libraryName.isEmpty())
                        vkRenderer.setDriverInfo(driverPath, libraryName, nativeLibDir);
                } catch (Exception ignored) {
                }
            }

            String presentMode = shortcut != null ? shortcut.getRendererPresentMode()
                    : (container != null ? container.getRendererPresentMode() : "fifo");
            vkRenderer.setVkPresentMode(com.winlator.cmod.contentdialog.RendererOptionsDialog.toVkPresentMode(presentMode));
        }
        if (supportsVulkanRendererEffects() || useDisplayX) {
            String containerFrameGen = container != null ? container.getExtra("frameGen", "0") : "0";
            String containerMultiplier = container != null
                    ? container.getExtra("frameGenMultiplier", "2") : "2";
            String containerTargetRate = container != null
                    ? container.getExtra("frameGenTargetRate", "-1") : "-1";
            String containerFlowScale = container != null
                    ? container.getExtra("frameGenFlowScale", "70") : "70";
            boolean frameGenRequested = "1".equals(shortcut != null
                    ? shortcut.getExtra("frameGen", containerFrameGen) : containerFrameGen);
            int frameGenMultiplier = safeParseInt(shortcut != null
                    ? shortcut.getExtra("frameGenMultiplier", containerMultiplier)
                    : containerMultiplier);
            int frameGenTargetRate = safeParseInt(shortcut != null
                    ? shortcut.getExtra("frameGenTargetRate", containerTargetRate)
                    : containerTargetRate);
            int frameGenFlowScale = safeParseInt(shortcut != null
                    ? shortcut.getExtra("frameGenFlowScale", containerFlowScale)
                    : containerFlowScale);
            if (frameGenMultiplier < 2 || frameGenMultiplier > 4) frameGenMultiplier = 2;
            if (frameGenTargetRate < -1) frameGenTargetRate = -1;
            if (frameGenFlowScale < 25 || frameGenFlowScale > 100) frameGenFlowScale = 70;
            float panelRefreshRate = getWindowManager().getDefaultDisplay().getRefreshRate();

            if (supportsVulkanRendererEffects()) {
                VulkanRendererControls vkRenderer = (VulkanRendererControls) renderer;
                vkRenderer.setFilterMode(shortcut != null ? shortcut.getRendererFilterMode()
                        : (container != null ? container.getRendererFilterMode() : 0));

                String containerEngine = container != null ? container.getExtra("frameGenEngine", "zerofg") : "zerofg";
                String frameGenEngine = shortcut != null
                        ? shortcut.getExtra("frameGenEngine", containerEngine) : containerEngine;
                String resolvedEngine = "lsfg".equals(frameGenEngine) ? "lsfg"
                        : "wfg".equals(frameGenEngine) ? "wfg" : "zerofg";
                boolean noCacheNeeded = "wfg".equals(resolvedEngine) || "zerofg".equals(resolvedEngine);
                vkRenderer.setFrameGenerationEngine(resolvedEngine);
                File frameGenCache = frameGenRequested && !noCacheNeeded
                        ? LosslessScaling.resolveCacheFile(this, true) : null;
                if (frameGenRequested && !noCacheNeeded && frameGenCache == null) {
                    Log.w("XServerDisplayActivity",
                            "LSFG requested but Lossless.dll shaders have not been imported");
                }
                vkRenderer.setFrameGenerationConfig(
                        frameGenRequested && (noCacheNeeded || frameGenCache != null),
                        frameGenCache != null ? frameGenCache.getAbsolutePath() : null,
                        frameGenMultiplier, frameGenTargetRate, frameGenFlowScale,
                        panelRefreshRate);
            } else if (useDisplayX) {
                if (renderer instanceof com.winlator.cmod.widget.NativeX11View) {
                    com.winlator.cmod.widget.NativeX11View nx = (com.winlator.cmod.widget.NativeX11View) renderer;
                    nx.setFrameGenerationEngine("zerofg");
                    nx.setFrameGenerationConfig(frameGenRequested, null,
                            frameGenMultiplier, frameGenTargetRate, frameGenFlowScale, panelRefreshRate);
                } else if (renderer instanceof XServerView) {
                    ((XServerView) renderer).configureDisplayXFrameGeneration(frameGenRequested,
                            frameGenMultiplier, frameGenTargetRate, frameGenFlowScale, panelRefreshRate);
                }
            }
        }

        if (shortcut != null) {
            renderer.setUnviewableWMClasses("explorer.exe");
        }

        rootView.addView(xServerView);

        globalCursorSpeed = preferences.getFloat("cursor_speed", 1.0f);
        touchpadView = new TouchpadView(this, xServer, timeoutHandler, hideControlsRunnable);
        touchpadView.setSensitivity(globalCursorSpeed);
        touchpadView.setMouseEnabled(!isMouseDisabled);
        touchpadView.setFourFingersTapCallback(() -> {
            if (!drawerLayout.isDrawerOpen(GravityCompat.START))
                drawerLayout.openDrawer(GravityCompat.START);
        });

        touchpadView.setOnCapturedPointerListener(cursorLock ? new View.OnCapturedPointerListener() {
            @Override
            public boolean onCapturedPointer(View view, MotionEvent event) {
                handleCapturedPointer(event);
                return true;
            }
        } : null);
        touchpadView.setFocusable(true);
        touchpadView.setFocusableInTouchMode(true);
        rootView.addView(touchpadView);
        touchpadView.requestFocus();

        inputControlsView = new InputControlsView(this, timeoutHandler, hideControlsRunnable);
        inputControlsView
                .setOverlayOpacity(preferences.getFloat("overlay_opacity", InputControlsView.DEFAULT_OVERLAY_OPACITY));
        inputControlsView.setTouchpadView(touchpadView);
        inputControlsView.setXServer(xServer);
        inputControlsView.setVisibility(View.GONE);
        rootView.addView(inputControlsView);

        boolean isTimeoutEnabled = preferences.getBoolean("touchscreen_timeout_enabled", false);
        if (isTimeoutEnabled) {
            startTouchscreenTimeout();
        }

        if (container != null) {
            int hudMode = getHudMode();

            if (hudMode == 1) {

                classicHud = new FrameRating(this, graphicsDriverConfig);
                classicHud.setVisibility(View.GONE);
                rootView.addView(classicHud);
                if (useDisplayX && renderer instanceof XServerView) {
                    classicHud.setFrameGenerationSource(((XServerView) renderer).getDisplayXFrameGenControls());
                }
                renderer.setFrameRating(classicHud);
                classicHud.enableByUser();
            } else if (hudMode == 2 || hudMode == 3) {

                modernHud = new WinlatorHUD(this);
                modernHud.setCompleteStyle(getHudMode() == 3);
                modernHud.setVisibility(View.GONE);
                rootView.addView(modernHud);
                if (useDisplayX && renderer instanceof XServerView) {
                    modernHud.setFrameGenerationSource(((XServerView) renderer).getDisplayXFrameGenControls());
                }
                modernHud.enableByUser();
                renderer.setFrameRating(modernHud);
            }
        }

        String shortcutFullscreenStretched = shortcut != null ? shortcut.getExtra("fullscreenStretched") : null;

        boolean shouldStretch = false;

        if (shortcut != null && shortcutFullscreenStretched != null && !shortcutFullscreenStretched.isEmpty()) {

            shouldStretch = shortcutFullscreenStretched.equals("1");
        } else if (container != null && container.isFullscreenStretched()) {

            shouldStretch = true;
        }

        if (shouldStretch) {

            renderer.toggleFullscreen();
            touchpadView.toggleFullscreen();
        }

        if (shortcut != null) {
            String controlsProfile = shortcut.getExtra("controlsProfile");
            if (!controlsProfile.isEmpty()) {
                ControlsProfile profile = inputControlsManager.getProfile(Integer.parseInt(controlsProfile));
                if (profile != null)
                    showInputControls(profile);
            }

            String simTouchScreen = shortcut.getExtra("simTouchScreen");
            touchpadView.setSimTouchScreen(simTouchScreen.equals("1"));
            if (simulateTouchScreen) {
                renderer.setCursorVisible(false);
            }
        }

        AppUtils.observeSoftKeyboardVisibility(drawerLayout, renderer::setScreenOffsetYRelativeToCursor);

        setupSidebarHudControls();
        setupSidebarGraphicsControls();
    }

    private ActivityResultLauncher<Intent> controlsEditorActivityResultLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (editInputControlsCallback != null) {
                    editInputControlsCallback.run();
                    editInputControlsCallback = null;
                }
            });

    private com.winlator.cmod.inputcontrols.ControlElement pendingInGameIconElement;
    private int pendingInGameIconOverrideId = -1;
    private ControlsProfile pendingInGameIconProfile;

    private final ActivityResultLauncher<Intent> inGameIconPickerLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                com.winlator.cmod.inputcontrols.ControlElement element = pendingInGameIconElement;
                int overrideId = pendingInGameIconOverrideId;
                ControlsProfile activeProfile = pendingInGameIconProfile;
                pendingInGameIconElement = null;
                pendingInGameIconOverrideId = -1;
                pendingInGameIconProfile = null;
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    if (ControlsEditorActivity.applyPickedIcon(
                            this, result.getData().getData(), element, overrideId, activeProfile, inputControlsView)) {
                        com.winlator.cmod.ui.inputcontrols.ControlsEditorComposeHost.refresh(this.inGameControlsEditorOverlay);
                    }
                }
            });

    private String parseShortcutNameFromDesktopFile(File desktopFile) {
        String shortcutName = "";
        if (desktopFile.exists()) {
            try (BufferedReader reader = new BufferedReader(new FileReader(desktopFile))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("Name=")) {
                        shortcutName = line.split("=")[1].trim();
                        break;
                    }
                }
            } catch (IOException e) {
                Log.e("XServerDisplayActivity", "Error reading shortcut name from .desktop file", e);
            }
        }
        return shortcutName;
    }

    private void setTextColorForDialog(ViewGroup viewGroup, int color) {
        for (int i = 0; i < viewGroup.getChildCount(); i++) {
            View child = viewGroup.getChildAt(i);
            if (child instanceof ViewGroup) {

                setTextColorForDialog((ViewGroup) child, color);
            } else if (child instanceof TextView) {

                ((TextView) child).setTextColor(color);
            }
        }
    }

    private void wireSidebarListeners(boolean enableLogs) {

        View btItemLogs = findViewById(R.id.BTItemLogs);
        if (btItemLogs != null)
            btItemLogs.setVisibility(enableLogs ? View.VISIBLE : View.GONE);

        if (XrActivity.isEnabled(this)) {
            View btItemMagnifier = findViewById(R.id.BTItemMagnifier);
            if (btItemMagnifier != null)
                btItemMagnifier.setVisibility(View.GONE);
        }

        toggleOnClick(R.id.BTItemInput, R.id.LLSubInput);
        toggleOnClick(R.id.BTItemMouse, R.id.LLSubMouse);
        toggleOnClick(R.id.BTItemFPS, R.id.LLSubFPS);
        toggleOnClick(R.id.BTItemGraphics, R.id.LLSubGraphics);
        toggleOnClick(R.id.BTItemScreen, R.id.LLSubScreen);
        openSidebarPanel(R.id.BTItemFPS, R.id.LLSubFPS);

        ViewGroup btItemPause = (ViewGroup) findViewById(R.id.BTItemPause);
        if (btItemPause != null) {
            ImageView pauseIcon = (ImageView) btItemPause.getChildAt(0);
            btItemPause.setOnClickListener(v -> {
                if (isPaused) {
                    ProcessHelper.resumeAllWineProcesses();
                    if (pauseIcon != null) pauseIcon.setImageResource(R.drawable.icon_pause);
                } else {
                    ProcessHelper.pauseAllWineProcesses();
                    if (pauseIcon != null) pauseIcon.setImageResource(R.drawable.icon_play);
                }
                isPaused = !isPaused;
                drawerLayout.closeDrawers();
            });
        }

        View btSubKeyboard = findViewById(R.id.BTSubKeyboard);
        if (btSubKeyboard != null) {
            btSubKeyboard.setOnClickListener(v -> {
                AppUtils.showKeyboard(this);
                drawerLayout.closeDrawers();
            });
        }

        setupSidebarInputControls();

        View btSubVibration = findViewById(R.id.BTSubVibration);
        if (btSubVibration != null) {
            btSubVibration.setOnClickListener(v -> {
                showVibrationDialog();
                drawerLayout.closeDrawers();
            });
        }

        Switch swRelativeMouse = findViewById(R.id.SWRelativeMouse);
        if (swRelativeMouse != null) {
            swRelativeMouse.setChecked(isRelativeMouseMovement);
            swRelativeMouse.setOnCheckedChangeListener((btn, checked) -> {
                isRelativeMouseMovement = checked;
                if (xServer != null)
                    xServer.setRelativeMouseMovement(isRelativeMouseMovement);
            });
        }

        Switch swHideCursor = findViewById(R.id.SWHideCursor);
        if (swHideCursor != null) {
            swHideCursor.setChecked(isCursorHidden);
            swHideCursor.setOnCheckedChangeListener((btn, checked) -> {
                isCursorHidden = checked;
                applyCursorVisibility();
                if (shortcut != null) {
                    shortcut.putExtra("hideCursor", checked ? "1" : null);
                    shortcut.saveData();
                }
            });
        }

        Switch swDisableMouse = findViewById(R.id.SWDisableMouse);
        if (swDisableMouse != null) {
            swDisableMouse.setChecked(isMouseDisabled);
            swDisableMouse.setOnCheckedChangeListener((btn, checked) -> {
                isMouseDisabled = checked;
                if (touchpadView != null)
                    touchpadView.setMouseEnabled(!isMouseDisabled);
            });
        }

        View btItemPipMode = findViewById(R.id.BTItemPipMode);
        if (btItemPipMode != null) {
            btItemPipMode.setOnClickListener(v -> {
                enterPipMode();
                drawerLayout.closeDrawers();
            });
        }

        View btItemToggleFullscreen = findViewById(R.id.BTItemToggleFullscreen);
        if (btItemToggleFullscreen != null) {
            btItemToggleFullscreen.setOnClickListener(v -> {
                if (xServerView != null) {
                    setSidebarDisplayMode(getSidebarDisplayMode() == 0 ? 1 : 0);
                }
                drawerLayout.closeDrawers();
            });
        }

        View btItemMagnifier = findViewById(R.id.BTItemMagnifier);
        if (btItemMagnifier != null) {
            btItemMagnifier.setOnClickListener(v -> {
                if (xServer != null && xServer.isDisplayX() && !(xServerView instanceof com.winlator.cmod.widget.NativeX11View)) {
                    showToast(this, R.string.magnifier_not_available);
                    drawerLayout.closeDrawers();
                    return;
                }
                if (xServerView != null) {
                    final XServerRendererView renderer = xServerView;
                    if (magnifierView == null) {
                        FrameLayout flContainer = findViewById(R.id.FLXServerDisplay);
                        magnifierView = new MagnifierView(this);
                        magnifierView.setZoomButtonCallback(value -> {
                            renderer.setMagnifierZoom(Mathf.clamp(renderer.getMagnifierZoom() + value, 1.0f, 3.0f));
                            magnifierView.setZoomValue(renderer.getMagnifierZoom());
                        });
                        magnifierView.setZoomValue(renderer.getMagnifierZoom());
                        magnifierView.setHideButtonCallback(() -> {
                            renderer.setMagnifierZoom(1.0f);
                            flContainer.removeView(magnifierView);
                            magnifierView = null;
                        });
                        flContainer.addView(magnifierView);
                    }
                }
                drawerLayout.closeDrawers();
            });
        }

        View btItemSoftStretch = findViewById(R.id.BTItemSoftStretch);
        if (btItemSoftStretch != null) {
            btItemSoftStretch.setOnClickListener(v -> {
                if (isSidebarSoftStretchSupported())
                    setSidebarDisplayMode(softStretchEnabled ? 1 : 2);
                drawerLayout.closeDrawers();
            });
        }

        View btItemTaskManager = findViewById(R.id.BTItemTaskManager);
        if (btItemTaskManager != null) {
            btItemTaskManager.setOnClickListener(v -> {
                openSidebarPanel(R.id.BTItemTaskManager, R.id.LLSubTaskManager);
                TaskManagerSidebar sidebar = getOrCreateTaskManagerSidebar();
                if (sidebar != null) sidebar.start();
            });
        }

        if (btItemLogs != null) {
            btItemLogs.setOnClickListener(v -> {
                if (debugDialog != null)
                    debugDialog.show();
                drawerLayout.closeDrawers();
            });
        }

        View btItemExit = findViewById(R.id.BTItemExit);
        if (btItemExit != null) {
            btItemExit.setOnClickListener(v -> {
                drawerLayout.closeDrawers();
                exit();
            });
        }
    }

    public TaskManagerSidebar getOrCreateTaskManagerSidebar() {
        if (taskManagerSidebar == null) {
            View taskPanel = findViewById(R.id.LLSubTaskManager);
            taskManagerSidebar = new TaskManagerSidebar(this, taskPanel);
        }
        return taskManagerSidebar;
    }

    // Read-only diagnostics adapted from squalle0nhart's Ludashi Plus.
    // The bounded probe runs away from the UI thread and stops with the Activity.
    public void cancelSidebarRuntimeStatus() {
        if (runtimeStatusProbeThread != null) runtimeStatusProbeThread.interrupt();
    }

    public void requestSidebarRuntimeStatus() {
        if (runtimeStatusProbeRunning || runtimeStatusProbeStopped || container == null) return;
        runtimeStatusProbeRunning = true;
        final java.io.File root = container.getRootDir();
        runtimeStatusProbeThread = new Thread(() -> {
            try {
                for (int i = 0; i < 15 && !runtimeStatusProbeStopped; i++) {
                    runtimeFexMode = com.winlator.cmod.core.RuntimeBackendProbe.detect(root);
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed() && modernSidebar != null) modernSidebar.onRuntimeProbeChanged();
                    });
                    if (wineInfo == null || !wineInfo.isArm64EC()
                            || !"fexcore".equalsIgnoreCase(emulator)
                            || runtimeFexMode != com.winlator.cmod.core.RuntimeBackendProbe.FexMode.NA) break;
                    Thread.sleep(1000L);
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            } finally {
                runtimeStatusProbeRunning = false;
            }
        }, "runtime-status-probe");
        runtimeStatusProbeThread.setDaemon(true);
        runtimeStatusProbeThread.start();
    }

    public String getActiveRendererName() {
        boolean displayX = xServer != null && xServer.isDisplayX();
        String renderer = xServerView instanceof com.winlator.cmod.widget.NativeX11View
                ? ((com.winlator.cmod.widget.NativeX11View) xServerView).getBackendName()
                : xServerView instanceof VulkanXServerView ? "Vulkan" : displayX ? "DisplayX" : "EGL";
        boolean trueDisplayX = shortcut != null ? shortcut.getTrueDisplayX() : container != null && container.getTrueDisplayX();
        return "DisplayX".equals(renderer) && trueDisplayX ? "DisplayX+" : renderer;
    }

    public String[][] getSidebarRuntimeStatusRows() {
        String renderer = getActiveRendererName();
        Switch upscaler = findViewById(R.id.SWEnableFSR);
        Spinner mode = findViewById(R.id.SPUpscalerMode);
        boolean isVulkan = supportsVulkanRendererEffects();
        boolean isDxOrEgl = isDisplayXEffectComposerActive();
        boolean upscalerAvailable = isVulkan || isDxOrEgl;
        boolean upscalerActive;
        String upscalerLabel;
        if (isVulkan) {
            upscalerActive = upscaler != null && upscaler.isChecked();
            upscalerLabel = upscalerActive && mode != null
                    ? getString(R.string.sidebar_1_s_active, mode.getSelectedItem())
                    : getString(R.string.ui_off);
        } else if (isDxOrEgl) {
            int dxMode = getDisplayXUpscalerMode();
            upscalerActive = dxMode != 0;
            String dxName = dxMode == 2 ? "SGSR" : dxMode == 3 ? "FSR" : dxMode == 4 ? "Lanczos 2" : dxMode == 6 ? "LSR" : "";
            upscalerLabel = upscalerActive ? getString(R.string.sidebar_1_s_active, dxName) : getString(R.string.ui_off);
        } else {
            upscalerActive = false;
            upscalerLabel = getString(R.string.sidebar_unavailable);
        }
        boolean arm64ec = wineInfo != null && wineInfo.isArm64EC();
        boolean fex = arm64ec && "fexcore".equalsIgnoreCase(emulator);
        String version = container == null ? "" : shortcut != null
                ? shortcut.getExtra("fexcoreVersion", container.getFEXCoreVersion()) : container.getFEXCoreVersion();
        boolean detected = runtimeFexMode != com.winlator.cmod.core.RuntimeBackendProbe.FexMode.NA;
        boolean unixlibs = runtimeFexMode == com.winlator.cmod.core.RuntimeBackendProbe.FexMode.UNIXLIB;
        return new String[][] {
                {getString(R.string.ui_renderer), xServerView == null ? getString(R.string.sidebar_starting) : renderer, xServerView == null ? "off" : "active"},
                {getString(R.string.sidebar_upscaler), !upscalerAvailable ? getString(R.string.sidebar_unavailable) : upscalerLabel, upscalerActive ? "active" : "off"},
                {"FEXCore", !arm64ec ? getString(R.string.sidebar_not_applicable) : !fex ? getString(R.string.sidebar_off_1_s, emulator)
                        : (version == null ? "" : version + " ") + (detected ? getString(R.string.sidebar_active) : getString(R.string.sidebar_not_detected)), fex ? detected ? "active" : "warning" : "off"},
                {"Unixlibs", !fex ? getString(R.string.sidebar_not_applicable) : unixlibs ? getString(R.string.sidebar_active) : detected ? getString(R.string.sidebar_off_dll_mode) : getString(R.string.sidebar_not_detected), unixlibs ? "active" : fex && !detected ? "warning" : "off"}
        };
    }

    public boolean isSidebarFullscreenStretched() {
        return xServerView != null && xServerView.isFullscreen();
    }

    public boolean isSidebarSoftStretchSupported() {
        // Supported on Vulkan (Java & X++) and DisplayX (Java & X++).
        if (supportsVulkanRendererEffects()) return true;
        if (xServerView instanceof XServerView) return true;
        if (xServerView instanceof com.winlator.cmod.widget.NativeX11View) {
            String backend = ((com.winlator.cmod.widget.NativeX11View) xServerView).getBackendName();
            return "DisplayX".equals(backend) || "EGL".equals(backend);
        }
        return false;
    }

    public int getSidebarDisplayMode() {
        if (xServerView != null && xServerView.isIntegerScaling()) return 3;
        return softStretchEnabled && isSidebarSoftStretchSupported() ? 2 : isSidebarFullscreenStretched() ? 1 : 0;
    }

    public void setSidebarFullscreenStretched(boolean stretch) {
        setSidebarDisplayMode(stretch ? 1 : 0);
    }

    public void setSidebarDisplayMode(int mode) {
        if (xServerView == null || mode < 0 || mode > 3
                || (mode >= 2 && !isSidebarSoftStretchSupported())) return;
        boolean newSoft = mode == 2;
        boolean wasInteger = xServerView.isIntegerScaling();
        boolean newInteger = mode == 3;
        int stretchArg = newInteger ? 2 : newSoft ? 1 : 0;
        if (xServerView instanceof VulkanRendererControls) {
            ((VulkanRendererControls) xServerView).setStretchMode(stretchArg);
        } else if (xServerView instanceof XServerView) {
            ((XServerView) xServerView).setStretchMode(stretchArg);
        }
        softStretchEnabled = newSoft;
        boolean fullscreen = mode == 1 || mode == 2;
        boolean fullscreenChanged = xServerView.isFullscreen() != fullscreen;
        if (fullscreenChanged) xServerView.toggleFullscreen();
        if ((fullscreenChanged || wasInteger != newInteger) && touchpadView != null)
            touchpadView.toggleFullscreen();
        View softButton = findViewById(R.id.BTItemSoftStretch);
        if (softButton != null) softButton.setSelected(newSoft);
    }

    public boolean isDisplayXEffectComposerActive() {
        if (xServerView instanceof XServerView) return true;
        if (xServerView instanceof com.winlator.cmod.widget.NativeX11View) {
            String backend = ((com.winlator.cmod.widget.NativeX11View) xServerView).getBackendName();
            return "DisplayX".equals(backend) || "EGL".equals(backend);
        }
        return false;
    }

    private String displayXScreenEffectsSessionCsv = null;

    public String getSidebarScreenEffectsCsv() {
        if (displayXScreenEffectsSessionCsv != null) return displayXScreenEffectsSessionCsv;
        String fallback = container != null ? container.getExtra("screenEffects", "") : "";
        return shortcut != null ? shortcut.getExtra("screenEffects", fallback) : fallback;
    }

    public void setSidebarScreenEffectsCsv(String csv) {
        setSidebarScreenEffectsCsv(csv, true);
    }

    private void setSidebarScreenEffectsCsv(String csv, boolean persist) {
        String safe = csv != null ? csv : "";
        displayXScreenEffectsSessionCsv = safe;
        if (persist) {
            preferences.edit().putString("displayx_screen_effects", safe).apply();
            if (shortcut != null) {
                shortcut.putExtra("screenEffects", safe);
                shortcut.saveData();
            } else if (container != null) {
                container.putExtra("screenEffects", safe);
                container.saveData();
            }
        }
        if (xServerView instanceof XServerView) {
            ((XServerView) xServerView).nativeSetScreenEffects(safe);
        } else if (xServerView instanceof com.winlator.cmod.widget.NativeX11View) {
            ((com.winlator.cmod.widget.NativeX11View) xServerView).setScreenEffects(safe);
        }
    }

    private int displayXUpscalerSessionMode = -1;
    private float displayXUpscalerSessionSharpness = -1f;

    public int getDisplayXUpscalerMode() {
        if (displayXUpscalerSessionMode >= 0) return displayXUpscalerSessionMode;
        int mode = shortcut != null ? shortcut.getRendererFilterMode()
                : (container != null ? container.getRendererFilterMode() : 0);
        return (mode == 2 || mode == 3 || mode == 4 || mode == 6) ? mode : 0;
    }

    public float getDisplayXUpscalerSharpness() {
        if (displayXUpscalerSessionSharpness >= 0f) return displayXUpscalerSessionSharpness;
        try {
            String saved = getGraphicsPreference("graphicsSharpness");
            if (!saved.isEmpty()) {
                float v = Float.parseFloat(saved);
                if (Float.isFinite(v)) return Math.max(0f, Math.min(1f, v / 100f));
            }
        } catch (NumberFormatException ignored) {}
        float value = preferences.getFloat("displayx_upscaler_sharpness", 0.5f);
        return Float.isFinite(value) ? Math.max(0f, Math.min(1f, value)) : 0.5f;
    }

    public void setDisplayXUpscalerMode(int mode) {
        setDisplayXUpscalerMode(mode, true);
    }

    private void setDisplayXUpscalerMode(int mode, boolean persist) {
        int safe = (mode == 2 || mode == 3 || mode == 4 || mode == 6) ? mode : 0;
        displayXUpscalerSessionMode = safe;
        if (persist) {
            preferences.edit().putInt("displayx_upscaler_mode", safe).apply();
            if (shortcut != null) {
                shortcut.setRendererFilterMode(safe);
                shortcut.saveData();
            } else if (container != null) {
                container.setRendererFilterMode(safe);
                container.saveData();
            }
        }
        float sharp = getDisplayXUpscalerSharpness();
        if (xServerView instanceof XServerView) {
            ((XServerView) xServerView).nativeSetUpscaler(safe, sharp);
        } else if (xServerView instanceof com.winlator.cmod.widget.NativeX11View) {
            com.winlator.cmod.widget.NativeX11View n = (com.winlator.cmod.widget.NativeX11View) xServerView;
            n.setSharpness(sharp);
            n.setFilterMode(safe);
        }
        if (modernSidebar != null) modernSidebar.onRuntimeStatusChanged();
    }

    public void setDisplayXUpscalerSharpness(float sharpness) {
        float safe = Float.isFinite(sharpness) ? Math.max(0f, Math.min(1f, sharpness)) : 0.5f;
        displayXUpscalerSessionSharpness = safe;
        preferences.edit().putFloat("displayx_upscaler_sharpness", safe).apply();
        String pct = String.valueOf(Math.round(safe * 100f));
        if (shortcut != null) {
            shortcut.putExtra("graphicsSharpness", pct);
            shortcut.saveData();
        } else if (container != null) {
            container.putExtra("graphicsSharpness", pct);
            container.saveData();
        }
        int mode = getDisplayXUpscalerMode();
        if (xServerView instanceof XServerView) {
            ((XServerView) xServerView).nativeSetUpscaler(mode, safe);
        } else if (xServerView instanceof com.winlator.cmod.widget.NativeX11View) {
            ((com.winlator.cmod.widget.NativeX11View) xServerView).setSharpness(safe);
        }
    }

    public int getVulkanPostFXMode() {
        int fallback = safeParseInt(getGraphicsPreference("graphicsPostFXMode"));
        return Math.max(0, Math.min(21, preferences.getInt("vulkan_postfx_mode", fallback)));
    }

    public void setVulkanPostFXMode(int mode) {
        int safe = Math.max(0, Math.min(21, mode));
        preferences.edit().putInt("vulkan_postfx_mode", safe).apply();
        if (xServerView instanceof VulkanRendererControls) {
            VulkanRendererControls vk = (VulkanRendererControls) xServerView;
            if (safe > 0) {
                vk.setSharpness(getVulkanPostFXStrength());
            }
            vk.setPostFXMode(safe);
        }
        if (safe <= 4) {
            Spinner spPostFX = findViewById(R.id.SPPostFXMode);
            if (spPostFX != null && spPostFX.getAdapter() != null && safe < spPostFX.getAdapter().getCount()) {
                spPostFX.setSelection(safe, false);
            }
        }
    }

    public float getVulkanPostFXStrength() {
        return Math.max(0f, Math.min(1f, preferences.getFloat("vulkan_postfx_strength", 0.65f)));
    }

    public void setVulkanPostFXStrength(float strength) {
        float safe = Math.max(0f, Math.min(1f, strength));
        preferences.edit().putFloat("vulkan_postfx_strength", safe).apply();
        if (xServerView instanceof VulkanRendererControls) {
            ((VulkanRendererControls) xServerView).setSharpness(safe);
        }
    }

    public int getTonemapCurve() {
        return Math.max(0, Math.min(2, preferences.getInt("tonemap_curve_v2", 0)));
    }

    public float getTonemapBrightness() {
        return Math.max(-0.5f, Math.min(0.5f, preferences.getFloat("tonemap_brightness", 0f)));
    }

    public float getTonemapExposure() {
        return Math.max(-2f, Math.min(2f, preferences.getFloat("tonemap_exposure_v2", 0f)));
    }

    public float getTonemapContrast() {
        return Math.max(0.5f, Math.min(1.5f, preferences.getFloat("tonemap_contrast_v2", 1f)));
    }

    public float getTonemapSaturation() {
        return Math.max(0f, Math.min(2f, preferences.getFloat("tonemap_saturation_v2", 1f)));
    }

    public float getTonemapGamma() {
        return Math.max(0.5f, Math.min(2f, preferences.getFloat("tonemap_gamma_v2", 1f)));
    }

    public boolean getTonemapInvertColors() {
        return preferences.getBoolean("tonemap_invert_colors", false);
    }

    public void setTonemapInvertColors(boolean invert) {
        preferences.edit().putBoolean("tonemap_invert_colors", invert).apply();
        applyTonemapValues(
                getTonemapCurve(),
                getTonemapBrightness(),
                getTonemapExposure(),
                getTonemapContrast(),
                getTonemapSaturation(),
                getTonemapGamma());
    }

    public void applyTonemapValues(int curve, float brightness, float exposure, float contrast, float saturation, float gamma) {
        int c = Math.max(0, Math.min(2, curve));
        float b = Math.max(-0.5f, Math.min(0.5f, brightness));
        float e = Math.max(-2f, Math.min(2f, exposure));
        float con = Math.max(0.5f, Math.min(1.5f, contrast));
        float sat = Math.max(0f, Math.min(2f, saturation));
        float gam = Math.max(0.5f, Math.min(2f, gamma));
        boolean invert = getTonemapInvertColors();
        preferences.edit()
                .putInt("tonemap_curve_v2", c)
                .putFloat("tonemap_brightness", b)
                .putFloat("tonemap_exposure_v2", e)
                .putFloat("tonemap_contrast_v2", con)
                .putFloat("tonemap_saturation_v2", sat)
                .putFloat("tonemap_gamma_v2", gam)
                .apply();
        int packedCurve = c | (invert ? 0x100 : 0);
        if (xServerView instanceof XServerView) {
            ((XServerView) xServerView).nativeSetTonemap(packedCurve, b, e, con, sat, gam);
        } else if (xServerView instanceof com.winlator.cmod.widget.NativeX11View) {
            ((com.winlator.cmod.widget.NativeX11View) xServerView).setTonemap(packedCurve, b, e, con, sat, gam);
        }
    }

    private int activeSidebarItemId = R.id.BTItemFPS;
    private int activeSidebarPanelId = R.id.LLSubFPS;

    private final int[] sidebarPanelIds = {
        R.id.LLSubInput,
        R.id.LLSubMouse,
        R.id.LLSubFPS,
        R.id.LLSubGraphics,
        R.id.LLSubScreen,
        R.id.LLSubTaskManager
    };

    private final int[] sidebarItemIds = {
        R.id.BTItemInput,
        R.id.BTItemMouse,
        R.id.BTItemFPS,
        R.id.BTItemGraphics,
        R.id.BTItemScreen,
        R.id.BTItemTaskManager
    };

    public void closeLegacySidebarPanels() {
        hideAllSidebarPanels();
    }

    private void hideAllSidebarPanels() {
        if (taskManagerSidebar != null) taskManagerSidebar.stop();
        for (int panelId : sidebarPanelIds) {
            View panel = findViewById(panelId);
            if (panel != null) panel.setVisibility(View.GONE);
        }
    }

    private void setSidebarActiveItem(int activeId) {
        float density = getResources().getDisplayMetrics().density;
        for (int itemId : sidebarItemIds) {
            View item = findViewById(itemId);
            if (item == null) continue;
            if (itemId == activeId) {
                GradientDrawable background = new GradientDrawable();
                background.setColor(Color.parseColor("#0F2D42"));
                background.setStroke((int) (1.1f * density), Color.parseColor("#0288D1"));
                background.setCornerRadius(density * 15);
                item.setBackground(background);
                item.animate().scaleX(1.025f).scaleY(1.025f).setDuration(105).start();
            } else {
                TypedValue outValue = new TypedValue();
                getTheme().resolveAttribute(android.R.attr.selectableItemBackground, outValue, true);
                item.setBackgroundResource(outValue.resourceId);
                item.animate().scaleX(1.0f).scaleY(1.0f).setDuration(90).start();
            }
        }
    }

    private void openSidebarPanel(int parentId, int subId) {
        hideAllSidebarPanels();
        View sub = findViewById(subId);
        if (sub != null) {
            sub.setVisibility(View.VISIBLE);
            if (modernSidebar != null) {
                // The old sidebar is only a binding tree under Compose. Avoid
                // invisible animations and drawing invalidations on its panels.
                sub.animate().cancel();
                sub.setAlpha(1.0f);
                sub.setTranslationX(0.0f);
            } else {
                float density = getResources().getDisplayMetrics().density;
                sub.setAlpha(0.0f);
                sub.setTranslationX(-8.0f * density);
                sub.animate().alpha(1.0f).translationX(0.0f).setDuration(130).start();
            }
        }
        // This updates hidden old rail buttons; Compose owns its own rail.
        if (modernSidebar == null) setSidebarActiveItem(parentId);
        if (parentId != R.id.BTItemMouse && parentId != R.id.BTItemPause) {
            activeSidebarItemId = parentId;
            activeSidebarPanelId = subId;
        }
    }

    private void toggleOnClick(int parentId, int subId) {
        View parent = findViewById(parentId);
        View sub = findViewById(subId);
        if (parent != null && sub != null) {
            parent.setOnClickListener(v -> openSidebarPanel(parentId, subId));
        }
    }

    private ArrayAdapter<String> createSidebarSpinnerAdapter(String[] items) {
        return createSidebarSpinnerAdapter(items, null);
    }

    private ArrayAdapter<String> createSidebarSpinnerAdapter(String[] items, int[] labels) {
        return new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
            @Nullable
            @Override
            public String getItem(int position) {
                return labels != null && labels[position] != 0
                        ? getString(labels[position]) : super.getItem(position);
            }

            @NonNull
            @Override
            public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView view = (TextView) super.getView(position, convertView, parent);
                view.setTextColor(Color.parseColor("#EEF7FF"));
                view.setTextSize(14);
                view.setSingleLine(true);
                return view;
            }

            @Override
            public View getDropDownView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                TextView view = (TextView) super.getDropDownView(position, convertView, parent);
                view.setTextColor(Color.parseColor("#EEF7FF"));
                view.setBackgroundColor(Color.parseColor("#0E2231"));
                view.setTextSize(14);
                return view;
            }
        };
    }

    public void refreshSidebarControls() {
        if (modernSidebar != null) modernSidebar.onRuntimeStatusChanged();
    }

    private void setupSidebarHudControls() {
        Switch       swHudMaster     = findViewById(R.id.SWHudMaster);
        Spinner      spHudStyle      = findViewById(R.id.SPHudStyle);
        LinearLayout llHudStyleRow   = findViewById(R.id.LLHudStyleRow);
        LinearLayout llModernOptions = findViewById(R.id.LLModernHudOptions);
        CheckBox     cbFps           = findViewById(R.id.CBHudFps);
        CheckBox     cbGpu           = findViewById(R.id.CBHudGpu);
        CheckBox     cbCpuRam        = findViewById(R.id.CBHudCpuRam);
        CheckBox     cbRam           = findViewById(R.id.CBHudRam);
        CheckBox     cbBattTemp      = findViewById(R.id.CBHudBattTemp);
        CheckBox     cbRenderer      = findViewById(R.id.CBHudRenderer);
        SeekBar      sbScale         = findViewById(R.id.SBHudScale);
        SeekBar      sbAlpha         = findViewById(R.id.SBHudAlpha);
        View         btResetHud      = findViewById(R.id.BTResetHud);

        int currentMode = getHudMode();
        boolean hudOn = currentMode != 0;
        // An off HUD has no selected style yet; the first activation uses Modern.
        boolean isModern = currentMode != 1;

        if (spHudStyle != null) {
            ArrayAdapter<String> styleAdapter = createSidebarSpinnerAdapter(new String[]{"Classic", "Modern", "Complete"}, new int[]{R.string.ui_classic, R.string.ui_modern, R.string.hud_complete});
            styleAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spHudStyle.setAdapter(styleAdapter);
            spHudStyle.setSelection(currentMode == 3 ? 2 : isModern ? 1 : 0, false);
        }
        if (llHudStyleRow  != null) llHudStyleRow.setVisibility(hudOn ? View.VISIBLE : View.GONE);
        if (llModernOptions != null) llModernOptions.setVisibility(hudOn && isModern ? View.VISIBLE : View.GONE);

        bindCompleteHudOptions(currentMode);
        if (modernHud != null) {
            syncModernHudSidebarUI(cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer, sbScale, sbAlpha);
        }
        if (sbScale != null) sbScale.setOnValueChangeListener((sb, v, isFinal) -> {
            if (modernHud != null) modernHud.setHudScale(1f + (v - 50f) / 50f, isFinal);
        });
        if (sbAlpha != null) sbAlpha.setOnValueChangeListener((sb, v, isFinal) -> {
            if (modernHud != null) modernHud.setHudAlpha(v / 100f, isFinal);
        });
        if (btResetHud != null) btResetHud.setOnClickListener(v -> {
            if (swHudMaster != null && swHudMaster.isChecked() && spHudStyle != null && spHudStyle.getSelectedItemPosition() >= 1) {
                if (modernHud != null) {
                    modernHud.forceReset();
                    syncModernHudSidebarUI(cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer, sbScale, sbAlpha);
                }
            }
        });

        if (swHudMaster != null) {
            swHudMaster.setChecked(hudOn);
            swHudMaster.setOnCheckedChangeListener((btn, checked) -> {
                int style = resolveSelectedStyle(spHudStyle);
                if (checked) {
                    enableHudLazily(style);
                    if (llHudStyleRow  != null) llHudStyleRow.setVisibility(View.VISIBLE);
                    if (llModernOptions != null)
                        llModernOptions.setVisibility(style >= 2 ? View.VISIBLE : View.GONE);
                    if (style >= 2 && modernHud != null) {
                        syncModernHudSidebarUI(cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer, sbScale, sbAlpha);
                    }
                    saveHudModeToContainer(style);
                } else {
                    if (classicHud != null) classicHud.disableByUser();
                    if (modernHud  != null) modernHud.disableByUser();
                    if (llHudStyleRow  != null) llHudStyleRow.setVisibility(View.GONE);
                    if (llModernOptions != null) llModernOptions.setVisibility(View.GONE);
                    saveHudModeToContainer(0);
                }
            });
        }

        if (spHudStyle != null) {
            spHudStyle.post(() -> spHudStyle.setOnItemSelectedListener(
                new AdapterView.OnItemSelectedListener() {
                    @Override
                    public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                        if (swHudMaster == null || !swHudMaster.isChecked()) return;
                        int newStyle = pos + 1;
                        if (classicHud != null) classicHud.disableByUser(false);
                        if (modernHud  != null) modernHud.disableByUser(false);
                        enableHudLazily(newStyle);
                        if (llModernOptions != null)
                            llModernOptions.setVisibility(newStyle >= 2 ? View.VISIBLE : View.GONE);
                        if (newStyle >= 2 && modernHud != null) {
                            syncModernHudSidebarUI(cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer, sbScale, sbAlpha);
                        }
                        saveHudModeToContainer(newStyle);
                    }
                    @Override public void onNothingSelected(AdapterView<?> p) {}
                }
            ));
        }
    }

    private void syncModernHudSidebarUI(CheckBox cbFps, CheckBox cbGpu, CheckBox cbCpuRam,
                                        CheckBox cbRam, CheckBox cbBattTemp,
                                        CheckBox cbRenderer, SeekBar sbScale, SeekBar sbAlpha) {
        if (modernHud == null) return;
        // Detach legacy listeners before reflecting preferences into the controls.
        for (CheckBox box : new CheckBox[]{cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer}) {
            if (box != null) box.setOnCheckedChangeListener(null);
        }
        modernHud.syncCheckboxes(cbFps, cbGpu, cbCpuRam, cbBattTemp, cbRenderer, cbRam);
        bindModernHudCheckboxes(cbFps, cbGpu, cbCpuRam, cbRam, cbBattTemp, cbRenderer);
        if (sbScale != null) sbScale.setValue((modernHud.getHudScale() - 1f) * 50f + 50f);
        if (sbAlpha != null) sbAlpha.setValue(modernHud.getHudAlpha() * 100f);
    }

    private void enableHudLazily(int style) {
        FrameLayout rootView = findViewById(R.id.FLXServerDisplay);
        if (rootView == null || xServerView == null) return;
        final XServerRendererView renderer = xServerView;

        boolean rendererAlreadyActive = (activeRendererWindowId != -1);
        android.view.View completeOptions = findViewById(R.id.LLModernHudOptions);
        if (completeOptions instanceof android.view.ViewGroup) {
            android.view.View metrics = ((android.view.ViewGroup) completeOptions).findViewWithTag("winz-hud-options-v2");
            if (metrics != null) metrics.setVisibility(style == 3 ? View.GONE : View.VISIBLE);
            android.view.View button = ((android.view.ViewGroup) completeOptions).findViewWithTag("complete-options");
            if (button != null) button.setVisibility(style == 3 ? View.VISIBLE : View.GONE);
        }
        if (style >= 2) {
            if (modernHud == null) {
                modernHud = new WinlatorHUD(this);
                modernHud.setCompleteStyle(getHudMode() == 3);
                modernHud.setVisibility(View.GONE);
                rootView.addView(modernHud);
                if (isDisplayXEnabled() && renderer instanceof XServerView) {
                    modernHud.setFrameGenerationSource(((XServerView) renderer).getDisplayXFrameGenControls());
                }
                if (rendererAlreadyActive) {

                    frameRatingWindowId = activeRendererWindowId;
                    renderer.setFpsWindowId(frameRatingWindowId);

                    final String name = lastRendererName;
                    modernHud.onRendererDetected(name);
                }
            }
            modernHud.setCompleteStyle(style == 3);
            bindCompleteHudOptions(style);
            renderer.setFrameRating(modernHud);
            modernHud.enableByUser();
        } else {
            if (classicHud == null) {
                classicHud = new FrameRating(this, graphicsDriverConfig);
                classicHud.setVisibility(View.GONE);
                rootView.addView(classicHud);
                if (isDisplayXEnabled() && renderer instanceof XServerView) {
                    classicHud.setFrameGenerationSource(((XServerView) renderer).getDisplayXFrameGenControls());
                }
                if (rendererAlreadyActive) {
                    frameRatingWindowId = activeRendererWindowId;
                    renderer.setFpsWindowId(frameRatingWindowId);
                    runOnUiThread(() -> classicHud.update());
                }
            }
            renderer.setFrameRating(classicHud);
            classicHud.enableByUser();
        }
    }

    private void bindCompleteHudOptions(int style) {
        android.widget.LinearLayout options = findViewById(R.id.LLModernHudOptions);
        if (options == null) return;
        android.view.View old = options.findViewWithTag("complete-options");
        if (old != null) options.removeView(old);
        if (style == 3 && modernHud != null) options.addView(new com.winlator.cmod.ui.CompleteHudOptions(this, modernHud), 0);
    }

    private void bindModernHudCheckboxes(CheckBox cbFps, CheckBox cbGpu, CheckBox cbCpuRam,
            CheckBox cbRam, CheckBox cbBattTemp, CheckBox cbRenderer) {
        if (modernHud == null) return;
        if (cbFps      != null) cbFps.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(0, v));
        if (cbGpu      != null) cbGpu.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(2, v));
        if (cbCpuRam   != null) cbCpuRam.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(3, v));
        if (cbRam      != null) cbRam.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(7, v));
        if (cbBattTemp != null) cbBattTemp.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(4, v));
        if (cbRenderer != null) cbRenderer.setOnCheckedChangeListener((b, v) -> modernHud.toggleElement(6, v));
    }

    private int resolveSelectedStyle(Spinner spHudStyle) {
        if (spHudStyle == null) return 2;
        return spHudStyle.getSelectedItemPosition() + 1;
    }

    private void saveHudModeToContainer(int mode) {
        if (container == null) return;
        if (shortcut != null) {
            shortcut.putExtra("hudMode", String.valueOf(mode));
            shortcut.saveData();
        } else {
            container.putExtra("hudMode", String.valueOf(mode));
            container.setShowFPS(mode != 0);
            container.saveData();
        }
        if (xServerView instanceof com.winlator.cmod.widget.NativeX11View) {
            ((com.winlator.cmod.widget.NativeX11View) xServerView).setHudMode(mode);
        }
        if (xServerView instanceof XServerView) {
            ((XServerView) xServerView).setShowFPS(mode != 0);
        }
    }

    private String getGraphicsPreference(String key) {
        if ("graphicsFilterMode".equals(key)) return String.valueOf(
            shortcut != null ? shortcut.getRendererFilterMode() : container != null ? container.getRendererFilterMode() : 0);
        String fallback = container != null ? container.getExtra(key) : "";
        return shortcut != null ? shortcut.getExtra(key, fallback) : fallback;
    }

    private void saveSidebarFrameGeneration(boolean enabled) {
        String value = enabled ? "1" : "0";
        if (shortcut != null) {
            shortcut.putExtra("frameGen", value);
            shortcut.saveData();
        } else if (container != null) {
            container.putExtra("frameGen", value);
            container.saveData();
        }
    }

    private void saveSidebarFrameGenerationEngine(String engine, boolean enabled) {
        String value = enabled ? "1" : "0";
        if (shortcut != null) {
            shortcut.putExtra("frameGenEngine", engine);
            shortcut.putExtra("frameGen", value);
            shortcut.saveData();
        } else if (container != null) {
            container.putExtra("frameGenEngine", engine);
            container.putExtra("frameGen", value);
            container.saveData();
        }
    }

    private void awaitSidebarFrameGeneration(VulkanRendererControls renderer,
            java.util.function.Consumer<Boolean> completion) {
        final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
        final long deadline = android.os.SystemClock.uptimeMillis() + 5000L;
        handler.post(new Runnable() {
            @Override public void run() {
                if (isFinishing() || isDestroyed() || xServerView != renderer) return;
                boolean pending = renderer instanceof com.winlator.cmod.widget.NativeX11View &&
                    ((com.winlator.cmod.widget.NativeX11View) renderer).isFrameGenerationTransitionPending();
                if (!pending) completion.accept(true);
                else if (android.os.SystemClock.uptimeMillis() >= deadline) completion.accept(false);
                else handler.postDelayed(this, 50L);
            }
        });
    }

    private void switchSidebarFrameGeneration(VulkanRendererControls renderer, String next,
            java.util.function.Consumer<Boolean> completion) {
        final String previous = renderer.getFrameGenerationEngine();
        final boolean wasEnabled = renderer.isFrameGenerationRequested() ||
            renderer.isFrameGenerationEnabled();
        if (next.equals(previous)) {
            completion.accept(true);
            return;
        }
        // An inactive LSFG selection is allowed without shaders, just like the editor.
        if (wasEnabled && "lsfg".equals(next) &&
                LosslessScaling.getStatus(this, true) != LosslessScaling.STATUS_OK) {
            completion.accept(false);
            return;
        }

        // The old engine must be fully disabled before changing its ID. The
        // native X11 worker drains GPU submissions before acknowledging this.
        if (!renderer.setFrameGenerationEnabled(false)) {
            completion.accept(false);
            return;
        }
        awaitSidebarFrameGeneration(renderer, stopped -> {
            if (!stopped || renderer.isFrameGenerationEnabled()) {
                renderer.setFrameGenerationEnabled(false);
                completion.accept(false);
                return;
            }
            renderer.setFrameGenerationEngine(next);
            if (!next.equals(renderer.getFrameGenerationEngine())) {
                if (wasEnabled) renderer.setFrameGenerationEnabled(true);
                completion.accept(false);
                return;
            }
            if (!wasEnabled) {
                completion.accept(true);
                return;
            }
            boolean requested = renderer.setFrameGenerationEnabled(true);
            awaitSidebarFrameGeneration(renderer, applied -> {
                if (requested && applied && renderer.isFrameGenerationEnabled()) {
                    completion.accept(true);
                    return;
                }
                // Roll back only after the failed/new engine has drained.
                renderer.setFrameGenerationEnabled(false);
                awaitSidebarFrameGeneration(renderer, drained -> {
                    if (!drained || renderer.isFrameGenerationEnabled()) {
                        completion.accept(false);
                        return;
                    }
                    renderer.setFrameGenerationEngine(previous);
                    if (previous.equals(renderer.getFrameGenerationEngine()))
                        renderer.setFrameGenerationEnabled(true);
                    awaitSidebarFrameGeneration(renderer, restored -> {
                        if (!restored || !renderer.isFrameGenerationEnabled())
                            renderer.setFrameGenerationEnabled(false);
                        completion.accept(false);
                    });
                });
            });
        });
    }

    private void saveSidebarFrameGenerationSettings(int multiplier, int targetRate, int flowScale) {
        String[][] values = {
            {"frameGenMultiplier", String.valueOf(multiplier)},
            {"frameGenTargetRate", String.valueOf(targetRate)},
            {"frameGenFlowScale", String.valueOf(flowScale)}
        };
        if (shortcut != null) {
            for (String[] value : values) shortcut.putExtra(value[0], value[1]);
            shortcut.saveData();
        } else if (container != null) {
            for (String[] value : values) container.putExtra(value[0], value[1]);
            container.saveData();
        }
    }

    private void putActiveGameExtra(String key, String value) {
        if (shortcut != null) shortcut.putExtra(key, value);
        else if (container != null) container.putExtra(key, value);
    }

    private void saveSidebarGraphicsState() {
        if (!graphicsControlsReady || container == null) return;
        Switch enabled = findViewById(R.id.SWEnableFSR);
        Spinner upscaler = findViewById(R.id.SPUpscalerMode);
        Spinner postFx = findViewById(R.id.SPPostFXMode);
        Spinner fps = findViewById(R.id.SPNativeFPS);
        SeekBar sharpness = findViewById(R.id.SBSharpness);
        if (enabled == null || upscaler == null || postFx == null || sharpness == null) return;
        int existingFilter = shortcut != null ? shortcut.getRendererFilterMode() : container.getRendererFilterMode();
        int baseFilter = existingFilter <= 1 ? existingFilter : 0;
        int filter = enabled.isChecked() ? Math.max(0, upscaler.getSelectedItemPosition()) + 2 : baseFilter;
        if (shortcut != null) shortcut.setRendererFilterMode(filter);
        else container.setRendererFilterMode(filter);
        String[][] values = {
            {"graphicsPostFXMode", String.valueOf(Math.max(0, postFx.getSelectedItemPosition()))},
            {"graphicsSharpness", String.valueOf(sharpness.getValue())},
            {"graphicsColorMode", "0"}
        };
        // The modern FPS control owns nativeFpsLimit. Its replacement spinner
        // is absent, so do not create an "Off" override of the container preset.
        if (fps != null) {
            String preset = String.valueOf(Math.max(0, fps.getSelectedItemPosition()));
            if (shortcut != null) shortcut.putExtra("graphicsFpsPreset", preset);
            else container.putExtra("graphicsFpsPreset", preset);
        }
        for (String[] value : values) {
            if (shortcut != null) shortcut.putExtra(value[0], value[1]);
            else container.putExtra(value[0], value[1]);
        }
        if (shortcut != null) shortcut.saveData();
        else container.saveData();
    }

    private boolean supportsVulkanRendererEffects() {
        return xServerView instanceof VulkanRendererControls && (!(xServerView instanceof com.winlator.cmod.widget.NativeX11View)
                || ((com.winlator.cmod.widget.NativeX11View) xServerView).isVulkanBackend());
    }

    private void setupSidebarEffectComposerAndTonemap(final XServerView nativeRenderer,
                                                      final com.winlator.cmod.widget.NativeX11View nativeX11) {
        final View effectCard = findViewById(R.id.LLEffectComposerCard);
        final View tonemapCard = findViewById(R.id.LLManualTonemapCard);
        if (effectCard != null) effectCard.setVisibility(View.GONE);
        if (tonemapCard != null) tonemapCard.setVisibility(View.GONE);
        final String xppBackend = nativeX11 != null ? nativeX11.getBackendName() : null;
        final boolean isXppEffectComposer = "DisplayX".equals(xppBackend) || "EGL".equals(xppBackend);
        if (nativeRenderer == null && !isXppEffectComposer) return;

        // ModernSidebarHost renders the cohesive Compose Screen panel directly; here we only
        // push persisted values to the native EffectComposer on session start.
        final String savedCsv = getSidebarScreenEffectsCsv();
        if (!savedCsv.isEmpty()) setSidebarScreenEffectsCsv(savedCsv, false);
        final int savedUpscaler = getDisplayXUpscalerMode();
        if (savedUpscaler != 0) setDisplayXUpscalerMode(savedUpscaler, false);
        applyTonemapValues(
                getTonemapCurve(),
                getTonemapBrightness(),
                getTonemapExposure(),
                getTonemapContrast(),
                getTonemapSaturation(),
                getTonemapGamma());
    }

    private void setupSidebarGraphicsControls() {
        final boolean isVulkanRenderer = supportsVulkanRendererEffects();
        final boolean isDisplayXRenderer = isDisplayXEnabled();

        View reshadePanel = findViewById(R.id.LLSubReshade);
        View postFxDivider = findViewById(R.id.VPostFXDivider);
        View postFxOptions = findViewById(R.id.LLPostFXOptions);

        if (reshadePanel != null) {
            reshadePanel.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        }
        if (postFxDivider != null) {
            postFxDivider.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        }
        if (postFxOptions != null) {
            postFxOptions.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        }

        final XServerRendererView renderer = xServerView;
        final VulkanRendererControls vkRenderer = isVulkanRenderer && renderer instanceof VulkanRendererControls
                ? (VulkanRendererControls) renderer : null;
        final XServerView nativeRenderer = renderer instanceof XServerView ? (XServerView) renderer : null;
        final com.winlator.cmod.widget.NativeX11View nativeX11 =
                renderer instanceof com.winlator.cmod.widget.NativeX11View
                        ? (com.winlator.cmod.widget.NativeX11View) renderer : null;
        final VulkanRendererControls fgControls = vkRenderer != null
                ? vkRenderer
                : (isDisplayXRenderer
                    ? (nativeX11 != null ? nativeX11
                        : (nativeRenderer != null ? nativeRenderer.getDisplayXFrameGenControls() : null))
                    : null);
        final boolean showFrameGen = fgControls != null;

        setupSidebarEffectComposerAndTonemap(nativeRenderer, nativeX11);

        Spinner spNativeFPS        = findViewById(R.id.SPNativeFPS);
        View    llStandardOptions  = findViewById(R.id.LLStandardOptions);
        Switch  swEnableFSR        = findViewById(R.id.SWEnableFSR);
        Spinner spUpscalerMode     = findViewById(R.id.SPUpscalerMode);
        View    lblSharpnessHeader = findViewById(R.id.LBLSharpnessHeader);
        SeekBar sbSharpness        = findViewById(R.id.SBSharpness);
        Spinner spPostFXMode       = findViewById(R.id.SPPostFXMode);
        Spinner spColorMode        = findViewById(R.id.SPColorMode);
        View    btSaveGraphicsPreset = findViewById(R.id.BTSaveGraphicsPreset);
        View    llFrameGenOptions  = findViewById(R.id.LLFrameGenOptions);
        Switch  swEnableFrameGen   = findViewById(R.id.SWEnableFrameGen);
        Spinner spFrameGenEngine = findViewById(R.id.SPFrameGenEngine);
        final boolean[] switchingFrameGen = {false};
        java.util.function.Function<String, String> frameGenLabel = engine -> {
            if ("zerofg".equals(engine)) return "ZeroFG Frame Generation";
            if ("wfg".equals(engine)) return "WFG Frame Generation";
            return getString(R.string.sidebar_lsfg_frame_generation);
        };
        if (swEnableFrameGen != null && fgControls != null) {
            swEnableFrameGen.setTag(null);
            swEnableFrameGen.setText(frameGenLabel.apply(fgControls.getFrameGenerationEngine()));
        }
        View    llFrameGenSettings = findViewById(R.id.LLFrameGenSettings);
        View    llFrameGenMultiplierSettings = findViewById(R.id.LLFrameGenMultiplierSettings);
        Spinner spFrameGenMode = findViewById(R.id.SPFrameGenMode);
        Spinner spFrameGenMultiplier = findViewById(R.id.SPFrameGenMultiplier);
        Spinner spFrameGenQuality = findViewById(R.id.SPFrameGenQuality);

        if (llFrameGenOptions != null)
            llFrameGenOptions.setVisibility(showFrameGen ? View.VISIBLE : View.GONE);
        if (spColorMode    != null) spColorMode.setVisibility(View.GONE);
        if (llStandardOptions != null) llStandardOptions.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        if (btSaveGraphicsPreset != null) btSaveGraphicsPreset.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
        if (nativeRenderer != null) {
            if (swEnableFSR        != null) swEnableFSR.setVisibility(View.GONE);
            if (spUpscalerMode     != null) spUpscalerMode.setVisibility(View.GONE);
            if (lblSharpnessHeader != null) lblSharpnessHeader.setVisibility(View.GONE);
            if (sbSharpness        != null) sbSharpness.setVisibility(View.GONE);
            if (spPostFXMode       != null) spPostFXMode.setVisibility(View.GONE);
        }

        final int[]    fpsValues = {0, 30, 60, 90, 120};
        final String[] fpsLabels = {getString(R.string.ui_off), "30 FPS", "60 FPS", "90 FPS", "120 FPS"};
        final int[] frameGenTargetValues = {-1, 0, 60, 90, 120, 144, 165};
        final String[] frameGenModeLabels = {
            getString(R.string.sidebar_automatic_display), getString(R.string.ui_fixed_multiplier), getString(R.string.sidebar_adaptive_1_d_fps, 60),
            getString(R.string.sidebar_adaptive_1_d_fps, 90), getString(R.string.sidebar_adaptive_1_d_fps, 120), getString(R.string.sidebar_adaptive_1_d_fps, 144),
            getString(R.string.sidebar_adaptive_1_d_fps, 165)
        };
        final int[] frameGenMultiplierValues = {2, 3, 4};
        final String[] frameGenMultiplierLabels = {"2x", "3x", "4x"};
        final int[] frameGenQualityValues = {40, 50, 70, 100};
        final String[] frameGenQualityLabels = {
            getString(R.string.ui_ultra_performance), getString(R.string.performance), getString(R.string.profile_balanced), getString(R.string.ui_quality)
        };

        if (spNativeFPS != null) {
            ArrayAdapter<String> a = createSidebarSpinnerAdapter(fpsLabels, new int[]{R.string.ui_off, 0, 0, 0, 0});
            a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spNativeFPS.setAdapter(a);
            String savedFps = getGraphicsPreference("graphicsFpsPreset");
            int savedFpsPos = safeParseInt(savedFps);
            if (savedFpsPos < 0 || savedFpsPos >= fpsLabels.length) savedFpsPos = 0;
            spNativeFPS.setSelection(savedFpsPos);
            int initialFpsLimit = savedFpsPos < fpsValues.length ? fpsValues[savedFpsPos] : 0;
            if (vkRenderer != null) vkRenderer.setFpsLimit(initialFpsLimit);
            if (nativeRenderer != null) nativeRenderer.setFpsLimit(initialFpsLimit);
            spNativeFPS.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                    if (llStandardOptions != null) llStandardOptions.setVisibility(isVulkanRenderer ? View.VISIBLE : View.GONE);
                    if (llFrameGenOptions != null)
                        llFrameGenOptions.setVisibility(showFrameGen ? View.VISIBLE : View.GONE);
                    int fpsLimit = pos < fpsValues.length ? fpsValues[pos] : 0;
                    if (!graphicsControlsReady) return;
                    if (shortcut != null) {
                        shortcut.putExtra("nativeFpsLimit", String.valueOf(fpsLimit));
                        shortcut.putExtra("nativeFpsLimiterEnabled", fpsLimit > 0 ? "1" : "0");
                    } else if (container != null) {
                        container.putExtra("nativeFpsLimit", String.valueOf(fpsLimit));
                        container.putExtra("nativeFpsLimiterEnabled", fpsLimit > 0 ? "1" : "0");
                    }
                    if (vkRenderer != null) vkRenderer.setFpsLimit(fpsLimit);
                    if (nativeRenderer != null) nativeRenderer.setFpsLimit(fpsLimit);
                    saveSidebarGraphicsState();
                    if (!isVulkanRenderer && container != null) {
                        if (shortcut != null) {
                            shortcut.putExtra("graphicsFpsPreset", String.valueOf(pos)); shortcut.saveData();
                        } else {
                            container.putExtra("graphicsFpsPreset", String.valueOf(pos)); container.saveData();
                        }
                    }
                }
                @Override public void onNothingSelected(AdapterView<?> p) {}
            });
        }

        if (btSaveGraphicsPreset != null) {
            btSaveGraphicsPreset.setOnClickListener(v -> {
                if (container == null) return;
                putActiveGameExtra("nativeFpsLimit", String.valueOf(com.winlator.cmod.widget.FpsLimitSettings.read(container, shortcut)));
                putActiveGameExtra("nativeFpsLimiterEnabled", com.winlator.cmod.widget.FpsLimitSettings.read(container, shortcut) > 0 ? "1" : "0");
                putActiveGameExtra("graphicsFpsPreset", null);
                if (vkRenderer != null) {
                    putActiveGameExtra("graphicsFilterMode", String.valueOf(swEnableFSR != null && swEnableFSR.isChecked()
                            ? (spUpscalerMode != null ? spUpscalerMode.getSelectedItemPosition() + 2 : 2) : 0));
                    putActiveGameExtra("graphicsSharpness",
                        String.valueOf(sbSharpness != null ? sbSharpness.getValue() : 50f));
                    putActiveGameExtra("graphicsPostFXMode",
                        String.valueOf(spPostFXMode != null ? spPostFXMode.getSelectedItemPosition() : 0));
                    putActiveGameExtra("graphicsColorMode", "0");
                }
                if (fgControls != null) {
                    int modePos = spFrameGenMode != null
                        ? spFrameGenMode.getSelectedItemPosition() : 1;
                    int multiplierPos = spFrameGenMultiplier != null
                        ? spFrameGenMultiplier.getSelectedItemPosition() : 0;
                    int qualityPos = spFrameGenQuality != null
                        ? spFrameGenQuality.getSelectedItemPosition() : 2;
                    modePos = Math.max(0, Math.min(frameGenTargetValues.length - 1, modePos));
                    multiplierPos = Math.max(0,
                        Math.min(frameGenMultiplierValues.length - 1, multiplierPos));
                    qualityPos = Math.max(0,
                        Math.min(frameGenQualityValues.length - 1, qualityPos));
                    String frameGenEnabledValue =
                        fgControls.isFrameGenerationRequested() ? "1" : "0";
                    String frameGenMultiplierValue =
                        String.valueOf(frameGenMultiplierValues[multiplierPos]);
                    String frameGenTargetValue =
                        String.valueOf(frameGenTargetValues[modePos]);
                    String frameGenQualityValue =
                        String.valueOf(frameGenQualityValues[qualityPos]);
                    putActiveGameExtra("frameGen", frameGenEnabledValue);
                    putActiveGameExtra("frameGenEngine", fgControls.getFrameGenerationEngine());
                    putActiveGameExtra("frameGenMultiplier", frameGenMultiplierValue);
                    putActiveGameExtra("frameGenTargetRate", frameGenTargetValue);
                    putActiveGameExtra("frameGenFlowScale", frameGenQualityValue);
                }
                if (shortcut != null) shortcut.saveData();
                else container.saveData();
                Toast.makeText(this, getString(R.string.sidebar_preset_saved), Toast.LENGTH_SHORT).show();
            });
        }

        if (fgControls != null) {
            if (spFrameGenMode != null) {
                ArrayAdapter<String> adapter = createSidebarSpinnerAdapter(frameGenModeLabels, new int[]{R.string.sidebar_automatic_display, R.string.ui_fixed_multiplier, R.string.sidebar_adaptive_60_fps, R.string.sidebar_adaptive_90_fps, R.string.sidebar_adaptive_120_fps, R.string.sidebar_adaptive_144_fps, R.string.sidebar_adaptive_165_fps});
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                spFrameGenMode.setAdapter(adapter);
                int selected = 1;
                int targetRate = fgControls.getFrameGenerationTargetRate();
                for (int i = 0; i < frameGenTargetValues.length; i++) {
                    if (frameGenTargetValues[i] == targetRate) {
                        selected = i;
                        break;
                    }
                }
                spFrameGenMode.setSelection(selected, false);
            }
            if (spFrameGenMultiplier != null) {
                ArrayAdapter<String> adapter = createSidebarSpinnerAdapter(frameGenMultiplierLabels);
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                spFrameGenMultiplier.setAdapter(adapter);
                int multiplier = Math.max(2, Math.min(4,
                    fgControls.getFrameGenerationMultiplier()));
                spFrameGenMultiplier.setSelection(multiplier - 2, false);
            }
            if (spFrameGenQuality != null) {
                ArrayAdapter<String> adapter = createSidebarSpinnerAdapter(frameGenQualityLabels, new int[]{R.string.ui_ultra_performance, R.string.performance, R.string.profile_balanced, R.string.ui_quality});
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                spFrameGenQuality.setAdapter(adapter);
                int flowScale = fgControls.getFrameGenerationFlowScale();
                int selected = 2;
                int smallestDistance = Integer.MAX_VALUE;
                for (int i = 0; i < frameGenQualityValues.length; i++) {
                    int distance = Math.abs(frameGenQualityValues[i] - flowScale);
                    if (distance < smallestDistance) {
                        selected = i;
                        smallestDistance = distance;
                    }
                }
                spFrameGenQuality.setSelection(selected, false);
            }

            java.util.function.Supplier<Integer> engineSelectionFor = () -> {
                if (!fgControls.isFrameGenerationRequested()) return 0;
                if (!isVulkanRenderer) return 1; // DisplayX: 0=Off, 1=ZeroFG
                String eng = fgControls.getFrameGenerationEngine();
                if ("wfg".equals(eng)) return 3;
                if ("lsfg".equals(eng)) return 2;
                return 1;
            };

            Runnable updateFrameGenVisibility = () -> {
                boolean enabled = swEnableFrameGen != null && swEnableFrameGen.isChecked();
                if (spFrameGenEngine != null && spFrameGenEngine.getAdapter() != null) {
                    int selection = engineSelectionFor.get();
                    if (spFrameGenEngine.getSelectedItemPosition() != selection)
                        spFrameGenEngine.setSelection(selection, false);
                }
                if (llFrameGenSettings != null)
                    llFrameGenSettings.setVisibility(enabled ? View.VISIBLE : View.GONE);
                int modePos = spFrameGenMode != null
                    ? spFrameGenMode.getSelectedItemPosition() : 1;
                boolean fixedMultiplier = modePos >= 0 &&
                    frameGenTargetValues[Math.min(modePos, frameGenTargetValues.length - 1)] == 0;
                if (llFrameGenMultiplierSettings != null)
                    llFrameGenMultiplierSettings.setVisibility(
                        enabled && fixedMultiplier ? View.VISIBLE : View.GONE);
            };
            Runnable applyFrameGenSettings = () -> {
                if (switchingFrameGen[0] || swEnableFrameGen == null || !swEnableFrameGen.isChecked()) return;
                int modePos = spFrameGenMode != null
                    ? spFrameGenMode.getSelectedItemPosition() : 1;
                int multiplierPos = spFrameGenMultiplier != null
                    ? spFrameGenMultiplier.getSelectedItemPosition() : 0;
                int qualityPos = spFrameGenQuality != null
                    ? spFrameGenQuality.getSelectedItemPosition() : 2;
                modePos = Math.max(0, Math.min(frameGenTargetValues.length - 1, modePos));
                multiplierPos = Math.max(0,
                    Math.min(frameGenMultiplierValues.length - 1, multiplierPos));
                qualityPos = Math.max(0,
                    Math.min(frameGenQualityValues.length - 1, qualityPos));
                fgControls.setFrameGenerationSettings(
                    frameGenMultiplierValues[multiplierPos], frameGenTargetValues[modePos],
                    frameGenQualityValues[qualityPos]);
            };

            // Opening the sidebar must not overwrite inherited or saved preferences.
            final int[] previousFrameGenSelections = {
                spFrameGenMode != null ? spFrameGenMode.getSelectedItemPosition() : -1,
                spFrameGenMultiplier != null ? spFrameGenMultiplier.getSelectedItemPosition() : -1,
                spFrameGenQuality != null ? spFrameGenQuality.getSelectedItemPosition() : -1
            };
            Runnable onFrameGenSelectionChanged = () -> {
                int mode = spFrameGenMode != null ? spFrameGenMode.getSelectedItemPosition() : -1;
                int multiplier = spFrameGenMultiplier != null ? spFrameGenMultiplier.getSelectedItemPosition() : -1;
                int quality = spFrameGenQuality != null ? spFrameGenQuality.getSelectedItemPosition() : -1;
                if (mode == previousFrameGenSelections[0] &&
                    multiplier == previousFrameGenSelections[1] &&
                    quality == previousFrameGenSelections[2]) return;
                previousFrameGenSelections[0] = mode;
                previousFrameGenSelections[1] = multiplier;
                previousFrameGenSelections[2] = quality;
                if (swEnableFrameGen != null && swEnableFrameGen.isChecked()) {
                    applyFrameGenSettings.run();
                    saveSidebarFrameGenerationSettings(
                        fgControls.getFrameGenerationMultiplier(),
                        fgControls.getFrameGenerationTargetRate(),
                        fgControls.getFrameGenerationFlowScale());
                }
            };

            if (spFrameGenMode != null) {
                spFrameGenMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                    @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                        updateFrameGenVisibility.run();
                        onFrameGenSelectionChanged.run();
                    }
                    @Override public void onNothingSelected(AdapterView<?> p) {}
                });
            }
            AdapterView.OnItemSelectedListener applyFrameGenSelection =
                new AdapterView.OnItemSelectedListener() {
                    @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                        onFrameGenSelectionChanged.run();
                    }
                    @Override public void onNothingSelected(AdapterView<?> p) {}
                };
            if (spFrameGenMultiplier != null)
                spFrameGenMultiplier.setOnItemSelectedListener(applyFrameGenSelection);
            if (spFrameGenQuality != null)
                spFrameGenQuality.setOnItemSelectedListener(applyFrameGenSelection);

            if (swEnableFrameGen != null) {
                final boolean[] updatingFrameGenSwitch = {false};
                swEnableFrameGen.setOnCheckedChangeListener((button, checked) -> {
                    if (updatingFrameGenSwitch[0] || switchingFrameGen[0]) return;
                    String curEngine = fgControls.getFrameGenerationEngine();
                    boolean needsDll = !"wfg".equals(curEngine) && !"zerofg".equals(curEngine);
                    if (checked && needsDll && LosslessScaling.getStatus(this, true) !=
                            LosslessScaling.STATUS_OK) {
                        updatingFrameGenSwitch[0] = true;
                        swEnableFrameGen.setChecked(false);
                        updatingFrameGenSwitch[0] = false;
                        updateFrameGenVisibility.run();
                        Toast.makeText(this,
                            "Import a valid Lossless.dll in the container settings first.",
                            Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (!fgControls.setFrameGenerationEnabled(checked)) {
                        updatingFrameGenSwitch[0] = true;
                        swEnableFrameGen.setChecked(false);
                        updatingFrameGenSwitch[0] = false;
                        updateFrameGenVisibility.run();
                        Toast.makeText(this,
                            "zerofg".equals(curEngine)
                                ? "ZeroFG requires a Vulkan 1.3 driver."
                                : "Frame generation could not be enabled with the current Vulkan driver or surface.",
                            Toast.LENGTH_LONG).show();
                        return;
                    }
                    updateFrameGenVisibility.run();
                    if (checked) applyFrameGenSettings.run();
                    saveSidebarFrameGeneration(checked);
                    Log.i("XServerDisplayActivity",
                        fgControls.getFrameGenerationEngine() + " runtime toggle: " + (checked ? "enabled" : "disabled"));
                });
                fgControls.setOnFrameGenerationStateChangedListener(() -> {
                    if (switchingFrameGen[0]) return;
                    updatingFrameGenSwitch[0] = true;
                    swEnableFrameGen.setChecked(fgControls.isFrameGenerationRequested());
                    updatingFrameGenSwitch[0] = false;
                    updateFrameGenVisibility.run();
                    if (modernSidebar != null) modernSidebar.onRuntimeStatusChanged();
                });
                updatingFrameGenSwitch[0] = true;
                swEnableFrameGen.setChecked(fgControls.isFrameGenerationRequested());
                updatingFrameGenSwitch[0] = false;

                if (spFrameGenEngine != null) {
                    String[] engineLabels = isVulkanRenderer
                        ? new String[]{getString(R.string.ui_off), "ZeroFG", "LSFG", "WFG"}
                        : new String[]{getString(R.string.ui_off), "ZeroFG"};
                    ArrayAdapter<String> adapter = createSidebarSpinnerAdapter(engineLabels);
                    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                    spFrameGenEngine.setAdapter(adapter);
                    spFrameGenEngine.setSelection(engineSelectionFor.get(), false);
                    spFrameGenEngine.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                        @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                            if (switchingFrameGen[0]) return;
                            if (updatingFrameGenSwitch[0]) return;
                            if (pos == 0) {
                                swEnableFrameGen.setChecked(false);
                                saveSidebarFrameGeneration(false);
                                return;
                            }
                            if (!isVulkanRenderer) {
                                // DisplayX: pos 1 is ZeroFG.
                                swEnableFrameGen.setText(frameGenLabel.apply("zerofg"));
                                swEnableFrameGen.setChecked(true);
                                saveSidebarFrameGenerationEngine("zerofg", fgControls.isFrameGenerationRequested());
                                return;
                            }
                            String next = pos == 3 ? "wfg" : pos == 2 ? "lsfg" : "zerofg";
                            if (next.equals(fgControls.getFrameGenerationEngine())) {
                                swEnableFrameGen.setChecked(true);
                                return;
                            }
                            if (fgControls.isFrameGenerationRequested() && "lsfg".equals(next) &&
                                    LosslessScaling.getStatus(XServerDisplayActivity.this, true) != LosslessScaling.STATUS_OK) {
                                spFrameGenEngine.setSelection(engineSelectionFor.get(), false);
                                Toast.makeText(XServerDisplayActivity.this,
                                    "Import a valid Lossless.dll in the container settings first.",
                                    Toast.LENGTH_LONG).show();
                                return;
                            }
                            switchingFrameGen[0] = true;
                            View[] controls = {spFrameGenEngine, swEnableFrameGen, spFrameGenMode,
                                spFrameGenMultiplier, spFrameGenQuality, btSaveGraphicsPreset};
                            for (View control : controls) if (control != null) control.setEnabled(false);
                            switchSidebarFrameGeneration(fgControls, next, success -> {
                                String selected = fgControls.getFrameGenerationEngine();
                                boolean requested = fgControls.isFrameGenerationRequested();
                                updatingFrameGenSwitch[0] = true;
                                spFrameGenEngine.setSelection(engineSelectionFor.get(), false);
                                swEnableFrameGen.setText(frameGenLabel.apply(selected));
                                swEnableFrameGen.setChecked(requested);
                                updatingFrameGenSwitch[0] = false;
                                switchingFrameGen[0] = false;
                                for (View control : controls) if (control != null) control.setEnabled(true);
                                updateFrameGenVisibility.run();
                                if (success && !requested) swEnableFrameGen.setChecked(true);
                                saveSidebarFrameGenerationEngine(selected, fgControls.isFrameGenerationRequested());
                                if (modernSidebar != null) modernSidebar.onRuntimeStatusChanged();
                                if (!success) Toast.makeText(XServerDisplayActivity.this,
                                    R.string.sidebar_frame_generation_switch_failed, Toast.LENGTH_LONG).show();
                            });
                        }
                        @Override public void onNothingSelected(AdapterView<?> p) {}
                    });
                }
            }
            updateFrameGenVisibility.run();
        }

        if (vkRenderer == null || !isVulkanRenderer) return;

        final int baseFilterMode = Math.min(1, shortcut != null ? shortcut.getRendererFilterMode()
                : container != null ? container.getRendererFilterMode() : 0);
        String savedFilter = getGraphicsPreference("graphicsFilterMode");
        int initialFilter = savedFilter.isEmpty()
                ? (shortcut != null ? shortcut.getRendererFilterMode()
                    : container != null ? container.getRendererFilterMode() : 0)
                : safeParseInt(savedFilter);
        boolean fsrOn = initialFilter >= 2 && initialFilter <= 6;
        final String[] upscalerLabels = {"SGSR", "FSR", "Lanczos 2", getString(R.string.ui_color_boost), "LSR"};
        if (spUpscalerMode != null) {
            ArrayAdapter<String> a = createSidebarSpinnerAdapter(upscalerLabels, new int[]{0, 0, 0, R.string.ui_color_boost, 0});
            a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spUpscalerMode.setAdapter(a);
            spUpscalerMode.setSelection(fsrOn ? initialFilter - 2 : 0, false);
            spUpscalerMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                    if (swEnableFSR != null && swEnableFSR.isChecked())
                        vkRenderer.setFilterMode(pos + 2);
                    saveSidebarGraphicsState();
                }
                @Override public void onNothingSelected(AdapterView<?> p) {}
            });
        }

        String savedSharp = getGraphicsPreference("graphicsSharpness");
        float initSharp = 50f;
        try {
            float value = Float.parseFloat(savedSharp);
            if (Float.isFinite(value)) initSharp = Math.max(0f, Math.min(100f, value));
        } catch (NumberFormatException ignored) {}
        if (sbSharpness != null) {
            sbSharpness.setValue(initSharp);
            vkRenderer.setSharpness(initSharp / 100f);
            sbSharpness.setOnValueChangeListener((sb, v, isFinal) -> {
                vkRenderer.setSharpness(v / 100f);
                if (isFinal) saveSidebarGraphicsState();
            });
        }

        Runnable updateSharpnessVis = () -> {
            boolean upscalerChecked = swEnableFSR != null && swEnableFSR.isChecked();
            boolean dlsOn = spPostFXMode != null && spPostFXMode.getSelectedItemPosition() == 1;
            int vis = (upscalerChecked || dlsOn) ? View.VISIBLE : View.GONE;
            if (lblSharpnessHeader != null) lblSharpnessHeader.setVisibility(vis);
            if (sbSharpness        != null) sbSharpness.setVisibility(vis);
        };

        if (swEnableFSR != null) {
            swEnableFSR.setChecked(fsrOn);
            if (spUpscalerMode != null)
                spUpscalerMode.setVisibility(fsrOn ? View.VISIBLE : View.GONE);
            vkRenderer.setFilterMode(fsrOn
                    ? (spUpscalerMode != null ? spUpscalerMode.getSelectedItemPosition() + 2 : 2)
                    : baseFilterMode);
            swEnableFSR.setOnCheckedChangeListener((btn, checked) -> {
                if (spUpscalerMode != null)
                    spUpscalerMode.setVisibility(checked ? View.VISIBLE : View.GONE);
                vkRenderer.setFilterMode(checked
                    ? (spUpscalerMode != null ? spUpscalerMode.getSelectedItemPosition() + 2 : 2)
                    : baseFilterMode);
                updateSharpnessVis.run();
                saveSidebarGraphicsState();
            });
        }

        final String[] pfxLabels = {getString(R.string.none), "DLS", "CRT", "HDR", "Natural"};
        if (spPostFXMode != null) {
            ArrayAdapter<String> a = createSidebarSpinnerAdapter(pfxLabels, new int[]{R.string.none, 0, 0, 0, 0});
            a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spPostFXMode.setAdapter(a);

            String savedPFX = getGraphicsPreference("graphicsPostFXMode");
            int initPFX = safeParseInt(savedPFX);
            if (initPFX < 0 || initPFX >= pfxLabels.length) initPFX = 0;

            spPostFXMode.setSelection(initPFX, false);
            vkRenderer.setPostFXMode(initPFX);

            spPostFXMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                    vkRenderer.setPostFXMode(pos);
                    updateSharpnessVis.run();
                    saveSidebarGraphicsState();
                }
                @Override public void onNothingSelected(AdapterView<?> p) {}
            });
        }

        String savedPFXInit = getGraphicsPreference("graphicsPostFXMode");
        boolean dlsRestored = safeParseInt(savedPFXInit) == 1;
        int sharpVis = (fsrOn || dlsRestored) ? View.VISIBLE : View.GONE;
        if (lblSharpnessHeader != null) lblSharpnessHeader.setVisibility(sharpVis);
        if (sbSharpness        != null) sbSharpness.setVisibility(sharpVis);
        graphicsControlsReady = true;

    }

        private void setupSidebarInputControls() {
        if (inputControlsView == null || inputControlsManager == null) return;

        Spinner spInputControlsProfile = findViewById(R.id.SPInputControlsProfile);
        Switch swShowTouchscreenControls = findViewById(R.id.SWShowTouchscreenControls);
        Switch swEnableTimeout = findViewById(R.id.SWEnableTouchscreenTimeout);
        Switch swEnableHaptics = findViewById(R.id.SWEnableTouchscreenHaptics);
        View btInputControlsSettings = findViewById(R.id.BTInputControlsSettings);
        SeekBar sbControlsOpacity = findViewById(R.id.SBControlsOpacity);

        if (spInputControlsProfile == null)
            return;

        Runnable loadProfileSpinner = () -> {
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles(true);
            ArrayList<String> profileItems = new ArrayList<>();
            int selectedPosition = 0;
            profileItems.add("-- " + getString(R.string.disabled) + " --");
            for (int i = 0; i < profiles.size(); i++) {
                ControlsProfile profile = profiles.get(i);
                if (inputControlsView.getProfile() != null && profile.id == inputControlsView.getProfile().id)
                    selectedPosition = i + 1;
                profileItems.add(profile.getName());
            }

            int[] profileLabels = new int[profileItems.size()];
            profileLabels[0] = R.string.sidebar_disabled_profile;
            ArrayAdapter<String> adapter = createSidebarSpinnerAdapter(profileItems.toArray(new String[0]), profileLabels);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            spInputControlsProfile.setAdapter(adapter);
            spInputControlsProfile.setSelection(selectedPosition, false);
        };
        loadProfileSpinner.run();

        if (swShowTouchscreenControls != null)
            swShowTouchscreenControls.setChecked(inputControlsView.isShowTouchscreenControls());
        if (swEnableTimeout != null)
            swEnableTimeout.setChecked(preferences.getBoolean("touchscreen_timeout_enabled", false));
        if (swEnableHaptics != null)
            swEnableHaptics.setChecked(preferences.getBoolean("touchscreen_haptics_enabled", false));

        if (sbControlsOpacity != null) {
            sbControlsOpacity.setValue(preferences.getFloat("overlay_opacity", InputControlsView.DEFAULT_OVERLAY_OPACITY) * 100f);
            sbControlsOpacity.setOnValueChangeListener((sb, v, isFinal) -> {
                float opacity = v / 100f;
                if (isFinal) preferences.edit().putFloat("overlay_opacity", opacity).apply();
                inputControlsView.setOverlayOpacity(opacity);
                inputControlsView.invalidate();
            });
        }

        Runnable applySidebarInputControls = () -> {
            if (swShowTouchscreenControls != null) {
                boolean showControls = swShowTouchscreenControls.isChecked();
                inputControlsView.setShowTouchscreenControls(showControls);
                preferences.edit().putBoolean("show_touchscreen_controls_enabled", showControls).apply();
            }

            boolean isTimeoutEnabled = swEnableTimeout != null && swEnableTimeout.isChecked();
            boolean isHapticsEnabled = swEnableHaptics != null && swEnableHaptics.isChecked();
            SharedPreferences.Editor editor = preferences.edit();
            editor.putBoolean("touchscreen_timeout_enabled", isTimeoutEnabled);
            editor.putBoolean("touchscreen_haptics_enabled", isHapticsEnabled);
            editor.putInt("selected_profile_index", spInputControlsProfile.getSelectedItemPosition() - 1);
            editor.apply();

            int position = spInputControlsProfile.getSelectedItemPosition();
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles();
            ControlsProfile selectedProfile = null;
            if (position > 0 && position - 1 < profiles.size()) {
                selectedProfile = profiles.get(position - 1);
                showInputControls(selectedProfile);
            } else {
                hideInputControls();
            }
            persistControlsProfileToShortcut(selectedProfile);

            if (isTimeoutEnabled && inputControlsView.getVisibility() == View.VISIBLE) {
                startTouchscreenTimeout();
            } else if (touchpadView != null) {
                touchpadView.setOnTouchListener(null);
            }
        };

        final boolean[] sidebarProfileSpinnerReady = {false};
        spInputControlsProfile.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (!sidebarProfileSpinnerReady[0]) {
                    sidebarProfileSpinnerReady[0] = true;
                    return;
                }
                applySidebarInputControls.run();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        if (swShowTouchscreenControls != null)
            swShowTouchscreenControls.setOnCheckedChangeListener((buttonView, isChecked) -> applySidebarInputControls.run());
        if (swEnableTimeout != null)
            swEnableTimeout.setOnCheckedChangeListener((buttonView, isChecked) -> applySidebarInputControls.run());
        if (swEnableHaptics != null)
            swEnableHaptics.setOnCheckedChangeListener((buttonView, isChecked) -> applySidebarInputControls.run());

        if (btInputControlsSettings != null) {
            btInputControlsSettings.setOnClickListener(v -> {
                int position = spInputControlsProfile.getSelectedItemPosition();
                if (position > 0 && inputControlsView != null) {
                    ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles();
                    if (position - 1 < profiles.size()) {
                        ControlsProfile activeProfile = profiles.get(position - 1);
                        openInGameControlsEditor(activeProfile, applySidebarInputControls);
                        return;
                    }
                }
                Intent intent = new Intent(this, MainActivity.class);
                intent.putExtra("edit_input_controls", true);
                intent.putExtra("selected_profile_id", 0);
                editInputControlsCallback = () -> {
                    hideInputControls();
                    inputControlsManager.loadProfiles(true);
                    loadProfileSpinner.run();
                    applySidebarInputControls.run();
                };
                controlsEditorActivityResultLauncher.launch(intent);
            });
        }
    }

    private void persistControlsProfileToShortcut(ControlsProfile profile) {
        if (shortcut == null) return;
        String newValue = profile != null ? String.valueOf(profile.id) : "";
        String currentValue = shortcut.getExtra("controlsProfile", "");
        if (!newValue.equals(currentValue)) {
            shortcut.putExtra("controlsProfile", newValue.isEmpty() ? null : newValue);
            shortcut.saveData();
        }
    }

    private View inGameControlsEditorOverlay;

    private void openInGameControlsEditor(ControlsProfile profile, Runnable onFinished) {
        if (profile == null || inputControlsView == null) return;
        closeInGameControlsEditor();
        drawerLayout.closeDrawers();
        showInputControls(profile);
        inputControlsView.setTranslucentEditBackground(true);
        inputControlsView.setEditMode(true);
        inputControlsView.setShowTouchscreenControls(true);
        inputControlsView.setVisibility(View.VISIBLE);
        inputControlsView.invalidate();

        FrameLayout container = findViewById(R.id.FLXServerDisplay);
        if (container == null) return;

        com.winlator.cmod.ui.inputcontrols.ControlsEditorComposeHost.Callbacks editorCallbacks =
                (element, overrideId) -> {
                    pendingInGameIconElement = element;
                    pendingInGameIconOverrideId = overrideId;
                    pendingInGameIconProfile = profile;
                    Intent pickIntent = new Intent(Intent.ACTION_GET_CONTENT);
                    pickIntent.setType("image/*");
                    pickIntent.addCategory(Intent.CATEGORY_OPENABLE);
                    inGameIconPickerLauncher.launch(pickIntent);
                };

        View overlay = com.winlator.cmod.ui.inputcontrols.ControlsEditorComposeHost.createOverlay(
                this,
                profile,
                inputControlsView,
                editorCallbacks,
                () -> {
                    profile.save();
                    closeInGameControlsEditor();
                    if (onFinished != null) onFinished.run();
                }
        );
        inGameControlsEditorOverlay = overlay;
        container.addView(overlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
    }

    private void closeInGameControlsEditor() {
        if (inGameControlsEditorOverlay != null) {
            ViewGroup parent = (ViewGroup) inGameControlsEditorOverlay.getParent();
            if (parent != null) parent.removeView(inGameControlsEditorOverlay);
            inGameControlsEditorOverlay = null;
        }
        if (inputControlsView != null) {
            inputControlsView.setEditMode(false);
            inputControlsView.setTranslucentEditBackground(false);
            inputControlsView.invalidate();
        }
    }

    private void showInputControlsDialog() {
        final ContentDialog dialog = new ContentDialog(this, R.layout.input_controls_dialog);
        dialog.setTitle(R.string.input_controls);
        dialog.setIcon(R.drawable.icon_input_controls);

        final Spinner sProfile = dialog.findViewById(R.id.SProfile);

        dialog.getWindow().setBackgroundDrawableResource(
                isDarkMode ? R.drawable.content_dialog_background_dark : R.drawable.content_dialog_background);
        sProfile.setPopupBackgroundResource(
                isDarkMode ? R.drawable.content_dialog_background_dark : R.drawable.content_dialog_background);

        int textColor = ContextCompat.getColor(this, isDarkMode ? R.color.white : R.color.black);
        ViewGroup dialogViewGroup = (ViewGroup) dialog.getWindow().getDecorView().findViewById(android.R.id.content);
        setTextColorForDialog(dialogViewGroup, textColor);

        Runnable loadProfileSpinner = () -> {
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles(true);
            ArrayList<String> profileItems = new ArrayList<>();
            int selectedPosition = 0;
            profileItems.add("-- " + getString(R.string.disabled) + " --");
            for (int i = 0; i < profiles.size(); i++) {
                ControlsProfile profile = profiles.get(i);
                if (inputControlsView.getProfile() != null && profile.id == inputControlsView.getProfile().id)
                    selectedPosition = i + 1;
                profileItems.add(profile.getName());
            }

            sProfile.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, profileItems));
            sProfile.setSelection(selectedPosition);
        };
        loadProfileSpinner.run();

        final CheckBox cbShowTouchscreenControls = dialog.findViewById(R.id.CBShowTouchscreenControls);
        cbShowTouchscreenControls.setChecked(inputControlsView.isShowTouchscreenControls());

        final CheckBox cbEnableTimeout = dialog.findViewById(R.id.CBEnableTimeout);
        cbEnableTimeout.setChecked(preferences.getBoolean("touchscreen_timeout_enabled", false));

        final CheckBox cbEnableHaptics = dialog.findViewById(R.id.CBEnableHaptics);
        cbEnableHaptics.setChecked(preferences.getBoolean("touchscreen_haptics_enabled", false));

        final Runnable updateProfile = () -> {
            int position = sProfile.getSelectedItemPosition();
            if (position > 0) {
                showInputControls(inputControlsManager.getProfiles().get(position - 1));
            } else
                hideInputControls();
        };

        dialog.findViewById(R.id.BTSettings).setOnClickListener((v) -> {
            int position = sProfile.getSelectedItemPosition();
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles();
            if (position > 0 && position - 1 < profiles.size() && inputControlsView != null) {
                ControlsProfile activeProfile = profiles.get(position - 1);
                persistControlsProfileToShortcut(activeProfile);
                dialog.dismiss();
                openInGameControlsEditor(activeProfile, updateProfile);
                return;
            }
            Intent intent = new Intent(this, MainActivity.class);
            intent.putExtra("edit_input_controls", true);
            intent.putExtra("selected_profile_id", 0);
            editInputControlsCallback = () -> {
                hideInputControls();
                inputControlsManager.loadProfiles(true);
                loadProfileSpinner.run();
                updateProfile.run();
            };
            controlsEditorActivityResultLauncher.launch(intent);
        });

        dialog.setOnConfirmCallback(() -> {
            inputControlsView.setShowTouchscreenControls(cbShowTouchscreenControls.isChecked());
            boolean isTimeoutEnabled = cbEnableTimeout.isChecked();
            boolean isHapticsEnabled = cbEnableHaptics.isChecked();
            SharedPreferences.Editor editor = preferences.edit();
            editor.putBoolean("touchscreen_timeout_enabled", isTimeoutEnabled);
            editor.putBoolean("touchscreen_haptics_enabled", isHapticsEnabled);
            editor.apply();

            if (isTimeoutEnabled) {
                startTouchscreenTimeout();
            } else {
                touchpadView.setOnTouchListener(null);
            }
            int position = sProfile.getSelectedItemPosition();
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles();
            ControlsProfile selectedProfile = (position > 0 && position - 1 < profiles.size())
                    ? profiles.get(position - 1) : null;
            if (selectedProfile != null) {
                showInputControls(selectedProfile);
            } else {
                hideInputControls();
            }
            persistControlsProfileToShortcut(selectedProfile);
        });

        dialog.setOnCancelCallback(updateProfile::run);

        dialog.setCanceledOnTouchOutside(false);
        dialog.show();
    }

    private void simulateConfirmInputControlsDialog() {

        boolean isShowTouchscreenControls = preferences.getBoolean("show_touchscreen_controls_enabled", false);

        inputControlsView.setShowTouchscreenControls(isShowTouchscreenControls);

        boolean isTimeoutEnabled = preferences.getBoolean("touchscreen_timeout_enabled", false);
        boolean isHapticsEnabled = preferences.getBoolean("touchscreen_haptics_enabled", false);

        SharedPreferences.Editor editor = preferences.edit();
        editor.putBoolean("touchscreen_timeout_enabled", isTimeoutEnabled);
        editor.putBoolean("touchscreen_haptics_enabled", isHapticsEnabled);
        editor.apply();

        int selectedProfileIndex = preferences.getInt("selected_profile_index", -1);

        if (selectedProfileIndex >= 0 && selectedProfileIndex < inputControlsManager.getProfiles().size()) {

            ControlsProfile profile = inputControlsManager.getProfiles().get(selectedProfileIndex);
            showInputControls(profile);
        } else {

            hideInputControls();
        }

        if (isTimeoutEnabled && inputControlsView.getVisibility() == View.VISIBLE) {
            startTouchscreenTimeout();
        } else {
            touchpadView.setOnTouchListener(null);
        }

        Log.d("XServerDisplayActivity", "Input controls simulated confirmation executed.");
    }

    private void startTouchscreenTimeout() {
        if (timeoutHandler != null && hideControlsRunnable != null) {
            timeoutHandler.removeCallbacks(hideControlsRunnable);
        }

        if (DISABLE_TOUCHSCREEN_AUTO_HIDE) {
            Log.d("XServerDisplayActivity", "Touchscreen auto-hide disabled; controls remain visible.");
            if (touchpadView != null) {
                touchpadView.setOnTouchListener(null);
            }
            if (inputControlsView != null && inputControlsView.getProfile() != null) {
                inputControlsView.setVisibility(View.VISIBLE);
            }
            return;
        }

        boolean isTimeoutEnabled = preferences.getBoolean("touchscreen_timeout_enabled", false);

        if (isTimeoutEnabled) {
            if (inputControlsView != null && inputControlsView.getProfile() != null) {
                inputControlsView.setVisibility(View.VISIBLE);
            }
            Log.d("XServerDisplayActivity", "Timeout is enabled, setting up timeout logic.");

            touchpadView.setOnTouchListener((v, event) -> {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                    if (inputControlsView != null && inputControlsView.getProfile() != null) {
                        inputControlsView.setVisibility(View.VISIBLE);
                    }

                    timeoutHandler.removeCallbacks(hideControlsRunnable);
                    timeoutHandler.postDelayed(hideControlsRunnable, 5000);
                }

                return false;
            });

            timeoutHandler.postDelayed(hideControlsRunnable, 5000);
        } else {
            Log.d("XServerDisplayActivity", "Timeout is disabled, controls will stay visible.");

            if (inputControlsView != null && inputControlsView.getProfile() != null) {
                inputControlsView.setVisibility(View.VISIBLE);
            }
            timeoutHandler.removeCallbacks(hideControlsRunnable);
            touchpadView.setOnTouchListener(null);
        }
    }

    private void showInputControls(ControlsProfile profile) {
        if (timeoutHandler != null && hideControlsRunnable != null) {
            timeoutHandler.removeCallbacks(hideControlsRunnable);
        }

        inputControlsView.setProfile(profile);
        inputControlsView.setVisibility(View.VISIBLE);
        inputControlsView.requestFocus();

        touchpadView.setSensitivity(profile.getCursorSpeed() * globalCursorSpeed);
        touchpadView.setPointerButtonRightEnabled(false);

        inputControlsView.invalidate();
        winHandler.sendGamepadState();
    }

    private void hideInputControls() {
        if (timeoutHandler != null && hideControlsRunnable != null) {
            timeoutHandler.removeCallbacks(hideControlsRunnable);
        }

        inputControlsView.setShowTouchscreenControls(true);
        inputControlsView.setVisibility(View.GONE);
        inputControlsView.setProfile(null);

        touchpadView.setSensitivity(globalCursorSpeed);
        touchpadView.setPointerButtonLeftEnabled(true);
        touchpadView.setPointerButtonRightEnabled(true);

        inputControlsView.invalidate();
        winHandler.sendGamepadState();
    }

    public String getHudGraphicsFallback() {
        String backend = getActiveRendererName();
        if ("DisplayX".equals(backend) || "DisplayX+".equals(backend)) return backend;
        return "freedreno".equalsIgnoreCase(graphicsDriver) ? "freedreno" : backend;
    }

    private String openGlLibraryPath;

    private String getSelectedOpenGLDriver() {
        return com.winlator.cmod.core.OpenGLDriverSelection.normalize(graphicsDriver);
    }

    private void extractOpenGLDriver(File rootDir) {
        String selectedDriver = getSelectedOpenGLDriver();
        String versionKey = "gladio".equals(selectedDriver) ? "gladioVersion" : "freedrenoVersion";
        String version = shortcut != null ? shortcut.getExtra(versionKey, container.getExtra(versionKey, "Bundled"))
                : container.getExtra(versionKey, "Bundled");
        try {
            com.winlator.cmod.contents.OpenGLDriverManager.ensureZinkFallback(this, imageFs.getLibDir());
            File directory = new com.winlator.cmod.contents.OpenGLDriverManager(this).resolve(selectedDriver, version);
            openGlLibraryPath = directory.getAbsolutePath() + ":" + imageFs.getLibDir() + ":/system/lib64";
            envVars.put("LD_LIBRARY_PATH", openGlLibraryPath);
        } catch (Exception error) {
            throw new IllegalStateException("Cannot load selected OpenGL driver: " + error.getMessage(), error);
        }
    }

    private void applyOpenGLDriverEnvVars() {
        if (openGlLibraryPath != null) envVars.put("LD_LIBRARY_PATH", openGlLibraryPath);
        com.winlator.cmod.core.OpenGLDriverSelection.applyEnvironment(getSelectedOpenGLDriver(), envVars);
        if ("gladio".equals(getSelectedOpenGLDriver()) && !envVars.has("GLADIO_X11_SOCKET")) {
            envVars.put("GLADIO_X11_SOCKET", imageFs.getRootDir().getAbsolutePath()
                    + com.winlator.cmod.xconnector.UnixSocketConfig.XSERVER_PATH);
        }
    }

    private void extractGraphicsDriverFiles() {
        String adrenoToolsDriverId = graphicsDriverConfig.get("version");

        Log.d("GraphicsDriverExtraction", "Adrenotools DriverID: " + adrenoToolsDriverId);

        File rootDir = imageFs.getRootDir();

        if (dxwrapper.contains("dxvk")) {
            DXVKConfigDialog.setEnvVars(this, dxwrapperConfig, envVars);
            String version = dxwrapperConfig.get("version");
            if (version.equals("1.11.1-sarek")) {
                Log.d("GraphicsDriverExtraction", "Disabling Wrapper PATCH_OPCONSTCOMP SPIR-V pass");
                envVars.put("WRAPPER_NO_PATCH_OPCONSTCOMP", "1");
            }
        }
        WineD3DConfigDialog.setEnvVars(this, dxwrapperConfig, envVars);

        boolean useDRI3 = preferences.getBoolean("use_dri3", true);
        if (!useDRI3) {
            envVars.put("MESA_VK_WSI_DEBUG", "sw");
        }

        envVars.put("VK_ICD_FILENAMES", imageFs.getShareDir() + "/vulkan/icd.d/wrapper_icd.aarch64.json");

        // Refresh existing containers that may have received the CI-repacked
        // Gamescope wrapper instead of the repository's common wrapper asset.
        File graphicsRuntimeMarker = new File(rootDir,
                "usr/lib/.winlator-graphics-runtime-8c76322c-a9df9199-v10-displayx-5db5d0b");
        if (firstTimeBoot || !graphicsRuntimeMarker.isFile()) {
            Log.d("XServerDisplayActivity", "Installing paired Pipetto wrapper and common graphics runtime");
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "graphics_driver/wrapper" + ".tzst",
                    rootDir);
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "layers" + ".tzst", rootDir);
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "graphics_driver/extra_libs" + ".tzst",
                    rootDir);
            FileUtils.writeString(graphicsRuntimeMarker,
                    "wrapper=8c76322c;extra_libs=a9df9199;layers=9d57736d;opengl=split-v1;displayx=5db5d0b");
        }

        extractOpenGLDriver(rootDir);

        AdrenotoolsManager drivers = new AdrenotoolsManager(this);
        String actualVersion = "";
        String driverLibrary = drivers.ensureDriverLibrary(adrenoToolsDriverId);
        if (!driverLibrary.isEmpty()) {
            actualVersion = GPUInformation.getStartupVulkanVersion(adrenoToolsDriverId, this,
                    new File(drivers.getDriverPath(adrenoToolsDriverId), driverLibrary));
            if (!actualVersion.isEmpty() && !"Unknown".equals(actualVersion)) {
                drivers.setDriverById(envVars, imageFs, adrenoToolsDriverId);
            }
        }
        if (actualVersion.isEmpty() || "Unknown".equals(actualVersion)) {
            if (!"System".equalsIgnoreCase(adrenoToolsDriverId)) {
                Log.w("GraphicsDriverExtraction", "Using system Vulkan because driver is unavailable: " + adrenoToolsDriverId);
            }
            actualVersion = GPUInformation.getStartupVulkanVersion("System", this, null);
        }
        String vulkanVersion = graphicsDriverConfig.get("vulkanVersion");
        String[] versionParts = actualVersion.split("\\.", -1);
        envVars.put("WRAPPER_VK_VERSION", vulkanVersion + "." + (versionParts.length == 3 ? versionParts[2] : "0"));

        String blacklistedExtensions = graphicsDriverConfig.get("blacklistedExtensions");
        envVars.put("WRAPPER_EXTENSION_BLACKLIST", blacklistedExtensions);

        String gpuName = graphicsDriverConfig.get("gpuName");
        String dxvkVersion = dxwrapperConfig.get("version");
        if (!gpuName.equals("Device") && !dxvkVersion.equals("1.11.1-sarek")) {
            envVars.put("WRAPPER_DEVICE_NAME", gpuName);
            envVars.put("WRAPPER_DEVICE_ID", WineD3DConfigDialog.getDeviceIdFromGPUName(this, gpuName));
            envVars.put("WRAPPER_VENDOR_ID", WineD3DConfigDialog.getVendorIdFromGPUName(this, gpuName));
        }

        String maxDeviceMemory = graphicsDriverConfig.get("maxDeviceMemory");
        if (maxDeviceMemory != null && Integer.parseInt(maxDeviceMemory) > 0)
            envVars.put("WRAPPER_VMEM_MAX_SIZE", maxDeviceMemory);

        String presentMode = graphicsDriverConfig.get("presentMode");
        if (presentMode.contains("immediate")) {
            envVars.put("WRAPPER_MAX_IMAGE_COUNT", "1");
        }
        envVars.put("MESA_VK_WSI_PRESENT_MODE", presentMode);

        String resourceType = graphicsDriverConfig.get("resourceType");
        envVars.put("WRAPPER_RESOURCE_TYPE", resourceType);

        String syncFrame = graphicsDriverConfig.get("syncFrame");
        if (syncFrame.equals("1"))
            envVars.put("MESA_VK_WSI_DEBUG", "forcesync");

        String disablePresentWait = graphicsDriverConfig.get("disablePresentWait");
        envVars.put("WRAPPER_DISABLE_PRESENT_WAIT", disablePresentWait);

        String bcnEmulation = graphicsDriverConfig.get("bcnEmulation");
        String bcnEmulationType = graphicsDriverConfig.get("bcnEmulationType");

        switch (bcnEmulation) {
            case "auto" -> {
                int vendorID = GPUInformation.getStartupSystemVendorID();
                if (vendorID == 0x144D) {
                    envVars.put("WRAPPER_EMULATE_BCN", "0");
                } else {
                    if (bcnEmulationType.equals("compute") && vendorID != 0x5143) {
                        envVars.put("ENABLE_BCN_COMPUTE", "1");
                        envVars.put("BCN_COMPUTE_AUTO", "1");
                    }
                    envVars.put("WRAPPER_EMULATE_BCN", "3");
                }
            }
            case "full" -> {
                if (bcnEmulationType.equals("compute") && GPUInformation.getStartupSystemVendorID() != 0x5143) {
                    envVars.put("ENABLE_BCN_COMPUTE", "1");
                    envVars.put("BCN_COMPUTE_AUTO", "0");
                }
                envVars.put("WRAPPER_EMULATE_BCN", "2");
            }
            case "none" -> envVars.put("WRAPPER_EMULATE_BCN", "0");
            default -> envVars.put("WRAPPER_EMULATE_BCN", "1");
        }

        String bcnEmulationCache = graphicsDriverConfig.get("bcnEmulationCache");
        envVars.put("WRAPPER_USE_BCN_CACHE", bcnEmulationCache);

        if (xServer.getSurfaceFormat() == Drawable.HAL_PIXEL_FORMAT_RGBA_8888) {
            envVars.put("WRAPPER_SURFACE_FORMAT", "rgba8");
        }

        if (!vkbasaltConfig.isEmpty()) {
            envVars.put("ENABLE_VKBASALT", "1");
            envVars.put("VKBASALT_CONFIG", vkbasaltConfig);
        }
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (isPaused && (drawerLayout == null || !drawerLayout.isDrawerOpen(GravityCompat.START))
                && !com.winlator.cmod.ui.ThemedAlertHost.isShowing()
                && (debugDialog == null || !debugDialog.isShowing())) return true;
        return super.dispatchTouchEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (isSidebarOpen()) {
            return super.dispatchGenericMotionEvent(event);
        }

        if (cursorLock && touchpadView != null && hasWindowFocus() && !touchpadView.hasPointerCapture()
                && event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            touchpadView.requestFocus();
            touchpadView.requestPointerCapture();
        }

        if (inputControlsView != null && inputControlsView.onGenericMotionEvent(event)) {
            return true;
        }

        boolean handledByWinHandler = false;
        boolean handledByTouchpadView = false;

        if (winHandler != null) {
            handledByWinHandler = winHandler.onGenericMotionEvent(event);
            if (handledByWinHandler) {

            }
        }

        if (touchpadView != null) {
            handledByTouchpadView = touchpadView.onExternalMouseEvent(event);
            if (handledByTouchpadView) {

            }
        }

        boolean handledBySuper = super.dispatchGenericMotionEvent(event);
        if (!handledBySuper) {

        }

        return handledByWinHandler || handledByTouchpadView || handledBySuper;
    }

    private static final int RECAPTURE_DELAY_MS = 10000;

    static boolean isSidebarKey(KeyEvent event) {
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_BUTTON_MODE) return true;
        if (code == KeyEvent.KEYCODE_HOME) return ExternalController.isControllerKeyEvent(event);
        return code == KeyEvent.KEYCODE_BACK && (event.getFlags() & KeyEvent.FLAG_FALLBACK) == 0
                && ExternalController.isControllerKeyEvent(event);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (isSidebarKey(event)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0)
                onBackPressed();
            return true;
        }

        if (inputControlsView != null && inputControlsView.onKeyEvent(event)) return true;
        if (winHandler != null && winHandler.onKeyEvent(event)) return true;
        if (xServer != null && xServer.keyboard.onKeyEvent(event)) return true;
        return !ExternalController.isControllerKeyEvent(event) && super.dispatchKeyEvent(event);
    }

    public InputControlsView getInputControlsView() {
        return inputControlsView;
    }

    private static final String TAG = "DXWrapperExtraction";

    private void extractDXWrapperFiles(String dxwrapper) {
        final String[] dlls = { "d3d10.dll", "d3d10_1.dll", "d3d10core.dll", "d3d11.dll", "d3d12.dll", "d3d12core.dll",
                "d3d8.dll", "d3d9.dll", "dxgi.dll", "ddraw.dll", "d3dimm.dll" };

        File rootDir = imageFs.getRootDir();
        File windowsDir = new File(rootDir, ImageFs.WINEPREFIX + "/drive_c/windows");

        if (dxwrapper.contains("dxvk")) {
            Log.d(TAG, "Extracting DXVK wrapper files, version: " + dxwrapper);

            String dxvkWrapper = dxwrapper.split(";")[0];
            String vkd3dWrapper = dxwrapper.split(";")[1];
            String ddrawrapper = dxwrapper.split(";")[2];

            ContentProfile dxvkProfile = contentsManager.getProfileByEntryName(dxvkWrapper);
            if (dxvkProfile != null) {
                Log.d(TAG, "Applying user-defined DXVK content profile: " + dxvkWrapper);
                contentsManager.applyContent(dxvkProfile);
            } else {
                Log.d(TAG, "Extracting fallback DXVK .tzst archive: " + dxvkWrapper);
                TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "dxwrapper/" + dxvkWrapper + ".tzst",
                        windowsDir, onExtractFileListener);

                if (compareVersion(dxvkWrapper, "2.4") < 0) {
                    Log.d(TAG, "Extracting d8vk as part of DXVK version " + dxvkWrapper);
                    TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this,
                            "dxwrapper/d8vk-" + DefaultVersion.D8VK + ".tzst", windowsDir, onExtractFileListener);
                }
            }

            if (vkd3dWrapper.contains("None")) {
                Log.d(TAG, "No VKD3D has been selected, restoring original d3d12");
                restoreOriginalDllFiles(new String[] { "d3d12.dll", "d3d12core.dll" });
            } else {
                ContentProfile vkd3dProfile = contentsManager.getProfileByEntryName(vkd3dWrapper);
                if (vkd3dProfile != null) {
                    Log.d(TAG, "Applying user-defined VKD3D content profile: " + vkd3dWrapper);
                    contentsManager.applyContent(vkd3dProfile);
                } else {
                    Log.d(TAG, "Extracting fallback VKD3D .tzst archive: " + vkd3dWrapper);
                    TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this,
                            "dxwrapper/" + vkd3dWrapper + ".tzst", windowsDir, onExtractFileListener);
                }
            }

            Log.d(TAG, "Extracting nglide wrapper");
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "ddrawrapper/nglide.tzst", windowsDir,
                    onExtractFileListener);

            if ("none".equalsIgnoreCase(ddrawrapper)) {
                Log.d(TAG, "No DDRaw wrapper has been selected, restoring original ddraw files");
                restoreOriginalDllFiles(new String[] { "ddraw.dll", "d3dimm.dll" });
            } else {
                if (ddrawrapper.equals("cnc-ddraw"))
                    envVars.put("CNC_DDRAW_CONFIG_FILE", "C:\\windows\\syswow64\\ddraw.ini");

                Log.d(TAG, "Extracting ddrawrapper " + ddrawrapper);
                TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "ddrawrapper/" + ddrawrapper + ".tzst",
                        windowsDir, onExtractFileListener);
            }

            Log.d(TAG, "Finished extraction of DXVK wrapper files, version: " + dxwrapper);
        } else if (dxwrapper.contains("wined3d")) {
            Log.d(TAG, "Restoring original DLL files for wined3d.");
            restoreOriginalDllFiles(dlls);
        }
    }

    private static int compareVersion(String varA, String varB) {
        int[] a = parseSemverLoose(varA);
        int[] b = parseSemverLoose(varB);

        if (a[0] != b[0])
            return a[0] - b[0];
        if (a[1] != b[1])
            return a[1] - b[1];
        return a[2] - b[2];
    }

    private static final Pattern SEMVER_LOOSE = Pattern.compile("(\\d+)\\.(\\d+)(?:\\.(\\d+))?");

    private static int[] parseSemverLoose(String s) {
        if (s == null)
            return new int[] { 0, 0, 0 };

        Matcher m = SEMVER_LOOSE.matcher(s);

        String g1 = null, g2 = null, g3 = null;
        while (m.find()) {
            g1 = m.group(1);
            g2 = m.group(2);
            g3 = m.group(3);
        }

        if (g1 == null || g2 == null) {
            return new int[] { 0, 0, 0 };
        }

        int major = safeParseInt(g1);
        int minor = safeParseInt(g2);
        int patch = safeParseInt(g3);
        return new int[] { major, minor, patch };
    }

    private static int safeParseInt(String s) {
        if (s == null || s.isEmpty())
            return 0;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private void extractWinComponentFiles() {
        Log.d("XServerDisplayActivity", "Extracting WinComponents");
        File rootDir = imageFs.getRootDir();
        File windowsDir = new File(rootDir, ImageFs.WINEPREFIX + "/drive_c/windows");
        File systemRegFile = new File(rootDir, ImageFs.WINEPREFIX + "/system.reg");

        try {
            JSONObject wincomponentsJSONObject = new JSONObject(
                    FileUtils.readString(this, "wincomponents/wincomponents.json"));
            ArrayList<String> dlls = new ArrayList<>();
            String wincomponents = shortcut != null ? shortcut.getExtra("wincomponents", container.getWinComponents())
                    : container.getWinComponents();

            Iterator<String[]> oldWinComponentsIter = new KeyValueSet(
                    container.getExtra("wincomponents", Container.FALLBACK_WINCOMPONENTS)).iterator();

            for (String[] wincomponent : new KeyValueSet(wincomponents)) {
                if (wincomponent[1].equals(oldWinComponentsIter.next()[1]) && !firstTimeBoot)
                    continue;
                String identifier = wincomponent[0];
                boolean useNative = wincomponent[1].equals("1");

                if (firstTimeBoot && com.winlator.cmod.components.ComponentUndo.keepsLegacyComponent(
                        container.getRootDir(), wincomponentsJSONObject.getJSONArray(identifier))) continue;

                if (useNative) {
                    TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this,
                            "wincomponents/" + identifier + ".tzst", windowsDir, onExtractFileListener);
                } else {
                    JSONArray dlnames = wincomponentsJSONObject.getJSONArray(identifier);
                    for (int i = 0; i < dlnames.length(); i++) {
                        String dlname = dlnames.getString(i);
                        dlls.add(!dlname.endsWith(".exe") ? dlname + ".dll" : dlname);
                    }
                }
                Log.d("XServerDisplayActivity",
                        "Setting wincomponent " + identifier + " to " + String.valueOf(useNative));
                WineUtils.overrideWinComponentDlls(this, container, identifier, useNative);
                WineUtils.setWinComponentRegistryKeys(systemRegFile, identifier, useNative, this);
            }

            if (!dlls.isEmpty())
                restoreOriginalDllFiles(dlls.toArray(new String[0]));
        } catch (JSONException e) {
        }
    }

    private void restoreOriginalDllFiles(final String... dlls) {
        File rootDir = imageFs.getRootDir();
        File windowsDir = new File(rootDir, ImageFs.WINEPREFIX + "/drive_c/windows");
        File system32dlls = null;
        File syswow64dlls = null;

        if (wineInfo.isArm64EC())
            system32dlls = new File(imageFs.getWinePath() + "/lib/wine/aarch64-windows");
        else
            system32dlls = new File(imageFs.getWinePath() + "/lib/wine/x86_64-windows");

        syswow64dlls = new File(imageFs.getWinePath() + "/lib/wine/i386-windows");

        for (String dll : dlls) {
            File srcFile = new File(system32dlls, dll);
            File dstFile = new File(windowsDir, "system32/" + dll);
            FileUtils.copy(srcFile, dstFile);
            srcFile = new File(syswow64dlls, dll);
            dstFile = new File(windowsDir, "syswow64/" + dll);
            FileUtils.copy(srcFile, dstFile);
        }
    }

    private String getWineStartCommand() {

        EnvVars envVars = getOverrideEnvVars();

        String args = "";

        if (shortcut != null) {
            String execArgs = com.winlator.cmod.steam.SteamLaunch.launcherArguments(shortcut);
            String epicArgs = com.winlator.cmod.stores.EgsLaunch.launcherArguments(this, shortcut);
            if (!epicArgs.isEmpty()) {
                execArgs = execArgs.isEmpty() ? epicArgs : execArgs + " " + epicArgs;
            }
            execArgs = !execArgs.isEmpty() ? " " + execArgs : "";

            if (shortcut.path.endsWith(".lnk")) {
                args += "\"" + shortcut.path + "\"" + execArgs;
            } else {
                String fullPath = shortcut.path.replace("\"", "");
                String exeDir;
                String filename;

                if (fullPath.contains("\\")) {
                    int lastSlash = fullPath.lastIndexOf("\\");
                    if (lastSlash != -1) {
                        exeDir = fullPath.substring(0, lastSlash);
                        filename = fullPath.substring(lastSlash + 1);
                    } else {
                        exeDir = "D:\\";
                        filename = fullPath;
                    }
                } else {
                    exeDir = FileUtils.getDirname(fullPath);
                    filename = FileUtils.getName(fullPath);
                }

                int dotIndex = filename.lastIndexOf(".");
                int spaceIndex = (dotIndex != -1) ? filename.indexOf(" ", dotIndex) : -1;

                if (spaceIndex != -1) {
                    execArgs = filename.substring(spaceIndex + 1) + execArgs;
                    filename = filename.substring(0, spaceIndex);
                }

                args += "/dir " + StringUtils.escapeDOSPath(exeDir) + " \"" + filename + "\"" + execArgs;
            }
        } else {

            if (envVars.has("EXTRA_EXEC_ARGS")) {
                args += " " + envVars.get("EXTRA_EXEC_ARGS");
                envVars.remove("EXTRA_EXEC_ARGS");
            } else {
                args += "\"wfm.exe\"";
            }
        }

        String command = "winhandler.exe " + args;

        return command;
    }

    private String getExecutable() {
        String filename = "wfm.exe";
        if (shortcut != null && shortcut.path != null) {
            String cleanPath = shortcut.path.replace("\"", "");
            int lastSlash = cleanPath.lastIndexOf('/');
            int lastBackslash = cleanPath.lastIndexOf('\\');
            int lastSeparator = Math.max(lastSlash, lastBackslash);
            if (lastSeparator != -1) {
                filename = cleanPath.substring(lastSeparator + 1);
            } else {
                filename = cleanPath;
            }
        }
        return filename;
    }

    public XServer getXServer() {
        return xServer;
    }

    public WinHandler getWinHandler() {
        return winHandler;
    }

    public XServerRendererView getXServerView() {
        return xServerView;
    }

    public android.graphics.Bitmap getProcessWindowIcon(int pid, String processName) {
        if (xServerView instanceof com.winlator.cmod.widget.NativeX11View) {
            return ((com.winlator.cmod.widget.NativeX11View) xServerView).getWindowIcon(pid, processName);
        }
        if (xServer != null) {
            try (com.winlator.cmod.xserver.XLock xlock = xServer.lock(XServer.Lockable.WINDOW_MANAGER, XServer.Lockable.PIXMAP_MANAGER, XServer.Lockable.DRAWABLE_MANAGER)) {
                return xServer.windowManager.findWindowIcon(pid, processName, xServer.pixmapManager);
            }
        }
        return null;
    }

    public Container getContainer() {
        return container;
    }

    public Shortcut getShortcut() {
        return shortcut;
    }

    public void setDXWrapper(String dxwrapper) {
        this.dxwrapper = dxwrapper;
    }

    public EnvVars getOverrideEnvVars() {
        if (overrideEnvVars == null) {
            overrideEnvVars = new EnvVars();
        }
        return overrideEnvVars;
    }

    private void applyStartupUserRegistry() {
        int inputType = container.getInputType();
        if (shortcut != null) {
            String shortcutInputType = shortcut.getExtra("inputType");
            if (!shortcutInputType.isEmpty()) {
                inputType = Byte.parseByte(shortcutInputType);
            }
        }
        boolean dinputEnabled = (inputType & WinHandler.FLAG_INPUT_TYPE_DINPUT) == WinHandler.FLAG_INPUT_TYPE_DINPUT;

        boolean exclusiveXInput = container.isExclusiveXInput();
        if (shortcut != null) {
            String extra = shortcut.getExtra("exclusiveXInput");
            if (!extra.isEmpty())
                exclusiveXInput = extra.equals("1");
        }


        boolean changeAudio = !audioDriver.equals(container.getExtra("audioDriver"));
        boolean xrandrCapable = isSelectedWineXrandrCapable();
        java.util.Map<String, java.util.Map<String, String>> changes = new java.util.LinkedHashMap<>();
        java.util.Map<String, String> joysticks = new java.util.LinkedHashMap<>();
        String joystickValue = exclusiveXInput ? (dinputEnabled ? "override" : "disabled") : null;
        for (int i = 0; i < 4; i++) {
            joysticks.put("Generic HID Gamepad " + i, joystickValue);
            joysticks.put("ric HID Gamepad " + i, joystickValue);
        }
        changes.put("Software\\Wine\\DirectInput\\Joysticks", joysticks);
        if (changeAudio && ("alsa-oboe".equals(audioDriver) || "pulse-audio-gn".equals(audioDriver))) {
            java.util.Map<String, String> audio = new java.util.LinkedHashMap<>();
            audio.put("Audio", "alsa-oboe".equals(audioDriver) ? "alsa" : "pulse");
            changes.put("Software\\Wine\\Drivers", audio);
        }
        java.util.Map<String, String> x11 = new java.util.LinkedHashMap<>();
        x11.put("EmulateModelist", xrandrCapable ? "Y" : null);
        x11.put("EmulateModeset", xrandrCapable ? "Y" : null);
        if (isNativeX11Enabled()) x11.put("ClientSideWithRender", "N");
        changes.put("Software\\Wine\\X11 Driver", x11);

        File registry = new File(container.getRootDir(), ".wine/user.reg");
        File activeRegistry = new File(imageFs.getRootDir(), ImageFs.WINEPREFIX + "/user.reg");
        boolean applied = false;
        try {
            if (registry.getCanonicalFile().equals(activeRegistry.getCanonicalFile()))
                applied = com.winlator.cmod.core.StartupRegistry.apply(registry, changes);
        } catch (IOException ignored) {}
        if (!applied) {
            // First boot, missing values or an unfamiliar registry layout: retain the old editor.
            WineUtils.setJoystickRegistryKeys(container, dinputEnabled, exclusiveXInput);
            changeWineAudioDriver();
            applyGameRefreshRateUnlock();
            com.winlator.cmod.core.WineWindowsVersion.applyForLaunch(
                    new File(imageFs.getRootDir(), ImageFs.WINEPREFIX), container, shortcut);
            return;
        }
        if (changeAudio) {
            container.putExtra("audioDriver", audioDriver);
            container.saveData();
        }
    }

    private void changeWineAudioDriver() {
        if (!audioDriver.equals(container.getExtra("audioDriver"))) {
            File rootDir = imageFs.getRootDir();
            File userRegFile = new File(rootDir, ImageFs.WINEPREFIX + "/user.reg");
            try (WineRegistryEditor registryEditor = new WineRegistryEditor(userRegFile)) {
                if (audioDriver.equals("alsa-oboe")) {
                    registryEditor.setStringValue("Software\\Wine\\Drivers", "Audio", "alsa");
                } else if (audioDriver.equals("pulse-audio-gn")) {
                    registryEditor.setStringValue("Software\\Wine\\Drivers", "Audio", "pulse");
                }
            }
            container.putExtra("audioDriver", audioDriver);
            container.saveData();
        }
    }


    private void applyGameRefreshRateUnlock() {
        final String x11DriverKey = "Software\\Wine\\X11 Driver";
        final boolean xrandrCapable = isSelectedWineXrandrCapable();
        File userRegFile = new File(imageFs.getRootDir(), ImageFs.WINEPREFIX + "/user.reg");

        try (WineRegistryEditor registryEditor = new WineRegistryEditor(userRegFile)) {
            if (xrandrCapable) {
                registryEditor.setStringValue(x11DriverKey, "EmulateModelist", "Y");
                registryEditor.setStringValue(x11DriverKey, "EmulateModeset", "Y");
            } else {
                registryEditor.removeValue(x11DriverKey, "EmulateModelist");
                registryEditor.removeValue(x11DriverKey, "EmulateModeset");
            }
            // Keep Wine GDI on its existing core drawing path.
            if (isNativeX11Enabled())
                registryEditor.setStringValue(x11DriverKey, "ClientSideWithRender", "N");
        }

        Log.d("XServerDisplayActivity", "RandR Wine mode emulation: "
                + (xrandrCapable ? "disabled" : "unchanged (layer has no XRandR)"));
    }

    private boolean isSelectedWineXrandrCapable() {
        if (wineInfo == null || wineInfo.path == null || wineInfo.path.isEmpty()) return false;

        String cacheKey = wineInfo.identifier() + "@" + wineInfo.path;
        synchronized (WINE_XRANDR_SUPPORT_CACHE) {
            Boolean cached = WINE_XRANDR_SUPPORT_CACHE.get(cacheKey);
            if (cached != null) return cached;
        }

        File winex11 = new File(wineInfo.path, "lib/wine/aarch64-unix/winex11.so");
        if (!winex11.isFile()) {
            winex11 = new File(wineInfo.path, "lib/wine/x86_64-unix/winex11.so");
        }

        boolean capable = winex11.isFile()
                && fileContainsAny(winex11, "libXrandr.so", "RRQueryVersion")
                && !fileContainsAny(winex11, "XRandR support not compiled in.");

        synchronized (WINE_XRANDR_SUPPORT_CACHE) {
            WINE_XRANDR_SUPPORT_CACHE.put(cacheKey, capable);
        }
        return capable;
    }

    private static boolean fileContainsAny(File file, String... markers) {
        byte[][] needles = new byte[markers.length][];
        int maxNeedle = 0;
        for (int i = 0; i < markers.length; i++) {
            needles[i] = markers[i].getBytes(StandardCharsets.US_ASCII);
            maxNeedle = Math.max(maxNeedle, needles[i].length);
        }

        final int chunkSize = 64 * 1024;
        byte[] buffer = new byte[chunkSize + maxNeedle];
        try (FileInputStream input = new FileInputStream(file)) {
            int carry = 0;
            int read;
            while ((read = input.read(buffer, carry, chunkSize)) != -1) {
                int length = carry + read;
                for (byte[] needle : needles) {
                    if (indexOfBytes(buffer, length, needle) >= 0) return true;
                }

                carry = Math.min(length, maxNeedle - 1);
                System.arraycopy(buffer, length - carry, buffer, 0, carry);
            }
        } catch (IOException e) {
            return false;
        }
        return false;
    }

    private static int indexOfBytes(byte[] haystack, int haystackLength, byte[] needle) {
        if (needle.length == 0 || needle.length > haystackLength) return -1;

        outer:
        for (int i = 0; i <= haystackLength - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    private void applyGeneralPatches(Container container) {
        File rootDir = imageFs.getRootDir();
        TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "container_pattern_common.tzst", rootDir);
        WineUtils.applySystemTweaks(this, wineInfo);
        container.putExtra("graphicsDriver", null);
        container.putExtra("desktopTheme", null);
    }

    public void setRefreshRate(float refreshRate) {
        this.refreshRate = refreshRate;
    }

    public float getRefreshRate() {
        return refreshRate;
    }

    private int getHudMode() {
        if (container == null) return 0;
        String base = container.getExtra("hudMode");
        String mode = shortcut != null ? shortcut.getExtra("hudMode", base) : base;
        if (mode.isEmpty()) return container.isShowFPS() ? 2 : 0;
        int parsed = safeParseInt(mode);
        return parsed >= 1 && parsed <= 3 ? parsed : 0;
    }

    public boolean isShowFPS() {
        return getHudMode() != 0;
    }

    public void updateFrameRating(Window window) {
        selectHudFrame(window, false);
    }

    private void ensureHudAtoms() {
        if (hudMarkerAtom != -1) return;
        hudMarkerAtom = Atom.internAtom("_MESA_DRV");
        hudEngineAtom = Atom.internAtom("_MESA_DRV_ENGINE_NAME");
        hudGpuAtom = Atom.internAtom("_MESA_DRV_GPU_NAME");
    }

    private boolean hudTagged(Window window) {
        return window.getProperty(hudMarkerAtom) != null ||
                window.getProperty(hudEngineAtom) != null ||
                window.getProperty(hudGpuAtom) != null;
    }

    private boolean validHudWindow(Window window) {
        if (window == null || window == xServer.windowManager.rootWindow ||
                !window.isInputOutput() || window.getWidth() <= 1 || window.getHeight() <= 1 ||
                (shortcut != null && window.getClassName().contains("explorer.exe"))) return false;
        for (Window w = window; w != null; w = w.getParent()) {
            if (!w.attributes.isMapped()) return false;
        }
        return true;
    }

    private void selectHudFrame(Window window, boolean present) {
        if (xServer instanceof com.winlator.cmod.widget.NativeX11InputProxy || window == null) return;
        long now = System.nanoTime();
        // Once Present is producing frames, don't mix ordinary X11 damage into FPS.
        boolean recentPresent = lastHudPresentNs != 0 && now - lastHudPresentNs < 1_000_000_000L;
        if (!present && recentPresent) return;
        if (!validHudWindow(window)) return;
        ensureHudAtoms();
        Window anchor = window;
        boolean tagged = false;
        for (Window w = window; w != null && w != xServer.windowManager.rootWindow; w = w.getParent()) {
            if (hudTagged(w)) {
                anchor = w;
                tagged = true;
                break;
            }
        }
        Window active = xServer.windowManager.getWindow(activeRendererWindowId);
        if (!validHudWindow(active)) active = null;
        if (active != null && active != anchor) {
            boolean descendant = false;
            for (Window w = window; w != null; w = w.getParent()) {
                if (w == active) { descendant = true; break; }
            }
            if (descendant) anchor = active;
            else if ((!present && !tagged) ||
                    (lastHudFrameNs != 0 && now - lastHudFrameNs < 1_000_000_000L &&
                    !(present && !recentPresent))) return;
        }
        if (!present && !tagged && active == null) return;

        if (activeRendererWindowId != anchor.id) {
            activeRendererWindowId = anchor.id;
            if (!present) lastHudPresentNs = 0;
            refreshHudMetadata(anchor);
        }
        if (frameRatingWindowId != window.id) {
            frameRatingWindowId = window.id;
            if (xServerView != null) xServerView.setFpsWindowId(window.id);
        }
        lastHudFrameNs = now;
        if (present) lastHudPresentNs = now;
        javaFrameCounter.incrementAndGet();
        int anchorPid = anchor.getProcessId();
        if (anchorPid > 0) activeGameWindowPid = anchorPid;
        if (classicHud != null) classicHud.update();
        if (modernHud != null && modernHud.isUserEnabled()) modernHud.onFrame();
    }

    private void refreshHudMetadata(Window window) {
        Property engine = window.getProperty(hudEngineAtom);
        Property gpu = window.getProperty(hudGpuAtom);
        final String name = engine != null ? engine.toString() : null;
        final String gpuName = gpu != null ? gpu.toString() : null;
        lastRendererName = name;
        if (modernHud != null) modernHud.onRendererDetected(name);
        if (classicHud != null || (modernHud != null && gpuName != null)) {
            runOnUiThread(() -> {
                if (activeRendererWindowId != window.id) return;
                if (classicHud != null && name != null) classicHud.setRenderer(name);
                if (classicHud != null && gpuName != null) classicHud.setGpuName(gpuName);
                if (modernHud != null && gpuName != null) modernHud.setGpuName(gpuName);
            });
        }
    }

    private void applyCursorVisibility() {
        if (xServerView != null) xServerView.setCursorVisible(!isCursorHidden && !simulateTouchScreen);
    }

    private void assignTaskAffinity(Window window) {
        assignNativeTaskAffinity(window.getProcessId(), window.getClassName(), window.isWoW64());
    }

    public void assignNativeTaskAffinity(int processId, String className, boolean wow64) {
        if (processId > 0) activeGameWindowPid = processId;
        if (taskAffinityMask == 0 || taskAffinityMaskWoW64 == 0)
            return;
        int processAffinity = wow64 ? taskAffinityMaskWoW64 : taskAffinityMask;

        if (processId > 0) {
            winHandler.setProcessAffinity(processId, processAffinity);
        } else if (!className.isEmpty()) {
            winHandler.setProcessAffinity(className, processAffinity);
        }
    }

    private void changeFrameRatingVisibility(Window window, Property property) {
        if (xServer instanceof com.winlator.cmod.widget.NativeX11InputProxy) return;
        if (property != null) {
            if (window.id == activeRendererWindowId && property.nameAsString().startsWith("_MESA_DRV")) {
                ensureHudAtoms();
                refreshHudMetadata(window);
            }
            return;
        }
        if (window.id != activeRendererWindowId && window.id != frameRatingWindowId) return;
        activeRendererWindowId = -1;
        frameRatingWindowId = -1;
        lastRendererName = null;
        lastHudFrameNs = lastHudPresentNs = 0;
        if (xServerView != null) xServerView.setFpsWindowId(-1);
        if (classicHud != null) runOnUiThread(() -> {
            if (activeRendererWindowId != -1) return;
            classicHud.setVisibility(View.GONE);
            classicHud.reset();
        });
        if (modernHud != null) modernHud.onRendererGone();
    }

    public String getScreenEffectProfile() {
        return screenEffectProfile;
    }

    public void setScreenEffectProfile(String screenEffectProfile) {
        this.screenEffectProfile = screenEffectProfile;
    }

}

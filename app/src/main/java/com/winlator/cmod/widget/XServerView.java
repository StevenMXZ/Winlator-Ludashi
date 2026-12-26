package com.winlator.cmod.widget;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Choreographer;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import com.winlator.cmod.R;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import com.winlator.cmod.math.Mathf;
import com.winlator.cmod.math.XForm;
import com.winlator.cmod.renderer.GPUImage;
import com.winlator.cmod.renderer.RenderableWindow;
import com.winlator.cmod.renderer.ViewTransformation;
import com.winlator.cmod.xserver.Bitmask;
import com.winlator.cmod.xserver.Cursor;
import com.winlator.cmod.xserver.CursorManager;
import com.winlator.cmod.xserver.Drawable;
import com.winlator.cmod.xserver.InputDeviceManager;
import com.winlator.cmod.xserver.Pointer;
import com.winlator.cmod.xserver.Property;
import com.winlator.cmod.xserver.Window;
import com.winlator.cmod.xserver.WindowAttributes;
import com.winlator.cmod.xserver.WindowManager;
import com.winlator.cmod.xserver.XLock;
import com.winlator.cmod.xserver.XServer;
import dalvik.annotation.optimization.FastNative;
import dalvik.annotation.optimization.CriticalNative;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

public class XServerView extends XServerRendererView implements SurfaceHolder.Callback, WindowManager.OnWindowModificationListener, Pointer.OnPointerMotionListener, CursorManager.OnCursorModificationListener {
    static final String RENDERER_LOG_STRING = "Renderer";
    private Context context;
    private int surfaceWidth;
    private int surfaceHeight;
    private boolean fullscreen = false;
    private String unviewableWMClass = null;
    private boolean screenOffsetYRelativeToCursor = false;
    private boolean toggleFullscreen = false;
    private boolean magnifierEnabled = true;
    private boolean viewportNeedsUpdate = true;
    private float magnifierZoom = 1.0f;
    private boolean cursorVisible = true;
    private int fpsWindowId = -1;
    private WinlatorHUD hudRef;
    private FrameRating classicHudRef;
    private boolean pipMode;
    private volatile int fpsLimit;
    private volatile boolean destroyed;
    
    public XServerView(Context context, XServer xserver) {
        super(context, xserver);
        this.context = context;
        xServer.setXServerView(this);
        getHolder().addCallback(this);
        xServer.windowManager.addOnWindowModificationListener(this);
        xServer.pointer.addOnPointerMotionListener(this);
        xServer.cursorManager.addOnCursorModificationListener(this);
        nativeInit(this.context, xServer);
    }
    
    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        if (destroyed) return;
        nativeCreateSurface(getHolder().getSurface());
    }
    
    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        if (destroyed) return;
        nativeDestroySurface();
    }
    
    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (destroyed) return;
        nativeChangeSurface(width, height);
    }
    
    public void onDestroy() {
        if (destroyed) return;
        destroyed = true;
        if (xServer != null) {
            xServer.windowManager.removeOnWindowModificationListener(this);
            xServer.pointer.removeOnPointerMotionListener(this);
            xServer.cursorManager.removeOnCursorModificationListener(this);
        }
        nativeStop();
    }
    
    public void onPause() {
        if (destroyed) return;
        nativePause();
    }
    
    public void onResume() {
        if (destroyed) return;
        nativeResume();
    }
    
    public void toggleFullscreen() {
        fullscreen = !fullscreen;
        toggleFullscreen = true;
        nativeToggleFullscreen();
    }
    
    public void setCursorVisible(boolean cursorVisible) {
        this.cursorVisible = cursorVisible;
        nativeSetCursorVisible(cursorVisible);
    }

    public void setScreenOffsetYRelativeToCursor(boolean screenOffsetYRelativeToCursor) {
        this.screenOffsetYRelativeToCursor = screenOffsetYRelativeToCursor;
        nativeSetScreenOffsetYRelativeToCursor(screenOffsetYRelativeToCursor);
    }

    private int stretchMode = 0;

    public void setStretchMode(int mode) {
        stretchMode = Math.max(0, Math.min(2, mode));
        nativeSetStretchMode(stretchMode);
    }

    @Override
    public boolean isIntegerScaling() {
        return stretchMode == 2;
    }

    public boolean isFullscreen() {
        return fullscreen;
    }

    public float getMagnifierZoom() {
        return magnifierZoom;
    }

    public void setMagnifierZoom(float magnifierZoom) {
        this.magnifierZoom = magnifierZoom;
        nativeSetMagnifierZoom(magnifierZoom);
    }

    public void setUnviewableWMClass(String unviewableWMName) {
        setUnviewableWMClasses(unviewableWMName);
    }

    @Override
    public void setUnviewableWMClasses(String... classes) {
        this.unviewableWMClass = classes != null && classes.length > 0 ? classes[0] : null;
        nativeSetUnviewableWMClass(this.unviewableWMClass);
    }
    
    @Override
    public void onCreateWindow(Window window, Window parent) {
        nativeCreateWindow(window, parent.id);      
    }
    
    @Override
    public void onDestroyWindow(Window window) {
        nativeDestroyWindow(window.id);
    }

    @Override
    public void onMapWindow(Window window) {
        if (unviewableWMClass != null) {
            String wmClass = window.getClassName();
            if (wmClass.contains(unviewableWMClass)) {
                if (window.attributes.isEnabled()) {
                    window.disableAllDescendants();
                }    
            }
        }
        
        nativeMapWindow(window.id);
    }

    @Override
    public void onUnmapWindow(Window window) {
        nativeUnmapWindow(window.id);
    }

    @Override
    public void onChangeWindowZOrder(Window.StackMode stackMode, Window window, Window sibling) {
        nativeChangeWindowZOrder(stackMode == Window.StackMode.ABOVE ? 1 : 0, window.id, (sibling != null) ? sibling.id : -1);
    }
    
    @Override
    public void onUpdateWindowContent(Window window) {
        nativeUpdateWindowContent(window.id);
    }
    
    @Override 
    public void onUpdateWindowContentDirect(Window window, Drawable drawable) {
        nativeUpdateDirectContent(window.id, drawable.id);
    }

    @Override
    public void onUpdateWindowContentDirect(Window window, Drawable drawable, short xOff, short yOff) {
        nativeUpdateDirectContent(window.id, drawable.id);
    }

    @Override
    public void addDirectContent(int windowId, Drawable drawable, GPUImage gpuImage) {
        nativeAddDirectContent(windowId, drawable);
    }

    @Override
    public void requestRender() {
        postInvalidateOnAnimation();
    }

    @Override
    public void queueEvent(Runnable action) {
        if (action != null) post(action);
    }

    @Override
    public void onSurfaceChanged(int width, int height) {
        nativeChangeSurface(width, height);
    }

    @Override
    public void forceCleanup() {
        onDestroy();
    }

    @Override
    public void setFpsWindowId(int windowId) {
        fpsWindowId = windowId;
    }

    @Override
    public void setPipMode(boolean pipMode) {
        this.pipMode = pipMode;
    }

    @Override
    public void setFrameRating(Object frameRating) {
        hudRef = frameRating instanceof WinlatorHUD ? (WinlatorHUD) frameRating : null;
        classicHudRef = frameRating instanceof FrameRating ? (FrameRating) frameRating : null;
    }

    public void setShowFPS(boolean showFPS) {
        if (!destroyed) nativeSetShowFPS(showFPS);
    }

    @Override
    public void setFpsLimit(int fps) {
        fpsLimit = Math.max(0, Math.min(1000, fps));
    }

    @Override
    public int getFpsLimit() {
        return fpsLimit;
    }

    @Override
    public void onUpdateWindowGeometry(final Window window, boolean resized) {
        nativeUpdateWindowGeometry(window.id, window.getWidth(), window.getHeight(), window.getX(), window.getY(), resized);
    }

    @Override
    public void onUpdateWindowAttributes(Window window, Bitmask mask) {
        if (mask.isSet(WindowAttributes.FLAG_CURSOR)) {
            Cursor cursor = window.attributes.getCursor();
            if (cursor != null)
                nativeBindCursor(window.id, cursor.id, cursor.isVisible());
        }    
    }
    
    @Override
    public void onModifyWindowProperty(Window window, Property property) {
        if (property.nameAsString().equals("WM_CLASS")) {
            if (unviewableWMClass != null && window.getClassName().contains(unviewableWMClass))
                window.attributes.setEnabled(false);
            nativeSetWindowClassName(window.id, property.toString());
        }
    }
    
    @Override
    public void onReparentWindow(Window window, Window newParent, short x, short y) {
        nativeReparentWindow(window.id, newParent.id, x, y);
    }
    
    @Override
    public void onPointerMove(short x, short y) {
        nativePointerMove(x, y);
    }
    
    @Override
    public void onCreateCursor(Cursor cursor) {
        nativeCreateCursor(cursor);
    }
    
    @Override
    public void onFreeCursor(Cursor cursor) {
        nativeFreeCursor(cursor.id);
    }
    
    static {
        System.loadLibrary("winlator");
        registerNatives();
    }
    
    public native void nativeCreateSurface(Surface surface);
    public native void nativeDestroySurface();
    public native void nativeInit(Context context, XServer xserver);
    public native void nativeChangeSurface(int width, int height);
    @FastNative
    public native void nativeCreateWindow(Window window, int parentId);
    @FastNative
    public native void nativeDestroyWindow(int id);
    @FastNative
    public native void nativeCreateCursor(Cursor cursor);
    @FastNative
    public native void nativeFreeCursor(int id);
    @FastNative
    public native void nativeBindCursor(int windowId, int cursorId, boolean visible);
    @FastNative
    public native void nativeMapWindow(int id);
    @FastNative
    public native void nativeUnmapWindow(int id);
    @FastNative
    public native void nativeChangeWindowZOrder(int stackMode, int id, int siblingId);
    @FastNative
    public native void nativeUpdateWindowGeometry(int id, int width, int height, int x, int y, boolean resized);
    @CriticalNative
    public static native void nativePointerMove(int x, int y);
    @FastNative
    public native void nativeToggleFullscreen();
    @FastNative
    public native void nativeSetCursorVisible(boolean visible);
    @FastNative
    public native void nativeSetShowFPS(boolean showFPS);
    @FastNative
    public native void nativeSetDiagnosticsEnabled(boolean enabled);
    public void setDiagnosticsEnabled(boolean enabled) {
        if (!destroyed) nativeSetDiagnosticsEnabled(enabled);
    }
    @FastNative
    public native void nativeSetScreenOffsetYRelativeToCursor(boolean cond);
    @FastNative
    public native void nativeSetMagnifierZoom(float magnifierZoom);
    @FastNative
    public native void nativeSetUnviewableWMClass(String unviewableWMName);
    @FastNative
    public native void nativeSetWindowClassName(int id, String className);
    @FastNative
    public native void nativeUpdatePointWindow(int id);
    @CriticalNative
    public static native void nativeUpdateWindowContent(int id);
    @FastNative
    public native void nativeReparentWindow(int id, int parentId, short x, short y);
    public native void nativePause();
    public native void nativeResume();
    public native void nativeStop();
    @FastNative
    public native void nativeAddDirectContent(int windowId, Drawable drawable);
    @CriticalNative
    public static native void nativeUpdateDirectContent(int windowId, int drawableId);
    @FastNative
    public native void nativeRemoveDirectContent(int windowId, int pixmapId);
    @FastNative
    public native void nativeSetCompositeRedirected(int windowId, boolean redirected);

    public native void nativeSetScreenEffects(String effectsCsv);

    public native void nativeSetTonemap(int curve, float brightness, float exposure, float contrast, float saturation, float gamma);

    public native void nativeSetStretchMode(int mode);

    private boolean displayXFrameGenRequested = false;
    private boolean displayXFrameGenEnabled = false;
    private int displayXFrameGenMultiplier = 2;
    private int displayXFrameGenTargetRate = -1;
    private int displayXFrameGenFlowScale = 70;
    private float displayXFrameGenRefresh = 60f;

    public void setDisplayXRendererDriver(String driverPath, String libraryName, String nativeLibDir) {
        nativeSetRendererDriver(driverPath != null ? driverPath : "",
                libraryName != null ? libraryName : "",
                nativeLibDir != null ? nativeLibDir : "");
    }

    public boolean configureDisplayXFrameGeneration(boolean enabled, int multiplier, int targetRate,
                                                    int flowScalePercent, float refreshRate) {
        displayXFrameGenRequested = enabled;
        displayXFrameGenMultiplier = Math.max(2, Math.min(4, multiplier));
        displayXFrameGenTargetRate = Math.max(-1, targetRate);
        displayXFrameGenFlowScale = Math.max(25, Math.min(100, flowScalePercent));
        displayXFrameGenRefresh = refreshRate >= 1f ? refreshRate : 60f;
        boolean active = nativeConfigureFrameGeneration(displayXFrameGenRequested,
                displayXFrameGenMultiplier, displayXFrameGenTargetRate,
                displayXFrameGenFlowScale, displayXFrameGenRefresh);
        displayXFrameGenEnabled = enabled && active;
        if (enabled && !active) displayXFrameGenRequested = false;
        return !enabled || displayXFrameGenEnabled;
    }

    public boolean setDisplayXFrameGenerationEnabled(boolean enabled) {
        return configureDisplayXFrameGeneration(enabled, displayXFrameGenMultiplier,
                displayXFrameGenTargetRate, displayXFrameGenFlowScale, displayXFrameGenRefresh);
    }

    public void setDisplayXFrameGenerationSettings(int multiplier, int targetRate, int flowScalePercent) {
        configureDisplayXFrameGeneration(displayXFrameGenRequested, multiplier, targetRate,
                flowScalePercent, displayXFrameGenRefresh);
    }

    private Runnable displayXFrameGenStateListener;
    private VulkanRendererControls displayXFrameGenControls;

    public VulkanRendererControls getDisplayXFrameGenControls() {
        if (displayXFrameGenControls == null) {
            displayXFrameGenControls = new VulkanRendererControls() {
                @Override public void setFilterMode(int mode) {}
                @Override public void setPostFXMode(int mode) {}
                @Override public void setStretchMode(int mode) {}
                @Override public void setSharpness(float sharpness) {}
                @Override public void setFpsLimit(int fps) {}
                @Override public void setFrameGenerationEngine(String engine) {}
                @Override public String getFrameGenerationEngine() { return "zerofg"; }
                @Override public void setFrameGenerationConfig(boolean enabled, String cachePath, int multiplier,
                        int targetRate, int flowScalePercent, float refreshRate) {
                    configureDisplayXFrameGeneration(enabled, multiplier, targetRate, flowScalePercent, refreshRate);
                    notifyDisplayXFrameGenState();
                }
                @Override public boolean setFrameGenerationEnabled(boolean enabled) {
                    boolean ok = setDisplayXFrameGenerationEnabled(enabled);
                    notifyDisplayXFrameGenState();
                    return ok;
                }
                @Override public void setFrameGenerationSettings(int multiplier, int targetRate, int flowScalePercent) {
                    setDisplayXFrameGenerationSettings(multiplier, targetRate, flowScalePercent);
                    notifyDisplayXFrameGenState();
                }
                @Override public int getFrameGenerationMultiplier() { return getDisplayXFrameGenerationMultiplier(); }
                @Override public int getFrameGenerationTargetRate() { return getDisplayXFrameGenerationTargetRate(); }
                @Override public int getFrameGenerationFlowScale() { return getDisplayXFrameGenerationFlowScale(); }
                @Override public boolean isFrameGenerationEnabled() { return isDisplayXFrameGenerationEnabled(); }
                @Override public boolean isFrameGenerationRequested() { return isDisplayXFrameGenerationRequested(); }
                @Override public long getGeneratedFrameCount() { return getDisplayXGeneratedFrameCount(); }
                @Override public void setOnFrameGenerationStateChangedListener(Runnable listener) {
                    displayXFrameGenStateListener = listener;
                    notifyDisplayXFrameGenState();
                }
            };
        }
        return displayXFrameGenControls;
    }

    private void notifyDisplayXFrameGenState() {
        Runnable l = displayXFrameGenStateListener;
        if (l != null) post(l);
    }

    public boolean isDisplayXFrameGenerationRequested() { return displayXFrameGenRequested; }
    public boolean isDisplayXFrameGenerationEnabled() { return displayXFrameGenEnabled && nativeIsFrameGenerationEnabled(); }
    public int getDisplayXFrameGenerationMultiplier() { return displayXFrameGenMultiplier; }
    public int getDisplayXFrameGenerationTargetRate() { return displayXFrameGenTargetRate; }
    public int getDisplayXFrameGenerationFlowScale() { return displayXFrameGenFlowScale; }
    public long getDisplayXGeneratedFrameCount() { return nativeGetGeneratedFrameCount(); }

    public native void nativeSetUpscaler(int mode, float sharpness);

    public native void nativeSetRendererDriver(String driverPath, String libraryName, String nativeLibDir);

    public native boolean nativeConfigureFrameGeneration(boolean enabled, int multiplier, int targetRate, int flowScale, float refreshRate);

    public native boolean nativeIsFrameGenerationSupported();

    public native boolean nativeIsFrameGenerationEnabled();

    public native long nativeGetGeneratedFrameCount();
    @Override
    public void nativeCompositeRedirect(int srcDrawableId, int dstDrawableId, short dstX, short dstY) {
        criticalCompositeRedirect(srcDrawableId, dstDrawableId, dstX, dstY);
    }
    @CriticalNative
    private static native void criticalCompositeRedirect(int srcDrawableId, int dstDrawableId, short dstX, short dstY);

    // Explicit registration is required for CriticalNative on Android 9–11.
    private static native void registerNatives();
}

package com.winlator.cmod.widget;

import android.app.Activity;
import android.os.Build;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;

/**
 * Turns off Android's per-frame input batching for the game screen when Frame Pacing is active.
 */
public final class UnbufferedInput {
    private static final int SOURCES = InputDevice.SOURCE_CLASS_POINTER
            | InputDevice.SOURCE_CLASS_TRACKBALL
            | InputDevice.SOURCE_CLASS_POSITION
            | InputDevice.SOURCE_CLASS_JOYSTICK;

    private UnbufferedInput() {}

    public static void request(View view) {
        if (view != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            view.requestUnbufferedDispatch(SOURCES);
        }
    }

    public static void onTouchEvent(View view, MotionEvent event) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R
                && event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            view.requestUnbufferedDispatch(event);
        }
    }

    public static void install(Activity activity, View... views) {
        if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        for (View view : views) request(view);
        View decor = activity.getWindow().getDecorView();
        request(decor.findFocus());
        decor.getViewTreeObserver().addOnGlobalFocusChangeListener(
                (oldFocus, newFocus) -> request(newFocus));
    }
}

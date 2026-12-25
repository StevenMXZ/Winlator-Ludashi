package com.winlator.cmod.ui;

import android.app.Activity;
import android.view.WindowManager;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class FullscreenNavigationTest {
    public static class Host extends Activity {
        int updates;
        @Override public void onWindowAttributesChanged(WindowManager.LayoutParams params) {
            super.onWindowAttributesChanged(params);
            updates++;
        }
    }

    @Test public void repeatedScreenEntryDoesNotResubmitUnchangedWindowAttributes() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup()) {
            Host host = controller.get();
            LandscapeMainNavigationKt.applyAppFullscreen(host);
            assertEquals(WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES,
                    host.getWindow().getAttributes().layoutInDisplayCutoutMode);
            host.updates = 0;
            LandscapeMainNavigationKt.applyAppFullscreen(host);
            LandscapeMainNavigationKt.applyAppFullscreen(host);
            assertEquals(0, host.updates);
        }
    }
}

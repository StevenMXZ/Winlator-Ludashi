package com.winlator.cmod;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.util.Log;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import com.winlator.cmod.contentdialog.ContentDialog;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.inputcontrols.ControlElement;
import com.winlator.cmod.inputcontrols.ControlsProfile;
import com.winlator.cmod.inputcontrols.InputControlsManager;
import com.winlator.cmod.widget.InputControlsView;

import java.io.File;
import java.io.InputStream;

public class ControlsEditorActivity extends AppCompatActivity {
    private InputControlsView inputControlsView;
    private ControlsProfile profile;
    private ControlElement pendingIconElement = null;
    private int pendingBuiltinOverrideId = -1;
    private static final int PICK_ICON_REQUEST = 7001;
    private View editorView;

    private static File getExternalCustomIconsDir() {
        return new File(Environment.getExternalStorageDirectory(), "winlator/custom_icons");
    }

    private static File getInternalCustomIconsDir(android.content.Context context) {
        return new File(context.getFilesDir(), "custom_icons");
    }

    public static java.util.List<File> getCustomIconsDirs(android.content.Context context) {
        java.util.ArrayList<File> dirs = new java.util.ArrayList<>(2);
        if (context != null) {
            File internal = getInternalCustomIconsDir(context);
            if (internal.isDirectory()) dirs.add(internal);
        }
        File external = getExternalCustomIconsDir();
        if (external.isDirectory()) dirs.add(external);
        return dirs;
    }

    public static File getWritableCustomIconsDir(android.content.Context context) {
        File external = getExternalCustomIconsDir();
        try {
            if (external.exists() || external.mkdirs()) {
                File probe = File.createTempFile(".probe_", ".tmp", external);
                probe.delete();
                return external;
            }
        } catch (Exception e) {
            Log.w("Icons", "External custom_icons dir not writable, falling back to internal storage: " + e.getMessage());
        }
        File internal = getInternalCustomIconsDir(context);
        if (!internal.exists()) internal.mkdirs();
        return internal;
    }

    @Override
    public void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        AppUtils.hideSystemUI(this);
        inputControlsView = new InputControlsView(this);
        inputControlsView.setEditMode(true);
        inputControlsView.setOverlayOpacity(1.0f);

        profile = InputControlsManager.loadProfile(this, ControlsProfile.getProfileFile(this, getIntent().getIntExtra("profile_id", 0)));
        if (profile == null) {
            Log.e("ControlsEditor", "Profile not found for id=" + getIntent().getIntExtra("profile_id", 0));
            AppUtils.showToast(this, R.string.no_profile_selected);
            finish();
            return;
        }
        inputControlsView.setProfile(profile);
        editorView = com.winlator.cmod.ui.inputcontrols.ControlsEditorComposeHost.create(
                this, profile, inputControlsView, (element, overrideId) -> {
                    pendingIconElement = element;
                    pendingBuiltinOverrideId = overrideId;
                    Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                    intent.setType("image/*");
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    startActivityForResult(intent, PICK_ICON_REQUEST);
                });
        setContentView(editorView);
    }

    @Override
    protected void onResume() {
        super.onResume();
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
            if (!prefs.getBoolean("mix_warning_shown_v4", false)) {
                ContentDialog.alert(this, R.string.warning_gamepad_mouse_mix, () -> {
                    prefs.edit().putBoolean("mix_warning_shown_v4", true).apply();
                });
            }
        }, 500);
    }

    private static Bitmap scaleToMaxDim(Bitmap src, int maxDim) {
        if (src == null) return null;
        int w = src.getWidth();
        int h = src.getHeight();
        if (w <= maxDim && h <= maxDim) return src;
        float scale = Math.min((float) maxDim / w, (float) maxDim / h);
        Bitmap scaled = Bitmap.createScaledBitmap(
                src,
                Math.max(1, (int) (w * scale)),
                Math.max(1, (int) (h * scale)),
                true
        );
        if (scaled != src && !src.isRecycled()) src.recycle();
        return scaled;
    }

    private static Bitmap decodeAndScaleFromUri(android.content.Context context, Uri uri) {
        final int MAX_DIM = 256;
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            try {
                android.graphics.ImageDecoder.Source source =
                        android.graphics.ImageDecoder.createSource(context.getContentResolver(), uri);
                Bitmap decoded = android.graphics.ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
                    decoder.setAllocator(android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE);
                    int w = info.getSize().getWidth();
                    int h = info.getSize().getHeight();
                    if (w > MAX_DIM || h > MAX_DIM) {
                        float scale = Math.min((float) MAX_DIM / w, (float) MAX_DIM / h);
                        decoder.setTargetSize(
                                Math.max(1, (int) (w * scale)),
                                Math.max(1, (int) (h * scale))
                        );
                    }
                });
                if (decoded != null) return scaleToMaxDim(decoded, MAX_DIM);
            } catch (Exception e) {
                Log.w("Icons", "ImageDecoder failed for " + uri + ", falling back to BitmapFactory", e);
            }
        }
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            try (InputStream boundsIn = context.getContentResolver().openInputStream(uri)) {
                if (boundsIn == null) return null;
                BitmapFactory.decodeStream(boundsIn, null, opts);
            }
            if (opts.outWidth <= 0 || opts.outHeight <= 0) {
                Log.w("Icons", "Cannot decode dimensions of " + uri + " — unsupported or empty image");
                return null;
            }
            int sampleSize = 1;
            int w = opts.outWidth, h = opts.outHeight;
            while (w / 2 >= MAX_DIM || h / 2 >= MAX_DIM) {
                sampleSize *= 2;
                w /= 2;
                h /= 2;
            }
            BitmapFactory.Options decodeOpts = new BitmapFactory.Options();
            decodeOpts.inSampleSize = sampleSize;
            try (InputStream dataIn = context.getContentResolver().openInputStream(uri)) {
                if (dataIn == null) return null;
                Bitmap sampled = BitmapFactory.decodeStream(dataIn, null, decodeOpts);
                return scaleToMaxDim(sampled, MAX_DIM);
            }
        } catch (Exception e) {
            Log.e("Icons", "Exception decoding " + uri, e);
            return null;
        }
    }

    private static File writeIconPng(File dir, String filename, Bitmap bitmap) throws java.io.IOException {
        if (!dir.exists() && !dir.mkdirs()) {
            throw new java.io.IOException("Unable to create icons directory: " + dir.getAbsolutePath());
        }
        File dest = new File(dir, filename);
        try (java.io.FileOutputStream fos = new java.io.FileOutputStream(dest)) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)) {
                dest.delete();
                throw new java.io.IOException("Bitmap.compress returned false for " + dest.getAbsolutePath());
            }
        }
        return dest;
    }

    public static boolean applyPickedIcon(
            android.content.Context context,
            Uri uri,
            ControlElement element,
            int overrideId,
            ControlsProfile profile,
            InputControlsView view
    ) {
        if (context == null || uri == null) return false;
        Bitmap loaded = null;
        try {
            loaded = decodeAndScaleFromUri(context, uri);
            if (loaded == null) {
                AppUtils.showToast(context, R.string.unable_to_set_icon);
                return false;
            }

            String filename = overrideId >= 0
                    ? "override_" + overrideId + ".png"
                    : "icon_" + System.currentTimeMillis() + ".png";
            File targetDir = getWritableCustomIconsDir(context);
            File dest;
            try {
                dest = writeIconPng(targetDir, filename, loaded);
            } catch (java.io.IOException io) {
                File internal = getInternalCustomIconsDir(context);
                if (internal.equals(targetDir)) throw io;
                Log.w("Icons", "Retrying icon write in internal storage after failure", io);
                dest = writeIconPng(internal, filename, loaded);
            }
            loaded.recycle();
            loaded = null;

            if (view != null) view.invalidateIconCache();

            if (element != null && overrideId < 0) {
                if (overrideId == -2) {
                    element.setCustomThumbPath(dest.getAbsolutePath());
                } else {
                    element.setCustomIconPath(dest.getAbsolutePath());
                    element.setIconId(0);
                }
                if (profile != null) profile.save();
            }
            if (view != null) view.invalidate();
            return true;
        } catch (Exception e) {
            if (loaded != null && !loaded.isRecycled()) loaded.recycle();
            Log.e("Icons", "Error saving picked icon from " + uri, e);
            AppUtils.showToast(context, R.string.unable_to_set_icon);
            return false;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_ICON_REQUEST && resultCode == Activity.RESULT_OK && data != null) {
            ControlElement targetElement = pendingIconElement;
            int targetOverride = pendingBuiltinOverrideId;
            pendingIconElement = null;
            pendingBuiltinOverrideId = -1;
            if (applyPickedIcon(this, data.getData(), targetElement, targetOverride, profile, inputControlsView)) {
                com.winlator.cmod.ui.inputcontrols.ControlsEditorComposeHost.refresh(editorView);
            }
        }
    }

    @Override
    public void onBackPressed() {
        super.onBackPressed();
        overridePendingTransition(R.anim.winz_screen_enter, R.anim.winz_screen_exit);
    }
}


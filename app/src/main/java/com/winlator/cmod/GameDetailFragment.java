package com.winlator.cmod;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;

import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.contentdialog.ContentDialog;
import com.winlator.cmod.ui.library.GameDetailCallbacks;
import com.winlator.cmod.ui.library.GameDetailComposeHost;
import com.winlator.cmod.ui.library.GameSavesComposeDialog;
import com.winlator.cmod.ui.shortcut.ShortcutSettingsComposeDialog;

import java.io.File;

public class GameDetailFragment extends Fragment {
    private static final String ARG_SHORTCUT_PATH = "shortcut_path";
    private static final String ARG_SHORTCUT_PATHS = "shortcut_paths";
    private Shortcut shortcut;
    private java.util.ArrayList<String> shortcutPaths = new java.util.ArrayList<>();
    private FrameLayout hostContainer;
    private Runnable closeEditor;

    public void setEditorCloseAction(@Nullable Runnable action) { closeEditor = action; }

    public boolean closeEditorIfOpen() {
        if (closeEditor == null) return false;
        closeEditor.run();
        return true;
    }

    public void refreshEditedShortcut(@NonNull File updatedFile) {
        if (shortcut == null || !updatedFile.isFile()) return;
        String oldPath = shortcut.file.getPath();
        String newPath = updatedFile.getPath();
        shortcut = new Shortcut(shortcut.container, updatedFile);
        if (getArguments() != null) {
            getArguments().putString(ARG_SHORTCUT_PATH, newPath);
        }
        int idx = shortcutPaths.indexOf(oldPath);
        if (idx >= 0) shortcutPaths.set(idx, newPath);
        if (hostContainer != null) {
            hostContainer.removeAllViews();
            hostContainer.addView(buildDetailView());
        }
    }

    public GameDetailFragment() {}

    public GameDetailFragment(String shortcutPath) {
        Bundle args = new Bundle();
        args.putString(ARG_SHORTCUT_PATH, shortcutPath);
        setArguments(args);
    }

    public static GameDetailFragment forShortcut(Shortcut shortcut) {
        return forShortcut(shortcut, null);
    }

    public static GameDetailFragment forShortcut(Shortcut shortcut, @Nullable java.util.ArrayList<String> paths) {
        GameDetailFragment fragment = new GameDetailFragment(shortcut.file.getPath());
        fragment.shortcut = shortcut;
        if (paths != null && fragment.getArguments() != null) {
            fragment.getArguments().putStringArrayList(ARG_SHORTCUT_PATHS, new java.util.ArrayList<>(paths));
        }
        return fragment;
    }

    @Nullable
    private Shortcut loadShortcutFromPath(String path) {
        File requestedShortcut = new File(path);
        if (!requestedShortcut.isFile()) return null;
        ContainerManager manager = new ContainerManager(requireContext());
        for (com.winlator.cmod.container.Container container : manager.getContainers()) {
            if (container.getDesktopDir().equals(requestedShortcut.getParentFile())) {
                return new Shortcut(container, requestedShortcut);
            }
        }
        return null;
    }

    private boolean navigateToAdjacent(int delta) {
        if (shortcut == null || shortcutPaths.size() < 2 || closeEditor != null) return false;
        int idx = shortcutPaths.indexOf(shortcut.file.getPath());
        if (idx < 0) return false;
        int nextIdx = (idx + delta + shortcutPaths.size()) % shortcutPaths.size();
        if (nextIdx == idx) return false;
        Shortcut next = loadShortcutFromPath(shortcutPaths.get(nextIdx));
        if (next == null) return false;
        shortcut = next;
        if (getArguments() != null) {
            getArguments().putString(ARG_SHORTCUT_PATH, next.file.getPath());
        }
        if (hostContainer != null) {
            hostContainer.removeAllViews();
            hostContainer.addView(buildDetailView());
        }
        return true;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup parent,
                             @Nullable Bundle savedInstanceState) {
        Bundle args = getArguments();
        String path = args == null ? "" : args.getString(ARG_SHORTCUT_PATH, "");
        java.util.ArrayList<String> argPaths = args == null ? null : args.getStringArrayList(ARG_SHORTCUT_PATHS);
        shortcutPaths = argPaths != null ? new java.util.ArrayList<>(argPaths) : new java.util.ArrayList<>();

        File requestedShortcut = new File(path);
        if (shortcut != null && (!requestedShortcut.isFile() || !shortcut.file.equals(requestedShortcut))) {
            shortcut = null;
        }
        // Normal entry already has the authoritative loaded shortcut. Restore from disk only
        // for process recreation or callers that supplied just a path.
        if (shortcut == null) {
            shortcut = loadShortcutFromPath(path);
        }

        if (shortcut == null) {
            getParentFragmentManager().popBackStack();
            return new FrameLayout(requireContext());
        }

        applyDetailChrome();
        hostContainer = new FrameLayout(requireContext());
        hostContainer.addView(buildDetailView());
        return hostContainer;
    }

    private View buildDetailView() {
        Bitmap fallback = shortcut.icon;
        return GameDetailComposeHost.create(
                requireContext(),
                shortcut.name,
                buildEnvironmentSubtitle(),
                fallback,
                "1".equals(shortcut.getExtra("favorite", "0")),
                shortcut,
                this,
                new com.winlator.cmod.ui.library.NavigableGameDetailCallbacks() {
                    @Override
                    public boolean onNavigateGame(int delta) {
                        return navigateToAdjacent(delta);
                    }

                    @Override
                    public void onPlay() {
                        runShortcut();
                    }

                    @Override
                    public void onConfigure() {
                        ShortcutSettingsComposeDialog.show(GameDetailFragment.this, shortcut);
                    }

                    @Override
                    public void onArguments() {
                        runContainer();
                    }

                    @Override
                    public void onSaves() {
                        GameSavesComposeDialog.show(GameDetailFragment.this, shortcut);
                    }

                    @Override
                    public void onFavorite(boolean favorite) {
                        shortcut.putExtra("favorite", favorite ? "1" : "0");
                        shortcut.saveData();
                    }

                    @Override
                    public void onHome() {
                        com.winlator.cmod.ui.library.HomeShortcuts.pin(requireActivity(), shortcut);
                    }

                    @Override
                    public void onRemove() {
                        com.winlator.cmod.ui.ThemedAlertHost.confirm((androidx.appcompat.app.AppCompatActivity) requireActivity(), getString(R.string.ui_remove_shortcut_title), getString(R.string.do_you_want_to_remove_this_shortcut), getString(R.string.remove), () -> {
                            if (shortcut.file.delete()) getParentFragmentManager().popBackStack();
                        }, true);
                    }
                }
        );
    }

    private String buildEnvironmentSubtitle() {
        String runtime = shortcut.container.getWineVersion();
        String renderer = shortcut.getUseDisplayX() ? "DisplayX" : shortcut.getRendererNative() ? "EGL" : "Vulkan";
        return runtime + "  •  " + renderer;
    }

    private void runShortcut() {
        Activity activity = requireActivity();
        if (!XrActivity.isEnabled(requireContext())) {
            Intent intent = new Intent(activity, XServerDisplayActivity.class);
            intent.putExtra("container_id", shortcut.container.id);
            intent.putExtra("shortcut_path", shortcut.file.getPath());
            intent.putExtra("shortcut_name", shortcut.name);
            intent.putExtra("disableXinput", shortcut.getExtra("disableXinput", "0"));
            intent.putExtra("native_rendering", shortcut.getRendererNative());
            activity.startActivity(intent);
        } else {
            XrActivity.openIntent(activity, shortcut.container.id, shortcut.file.getPath());
        }
    }

    private void runContainer() {
        Activity activity = requireActivity();
        if (!XrActivity.isEnabled(requireContext())) {
            Intent intent = new Intent(activity, XServerDisplayActivity.class);
            intent.putExtra("container_id", shortcut.container.id);
            activity.startActivity(intent);
        } else {
            XrActivity.openIntent(activity, shortcut.container.id, null);
        }
    }

    private boolean isLandscape() {
        return getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private void applyDetailChrome() {
        if (!(getActivity() instanceof MainActivity)) return;
        MainActivity activity = (MainActivity) getActivity();
        activity.setDetailMode(true);
        activity.setBottomNavigationVisible(false);
        activity.setMainToolbarVisible(false);
    }

    @Override
    public void onResume() {
        super.onResume();
        applyDetailChrome();
    }

    // The activity derives root visibility from the committed navigation destination.
    // Pausing for a dialog, rotation or backgrounding must not restore root chrome.
}


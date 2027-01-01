package com.winlator.cmod;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.compose.ui.platform.ComposeView;
import androidx.fragment.app.Fragment;
import androidx.preference.PreferenceManager;

import com.winlator.cmod.contentdialog.ContentDialog;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.HttpUtils;
import com.winlator.cmod.inputcontrols.ControlsProfile;
import com.winlator.cmod.inputcontrols.ExternalController;
import com.winlator.cmod.inputcontrols.InputControlsManager;
import com.winlator.cmod.ui.inputcontrols.InputControllerItem;
import com.winlator.cmod.ui.inputcontrols.InputControlsCallbacks;
import com.winlator.cmod.ui.inputcontrols.InputControlsComposeHost;
import com.winlator.cmod.ui.inputcontrols.InputControlsModel;
import com.winlator.cmod.ui.inputcontrols.InputProfileItem;
import com.winlator.cmod.widget.InputControlsView;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;

public class InputControlsFragment extends Fragment {
    private static final String INPUT_CONTROLS_URL =
            "https://raw.githubusercontent.com/brunodev85/winlator/main/input_controls/%s";
    private static final String ARG_SELECTED_PROFILE_ID = "selected_profile_id";

    private InputControlsManager manager;
    private ControlsProfile currentProfile;
    private SharedPreferences preferences;
    private ComposeView composeView;
    private ArrayList<ExternalController> visibleControllers = new ArrayList<>();
    private int selectedProfileId;
    private static final java.util.concurrent.ThreadPoolExecutor PROFILE_LOADER =
            new java.util.concurrent.ThreadPoolExecutor(0, 1, 15L, java.util.concurrent.TimeUnit.SECONDS,
                    new java.util.concurrent.LinkedBlockingQueue<>());
    private final android.os.Handler profileHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private java.util.concurrent.Future<?> profileLoad;
    private int profileGeneration;
    private boolean profilesReady;
    private Intent pendingImport;

    public InputControlsFragment() {
    }

    public static InputControlsFragment newInstance(int selectedProfileId) {
        InputControlsFragment fragment = new InputControlsFragment();
        Bundle args = new Bundle();
        args.putInt(ARG_SELECTED_PROFILE_ID, selectedProfileId);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(false);
        // Construction is cheap and keeps headless/import callers compatible; disk reads are deferred.
        manager = new InputControlsManager(requireContext());
        selectedProfileId = getArguments() != null
                ? getArguments().getInt(ARG_SELECTED_PROFILE_ID, 0)
                : 0;
        preferences = PreferenceManager.getDefaultSharedPreferences(requireContext());
    }

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {
        Context context = requireContext();
        composeView = InputControlsComposeHost.createWithInitial(context,
                profilesReady ? buildModel() : null, createCallbacks(), this::loadInitialProfiles);
        if (!profilesReady) loadInitialProfiles();
        return composeView;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        ((AppCompatActivity) requireActivity()).getSupportActionBar().setTitle(R.string.input_controls);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (getActivity() instanceof AppCompatActivity && ((AppCompatActivity) getActivity()).getSupportActionBar() != null)
            ((AppCompatActivity) getActivity()).getSupportActionBar().setTitle(R.string.input_controls);
        if (getView() != null) getView().postDelayed(() -> {
            if (isResumed() && !isHidden()) refreshCompose();
        }, profilesReady ? 150 : 0);
    }

    private void loadInitialProfiles() {
        if (composeView == null || !isAdded()) return;
        if (profileLoad != null) profileLoad.cancel(true);
        PROFILE_LOADER.purge();
        final int generation = ++profileGeneration;
        final Context context = requireContext().getApplicationContext();
        final int requestedId = selectedProfileId;
        final SharedPreferences prefs = preferences;
        profileLoad = PROFILE_LOADER.submit(() -> {
            try {
                InputControlsManager loaded = new InputControlsManager(context);
                loaded.getProfiles();
                ControlsProfile selected = requestedId > 0 ? loaded.getProfile(requestedId) : null;
                ControlsSnapshot snapshot = buildSnapshot(loaded, selected, prefs);
                if (Thread.currentThread().isInterrupted()) return;
                profileHandler.post(() -> {
                    if (generation != profileGeneration || composeView == null || !isAdded()) return;
                    profileLoad = null;
                    manager = loaded;
                    profilesReady = true;
                    currentProfile = selected;
                    visibleControllers = snapshot.controllers;
                    InputControlsComposeHost.update(composeView, snapshot.model);
                    if (pendingImport != null) {
                        Intent data = pendingImport;
                        pendingImport = null;
                        importProfiles(data);
                    }
                });
            } catch (RuntimeException error) {
                if (Thread.currentThread().isInterrupted()) return;
                android.util.Log.e("InputControlsFragment", "Unable to load profiles", error);
                profileHandler.post(() -> {
                    if (generation != profileGeneration || composeView == null || !isAdded()) return;
                    profileLoad = null;
                    InputControlsComposeHost.showLoadError(composeView);
                });
            }
        });
    }

    @Override
    public void onDestroyView() {
        ++profileGeneration;
        if (profileLoad != null) profileLoad.cancel(true);
        profileLoad = null;
        PROFILE_LOADER.purge();
        composeView = null;
        super.onDestroyView();
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != MainActivity.OPEN_FILE_REQUEST_CODE
                || resultCode != Activity.RESULT_OK || data == null) return;
        if (composeView != null && !profilesReady) {
            pendingImport = data;
            return;
        }
        manager.getProfiles();
        importProfiles(data);
    }

    private void importProfiles(Intent data) {
        ArrayList<Uri> uris = new ArrayList<>();
        ClipData clipData = data.getClipData();
        if (clipData != null) {
            for (int i = 0; i < clipData.getItemCount(); i++) {
                Uri uri = clipData.getItemAt(i).getUri();
                if (uri != null && !uris.contains(uri)) uris.add(uri);
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }

        ArrayList<com.winlator.cmod.ui.inputcontrols.LocalProfilePreviewEntry> entries = new ArrayList<>();
        java.util.HashMap<String, JSONObject> parsedById = new java.util.HashMap<>();
        int failed = 0;
        for (int i = 0; i < uris.size(); i++) {
            Uri uri = uris.get(i);
            try {
                String raw = FileUtils.readString(requireContext(), uri);
                JSONObject json = new JSONObject(raw);
                if (!json.has("id") || !json.has("name")) {
                    failed++;
                    continue;
                }
                String entryId = String.valueOf(i);
                parsedById.put(entryId, json);
                entries.add(new com.winlator.cmod.ui.inputcontrols.LocalProfilePreviewEntry(
                        entryId,
                        json.optString("name", "Profile"),
                        raw
                ));
            } catch (Exception e) {
                failed++;
            }
        }

        if (entries.isEmpty()) {
            if (failed > 0) AppUtils.showToast(requireContext(), getString(R.string.unable_to_import_profile));
            return;
        }

        final int parseFailed = failed;
        final int totalUris = uris.size();
        com.winlator.cmod.ui.inputcontrols.ControlsGalleryHost.showLocalImportPreview(
                requireActivity(),
                entries,
                selectedIds -> {
                    ControlsProfile lastImported = null;
                    int importFailed = parseFailed;
                    for (String id : selectedIds) {
                        JSONObject json = parsedById.get(id);
                        if (json == null) {
                            importFailed++;
                            continue;
                        }
                        ControlsProfile imported = manager.importProfile(json);
                        if (imported != null) lastImported = imported;
                        else importFailed++;
                    }
                    if (lastImported != null) {
                        currentProfile = lastImported;
                        refreshCompose();
                    }
                    if (importFailed > 0) {
                        String message = getString(R.string.unable_to_import_profile);
                        if (totalUris > 1) message += " (" + importFailed + "/" + totalUris + ")";
                        AppUtils.showToast(requireContext(), message);
                    }
                }
        );
    }

    private InputControlsCallbacks createCallbacks() {
        return new InputControlsCallbacks() {
            @Override
            public void onProfileSelected(int profileId) {
                currentProfile = profileId > 0 ? manager.getProfile(profileId) : null;
                refreshCompose();
            }

            @Override
            public void onOpacityChanged(int percent) {
                int snapped = Math.max(0, Math.min(100, Math.round(percent / 5.0f) * 5));
                preferences.edit().putFloat("overlay_opacity", snapped / 100.0f).apply();
                refreshCompose();
            }

            @Override
            public void onAddProfile() {
                ContentDialog.prompt(requireContext(), R.string.profile_name, null, name -> {
                    currentProfile = manager.createProfile(name);
                    refreshCompose();
                });
            }

            @Override
            public void onEditProfile() {
                if (currentProfile == null) {
                    showNoProfileToast();
                    return;
                }
                ContentDialog.prompt(
                        requireContext(),
                        R.string.profile_name,
                        currentProfile.getName(),
                        name -> {
                            manager.renameProfile(currentProfile, name);
                            refreshCompose();
                        }
                );
            }

            @Override
            public void onDuplicateProfile() {
                if (currentProfile == null) {
                    showNoProfileToast();
                    return;
                }
                ContentDialog.confirm(
                        requireContext(),
                        R.string.do_you_want_to_duplicate_this_profile,
                        () -> {
                            currentProfile = manager.duplicateProfile(currentProfile);
                            refreshCompose();
                        }
                );
            }

            @Override
            public void onRemoveProfile() {
                if (currentProfile == null) {
                    showNoProfileToast();
                    return;
                }
                ContentDialog.confirm(
                        requireContext(),
                        R.string.do_you_want_to_remove_this_profile,
                        () -> {
                            manager.removeProfile(currentProfile);
                            currentProfile = null;
                            refreshCompose();
                        }
                );
            }

            @Override
            public void onImportProfile() {
                showImportOptions();
            }

            @Override
            public void onExportProfile() {
                exportCurrentProfile();
            }

            @Override
            public void onOpenEditor() {
                openControlsEditor();
            }

            @Override
            public void onOpenController(int index) {
                openController(index);
            }

            @Override
            public void onToggleControllerBlocked(int index) {
                if (index < 0 || index >= visibleControllers.size()) return;
                String id = visibleControllers.get(index).getId();
                ExternalController.setBlocked(id, !ExternalController.isBlocked(id));
                refreshCompose();
            }

            @Override
            public void onSetControllerDeadZone(int index, int percent) {
                if (index < 0 || index >= visibleControllers.size()) return;
                String id = visibleControllers.get(index).getId();
                ExternalController.setDeadZone(id, percent / 100.0f);
                refreshCompose();
            }

            @Override
            public void onRemoveController(int index) {
                removeController(index);
            }
        };
    }

    private static final class ControlsSnapshot {
        final InputControlsModel model;
        final ArrayList<ExternalController> controllers;
        ControlsSnapshot(InputControlsModel model, ArrayList<ExternalController> controllers) {
            this.model = model;
            this.controllers = controllers;
        }
    }

    private InputControlsModel buildModel() {
        ControlsSnapshot snapshot = buildSnapshot(manager, currentProfile, preferences);
        visibleControllers = snapshot.controllers;
        return snapshot.model;
    }

    private static ControlsSnapshot buildSnapshot(InputControlsManager manager, ControlsProfile currentProfile,
                                                  SharedPreferences preferences) {
        ArrayList<InputProfileItem> profileItems = new ArrayList<>();
        for (ControlsProfile profile : manager.getProfiles()) {
            profileItems.add(new InputProfileItem(profile.id, profile.getName()));
        }

        ArrayList<ExternalController> visibleControllers = collectVisibleControllers(currentProfile);
        ArrayList<InputControllerItem> controllerItems = new ArrayList<>();
        for (int index = 0; index < visibleControllers.size(); index++) {
            ExternalController controller = visibleControllers.get(index);
            controllerItems.add(new InputControllerItem(
                    index,
                    controller.getName(),
                    controller.getControllerBindingCount(),
                    controller.isConnected(),
                    ExternalController.isBlocked(controller.getId()),
                    Math.round(ExternalController.getDeadZone(controller.getId()) * 100.0f)
            ));
        }

        int opacity = Math.round(preferences.getFloat(
                "overlay_opacity",
                InputControlsView.DEFAULT_OVERLAY_OPACITY
        ) * 100.0f);
        return new ControlsSnapshot(new InputControlsModel(
                profileItems,
                currentProfile != null ? currentProfile.id : 0,
                opacity,
                controllerItems
        ), visibleControllers);
    }

    private static ArrayList<ExternalController> collectVisibleControllers(ControlsProfile currentProfile) {
        ArrayList<ExternalController> controllers = currentProfile != null
                ? currentProfile.loadControllers()
                : new ArrayList<>();
        for (ExternalController connected : ExternalController.getControllers(true)) {
            if (!controllers.contains(connected)) controllers.add(connected);
        }
        return controllers;
    }

    private void refreshCompose() {
        if (composeView != null && profilesReady && manager != null && preferences != null) {
            InputControlsComposeHost.update(composeView, buildModel());
        }
    }

    private void showNoProfileToast() {
        AppUtils.showToast(requireContext(), R.string.no_profile_selected);
    }

    private void showImportOptions() {
        com.winlator.cmod.ui.inputcontrols.ControlsGalleryHost.showImportSourceDialog(
                requireActivity(),
                new com.winlator.cmod.ui.inputcontrols.ControlsGalleryHost.ImportSourceCallback() {
                    @Override
                    public void onOpenLocal() {
                        openProfileFile();
                    }

                    @Override
                    public void onDownloadOnline() {
                        downloadProfileList();
                    }
                }
        );
    }

    private void openProfileFile() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        requireActivity().startActivityFromFragment(
                this,
                intent,
                MainActivity.OPEN_FILE_REQUEST_CODE
        );
    }

    private void exportCurrentProfile() {
        if (currentProfile == null) {
            showNoProfileToast();
            return;
        }
        File exportedFile = manager.exportProfile(currentProfile);
        if (exportedFile != null) {
            AppUtils.showToast(
                    requireContext(),
                    getString(R.string.profile_exported_to) + " " + exportedFile.getPath()
            );
        }
    }

    private void openControlsEditor() {
        if (currentProfile == null) {
            showNoProfileToast();
            return;
        }
        Intent intent = new Intent(requireContext(), ControlsEditorActivity.class);
        intent.putExtra("profile_id", currentProfile.id);
        startActivity(intent);
        requireActivity().overridePendingTransition(R.anim.winz_screen_enter, R.anim.winz_screen_exit);
    }

    private void openController(int index) {
        if (currentProfile == null) {
            showNoProfileToast();
            return;
        }
        if (index < 0 || index >= visibleControllers.size()) return;
        ExternalController controller = visibleControllers.get(index);
        if (ExternalController.isBlocked(controller.getId())) return;
        Intent intent = new Intent(requireContext(), ExternalControllerBindingsActivity.class);
        intent.putExtra("profile_id", currentProfile.id);
        intent.putExtra("controller_id", controller.getId());
        startActivity(intent);
        requireActivity().overridePendingTransition(R.anim.winz_screen_enter, R.anim.winz_screen_exit);
    }

    private void removeController(int index) {
        if (currentProfile == null || index < 0 || index >= visibleControllers.size()) return;
        ExternalController controller = visibleControllers.get(index);
        ContentDialog.confirm(
                requireContext(),
                R.string.do_you_want_to_remove_this_controller,
                () -> {
                    currentProfile.removeController(controller);
                    currentProfile.save();
                    refreshCompose();
                }
        );
    }

    private void downloadSelectedProfiles(java.util.List<String> files, java.util.Map<String, String> prefetched) {
        MainActivity activity = (MainActivity) requireActivity();
        activity.preloaderDialog.show(R.string.downloading_file);
        currentProfile = null;
        AtomicInteger processedItemCount = new AtomicInteger();

        for (String file : files) {
            String cached = prefetched != null ? prefetched.get(file) : null;
            if (cached != null) {
                try {
                    ControlsProfile imported = manager.importProfile(new JSONObject(cached));
                    if (imported != null) currentProfile = imported;
                } catch (JSONException ignored) {}
                if (processedItemCount.incrementAndGet() == files.size()) {
                    activity.runOnUiThread(() -> {
                        activity.preloaderDialog.close();
                        refreshCompose();
                    });
                }
                continue;
            }
            HttpUtils.download(String.format(INPUT_CONTROLS_URL, file), content -> {
                try {
                    if (content != null) {
                        ControlsProfile imported = manager.importProfile(new JSONObject(content));
                        if (imported != null) currentProfile = imported;
                    }
                }
                catch (JSONException ignored) {
                }
                if (processedItemCount.incrementAndGet() == files.size()) {
                    activity.runOnUiThread(() -> {
                        activity.preloaderDialog.close();
                        refreshCompose();
                    });
                }
            });
        }
    }

    private void downloadProfileList() {
        MainActivity activity = (MainActivity) requireActivity();
        activity.preloaderDialog.show(R.string.loading);
        HttpUtils.download(String.format(INPUT_CONTROLS_URL, "index.txt"), content ->
                activity.runOnUiThread(() -> {
                    activity.preloaderDialog.close();
                    if (content == null) {
                        AppUtils.showToast(activity, R.string.unable_to_load_profile_list);
                        return;
                    }
                    String[] items = content.split("\\n");
                    com.winlator.cmod.ui.inputcontrols.ControlsGalleryHost.showOnlineGallery(
                            activity,
                            INPUT_CONTROLS_URL,
                            items,
                            (selectedFiles, prefetchedJson) -> {
                                if (!selectedFiles.isEmpty()) {
                                    downloadSelectedProfiles(selectedFiles, prefetchedJson);
                                }
                            }
                    );
                })
        );
    }
}


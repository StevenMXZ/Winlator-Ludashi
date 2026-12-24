package com.winlator.cmod.ui.filemanager;

import com.winlator.cmod.ui.UiStrings;
import com.winlator.cmod.R;
import android.content.Context;
import android.content.Intent;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.text.format.Formatter;
import android.view.View;
import android.widget.Toast;
import com.winlator.cmod.ui.toast.WinToast;

import androidx.appcompat.app.AppCompatActivity;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.core.ExeIconExtractor;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.StringUtils;
import com.winlator.cmod.core.WineUtils;
import com.winlator.cmod.ui.ThemedAlertHost;
import com.winlator.cmod.ui.ThemedProgressHost;
import com.winlator.cmod.xenvironment.ImageFs;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

// File Manager screen logic — formerly FileManagerFragment. Same behaviour; it is now a plain
// object owned by FileManagerRoute (FileManagerRoute.kt), which MainShell hosts as a tab, and it
// hands each rebuilt model to the route through modelSink instead of updating a ComposeView.
// The only Fragment-specific pieces that changed: requireContext()/requireActivity() are the
// activity passed in, and the old attached check is the route's active flag.
public class FileManagerController {
    private static final String DRIVE_ID_D = "D";
    private static final String DRIVE_ID_C = "C";
    private static final String DRIVE_ID_Z = "Z";
    private static final String DRIVE_ID_SCAN = "scan";

    private final AppCompatActivity activity;
    private final Consumer<FileManagerModel> modelSink;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final java.util.concurrent.ExecutorService ioExecutor = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final java.util.concurrent.atomic.AtomicInteger loadGeneration = new java.util.concurrent.atomic.AtomicInteger(0);
    private boolean active;
    private List<File> discoveredExternalStorageRoots;
    private File currentDir;
    private File currentDriveRoot;
    private ContainerManager containerManager;
    private final List<File> clipboardFiles = new ArrayList<>();
    private boolean isCutOperation = false;
    private boolean showHidden = false;
    private View progressOverlay;
    private volatile boolean isOperationCancelled = false;

    // A folder another screen asked to show (the game page's "Open saves folder"); taken by the
    // next refresh, i.e. when the File Manager tab is shown.
    private static volatile File pendingOpenDir;

    public static void requestOpen(File dir) {
        pendingOpenDir = dir;
    }

    private interface ContainerAction {
        void onContainerSelected(Container container);
    }

    public FileManagerController(AppCompatActivity activity, Consumer<FileManagerModel> modelSink) {
        this.activity = activity;
        UiStrings.install(activity);
        this.modelSink = modelSink;

        File startDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (!startDir.exists()) startDir = Environment.getExternalStorageDirectory();
        currentDriveRoot = inferDriveRoot(startDir);
        currentDir = startDir;
    }

    private ContainerManager getContainerManager() {
        if (containerManager == null) {
            containerManager = new ContainerManager(activity);
        }
        return containerManager;
    }

    // True while the route is in composition; model pushes are dropped otherwise — async
    // paste/progress callbacks can land after the screen is gone.
    public void setActive(boolean active) {
        this.active = active;
        if (!active) loadGeneration.incrementAndGet();
    }

    // Rebuilds and publishes the model (first show, and whenever the tab is shown again).
    public String getCurrentPath() { return currentDir != null ? currentDir.getAbsolutePath() : ""; }
    public String getDriveRootPath() { return currentDriveRoot != null ? currentDriveRoot.getAbsolutePath() : ""; }
    public void openAt(String path, String root) {
        if (path != null && new File(path).isDirectory()) currentDir = new File(path);
        currentDriveRoot = root != null && !root.isEmpty() && new File(root).isDirectory() ? new File(root) : inferDriveRoot(currentDir);
    }
    public void refresh() {
        File requested = pendingOpenDir;
        if (requested != null) {
            pendingOpenDir = null;
            if (requested.isDirectory()) {
                currentDriveRoot = inferDriveRoot(requested);
                currentDir = requested;
            }
        }
        pushState();
    }

    public FileManagerCallbacks createCallbacks() {
        return new FileManagerCallbacks() {
            @Override
            public void onUpDir() {
                navigateUp();
            }

            @Override
            public void onDriveOptionSelected(String id) {
                handleDriveOptionSelected(id);
            }

            @Override
            public void onOpenDirectory(String path) {
                loadDirectory(new File(path));
            }

            @Override
            public void onRunFile(String path) {
                File file = new File(path);
                performContainerAction(file, container -> runFileDirectly(file, container, null));
            }

            @Override
            public void onRunFileWithOptions(String path) {
                File file = new File(path);
                ThemedAlertHost.prompt(activity, UiStrings.get(R.string.fm_run_args_prompt), "",
                        UiStrings.get(R.string.fm_run), args ->
                                performContainerAction(file, container -> runFileDirectly(file, container, args)));
            }

            @Override
            public void onAddGame(String path) {
                File file = new File(path);
                performContainerAction(file, container -> createShortcutDirectly(file, container));
            }

            @Override
            public void onCopyFiles(List<String> paths) {
                copyToClipboard(paths, false);
            }

            @Override
            public void onCutFiles(List<String> paths) {
                copyToClipboard(paths, true);
            }

            @Override
            public void onRenameFile(String path) {
                renameFile(new File(path));
            }

            @Override
            public void onDeleteFiles(List<String> paths) {
                confirmDelete(paths);
            }

            @Override
            public void onPasteClick() {
                startPasteOperation();
            }

            @Override
            public void onCreateFolder() {
                createNewFolder();
            }

            @Override
            public void onCompressFiles(List<String> paths) {
                compressFiles(paths);
            }

            @Override
            public void onExtractArchive(String path) {
                extractArchive(new File(path));
            }

            @Override
            public void onInstallWcp(String path) {
                installWcpPackage(new File(path));
            }

            @Override
            public void onInstallDriver(String path) {
                installDriverPackage(new File(path));
            }

            @Override
            public void onShowProperties(String path) {
                showProperties(new File(path));
            }

            @Override
            public void onToggleHidden() {
                showHidden = !showHidden;
                pushState();
            }
        };
    }

    // Rebuilds the whole screen state off the UI thread and delivers it once ready,
    // dropping stale results if the user navigated elsewhere in the meantime.
    private void pushState() {
        if (!active || currentDir == null) return;
        final File dirSnapshot = currentDir;
        final File rootSnapshot = currentDriveRoot;
        final boolean hiddenSnapshot = showHidden;
        final int pasteCountSnapshot = clipboardFiles.size();
        final boolean cutSnapshot = isCutOperation;
        final int gen = loadGeneration.incrementAndGet();
        ioExecutor.execute(() -> {
            FileManagerModel model = buildModel(dirSnapshot, rootSnapshot, hiddenSnapshot, pasteCountSnapshot, cutSnapshot);
            mainHandler.post(() -> {
                if (active && gen == loadGeneration.get()) {
                    modelSink.accept(model);
                }
            });
        });
    }

    private FileManagerModel buildModel(File dir, File driveRoot, boolean includeHidden, int pasteCount, boolean isCut) {
        String path = dir.getAbsolutePath();

        String driveTitle;
        FileManagerIcon driveIcon;
        String normalized = normalizeFilePath(path);
        String primary = normalizeFilePath(Environment.getExternalStorageDirectory().getAbsolutePath());
        if (normalized.contains("/.wine/drive_c")) {
            driveTitle = "C: drive_c";
            driveIcon = FileManagerIcon.WINE;
        } else if (normalized.equals(primary) || normalized.startsWith(primary + File.separator)) {
            driveTitle = "Drive D:";
            driveIcon = FileManagerIcon.INTERNAL_STORAGE;
        } else if (normalized.startsWith("/storage/") && !normalized.startsWith("/storage/emulated")) {
            driveTitle = "External Storage";
            driveIcon = FileManagerIcon.INTERNAL_STORAGE;
        } else {
            driveTitle = "Drive Z:";
            driveIcon = FileManagerIcon.SYSTEM_DRIVE;
        }

        String storageUsedText = "";
        int storagePercent = 0;
        File storageTarget = driveRoot != null ? driveRoot : dir;
        if (storageTarget != null && storageTarget.exists()) {
            try {
                StatFs stat = new StatFs(storageTarget.getAbsolutePath());
                long total = stat.getTotalBytes();
                long free = stat.getAvailableBytes();
                long used = Math.max(0L, total - free);
                storagePercent = total > 0 ? Math.min(100, Math.round((used * 100f) / total)) : 0;
                storageUsedText = Formatter.formatShortFileSize(activity, used) + " / " +
                        Formatter.formatShortFileSize(activity, total);
            } catch (Exception ignored) {}
        }

        return new FileManagerModel(
                path,
                buildEntries(dir, includeHidden),
                driveTitle,
                driveIcon,
                buildDriveOptions(),
                storageUsedText,
                storagePercent,
                pasteCount,
                isCut,
                includeHidden
        );
    }

    private List<FileEntryUiModel> buildEntries(File dir, boolean includeHidden) {
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) return Collections.emptyList();

        List<FileEntryUiModel> result = new ArrayList<>(files.length);
        for (File file : files) {
            String name = file.getName();
            if (!includeHidden && name.startsWith(".")) continue;
            boolean isDir = file.isDirectory();
            boolean executable = !isDir && isExecutable(file);
            boolean wcp = !isDir && isWcpPackage(file);
            boolean archive = !isDir && isArchive(file);
            FileManagerIcon icon;
            String iconCachePath = null;
            int itemCount = -1;
            String displayName = name;
            if (isDir) {
                icon = FileManagerIcon.FOLDER;
                String[] children = file.list();
                itemCount = children != null ? children.length : 0;
            } else if (executable) {
                icon = FileManagerIcon.WINE;
                iconCachePath = getFileIconCacheFile(file).getAbsolutePath();
                displayName = getSmartDisplayName(file);
            } else if (archive) {
                icon = FileManagerIcon.ARCHIVE;
            } else {
                icon = FileManagerIcon.FILE;
            }
            result.add(new FileEntryUiModel(
                    file.getAbsolutePath(), name, displayName, isDir, executable, archive,
                    wcp, file.length(), file.lastModified(), itemCount, icon, iconCachePath
            ));
        }

        Collections.sort(result, (e1, e2) -> {
            if (e1.isDirectory() != e2.isDirectory()) return e1.isDirectory() ? -1 : 1;
            if (!e1.isDirectory() && e1.isExecutable() != e2.isExecutable()) return e1.isExecutable() ? -1 : 1;
            return e1.getName().compareToIgnoreCase(e2.getName());
        });
        return result;
    }

    private List<DriveOptionUiModel> buildDriveOptions() {
        List<DriveOptionUiModel> options = new ArrayList<>();

        File dRoot = Environment.getExternalStorageDirectory();
        options.add(new DriveOptionUiModel(DRIVE_ID_D, "D:", "Downloads", samePath(currentDriveRoot, dRoot)));

        boolean inDriveC = currentDir != null && normalizeFilePath(currentDir.getAbsolutePath()).contains("/.wine/drive_c");
        options.add(new DriveOptionUiModel(DRIVE_ID_C, "C:", "Wine", inDriveC));

        File rootFs = new File(activity.getFilesDir(), "imagefs");
        options.add(new DriveOptionUiModel(DRIVE_ID_Z, "Z:", "RootFS", samePath(currentDriveRoot, rootFs)));

        if (discoveredExternalStorageRoots != null) {
            for (File external : discoveredExternalStorageRoots) {
                options.add(new DriveOptionUiModel(
                        external.getAbsolutePath(), external.getName(), "USB/SD",
                        samePath(currentDriveRoot, external)));
            }
        }

        options.add(new DriveOptionUiModel(
                DRIVE_ID_SCAN,
                "SD/USB",
                "",
                false));
        return options;
    }

    private void handleDriveOptionSelected(String id) {
        if (DRIVE_ID_D.equals(id)) {
            File dRoot = Environment.getExternalStorageDirectory();
            File downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            openDrive(downloads.exists() ? downloads : dRoot, dRoot);
        } else if (DRIVE_ID_C.equals(id)) {
            handleDriveCSelection();
        } else if (DRIVE_ID_Z.equals(id)) {
            File rootFs = new File(activity.getFilesDir(), "imagefs");
            if (rootFs.exists()) openDrive(rootFs, rootFs);
            else WinToast.show(activity, UiStrings.get(R.string.ui_rootfs_not_found), Toast.LENGTH_SHORT);
        } else if (DRIVE_ID_SCAN.equals(id)) {
            discoverExternalStorage();
        } else {
            File external = new File(id);
            openDrive(external, external);
        }
    }

    private String normalizeFilePath(String path) {
        if (path == null) return "";
        try {
            return new File(path).getCanonicalPath();
        } catch (IOException e) {
            return new File(path).getAbsolutePath();
        }
    }

    private boolean samePath(File first, File second) {
        if (first == null || second == null) return false;
        return normalizeFilePath(first.getAbsolutePath()).equals(normalizeFilePath(second.getAbsolutePath()));
    }

    private boolean isWithinRoot(File file, File root) {
        if (file == null || root == null) return true;
        String filePath = normalizeFilePath(file.getAbsolutePath());
        String rootPath = normalizeFilePath(root.getAbsolutePath());
        return filePath.equals(rootPath) || filePath.startsWith(rootPath + File.separator);
    }

    private List<File> getExternalStorageRoots() {
        ArrayList<File> result = new ArrayList<>();
        java.util.LinkedHashMap<String, File> roots = new java.util.LinkedHashMap<>();
        String primaryPath = normalizeFilePath(Environment.getExternalStorageDirectory().getAbsolutePath());

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            android.os.storage.StorageManager storageManager =
                    (android.os.storage.StorageManager) activity.getSystemService(Context.STORAGE_SERVICE);
            if (storageManager != null) {
                for (android.os.storage.StorageVolume volume : storageManager.getStorageVolumes()) {
                    if (volume.isPrimary()) continue;
                    File directory = volume.getDirectory();
                    if (directory != null && directory.exists()) {
                        roots.put(normalizeFilePath(directory.getAbsolutePath()), directory);
                    }
                }
            }
        }

        File[] appExternalDirs = activity.getExternalFilesDirs(null);
        if (appExternalDirs != null) {
            for (File appDir : appExternalDirs) {
                if (appDir == null) continue;
                File cursor = appDir;
                while (cursor != null && cursor.getParentFile() != null) {
                    File parent = cursor.getParentFile();
                    if ("/storage".equals(parent.getAbsolutePath())) {
                        String path = normalizeFilePath(cursor.getAbsolutePath());
                        if (!path.equals(primaryPath)) roots.put(path, cursor);
                        break;
                    }
                    cursor = parent;
                }
            }
        }

        File[] entries = new File("/storage").listFiles();
        if (entries != null) {
            for (File entry : entries) {
                String name = entry.getName();
                if (!entry.isDirectory() || name.equals("emulated") || name.equals("self")) continue;
                String path = normalizeFilePath(entry.getAbsolutePath());
                if (!path.equals(primaryPath) && entry.exists()) roots.put(path, entry);
            }
        }

        result.addAll(roots.values());
        result.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        return result;
    }

    private void discoverExternalStorage() {
        discoveredExternalStorageRoots = getExternalStorageRoots();
        pushState();
        if (discoveredExternalStorageRoots.isEmpty()) {
            WinToast.show(activity, UiStrings.get(R.string.ui_no_external_storage_found), Toast.LENGTH_SHORT);
        }
    }

    private void openDrive(File directory, File driveRoot) {
        if (directory == null || !directory.exists() || !directory.isDirectory() || !directory.canRead()) {
            WinToast.show(activity, UiStrings.get(R.string.ui_storage_is_not_accessible), Toast.LENGTH_SHORT);
            return;
        }
        currentDriveRoot = driveRoot != null ? driveRoot : inferDriveRoot(directory);
        loadDirectory(directory);
    }

    private File inferDriveRoot(File directory) {
        if (directory == null) return Environment.getExternalStorageDirectory();
        String path = normalizeFilePath(directory.getAbsolutePath());
        String primary = normalizeFilePath(Environment.getExternalStorageDirectory().getAbsolutePath());
        if (path.equals(primary) || path.startsWith(primary + File.separator)) {
            return Environment.getExternalStorageDirectory();
        }

        int driveCIndex = path.indexOf("/.wine/drive_c");
        if (driveCIndex >= 0) {
            return new File(path.substring(0, driveCIndex + "/.wine/drive_c".length()));
        }

        if (path.startsWith("/storage/")) {
            String rest = path.substring("/storage/".length());
            int slash = rest.indexOf('/');
            String volume = slash >= 0 ? rest.substring(0, slash) : rest;
            if (!volume.isEmpty() && !volume.equals("emulated") && !volume.equals("self")) {
                File external = new File("/storage/" + volume);
                if (external.exists()) return external;
            }
        }

        File imageFs = new File(activity.getFilesDir(), "imagefs");
        String imageFsPath = normalizeFilePath(imageFs.getAbsolutePath());
        if (path.equals(imageFsPath) || path.startsWith(imageFsPath + File.separator)) return imageFs;
        return directory;
    }

    private void handleDriveCSelection() {
        ArrayList<Container> containers = getContainerManager().getContainers();
        if (containers == null || containers.isEmpty()) {
            ThemedAlertHost.info(activity, "No Containers", "You need to create a container first to access Drive C:.");
            return;
        }

        if (containers.size() == 1) {
            navigateToContainerDriveC(containers.get(0));
        } else {
            List<ThemedAlertHost.ActionItem> items = new ArrayList<>();
            for (Container container : containers) {
                items.add(new ThemedAlertHost.ActionItem(container.getName(), () -> navigateToContainerDriveC(container)));
            }
            ThemedAlertHost.actions(activity, "Select Container Drive C:", items);
        }
    }

    private void navigateToContainerDriveC(Container container) {
        File driveC = new File(container.getRootDir(), ".wine/drive_c");
        File windowsDir = new File(driveC, "windows");
        if (driveC.exists() && driveC.isDirectory() && windowsDir.exists()) {
            openDrive(driveC, driveC);
            WinToast.show(activity, UiStrings.get(R.string.ui_opened_c_drive, container.getName()), Toast.LENGTH_SHORT);
        } else {
            ThemedAlertHost.info(activity, "Drive C: Not Initialized",
                    "The Wine system files (Drive C:) for '" + container.getName() + "' are missing.\n\n" +
                            "Please RUN this container once to generate the filesystem.");
        }
    }

    private void navigateUp() {
        if (currentDir == null) return;
        if (currentDriveRoot != null && samePath(currentDir, currentDriveRoot)) {
            WinToast.show(activity, UiStrings.get(R.string.ui_drive_root_reached), Toast.LENGTH_SHORT);
            return;
        }

        File parent = currentDir.getParentFile();
        if (parent != null && parent.canRead() && isWithinRoot(parent, currentDriveRoot)) {
            loadDirectory(parent);
        } else {
            WinToast.show(activity, UiStrings.get(R.string.ui_drive_root_reached), Toast.LENGTH_SHORT);
        }
    }

    private void loadDirectory(File dir) {
        if (dir == null || !dir.exists() || !dir.isDirectory() || !dir.canRead()) {
            WinToast.show(activity, UiStrings.get(R.string.ui_folder_is_not_accessible), Toast.LENGTH_SHORT);
            return;
        }
        currentDir = dir;
        if (currentDriveRoot == null) currentDriveRoot = inferDriveRoot(dir);
        pushState();
    }

    private void performContainerAction(File file, ContainerAction action) {
        ArrayList<Container> containers = getContainerManager().getContainers();
        if (containers == null || containers.isEmpty()) {
            WinToast.show(activity, UiStrings.get(R.string.ui_create_a_container_first), Toast.LENGTH_SHORT);
            return;
        }

        if (containers.size() == 1) {
            action.onContainerSelected(containers.get(0));
        } else {
            List<ThemedAlertHost.ActionItem> items = new ArrayList<>();
            for (Container container : containers) {
                items.add(new ThemedAlertHost.ActionItem(container.getName(), () -> action.onContainerSelected(container)));
            }
            ThemedAlertHost.actions(activity, "Select Container", items);
        }
    }

    private File getRemovableStorageRoot(File file) {
        if (file == null) return null;
        String path = normalizeFilePath(file.getAbsolutePath());
        if (!path.startsWith("/storage/")) return null;

        String rest = path.substring("/storage/".length());
        int slash = rest.indexOf('/');
        String volume = slash >= 0 ? rest.substring(0, slash) : rest;
        if (volume.isEmpty() || volume.equals("emulated") || volume.equals("self")) return null;

        File root = new File("/storage/" + volume);
        return root.exists() && root.isDirectory() ? root : null;
    }

    private void setDriveMapping(Container container, String letter, String path) {
        StringBuilder rebuilt = new StringBuilder();
        for (String[] drive : container.drivesIterator()) {
            if (drive == null || drive.length < 2 || drive[0] == null || drive[1] == null) continue;
            String existingLetter = drive[0].replace(":", "").trim().toUpperCase(Locale.ENGLISH);
            if (existingLetter.equals(letter)) continue;
            rebuilt.append(existingLetter).append(':').append(drive[1]);
        }
        rebuilt.append(letter).append(':').append(path);
        container.setDrives(rebuilt.toString());
        container.saveData();
    }

    private boolean ensureExternalStorageMapped(Container container, File file) {
        File volumeRoot = getRemovableStorageRoot(file);
        if (volumeRoot == null) return true;

        String filePath = normalizeFilePath(file.getAbsolutePath());
        String volumePath = normalizeFilePath(volumeRoot.getAbsolutePath());
        String volumeName = volumeRoot.getName();
        boolean[] used = new boolean[26];

        for (String[] drive : container.drivesIterator()) {
            if (drive == null || drive.length < 2 || drive[0] == null || drive[1] == null) continue;
            String letter = drive[0].replace(":", "").trim().toUpperCase(Locale.ENGLISH);
            if (letter.length() == 1) {
                int index = letter.charAt(0) - 'A';
                if (index >= 0 && index < used.length) used[index] = true;
            }

            String mappedPath = normalizeFilePath(drive[1]);
            if (!mappedPath.isEmpty() && (filePath.equals(mappedPath) || filePath.startsWith(mappedPath + File.separator))) {
                WineUtils.createDosdevicesSymlinks(container);
                return true;
            }

            String legacyRoot = normalizeFilePath("/mnt/media_rw/" + volumeName);
            if (mappedPath.equals(legacyRoot) || mappedPath.startsWith(legacyRoot + File.separator)) {
                setDriveMapping(container, letter, volumePath);
                WineUtils.createDosdevicesSymlinks(container);
                return true;
            }
        }

        char driveLetter = 0;
        for (char candidate = 'E'; candidate <= 'Y'; candidate++) {
            int index = candidate - 'A';
            if (!used[index]) {
                driveLetter = candidate;
                break;
            }
        }
        if (driveLetter == 0) return false;

        setDriveMapping(container, String.valueOf(driveLetter), volumePath);
        WineUtils.createDosdevicesSymlinks(container);
        return true;
    }

    private String getContainerWineHome(Container container) {
        File imagefs = new File(activity.getFilesDir(), "imagefs");
        String imagefsPath = normalizeFilePath(imagefs.getAbsolutePath());
        String rootPath = normalizeFilePath(container.getRootDir().getAbsolutePath());
        return rootPath.startsWith(imagefsPath)
                ? rootPath.substring(imagefsPath.length())
                : "/home/" + ImageFs.USER;
    }

    private String toDesktopWindowsPath(File file, Container container) {
        String filePath = normalizeFilePath(file.getAbsolutePath());
        File driveC = new File(container.getRootDir(), ".wine/drive_c");
        String driveCPath = normalizeFilePath(driveC.getAbsolutePath());
        if (filePath.equals(driveCPath) || filePath.startsWith(driveCPath + File.separator)) {
            String rel = filePath.substring(driveCPath.length()).replace(File.separatorChar, '\\');
            while (rel.startsWith("\\")) rel = rel.substring(1);
            return "C:\\" + rel;
        }

        for (String[] drive : container.drivesIterator()) {
            if (drive == null || drive.length < 2 || drive[0] == null || drive[1] == null) continue;
            String driveLetter = drive[0].replace(":", "").trim();
            String drivePath = normalizeFilePath(drive[1]);
            if (driveLetter.isEmpty() || drivePath.isEmpty()) continue;
            if (filePath.equals(drivePath) || filePath.startsWith(drivePath + File.separator)) {
                String relativePath = filePath.substring(drivePath.length()).replace(File.separatorChar, '\\');
                while (relativePath.startsWith("\\")) relativePath = relativePath.substring(1);
                return driveLetter.toUpperCase(Locale.ENGLISH) + ":\\" + relativePath;
            }
        }

        File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        String downloadsPath = normalizeFilePath(downloadsDir.getAbsolutePath());
        if (filePath.equals(downloadsPath) || filePath.startsWith(downloadsPath + File.separator)) {
            String relativePath = filePath.substring(downloadsPath.length()).replace(File.separatorChar, '\\');
            while (relativePath.startsWith("\\")) relativePath = relativePath.substring(1);
            return "D:\\" + relativePath;
        }

        String externalPath = normalizeFilePath(Environment.getExternalStorageDirectory().getAbsolutePath());
        if (filePath.equals(externalPath) || filePath.startsWith(externalPath + File.separator)) {
            String relativePath = filePath.substring(externalPath.length()).replace(File.separatorChar, '\\');
            while (relativePath.startsWith("\\")) relativePath = relativePath.substring(1);
            return "D:\\" + relativePath;
        }
        return "Z:" + filePath.replace('/', '\\');
    }

    private String toDesktopPath(File file, Container container) {
        File parent = file.getParentFile();
        if (parent == null) return "";
        String parentPath = normalizeFilePath(parent.getAbsolutePath());

        for (String[] drive : container.drivesIterator()) {
            if (drive == null || drive.length < 2 || drive[0] == null || drive[1] == null) continue;
            String driveLetter = drive[0].replace(":", "").trim();
            String drivePath = normalizeFilePath(drive[1]);
            if (driveLetter.isEmpty() || drivePath.isEmpty()) continue;
            if (parentPath.equals(drivePath) || parentPath.startsWith(drivePath + File.separator)) {
                String relativePath = parentPath.substring(drivePath.length()).replace(File.separatorChar, '/');
                while (relativePath.startsWith("/")) relativePath = relativePath.substring(1);
                String basePath = getContainerWineHome(container) + "/.wine/dosdevices/" +
                        driveLetter.toLowerCase(Locale.ENGLISH) + ":";
                return relativePath.isEmpty() ? basePath : basePath + "/" + relativePath;
            }
        }

        File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        String downloadsPath = normalizeFilePath(downloadsDir.getAbsolutePath());
        if (parentPath.equals(downloadsPath) || parentPath.startsWith(downloadsPath + File.separator)) {
            String relativePath = parentPath.substring(downloadsPath.length()).replace(File.separatorChar, '/');
            while (relativePath.startsWith("/")) relativePath = relativePath.substring(1);
            String dBase = getContainerWineHome(container) + "/.wine/dosdevices/d:";
            return relativePath.isEmpty() ? dBase : dBase + "/" + relativePath;
        }

        String externalPath = normalizeFilePath(Environment.getExternalStorageDirectory().getAbsolutePath());
        if (parentPath.equals(externalPath) || parentPath.startsWith(externalPath + File.separator)) {
            String relativePath = parentPath.substring(externalPath.length()).replace(File.separatorChar, '/');
            while (relativePath.startsWith("/")) relativePath = relativePath.substring(1);
            String dBase = getContainerWineHome(container) + "/.wine/dosdevices/d:";
            return relativePath.isEmpty() ? dBase : dBase + "/" + relativePath;
        }
        return parentPath;
    }

    private void writeDesktopEntry(PrintWriter writer, String name, String execPath, String path, String icon, Container container) {
        writer.println("[Desktop Entry]");
        writer.println("Name=" + name);
        String escapedExecPath = StringUtils.escapeFileDOSPath(execPath);
        String winePrefix = getContainerWineHome(container) + "/.wine";
        writer.println("Exec=env WINEPREFIX=\"" + winePrefix + "\" wine " + escapedExecPath);
        writer.println("Type=Application");
        if (path != null && !path.isEmpty()) writer.println("Path=" + path);
        if (icon != null && !icon.isEmpty()) writer.println("Icon=" + icon);
        writer.println("container_id:" + container.id);
    }

    private void runFileDirectly(File file, Container container, String extraArgs) {
        try {
            if (!ensureExternalStorageMapped(container, file)) {
                WinToast.show(activity, UiStrings.get(R.string.ui_no_free_drive_letter), Toast.LENGTH_LONG);
                return;
            }

            File tempShortcut = new File(activity.getCacheDir(), "temp_run.desktop");
            String winePrefix = getContainerWineHome(container) + "/.wine";
            String argsTrimmed = extraArgs == null ? "" : extraArgs.trim();

            try (PrintWriter writer = new PrintWriter(new FileWriter(tempShortcut))) {
                writer.println("[Desktop Entry]");
                writer.println("Name=" + file.getName());
                writer.println("Exec=env WINEPREFIX=\"" + winePrefix + "\" wine \"" + file.getAbsolutePath() + "\"");
                writer.println("Type=Application");
                writer.println("container_id:" + container.id);
                if (!argsTrimmed.isEmpty()) {
                    writer.println();
                    writer.println("[Extra Data]");
                    writer.println("execArgs=" + argsTrimmed);
                }
            }

            Intent intent = new Intent();
            intent.setClassName(activity.getPackageName(), "com.winlator.cmod.XServerDisplayActivity");
            intent.putExtra("container_id", container.id);
            intent.putExtra("shortcut_path", tempShortcut.getAbsolutePath());
            activity.startActivity(intent);
        } catch (Exception e) {
            WinToast.show(activity, UiStrings.get(R.string.ui_error_launching, e.getMessage()), Toast.LENGTH_LONG);
            e.printStackTrace();
        }
    }

    private void createShortcutDirectly(File file, Container container) {
        try {
            if (!ensureExternalStorageMapped(container, file)) {
                WinToast.show(activity, UiStrings.get(R.string.ui_no_free_drive_letter), Toast.LENGTH_LONG);
                return;
            }

            String displayName = getSmartDisplayName(file);
            String unixPath = file.getAbsolutePath();
            String winePrefix = getContainerWineHome(container) + "/.wine";
            File shortcutsDir = container.getDesktopDir();
            if (!shortcutsDir.exists()) shortcutsDir.mkdirs();
            File desktopFile = new File(shortcutsDir, displayName + ".desktop");

            try (PrintWriter writer = new PrintWriter(new FileWriter(desktopFile))) {
                writer.println("[Desktop Entry]");
                writer.println("Name=" + displayName);
                writer.println("Exec=env WINEPREFIX=\"" + winePrefix + "\" wine \"" + unixPath + "\"");
                writer.println("Type=Application");
                writer.println("Icon=" + displayName);
                writer.println("container_id:" + container.id);
            }
            WinToast.show(activity, UiStrings.get(R.string.ui_game_added_to_library), Toast.LENGTH_SHORT);

            File iconDir64 = container.getIconsDir(64);
            if (!iconDir64.exists()) iconDir64.mkdirs();
            File iconDest = new File(iconDir64, displayName + ".png");
            boolean iconExtracted = ExeIconExtractor.extractIcon(file, iconDest);

            File iconsDir = new File(Environment.getExternalStorageDirectory(), "Winlator/icons");
            if (!iconsDir.exists()) iconsDir.mkdirs();
            if (iconExtracted) {
                File userIcon = new File(iconsDir, displayName + ".png");
                if (!userIcon.exists()) {
                    try {
                        FileUtils.copy(iconDest, userIcon);
                    } catch (Exception ignored) {}
                }
            }

            File coversDir = new File(Environment.getExternalStorageDirectory(), "Winlator/covers");
            if (!coversDir.exists()) coversDir.mkdirs();
            File autoCover = new File(coversDir, displayName + ".png");
            if (autoCover.exists()) autoCover.delete();
            File staleBanner = new File(new File(Environment.getExternalStorageDirectory(), "Winlator/banners"), displayName + ".png");
            if (staleBanner.exists()) staleBanner.delete();
            File staleGenerated = new File(coversDir, displayName + ".gen.png");
            if (staleGenerated.exists()) staleGenerated.delete();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void createNewFolder() {
        if (currentDir == null) return;
        ThemedAlertHost.prompt(activity, UiStrings.get(R.string.fm_new_folder), "",
                UiStrings.get(R.string.fm_new_folder), name -> {
                    String trimmed = name == null ? "" : name.trim();
                    if (trimmed.isEmpty()) return;
                    if (trimmed.contains("/") || trimmed.equals(".") || trimmed.equals("..")) {
                        WinToast.show(activity, UiStrings.get(R.string.ui_name_cant_contain_slash), Toast.LENGTH_SHORT);
                        return;
                    }
                    File target = new File(currentDir, trimmed);
                    if (target.exists()) {
                        WinToast.show(activity, "\"" + trimmed + "\" already exists", Toast.LENGTH_SHORT);
                        return;
                    }
                    if (target.mkdirs()) {
                        loadDirectory(currentDir);
                        WinToast.show(activity, UiStrings.get(R.string.fm_folder_created, trimmed), Toast.LENGTH_SHORT);
                    } else {
                        WinToast.show(activity, UiStrings.get(R.string.fm_folder_create_failed), Toast.LENGTH_SHORT);
                    }
                });
    }

    private void copyToClipboard(List<String> paths, boolean isCut) {
        if (paths == null || paths.isEmpty()) return;
        clipboardFiles.clear();
        for (String p : paths) {
            File f = new File(p);
            if (f.exists()) clipboardFiles.add(f);
        }
        if (clipboardFiles.isEmpty()) return;
        this.isCutOperation = isCut;
        pushState();
        String label = clipboardFiles.size() == 1
                ? clipboardFiles.get(0).getName()
                : clipboardFiles.size() + " items";
        WinToast.show(activity, (isCut ? UiStrings.get(R.string.ui_cut_file, label) : UiStrings.get(R.string.ui_copied_file, label)), Toast.LENGTH_SHORT);
    }

    private void startPasteOperation() {
        List<File> sources = new ArrayList<>();
        for (File f : clipboardFiles) {
            if (f != null && f.exists()) sources.add(f);
        }
        if (sources.isEmpty()) {
            WinToast.show(activity, UiStrings.get(R.string.ui_nothing_to_paste), Toast.LENGTH_SHORT);
            return;
        }

        if (sources.size() == 1) {
            File source = sources.get(0);
            File dest = new File(currentDir, source.getName());
            if (dest.exists()) {
                List<ThemedAlertHost.Option> options = new ArrayList<>();
                options.add(new ThemedAlertHost.Option("Replace", () -> {
                    deleteRecursive(dest);
                    executeBatchPaste(sources, true);
                }, true));
                options.add(new ThemedAlertHost.Option("Rename", () -> executeBatchPaste(sources, false)));
                ThemedAlertHost.choice(activity, "File Conflict",
                        "The destination \"" + dest.getName() + "\" already exists.", options, "Cancel");
                return;
            }
        } else {
            boolean anyConflict = false;
            for (File s : sources) {
                if (new File(currentDir, s.getName()).exists()) {
                    anyConflict = true;
                    break;
                }
            }
            if (anyConflict) {
                List<ThemedAlertHost.Option> options = new ArrayList<>();
                options.add(new ThemedAlertHost.Option("Replace existing", () -> executeBatchPaste(sources, true), true));
                options.add(new ThemedAlertHost.Option("Keep both (Rename)", () -> executeBatchPaste(sources, false)));
                ThemedAlertHost.choice(activity, "File Conflict",
                        "Some destination items already exist.", options, "Cancel");
                return;
            }
        }
        executeBatchPaste(sources, false);
    }

    private File getUniqueDestination(File dir, String name) {
        File dest = new File(dir, name);
        if (!dest.exists()) return dest;
        String baseName = name;
        String extension = "";
        int dotIndex = name.lastIndexOf('.');
        if (dotIndex > 0) {
            baseName = name.substring(0, dotIndex);
            extension = name.substring(dotIndex);
        }
        int counter = 1;
        while (dest.exists()) {
            dest = new File(dir, baseName + " (" + counter + ")" + extension);
            counter++;
        }
        return dest;
    }

    private void executeBatchPaste(List<File> sources, boolean replaceConflicts) {
        if (isCutOperation && !replaceConflicts) {
            boolean allMovedInstantly = true;
            for (File source : sources) {
                File dest = new File(currentDir, source.getName());
                if (dest.exists()) dest = getUniqueDestination(currentDir, source.getName());
                if (!source.renameTo(dest)) {
                    allMovedInstantly = false;
                    break;
                }
            }
            if (allMovedInstantly) {
                WinToast.show(activity, UiStrings.get(R.string.ui_moved_instantly), Toast.LENGTH_SHORT);
                finishPaste(true);
                return;
            }
        }

        showProgressDialog(isCutOperation ? "Moving..." : "Copying...");
        isOperationCancelled = false;
        final File targetDir = currentDir;
        new Thread(() -> {
            List<File> created = new ArrayList<>();
            try {
                long totalBytes = 0;
                for (File source : sources) {
                    if (source.exists()) totalBytes += getFolderSize(source);
                }
                AtomicLong copiedBytes = new AtomicLong(0);
                for (File source : sources) {
                    if (isOperationCancelled) break;
                    if (!source.exists()) continue;
                    File dest = new File(targetDir, source.getName());
                    if (samePath(source, dest)) continue;
                    if (dest.exists()) {
                        if (replaceConflicts) deleteRecursive(dest);
                        else dest = getUniqueDestination(targetDir, source.getName());
                    }
                    if (isCutOperation && source.renameTo(dest)) {
                        continue;
                    }
                    created.add(dest);
                    copyRecursiveWithProgress(source, dest, totalBytes, copiedBytes);
                    if (isCutOperation && !isOperationCancelled) {
                        long srcSize = getFolderSize(source);
                        long dstSize = getFolderSize(dest);
                        if (srcSize == dstSize && source.canRead()) deleteRecursive(source);
                        else throw new IOException("Safety Stop: Sizes mismatch (" + srcSize + " vs " + dstSize + ") or source unreadable.");
                    }
                }
                mainHandler.post(() -> {
                    dismissProgressDialog();
                    if (!isOperationCancelled) {
                        WinToast.show(activity, UiStrings.get(R.string.ui_success), Toast.LENGTH_SHORT);
                        finishPaste(isCutOperation);
                    } else {
                        WinToast.show(activity, UiStrings.get(R.string.ui_cancelled), Toast.LENGTH_SHORT);
                        for (File c : created) deleteRecursive(c);
                        loadDirectory(currentDir);
                    }
                });
            } catch (Exception e) {
                final String errorMsg = e.getMessage();
                mainHandler.post(() -> {
                    dismissProgressDialog();
                    WinToast.show(activity, UiStrings.get(R.string.ui_error_source_preserved, errorMsg), Toast.LENGTH_LONG);
                    for (File c : created) deleteRecursive(c);
                    loadDirectory(currentDir);
                });
            }
        }).start();
    }

    private void finishPaste(boolean clearClipboard) {
        if (clearClipboard) {
            clipboardFiles.clear();
        }
        loadDirectory(currentDir);
    }

    private void compressFiles(List<String> paths) {
        if (paths == null || paths.isEmpty() || currentDir == null) return;
        List<File> sources = new ArrayList<>();
        for (String p : paths) {
            File f = new File(p);
            if (f.exists()) sources.add(f);
        }
        if (sources.isEmpty()) return;
        String defaultName = sources.size() == 1 ? sources.get(0).getName() + ".zip" : "Archive.zip";
        ThemedAlertHost.prompt(activity, UiStrings.get(R.string.fm_compress), defaultName,
                UiStrings.get(R.string.fm_compress), rawName -> {
                    String name = rawName == null ? "" : rawName.trim();
                    if (name.isEmpty()) return;
                    if (name.contains("/")) {
                        WinToast.show(activity, UiStrings.get(R.string.ui_name_cant_contain_slash), Toast.LENGTH_SHORT);
                        return;
                    }
                    if (!name.toLowerCase(Locale.ENGLISH).endsWith(".zip")) name += ".zip";
                    File destZip = getUniqueDestination(currentDir, name);
                    showProgressDialog(UiStrings.get(R.string.fm_compressing));
                    isOperationCancelled = false;
                    new Thread(() -> {
                        try {
                            long totalBytes = 0;
                            for (File s : sources) totalBytes += getFolderSize(s);
                            AtomicLong doneBytes = new AtomicLong(0);
                            try (java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(
                                    new java.io.BufferedOutputStream(new FileOutputStream(destZip), 65536))) {
                                for (File s : sources) {
                                    if (isOperationCancelled) break;
                                    addFileToZip(zos, s, s.getName(), totalBytes, doneBytes);
                                }
                            }
                            if (isOperationCancelled) {
                                destZip.delete();
                            }
                            mainHandler.post(() -> {
                                dismissProgressDialog();
                                if (isOperationCancelled) {
                                    WinToast.show(activity, UiStrings.get(R.string.ui_cancelled), Toast.LENGTH_SHORT);
                                } else {
                                    WinToast.show(activity, UiStrings.get(R.string.fm_compressed_to, destZip.getName()), Toast.LENGTH_SHORT);
                                }
                                loadDirectory(currentDir);
                            });
                        } catch (Exception e) {
                            destZip.delete();
                            final String msg = e.getMessage();
                            mainHandler.post(() -> {
                                dismissProgressDialog();
                                WinToast.show(activity, msg != null ? msg : "Compression failed", Toast.LENGTH_LONG);
                                loadDirectory(currentDir);
                            });
                        }
                    }).start();
                });
    }

    private void addFileToZip(java.util.zip.ZipOutputStream zos, File file, String entryName,
                              long totalBytes, AtomicLong doneBytes) throws IOException {
        if (isOperationCancelled) return;
        if (file.isDirectory()) {
            String dirEntry = entryName.endsWith("/") ? entryName : entryName + "/";
            zos.putNextEntry(new java.util.zip.ZipEntry(dirEntry));
            zos.closeEntry();
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    addFileToZip(zos, child, dirEntry + child.getName(), totalBytes, doneBytes);
                }
            }
            return;
        }
        zos.putNextEntry(new java.util.zip.ZipEntry(entryName));
        byte[] buffer = new byte[65536];
        long oneMb = 1024 * 1024;
        try (FileInputStream in = new FileInputStream(file)) {
            int len;
            while ((len = in.read(buffer)) > 0) {
                if (isOperationCancelled) break;
                zos.write(buffer, 0, len);
                long oldVal = doneBytes.get();
                long newVal = doneBytes.addAndGet(len);
                if ((newVal / oneMb) > (oldVal / oneMb)) updateProgress(newVal, totalBytes);
            }
        }
        zos.closeEntry();
    }

    private void extractArchive(File archive) {
        if (archive == null || !archive.isFile() || currentDir == null) return;
        String lower = archive.getName().toLowerCase(Locale.ENGLISH);
        boolean isZip = lower.endsWith(".zip");
        boolean isZst = lower.endsWith(".tzst") || lower.endsWith(".tar.zst") || lower.endsWith(".wcp");
        boolean isXz = lower.endsWith(".txz") || lower.endsWith(".tar.xz");
        if (!isZip && !isZst && !isXz) {
            WinToast.show(activity, UiStrings.get(R.string.fm_extract_unsupported), Toast.LENGTH_SHORT);
            return;
        }

        String folderBase = archive.getName()
                .replaceFirst("(?i)\\.(tar\\.zst|tar\\.xz|tzst|txz|zip|wcp)$", "");
        if (folderBase.isEmpty()) folderBase = "Extracted";
        File destDir = getUniqueDestination(currentDir, folderBase);

        showProgressDialog(UiStrings.get(R.string.fm_extracting));
        isOperationCancelled = false;
        new Thread(() -> {
            try {
                if (!destDir.mkdirs()) throw new IOException("Could not create destination folder");
                if (isZip) {
                    String canonicalDest = destDir.getCanonicalPath() + File.separator;
                    long total = Math.max(1L, archive.length());
                    AtomicLong readBytes = new AtomicLong(0);
                    byte[] buf = new byte[65536];
                    try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(
                            new java.io.BufferedInputStream(new FileInputStream(archive), 65536))) {
                        java.util.zip.ZipEntry entry;
                        while ((entry = zis.getNextEntry()) != null) {
                            if (isOperationCancelled) break;
                            File outFile = new File(destDir, entry.getName());
                            String canonicalOut = outFile.getCanonicalPath();
                            if (!canonicalOut.startsWith(canonicalDest)) {
                                throw new IOException("Blocked unsafe archive entry: " + entry.getName());
                            }
                            if (entry.isDirectory()) {
                                outFile.mkdirs();
                            } else {
                                File parent = outFile.getParentFile();
                                if (parent != null && !parent.exists()) parent.mkdirs();
                                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                                    int len;
                                    while ((len = zis.read(buf)) > 0) {
                                        if (isOperationCancelled) break;
                                        fos.write(buf, 0, len);
                                        long cur = readBytes.addAndGet(len);
                                        if ((cur % (1024 * 1024)) < len) updateProgress(Math.min(cur, total), total);
                                    }
                                }
                            }
                            zis.closeEntry();
                        }
                    }
                } else {
                    com.winlator.cmod.core.TarCompressorUtils.Type type = isZst
                            ? com.winlator.cmod.core.TarCompressorUtils.Type.ZSTD
                            : com.winlator.cmod.core.TarCompressorUtils.Type.XZ;
                    boolean ok = com.winlator.cmod.core.TarCompressorUtils.extract(type, archive, destDir, null);
                    if (!ok) throw new IOException("Extraction failed");
                }
                if (isOperationCancelled) deleteRecursive(destDir);
                mainHandler.post(() -> {
                    dismissProgressDialog();
                    if (isOperationCancelled) {
                        WinToast.show(activity, UiStrings.get(R.string.ui_cancelled), Toast.LENGTH_SHORT);
                    } else {
                        WinToast.show(activity, UiStrings.get(R.string.fm_extracted_to, destDir.getName()), Toast.LENGTH_SHORT);
                    }
                    loadDirectory(currentDir);
                });
            } catch (Exception e) {
                deleteRecursive(destDir);
                final String msg = e.getMessage();
                mainHandler.post(() -> {
                    dismissProgressDialog();
                    WinToast.show(activity, msg != null ? msg : "Extraction failed", Toast.LENGTH_LONG);
                    loadDirectory(currentDir);
                });
            }
        }).start();
    }

    private void showProperties(File file) {
        if (file == null || !file.exists()) return;
        ioExecutor.execute(() -> {
            boolean isDir = file.isDirectory();
            long size = isDir ? getFolderSize(file) : file.length();
            String[] children = isDir ? file.list() : null;
            String modified = file.lastModified() > 0
                    ? new java.text.SimpleDateFormat("MMM d, yyyy h:mm a", Locale.getDefault())
                    .format(new java.util.Date(file.lastModified()))
                    : "-";
            String perms = (file.canRead() ? "r" : "-") + (file.canWrite() ? "w" : "-") + (file.canExecute() ? "x" : "-");
            StringBuilder msg = new StringBuilder();
            msg.append("Name: ").append(file.getName()).append("\n");
            msg.append("Type: ").append(isDir ? "Folder" : (isExecutable(file) ? "Executable" : (isArchive(file) ? "Archive" : "File"))).append("\n");
            if (isDir) {
                msg.append("Items: ").append(children != null ? children.length : 0).append("\n");
            }
            msg.append("Size: ").append(formatSize(size)).append("\n");
            msg.append("Modified: ").append(modified).append("\n");
            msg.append("Permissions: ").append(perms).append("\n");
            msg.append("Path: ").append(file.getAbsolutePath());
            String details = msg.toString();
            mainHandler.post(() -> {
                if (active) {
                    ThemedAlertHost.info(activity, UiStrings.get(R.string.fm_properties), details);
                }
            });
        });
    }

    private void showProgressDialog(String title) {
        progressOverlay = ThemedProgressHost.show(activity, title, () -> isOperationCancelled = true);
    }

    private void dismissProgressDialog() {
        ThemedProgressHost.dismiss(progressOverlay);
        progressOverlay = null;
    }

    private void updateProgress(long current, long total) {
        int percent = total > 0 ? (int) ((current * 100) / total) : 0;
        final String status = formatSize(current) + " / " + formatSize(total);
        mainHandler.post(() -> ThemedProgressHost.update(progressOverlay, percent, status));
    }

    private long getFolderSize(File file) {
        long size = 0;
        if (file.isDirectory()) {
            File[] files = file.listFiles();
            if (files != null) for (File child : files) size += getFolderSize(child);
        } else {
            size = file.length();
        }
        return size;
    }

    private void copyRecursiveWithProgress(File src, File dst, long totalBytes, AtomicLong copiedBytes) throws IOException {
        if (isOperationCancelled) return;
        if (src.isDirectory()) {
            if (!dst.exists() && !dst.mkdirs()) throw new IOException("Failed to create dir: " + dst.getName());
            String[] children = src.list();
            if (children != null) {
                for (String child : children) {
                    copyRecursiveWithProgress(new File(src, child), new File(dst, child), totalBytes, copiedBytes);
                }
            }
        } else {
            copyFileSafe(src, dst, totalBytes, copiedBytes);
        }
    }

    private void copyFileSafe(File source, File dest, long totalBytes, AtomicLong totalCopied) throws IOException {
        FileInputStream in = null;
        FileOutputStream out = null;
        try {
            in = new FileInputStream(source);
            out = new FileOutputStream(dest);
            byte[] buffer = new byte[65536];
            int len;
            long oneMb = 1024 * 1024;

            while ((len = in.read(buffer)) > 0) {
                if (isOperationCancelled) break;
                out.write(buffer, 0, len);
                long oldTotal = totalCopied.get();
                long newTotal = totalCopied.addAndGet(len);
                if ((newTotal / oneMb) > (oldTotal / oneMb)) updateProgress(newTotal, totalBytes);
            }
            out.flush();
            out.getFD().sync();
        } finally {
            if (in != null) in.close();
            if (out != null) out.close();
        }
    }

    private boolean deleteRecursive(File fileOrDirectory) {
        boolean allDeleted = true;
        if (fileOrDirectory.isDirectory()) {
            File[] children = fileOrDirectory.listFiles();
            if (children != null) for (File child : children) allDeleted &= deleteRecursive(child);
        }
        return fileOrDirectory.delete() && allDeleted;
    }

    private void renameFile(File file) {
        ThemedAlertHost.prompt(activity, "Rename", file.getName(), "OK", newName -> {
            String trimmed = newName == null ? "" : newName.trim();
            if (trimmed.isEmpty() || trimmed.equals(file.getName())) return;
            if (trimmed.contains("/")) {
                WinToast.show(activity, UiStrings.get(R.string.ui_name_cant_contain_slash), Toast.LENGTH_SHORT);
                return;
            }
            File newFile = new File(file.getParent(), trimmed);
            if (newFile.exists()) {
                WinToast.show(activity, "\"" + trimmed + "\" already exists", Toast.LENGTH_SHORT);
                return;
            }
            if (file.renameTo(newFile)) {
                loadDirectory(currentDir);
                WinToast.show(activity, UiStrings.get(R.string.ui_renamed_to_plain, trimmed), Toast.LENGTH_SHORT);
            } else {
                WinToast.show(activity, UiStrings.get(R.string.ui_rename_failed), Toast.LENGTH_SHORT);
            }
        });
    }

    private boolean isExecutable(File f) {
        String name = f.getName().toLowerCase(Locale.ENGLISH);
        return name.endsWith(".exe") || name.endsWith(".msi") || name.endsWith(".bat");
    }

    private boolean isWcpPackage(File f) {
        String name = f.getName().toLowerCase(Locale.ENGLISH);
        return name.endsWith(".wcp") || name.endsWith(".wcp.xz") || name.endsWith(".wcp.zst");
    }

    private boolean isArchive(File f) {
        String name = f.getName().toLowerCase(Locale.ENGLISH);
        return name.endsWith(".zip") || name.endsWith(".rar") || name.endsWith(".7z")
                || name.endsWith(".tar") || name.endsWith(".gz") || name.endsWith(".tgz")
                || name.endsWith(".xz") || name.endsWith(".txz") || name.endsWith(".zst")
                || name.endsWith(".tzst") || name.endsWith(".wcp");
    }

    private void installWcpPackage(File file) {
        if (file == null || !file.isFile()) return;
        View overlay = ThemedProgressHost.show(activity, UiStrings.get(R.string.fm_installing_component), null);
        ThemedProgressHost.update(overlay, 0, file.getName());
        ioExecutor.execute(() -> {
            com.winlator.cmod.contents.ContentsManager manager = new com.winlator.cmod.contents.ContentsManager(activity);
            manager.extraContentFile(
                    android.net.Uri.fromFile(file),
                    progress -> mainHandler.post(() -> ThemedProgressHost.update(overlay, Math.max(0, Math.min(100, progress)), file.getName())),
                    new com.winlator.cmod.contents.ContentsManager.OnInstallFinishedCallback() {
                @Override
                public void onFailed(com.winlator.cmod.contents.ContentsManager.InstallFailedReason reason, Exception e) {
                    com.winlator.cmod.contents.ContentsManager.cleanTmpDir(activity);
                    mainHandler.post(() -> {
                        ThemedProgressHost.dismiss(overlay);
                        String msg = reason == com.winlator.cmod.contents.ContentsManager.InstallFailedReason.ERROR_EXIST
                                ? UiStrings.get(R.string.fm_wcp_already_installed)
                                : UiStrings.get(R.string.fm_wcp_install_failed);
                        WinToast.show(activity, msg, Toast.LENGTH_LONG);
                    });
                }

                @Override
                public void onSucceed(com.winlator.cmod.contents.ContentProfile extracted) {
                    manager.finishInstallContent(extracted, new com.winlator.cmod.contents.ContentsManager.OnInstallFinishedCallback() {
                        @Override
                        public void onFailed(com.winlator.cmod.contents.ContentsManager.InstallFailedReason reason, Exception e) {
                            com.winlator.cmod.contents.ContentsManager.cleanTmpDir(activity);
                            mainHandler.post(() -> {
                                ThemedProgressHost.dismiss(overlay);
                                String msg = reason == com.winlator.cmod.contents.ContentsManager.InstallFailedReason.ERROR_EXIST
                                        ? UiStrings.get(R.string.fm_wcp_already_installed)
                                        : UiStrings.get(R.string.fm_wcp_install_failed);
                                WinToast.show(activity, msg, Toast.LENGTH_LONG);
                            });
                        }

                        @Override
                        public void onSucceed(com.winlator.cmod.contents.ContentProfile installed) {
                            com.winlator.cmod.contents.ContentsManager.cleanTmpDir(activity);
                            manager.syncContents();
                            String label = (installed.type != null ? installed.type.toString() + " " : "") + installed.verName;
                            mainHandler.post(() -> {
                                ThemedProgressHost.dismiss(overlay);
                                WinToast.show(activity, UiStrings.get(R.string.fm_wcp_installed, label.trim()), Toast.LENGTH_LONG);
                            });
                        }
                    });
                }
            });
        });
    }

    private void installDriverPackage(File file) {
        if (file == null || !file.isFile()) return;
        View overlay = ThemedProgressHost.show(activity, UiStrings.get(R.string.fm_installing_driver), null);
        ThemedProgressHost.update(overlay, 50, file.getName());
        ioExecutor.execute(() -> {
            try {
                com.winlator.cmod.contents.DriverPackageInstaller.Result res =
                        com.winlator.cmod.contents.DriverPackageInstaller.install(activity, android.net.Uri.fromFile(file));
                mainHandler.post(() -> {
                    ThemedProgressHost.dismiss(overlay);
                    WinToast.show(activity, UiStrings.get(R.string.fm_driver_installed, res.id), Toast.LENGTH_LONG);
                });
            } catch (Exception e) {
                String detail = e.getMessage();
                String msg = (detail != null && !detail.isEmpty())
                        ? UiStrings.get(R.string.fm_driver_install_failed) + ": " + detail
                        : UiStrings.get(R.string.fm_driver_install_failed);
                mainHandler.post(() -> {
                    ThemedProgressHost.dismiss(overlay);
                    WinToast.show(activity, msg, Toast.LENGTH_LONG);
                });
            }
        });
    }

    public static String detectDriverPackageLabel(File file) {
        if (file == null || !file.isFile() || !file.getName().toLowerCase(Locale.ENGLISH).endsWith(".zip")) {
            return null;
        }
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(file)) {
            String prefix = "";
            java.util.zip.ZipEntry metaEntry = zip.getEntry("meta.json");
            if (metaEntry == null) {
                String candidateRoot = null;
                boolean multipleRoots = false;
                int count = 0;
                java.util.Enumeration<? extends java.util.zip.ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements() && ++count <= 4096) {
                    String name = entries.nextElement().getName();
                    if (name == null || name.isEmpty()) continue;
                    int slash = name.indexOf('/');
                    if (slash <= 0) {
                        multipleRoots = true;
                        break;
                    }
                    String root = name.substring(0, slash + 1);
                    if (candidateRoot == null) candidateRoot = root;
                    else if (!candidateRoot.equals(root)) {
                        multipleRoots = true;
                        break;
                    }
                }
                if (count > 4096) return null;
                if (!multipleRoots && candidateRoot != null) {
                    prefix = candidateRoot;
                    metaEntry = zip.getEntry(prefix + "meta.json");
                }
            }
            if (metaEntry == null || metaEntry.isDirectory() || metaEntry.getSize() > 65536L) return null;

            byte[] buf = new byte[4096];
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            try (java.io.InputStream in = zip.getInputStream(metaEntry)) {
                int n;
                while ((n = in.read(buf)) != -1) {
                    if (out.size() + n > 65536) return null;
                    out.write(buf, 0, n);
                }
            }
            org.json.JSONObject meta = new org.json.JSONObject(new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
            String type = meta.optString("type", "").trim();
            String name = meta.optString("name", "").trim();
            String version = meta.optString("driverVersion", "").trim();
            String libName = meta.optString("libraryName", "").trim();

            if ("gladio".equalsIgnoreCase(type)) {
                if (!prefix.isEmpty()) return null;
                return !name.isEmpty() ? name : (!version.isEmpty() ? "Gladio " + version : "Gladio");
            }
            if ("freedreno".equalsIgnoreCase(type)) {
                if (!prefix.isEmpty()) return null;
                return !name.isEmpty() ? name : (!version.isEmpty() ? "Freedreno " + version : "Freedreno");
            }
            if (name.isEmpty() || libName.isEmpty()
                    || name.equals(".") || name.equals("..")
                    || name.indexOf('/') >= 0 || name.indexOf('\\') >= 0 || name.indexOf('\u0000') >= 0
                    || libName.startsWith("libGL.so")) {
                return null;
            }
            if (zip.getEntry(prefix + libName) == null) return null;
            return (!version.isEmpty() && !name.contains(version)) ? (name + " (" + version + ")") : name;
        } catch (Exception ignored) {
            return null;
        }
    }

    private void confirmDelete(List<String> paths) {
        if (paths == null || paths.isEmpty()) return;
        List<File> targets = new ArrayList<>();
        for (String p : paths) {
            File f = new File(p);
            if (f.exists()) targets.add(f);
        }
        if (targets.isEmpty()) return;
        String label = targets.size() == 1 ? targets.get(0).getName() : targets.size() + " items";
        ThemedAlertHost.confirm(activity, "Delete", "Are you sure you want to delete " + label + "?", "Delete", () -> {
            ioExecutor.execute(() -> {
                boolean allDeleted = true;
                for (File target : targets) {
                    allDeleted &= deleteRecursive(target);
                }
                final boolean deleted = allDeleted;
                mainHandler.post(() -> {
                    loadDirectory(currentDir);
                    if (deleted) WinToast.show(activity, UiStrings.get(R.string.ui_deleted_file, label), Toast.LENGTH_SHORT);
                    else WinToast.show(activity, UiStrings.get(R.string.ui_couldnt_delete_file, label), Toast.LENGTH_LONG);
                });
            });
        }, true);
    }

    private String getSmartDisplayName(File file) {
        String filename = cleanGameName(file.getName());
        String lowerName = filename.toLowerCase(Locale.ENGLISH);
        List<String> genericNames = Arrays.asList(
                "game", "launcher", "setup", "installer", "start", "run",
                "speed", "update", "patch", "loader", "client", "app", "main", "boot", "play",
                "application", "shipping", "x64", "x86", "win64", "win32", "binaries"
        );
        boolean isModOrGeneric = false;
        if (lowerName.contains("mod") || lowerName.contains("fix") || lowerName.contains("crack") || lowerName.contains("patch")) {
            isModOrGeneric = true;
        }
        if (!isModOrGeneric && filename.length() < 4) isModOrGeneric = true;
        if (!isModOrGeneric) {
            for (String gen : genericNames) {
                if (lowerName.equals(gen) || lowerName.startsWith(gen + " ")) {
                    isModOrGeneric = true;
                    break;
                }
            }
        }
        if (isModOrGeneric) {
            File parent = file.getParentFile();
            if (parent != null) {
                String parentName = cleanGameName(parent.getName());
                List<String> genericFolders = Arrays.asList("bin", "bin32", "bin64", "system", "release", "retail", "win64");
                if (genericFolders.contains(parentName.toLowerCase(Locale.ENGLISH))) {
                    File grandParent = parent.getParentFile();
                    if (grandParent != null) return cleanGameName(grandParent.getName());
                }
                return parentName;
            }
        }
        return filename;
    }

    private String cleanGameName(String filename) {
        String name = filename;
        int pos = name.lastIndexOf('.');
        if (pos > 0) name = name.substring(0, pos);
        name = name.replace("_", " ").replace(".", " ").replace("-", " ");
        name = name.replaceAll("(?i)\\b(v\\d+|repack|setup|installer|portable|goty|edition)\\b", "");
        name = name.replaceAll("[^a-zA-Z0-9 ]", "");
        name = name.replaceAll("\\s+", " ").trim();
        return name;
    }

    private File getFileIconCacheFile(File file) {
        File cacheDir = new File(activity.getCacheDir(), "file-manager-icons");
        if (!cacheDir.exists()) cacheDir.mkdirs();
        String source = normalizeFilePath(file.getAbsolutePath());
        String key = Integer.toHexString(source.hashCode()) + "-" + file.length() + "-" + file.lastModified();
        return new File(cacheDir, key + ".png");
    }

    private String formatSize(long size) {
        if (size < 1024) return size + " B";
        int z = (63 - Long.numberOfLeadingZeros(size)) / 10;
        return String.format(Locale.getDefault(), "%.1f %sB", (double) size / (1L << (z * 10)), " KMGTPE".charAt(z));
    }
}

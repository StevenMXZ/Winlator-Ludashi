package com.winlator.cmod.ui.filemanager

import com.winlator.cmod.ui.uiStr
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.PlaylistAdd
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.core.ExeIconExtractor
import com.winlator.cmod.ui.LandscapeMainNavigation
import com.winlator.cmod.ui.library.LibraryImageCache
import com.winlator.cmod.ui.theme.WinZShapes
import com.winlator.cmod.ui.theme.controlAccentColor
import com.winlator.cmod.ui.theme.dividerColor
import com.winlator.cmod.ui.theme.hairlineColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class FileManagerIcon {
    FOLDER,
    FILE,
    ARCHIVE,
    WINE,
    INTERNAL_STORAGE,
    SYSTEM_DRIVE
}

@Composable
private fun FileManagerIcon.painter(): Painter = when (this) {
    FileManagerIcon.FOLDER -> rememberVectorPainter(Icons.Outlined.Folder)
    FileManagerIcon.FILE -> rememberVectorPainter(Icons.Outlined.Description)
    FileManagerIcon.ARCHIVE -> rememberVectorPainter(Icons.Outlined.Archive)
    FileManagerIcon.WINE -> painterResource(R.drawable.icon_wine)
    FileManagerIcon.INTERNAL_STORAGE -> painterResource(R.drawable.ic_internal_storage)
    FileManagerIcon.SYSTEM_DRIVE -> rememberVectorPainter(Icons.Outlined.Storage)
}

data class FileEntryUiModel(
    val path: String,
    val name: String,
    val displayName: String,
    val isDirectory: Boolean,
    val isExecutable: Boolean,
    val isArchive: Boolean,
    val isWcpPackage: Boolean = false,
    val sizeBytes: Long,
    val lastModified: Long,
    val itemCount: Int,
    val icon: FileManagerIcon,
    val iconCachePath: String? = null
)

data class DriveOptionUiModel(
    val id: String,
    val title: String,
    val subtitle: String,
    val selected: Boolean
)

data class FileManagerModel(
    val currentPath: String,
    val entries: List<FileEntryUiModel>,
    val driveTitle: String,
    val driveIcon: FileManagerIcon,
    val driveOptions: List<DriveOptionUiModel>,
    val storageUsedText: String,
    val storagePercent: Int,
    val pasteCount: Int,
    val isCutClipboard: Boolean,
    val showHidden: Boolean
)

interface FileManagerCallbacks {
    fun onUpDir()
    fun onDriveOptionSelected(id: String)
    fun onOpenDirectory(path: String)
    fun onRunFile(path: String)
    fun onRunFileWithOptions(path: String)
    fun onAddGame(path: String)
    fun onCopyFiles(paths: List<String>)
    fun onCutFiles(paths: List<String>)
    fun onRenameFile(path: String)
    fun onDeleteFiles(paths: List<String>)
    fun onPasteClick()
    fun onCreateFolder()
    fun onCompressFiles(paths: List<String>)
    fun onExtractArchive(path: String)
    fun onInstallWcp(path: String)
    fun onInstallDriver(path: String)
    fun onShowProperties(path: String)
    fun onToggleHidden()
}

const val DRIVE_OPTION_SCAN_ID = "scan"

private enum class FileFilter { ALL, EXECUTABLES, FOLDERS, ARCHIVES }
private enum class FileSort { NAME, DATE, SIZE }

@Composable
internal fun FileManagerScreen(model: FileManagerModel, callbacks: FileManagerCallbacks) {
    val configuration = LocalConfiguration.current
    val landscape = configuration.screenWidthDp > configuration.screenHeightDp
    val activity = LocalContext.current as? MainActivity

    var gridView by rememberSaveable { mutableStateOf(false) }
    var searchActive by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(FileFilter.ALL) }
    var sort by rememberSaveable { mutableStateOf(FileSort.NAME) }
    var overflowOpen by remember { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var actionEntry by remember { mutableStateOf<FileEntryUiModel?>(null) }

    // Clear selection when changing directory.
    LaunchedEffect(model.currentPath) {
        selectedPaths = emptySet()
        actionEntry = null
    }

    val selectionMode = selectedPaths.isNotEmpty()

    val detectedExecutables = remember(model.entries) {
        model.entries.filter { it.isExecutable }
    }

    val visibleEntries = remember(model.entries, filter, searchQuery, sort) {
        val query = searchQuery.trim()
        val filtered = model.entries.filter { entry ->
            val matchesFilter = when (filter) {
                FileFilter.ALL -> true
                FileFilter.EXECUTABLES -> entry.isExecutable
                FileFilter.FOLDERS -> entry.isDirectory
                FileFilter.ARCHIVES -> entry.isArchive || entry.isWcpPackage
            }
            val matchesQuery = query.isEmpty() || entry.name.contains(query, ignoreCase = true)
            matchesFilter && matchesQuery
        }
        when (sort) {
            FileSort.NAME -> filtered
            FileSort.DATE -> filtered.sortedWith(
                compareByDescending<FileEntryUiModel> { it.isDirectory }
                    .thenByDescending { it.lastModified }
                    .thenBy { it.name.lowercase(Locale.ENGLISH) }
            )
            FileSort.SIZE -> filtered.sortedWith(
                compareByDescending<FileEntryUiModel> { it.isDirectory }
                    .thenByDescending { it.sizeBytes }
                    .thenBy { it.name.lowercase(Locale.ENGLISH) }
            )
        }
    }

    fun toggleSelection(path: String) {
        selectedPaths = if (path in selectedPaths) selectedPaths - path else selectedPaths + path
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .then(if (!landscape) Modifier.statusBarsPadding() else Modifier)
    ) {
        if (landscape) {
            LandscapeMainNavigation(activity, 0, uiStr(R.string.ui_file_manager))
        }

        if (selectionMode) {
            SelectionTopBar(
                count = selectedPaths.size,
                allSelected = visibleEntries.isNotEmpty() && selectedPaths.size >= visibleEntries.size,
                onClear = { selectedPaths = emptySet() },
                onSelectAll = {
                    selectedPaths = if (selectedPaths.size >= visibleEntries.size) emptySet()
                    else visibleEntries.map { it.path }.toSet()
                }
            )
        } else if (searchActive) {
            SearchTopBar(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                onClose = {
                    searchQuery = ""
                    searchActive = false
                }
            )
        } else if (landscape) {
            // Compact landscape Row 1: Back + inline drive pills + Search/Grid/Overflow
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = callbacks::onUpDir,
                    modifier = Modifier.size(36.dp),
                    shape = WinZShapes.Medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, hairlineColor())
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            uiStr(R.string.ui_up_directory),
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                InlineDrivePills(
                    options = model.driveOptions,
                    onSelect = callbacks::onDriveOptionSelected,
                    modifier = Modifier.weight(1f),
                    compact = true
                )
                FileManagerActionIcons(
                    gridView = gridView,
                    showHidden = model.showHidden,
                    sort = sort,
                    overflowOpen = overflowOpen,
                    onSearchClick = { searchActive = true },
                    onToggleView = { gridView = !gridView },
                    onOverflowToggle = { overflowOpen = it },
                    onNewFolder = { overflowOpen = false; callbacks.onCreateFolder() },
                    onStartSelect = {
                        overflowOpen = false
                        visibleEntries.firstOrNull()?.let { selectedPaths = setOf(it.path) }
                    },
                    onSortChange = { sort = it; overflowOpen = false },
                    onToggleHidden = { overflowOpen = false; callbacks.onToggleHidden() }
                )
            }
            // Compact landscape Row 2: Filter chips + inline path & storage summary
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilterChipsRow(
                    selected = filter,
                    onSelect = { filter = it },
                    modifier = Modifier.weight(1f),
                    compact = true
                )
                Text(
                    model.currentPath,
                    modifier = Modifier.widthIn(max = 260.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis
                )
                if (model.storageUsedText.isNotEmpty()) {
                    Text(
                        model.storageUsedText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        } else {
            FileManagerTopBar(
                showTitle = true,
                gridView = gridView,
                showHidden = model.showHidden,
                sort = sort,
                overflowOpen = overflowOpen,
                onSearchClick = { searchActive = true },
                onToggleView = { gridView = !gridView },
                onOverflowToggle = { overflowOpen = it },
                onNewFolder = {
                    overflowOpen = false
                    callbacks.onCreateFolder()
                },
                onStartSelect = {
                    overflowOpen = false
                    visibleEntries.firstOrNull()?.let { selectedPaths = setOf(it.path) }
                },
                onSortChange = {
                    sort = it
                    overflowOpen = false
                },
                onToggleHidden = {
                    overflowOpen = false
                    callbacks.onToggleHidden()
                }
            )

            // Portrait Back + inline Drive pills (C: / D: / Z: / external)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = callbacks::onUpDir,
                    modifier = Modifier.size(40.dp),
                    shape = WinZShapes.Medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, hairlineColor())
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.AutoMirrored.Outlined.ArrowBack,
                            uiStr(R.string.ui_up_directory),
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                InlineDrivePills(
                    options = model.driveOptions,
                    onSelect = callbacks::onDriveOptionSelected,
                    modifier = Modifier.weight(1f),
                    compact = false
                )
            }

            // Storage path & usage card
            StorageMeter(
                path = model.currentPath,
                usedText = model.storageUsedText,
                percent = model.storagePercent,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )

            // Filter chips row (All / Executables / Folders / Archives)
            FilterChipsRow(
                selected = filter,
                onSelect = { filter = it },
                modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                compact = false
            )
        }

        val showDetectedStrip = !selectionMode &&
                searchQuery.isBlank() &&
                (filter == FileFilter.ALL || filter == FileFilter.EXECUTABLES) &&
                detectedExecutables.isNotEmpty()

        Box(Modifier.weight(1f)) {
            if (visibleEntries.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        uiStr(R.string.ui_this_folder_is_empty),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (gridView) {
                val gridState = remember(model.currentPath) { LazyGridState() }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(if (landscape) 5 else 3),
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 14.dp,
                        end = 14.dp,
                        top = 6.dp,
                        bottom = if (selectionMode) 88.dp else 96.dp
                    ),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (showDetectedStrip) {
                        item(key = "detected-header", span = { GridItemSpan(maxLineSpan) }) {
                            DetectedExecutablesSection(
                                executables = detectedExecutables,
                                onAddToLibrary = callbacks::onAddGame,
                                onOpenSheet = { actionEntry = it }
                            )
                        }
                    }
                    items(visibleEntries, key = { it.path }) { entry ->
                        FileGridCard(
                            entry = entry,
                            selected = entry.path in selectedPaths,
                            selectionMode = selectionMode,
                            onClick = {
                                if (selectionMode) toggleSelection(entry.path)
                                else if (entry.isDirectory) callbacks.onOpenDirectory(entry.path)
                                else actionEntry = entry
                            },
                            onLongClick = { toggleSelection(entry.path) }
                        )
                    }
                }
            } else {
                val listState = remember(model.currentPath) { LazyListState() }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = if (selectionMode) 88.dp else 96.dp)
                ) {
                    if (showDetectedStrip) {
                        item(key = "detected-strip") {
                            Box(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                                DetectedExecutablesSection(
                                    executables = detectedExecutables,
                                    onAddToLibrary = callbacks::onAddGame,
                                    onOpenSheet = { actionEntry = it }
                                )
                            }
                        }
                    }
                    items(visibleEntries, key = { it.path }) { entry ->
                        FileListRow(
                            entry = entry,
                            selected = entry.path in selectedPaths,
                            selectionMode = selectionMode,
                            onClick = {
                                if (selectionMode) toggleSelection(entry.path)
                                else if (entry.isDirectory) callbacks.onOpenDirectory(entry.path)
                                else actionEntry = entry
                            },
                            onLongClick = { toggleSelection(entry.path) },
                            onMoreClick = {
                                if (selectionMode) toggleSelection(entry.path)
                                else actionEntry = entry
                            }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(start = 72.dp, end = 14.dp),
                            color = dividerColor()
                        )
                    }
                }
            }

            // Multi-select batch action bar
            if (selectionMode) {
                BatchSelectionBar(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    onCopy = {
                        callbacks.onCopyFiles(selectedPaths.toList())
                        selectedPaths = emptySet()
                    },
                    onCut = {
                        callbacks.onCutFiles(selectedPaths.toList())
                        selectedPaths = emptySet()
                    },
                    onCompress = {
                        callbacks.onCompressFiles(selectedPaths.toList())
                        selectedPaths = emptySet()
                    },
                    onDelete = {
                        callbacks.onDeleteFiles(selectedPaths.toList())
                        selectedPaths = emptySet()
                    }
                )
            } else if (model.pasteCount > 0) {
                ExtendedFloatingActionButton(
                    onClick = callbacks::onPasteClick,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(16.dp),
                    containerColor = controlAccentColor(),
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(Icons.Outlined.ContentPaste, null) },
                    text = {
                        Text(
                            if (model.pasteCount == 1) uiStr(R.string.ui_paste)
                            else "${uiStr(R.string.ui_paste)} (${model.pasteCount})"
                        )
                    }
                )
            }
        }
    }

    actionEntry?.let { entry ->
        val isZipCandidate = !entry.isDirectory && !entry.isWcpPackage && entry.name.endsWith(".zip", ignoreCase = true)
        val detectedDriverLabel by produceState<String?>(initialValue = null, entry.path) {
            value = if (isZipCandidate) {
                withContext(Dispatchers.IO) { FileManagerController.detectDriverPackageLabel(File(entry.path)) }
            } else {
                null
            }
        }
        FileActionBottomSheet(
            entry = entry,
            detectedDriverLabel = detectedDriverLabel,
            landscape = landscape,
            onDismiss = { actionEntry = null },
            onPrimaryAction = {
                actionEntry = null
                when {
                    entry.isWcpPackage -> callbacks.onInstallWcp(entry.path)
                    detectedDriverLabel != null -> callbacks.onInstallDriver(entry.path)
                    entry.isExecutable -> callbacks.onRunFile(entry.path)
                    entry.isArchive -> callbacks.onExtractArchive(entry.path)
                    entry.isDirectory -> callbacks.onOpenDirectory(entry.path)
                    else -> callbacks.onShowProperties(entry.path)
                }
            },
            onAddToLibrary = {
                actionEntry = null
                callbacks.onAddGame(entry.path)
            },
            onRunWithOptions = {
                actionEntry = null
                callbacks.onRunFileWithOptions(entry.path)
            },
            onCopy = {
                actionEntry = null
                callbacks.onCopyFiles(listOf(entry.path))
            },
            onCut = {
                actionEntry = null
                callbacks.onCutFiles(listOf(entry.path))
            },
            onRename = {
                actionEntry = null
                callbacks.onRenameFile(entry.path)
            },
            onCompressOrExtract = {
                actionEntry = null
                if (entry.isArchive) callbacks.onExtractArchive(entry.path)
                else callbacks.onCompressFiles(listOf(entry.path))
            },
            onProperties = {
                actionEntry = null
                callbacks.onShowProperties(entry.path)
            },
            onDelete = {
                actionEntry = null
                callbacks.onDeleteFiles(listOf(entry.path))
            }
        )
    }
}

@Composable
private fun InlineDrivePills(
    options: List<DriveOptionUiModel>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val accent = controlAccentColor()
    LazyRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(options, key = { it.id }) { option ->
            val isScan = option.id == DRIVE_OPTION_SCAN_ID
            Surface(
                onClick = { onSelect(option.id) },
                modifier = Modifier.height(if (compact) 34.dp else 38.dp),
                shape = RoundedCornerShape(10.dp),
                color = if (option.selected) accent.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (option.selected) accent else hairlineColor()
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = if (compact) 10.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (isScan) {
                        Icon(
                            Icons.Outlined.Refresh,
                            null,
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        option.title,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = if (compact) 12.sp else 13.sp
                        ),
                        fontWeight = if (option.selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (option.selected) accent else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun FileManagerActionIcons(
    gridView: Boolean,
    showHidden: Boolean,
    sort: FileSort,
    overflowOpen: Boolean,
    onSearchClick: () -> Unit,
    onToggleView: () -> Unit,
    onOverflowToggle: (Boolean) -> Unit,
    onNewFolder: () -> Unit,
    onStartSelect: () -> Unit,
    onSortChange: (FileSort) -> Unit,
    onToggleHidden: () -> Unit
) {
    IconButton(onClick = onSearchClick) {
        Icon(Icons.Outlined.Search, uiStr(R.string.fm_search_hint))
    }
    IconButton(onClick = onToggleView) {
        Icon(
            if (gridView) Icons.Outlined.ViewList else Icons.Outlined.GridView,
            null
        )
    }
    Box {
        IconButton(onClick = { onOverflowToggle(true) }) {
            Icon(Icons.Outlined.MoreVert, null)
        }
        DropdownMenu(
            expanded = overflowOpen,
            onDismissRequest = { onOverflowToggle(false) },
            shape = WinZShapes.Medium,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            DropdownMenuItem(
                text = { Text(uiStr(R.string.fm_new_folder)) },
                leadingIcon = { Icon(Icons.Outlined.CreateNewFolder, null) },
                onClick = onNewFolder
            )
            DropdownMenuItem(
                text = { Text(uiStr(R.string.fm_select_items)) },
                leadingIcon = { Icon(Icons.Outlined.SelectAll, null) },
                onClick = onStartSelect
            )
            HorizontalDivider(color = dividerColor())
            DropdownMenuItem(
                text = { Text(uiStr(R.string.fm_sort_name)) },
                trailingIcon = { if (sort == FileSort.NAME) Icon(Icons.Outlined.Check, null) },
                onClick = { onSortChange(FileSort.NAME) }
            )
            DropdownMenuItem(
                text = { Text(uiStr(R.string.fm_sort_date)) },
                trailingIcon = { if (sort == FileSort.DATE) Icon(Icons.Outlined.Check, null) },
                onClick = { onSortChange(FileSort.DATE) }
            )
            DropdownMenuItem(
                text = { Text(uiStr(R.string.fm_sort_size)) },
                trailingIcon = { if (sort == FileSort.SIZE) Icon(Icons.Outlined.Check, null) },
                onClick = { onSortChange(FileSort.SIZE) }
            )
            HorizontalDivider(color = dividerColor())
            DropdownMenuItem(
                text = { Text(uiStr(R.string.fm_show_hidden)) },
                trailingIcon = { if (showHidden) Icon(Icons.Outlined.Check, null) },
                onClick = onToggleHidden
            )
        }
    }
}

@Composable
private fun FileManagerTopBar(
    showTitle: Boolean,
    gridView: Boolean,
    showHidden: Boolean,
    sort: FileSort,
    overflowOpen: Boolean,
    onSearchClick: () -> Unit,
    onToggleView: () -> Unit,
    onOverflowToggle: (Boolean) -> Unit,
    onNewFolder: () -> Unit,
    onStartSelect: () -> Unit,
    onSortChange: (FileSort) -> Unit,
    onToggleHidden: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (showTitle) {
            Text(
                uiStr(R.string.ui_file_manager),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp),
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        FileManagerActionIcons(
            gridView = gridView,
            showHidden = showHidden,
            sort = sort,
            overflowOpen = overflowOpen,
            onSearchClick = onSearchClick,
            onToggleView = onToggleView,
            onOverflowToggle = onOverflowToggle,
            onNewFolder = onNewFolder,
            onStartSelect = onStartSelect,
            onSortChange = onSortChange,
            onToggleHidden = onToggleHidden
        )
    }
}

@Composable
private fun SearchTopBar(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f),
            placeholder = { Text(uiStr(R.string.fm_search_hint)) },
            leadingIcon = { Icon(Icons.Outlined.Search, null) },
            trailingIcon = {
                IconButton(onClick = onClose) {
                    Icon(Icons.Outlined.Close, null)
                }
            },
            singleLine = true,
            shape = WinZShapes.Medium
        )
    }
}

@Composable
private fun SelectionTopBar(
    count: Int,
    allSelected: Boolean,
    onClear: () -> Unit,
    onSelectAll: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onClear) {
            Icon(Icons.Outlined.Close, null)
        }
        Text(
            uiStr(R.string.fm_selected_count, count),
            modifier = Modifier.weight(1f).padding(start = 4.dp),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        IconButton(onClick = onSelectAll) {
            Icon(
                Icons.Outlined.SelectAll,
                uiStr(R.string.fm_select_all),
                tint = if (allSelected) controlAccentColor() else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun FilterChipsRow(
    selected: FileFilter,
    onSelect: (FileFilter) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val chips = listOf(
        FileFilter.ALL to R.string.fm_all,
        FileFilter.EXECUTABLES to R.string.fm_executables,
        FileFilter.FOLDERS to R.string.fm_folders,
        FileFilter.ARCHIVES to R.string.fm_archives
    )
    LazyRow(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = if (compact) 0.dp else 14.dp),
        horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 8.dp)
    ) {
        items(chips) { (item, labelRes) ->
            val active = item == selected
            Surface(
                onClick = { onSelect(item) },
                shape = RoundedCornerShape(9.dp),
                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.surface,
                border = if (active) null else BorderStroke(1.dp, hairlineColor())
            ) {
                Text(
                    uiStr(labelRes),
                    modifier = Modifier.padding(
                        horizontal = if (compact) 10.dp else 13.dp,
                        vertical = if (compact) 5.dp else 6.dp
                    ),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = if (compact) 12.sp else 13.sp
                    ),
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DetectedExecutablesSection(
    executables: List<FileEntryUiModel>,
    onAddToLibrary: (String) -> Unit,
    onOpenSheet: (FileEntryUiModel) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            uiStr(R.string.fm_detected_executables),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp)
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(executables.take(12), key = { "det:${it.path}" }) { entry ->
                Surface(
                    onClick = { onOpenSheet(entry) },
                    modifier = Modifier.width(156.dp),
                    shape = WinZShapes.Medium,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, hairlineColor())
                ) {
                    Column(Modifier.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)),
                                contentAlignment = Alignment.Center
                            ) {
                                FileIcon(entry, Modifier.size(24.dp))
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                entry.displayName.ifBlank { entry.name },
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            onClick = { onAddToLibrary(entry.path) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                        ) {
                            Text(
                                uiStr(R.string.fm_library_short),
                                modifier = Modifier.padding(vertical = 6.dp),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun StorageMeter(path: String, usedText: String, percent: Int, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = WinZShapes.Medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, hairlineColor())
    ) {
        Column(Modifier.padding(horizontal = 13.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    path,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis
                )
                Spacer(Modifier.width(10.dp))
                Text(usedText, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { percent / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(CircleShape),
                color = controlAccentColor(),
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileListRow(
    entry: FileEntryUiModel,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onMoreClick: () -> Unit
) {
    val accent = controlAccentColor()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) accent.copy(alpha = 0.14f) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(start = 14.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
            contentAlignment = Alignment.Center
        ) {
            FileIcon(entry, Modifier.size(28.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                entry.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                entryDetails(entry),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (selectionMode) {
            IconButton(onClick = onMoreClick) {
                Icon(
                    if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    null,
                    tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            IconButton(onClick = onMoreClick) {
                Icon(
                    Icons.Outlined.MoreHoriz,
                    null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileGridCard(
    entry: FileEntryUiModel,
    selected: Boolean,
    selectionMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val accent = controlAccentColor()
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.95f)
            .clip(WinZShapes.Medium)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = WinZShapes.Medium,
        color = if (selected) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) accent else hairlineColor()
        )
    ) {
        Box(Modifier.fillMaxSize().padding(10.dp)) {
            if (selectionMode) {
                Icon(
                    if (selected) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    null,
                    modifier = Modifier.size(18.dp).align(Alignment.TopEnd),
                    tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                FileIcon(entry, Modifier.size(40.dp))
                Spacer(Modifier.height(10.dp))
                Text(
                    entry.name,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun BatchSelectionBar(
    modifier: Modifier = Modifier,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onCompress: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = WinZShapes.Large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, hairlineColor()),
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            BatchActionButton(Icons.Outlined.ContentCopy, uiStr(R.string.ui_copy), onClick = onCopy)
            BatchActionButton(Icons.Outlined.ContentCut, uiStr(R.string.fm_cut_short), onClick = onCut)
            BatchActionButton(Icons.Outlined.Archive, uiStr(R.string.fm_compress), onClick = onCompress)
            BatchActionButton(
                Icons.Outlined.DeleteOutline,
                uiStr(R.string.ui_delete),
                tint = MaterialTheme.colorScheme.error,
                onClick = onDelete
            )
        }
    }
}

@Composable
private fun BatchActionButton(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
    }
}

private data class SheetTileAction(
    val icon: ImageVector,
    val label: String,
    val destructive: Boolean = false,
    val onClick: () -> Unit
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FileActionBottomSheet(
    entry: FileEntryUiModel,
    detectedDriverLabel: String? = null,
    landscape: Boolean,
    onDismiss: () -> Unit,
    onPrimaryAction: () -> Unit,
    onAddToLibrary: () -> Unit,
    onRunWithOptions: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onRename: () -> Unit,
    onCompressOrExtract: () -> Unit,
    onProperties: () -> Unit,
    onDelete: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp)
                .padding(bottom = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    FileIcon(entry, Modifier.size(22.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis
                    )
                    Text(
                        entryDetails(entry),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (detectedDriverLabel != null) {
                        Text(
                            uiStr(R.string.fm_driver_detected, detectedDriverLabel),
                            style = MaterialTheme.typography.labelSmall,
                            color = controlAccentColor(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (entry.isWcpPackage || detectedDriverLabel != null || entry.isExecutable || entry.isArchive || entry.isDirectory) {
                Spacer(Modifier.height(10.dp))
                val primaryLabel = when {
                    entry.isWcpPackage -> uiStr(R.string.fm_install_component)
                    detectedDriverLabel != null -> uiStr(R.string.fm_install_driver)
                    entry.isExecutable -> uiStr(R.string.fm_run)
                    entry.isArchive -> uiStr(R.string.fm_extract)
                    else -> uiStr(R.string.fm_open)
                }
                Button(
                    onClick = onPrimaryAction,
                    modifier = Modifier.fillMaxWidth().height(40.dp),
                    shape = RoundedCornerShape(20.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.onSurface,
                        contentColor = MaterialTheme.colorScheme.background
                    )
                ) {
                    Text(primaryLabel, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                }
            }

            Spacer(Modifier.height(10.dp))

            val tiles = buildList {
                if (entry.isExecutable) {
                    add(SheetTileAction(Icons.AutoMirrored.Outlined.PlaylistAdd, uiStr(R.string.fm_add_to_library), onClick = onAddToLibrary))
                    add(SheetTileAction(Icons.Outlined.PlayArrow, uiStr(R.string.fm_run_with_options), onClick = onRunWithOptions))
                }
                add(SheetTileAction(Icons.Outlined.ContentCopy, uiStr(R.string.ui_copy), onClick = onCopy))
                add(SheetTileAction(Icons.Outlined.ContentCut, uiStr(R.string.fm_cut_short), onClick = onCut))
                add(SheetTileAction(Icons.Outlined.Edit, uiStr(R.string.ui_rename), onClick = onRename))
                add(
                    SheetTileAction(
                        if (entry.isArchive) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                        uiStr(if (entry.isArchive) R.string.fm_extract else R.string.fm_compress),
                        onClick = onCompressOrExtract
                    )
                )
                add(SheetTileAction(Icons.Outlined.Info, uiStr(R.string.fm_properties), onClick = onProperties))
                add(SheetTileAction(Icons.Outlined.DeleteOutline, uiStr(R.string.ui_delete), destructive = true, onClick = onDelete))
            }

            val cols = if (landscape) 4 else 3
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tiles.chunked(cols).forEach { rowTiles ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        rowTiles.forEach { tile ->
                            val tint = if (tile.destructive) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurface
                            Surface(
                                onClick = tile.onClick,
                                modifier = Modifier.weight(1f).height(40.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = Color.Transparent,
                                border = BorderStroke(1.dp, hairlineColor())
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(tile.icon, null, modifier = Modifier.size(16.dp), tint = tint)
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        tile.label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                        color = tint,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        repeat(cols - rowTiles.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun entryDetails(entry: FileEntryUiModel): String {
    val dateText = remember(entry.lastModified) {
        if (entry.lastModified <= 0) "" else
            SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(entry.lastModified))
    }
    return if (entry.isDirectory) {
        val count = entry.itemCount.coerceAtLeast(0)
        val base = if (count == 1) uiStr(R.string.fm_folder_items_one)
        else uiStr(R.string.fm_folder_items_many, count)
        base + (if (dateText.isEmpty()) "" else "  •  $dateText")
    } else {
        formatSize(entry.sizeBytes) + (if (dateText.isEmpty()) "" else "  •  $dateText")
    }
}

private fun formatSize(size: Long): String {
    if (size < 1024) return "$size B"
    val z = (63 - java.lang.Long.numberOfLeadingZeros(size)) / 10
    return String.format(Locale.getDefault(), "%.1f %sB", size / (1L shl (z * 10)).toDouble(), " KMGTPE"[z])
}

@Composable
private fun FileIcon(entry: FileEntryUiModel, modifier: Modifier = Modifier) {
    val cachePath = entry.iconCachePath
    if (entry.isExecutable && cachePath != null) {
        val iconKey = remember(cachePath) { LibraryImageCache.keyFor(cachePath) }
        val bitmap by produceState(LibraryImageCache.peek(iconKey), entry.path, cachePath) {
            value = withContext(Dispatchers.IO) {
                val cacheFile = File(cachePath)
                if (!cacheFile.exists()) {
                    suspendCancellableCoroutine<Unit> { cont ->
                        ExeIconExtractor.extractAsync(File(entry.path), cacheFile, false) {
                            if (cont.isActive) cont.resumeWith(Result.success(Unit))
                        }
                    }
                }
                LibraryImageCache.load(cacheFile.absolutePath)
            }
        }
        val loaded = bitmap
        if (loaded != null) {
            Image(loaded.asImageBitmap(), null, modifier = modifier)
            return
        }
    }
    Icon(
        entry.icon.painter(),
        null,
        modifier = modifier,
        tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

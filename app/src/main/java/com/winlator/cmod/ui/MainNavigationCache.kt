package com.winlator.cmod.ui

import com.winlator.cmod.ui.library.LibraryItem
import com.winlator.cmod.ui.settings.SettingsModel

/**
 * Main-thread-only, activity-owned cache. Never holds a View, Fragment, Context,
 * Shortcut, Container, callback or Bitmap. Data is a preview; loaders always revalidate.
 */
class MainNavigationCache {
    private var active = false
    var settingsModel: SettingsModel? = null
        private set
    var libraryItems: List<LibraryItem> = emptyList()
        private set

    var settingsIndex = 0
    var settingsOffset = 0
    var libraryFilter = "All"
    var libraryIndex = 0
    var libraryOffset = 0

    fun setActive(value: Boolean) {
        active = value
        if (!value) clearData()
    }

    fun clearData() {
        settingsModel = null
        libraryItems = emptyList()
    }

    fun invalidateSettings() { settingsModel = null }

    fun storeSettings(model: SettingsModel) {
        if (!active) return
        val choices = model.box64Presets + model.fexPresets + model.soundFonts
        settingsModel = model.takeIf {
            choices.size + model.wineDebugOptions.size <= MAX_ROWS &&
                choices.sumOf { it.id.length + it.name.length } +
                model.wineDebugOptions.sumOf { it.length } +
                model.winlatorPath.length + model.shortcutPath.length +
                model.contentsUrl.length + model.wineDebugChannels.length +
                model.selectedBox64Preset.length + model.selectedFexPreset.length <= MAX_CHARS
        }
    }

    fun storeLibrary(items: List<LibraryItem>) {
        if (!active) return
        libraryItems = if (items.size <= MAX_ROWS && items.sumOf {
            it.id.length + it.shortcutPath.length + it.name.length + it.containerName.length +
                (it.coverPath?.length ?: 0) + (it.bannerPath?.length ?: 0) +
                (it.iconPath?.length ?: 0) + (it.wineVersion?.length ?: 0) + (it.renderer?.length ?: 0)
        } <= MAX_CHARS) items.map { it.copy(fallbackIcon = null) } else emptyList()
    }

    private companion object {
        const val MAX_ROWS = 256
        const val MAX_CHARS = 96 * 1024
    }
}

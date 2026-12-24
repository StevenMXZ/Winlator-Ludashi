package com.winlator.cmod.steam

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr
import java.io.File

class SteamActivity : ImmersiveSteamActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()
        com.winlator.cmod.ui.applyAppFullscreen(this)
        if (SteamSettings.enabled(this)) {
            startForegroundService(Intent(this, SteamService::class.java))
        }
        if (savedInstanceState != null && supportFragmentManager.findFragmentById(android.R.id.content) is SteamGameDetailFragment) return
        val selectedId = intent.getIntExtra("steam_app_id", 0)
        if (selectedId > 0 && isInstalled(selectedId)) {
            showDetail(selectedId, addToBackStack = false)
        } else {
            val initialTab = intent.getIntExtra("steam_tab", 0).coerceIn(0, 5)
            setContent {
                StoreTheme {
                    SteamOsStoreHubScreen(
                        initialStore = UnifiedStoreKind.STEAM,
                        initialTab = initialTab,
                        onBack = { finish() },
                        onOpenSteamGame = { id -> showDetail(id, addToBackStack = true) },
                        onSteamSignOut = ::signOut
                    )
                }
            }
        }
    }

    private fun isInstalled(id: Int) = File(filesDir, "steam-library/$id.json").isFile

    private fun signOut() {
        if (SteamSession.downloading) {
            Toast.makeText(this, uiStr(R.string.steam_ui_pause_logout), Toast.LENGTH_SHORT).show()
            return
        }
        SteamCredentials.clear(this)
        File(filesDir, "steam-library-cache.json").delete()
        SteamService.shutdown(this)
    }

    private fun showDetail(id: Int, addToBackStack: Boolean) {
        val tx = supportFragmentManager.beginTransaction()
            .replace(android.R.id.content, SteamGameDetailFragment.newInstance(id))
        if (addToBackStack) tx.addToBackStack("steam-detail")
        tx.commit()
    }
}

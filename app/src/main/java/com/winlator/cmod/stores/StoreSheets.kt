package com.winlator.cmod.stores

import android.content.Context
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.winlator.cmod.R
import com.winlator.cmod.gog.GogLibrary
import com.winlator.cmod.steam.SteamDialogFullscreen
import com.winlator.cmod.ui.library.LibraryImageCache
import com.winlator.cmod.ui.library.rememberLibraryArtwork
import com.winlator.cmod.ui.bindOverlayOwners
import com.winlator.cmod.ui.theme.WinZOverlayTheme
import com.winlator.cmod.ui.uiStr
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.io.File

object StoreSheets {
    @OptIn(ExperimentalMaterial3Api::class)
    fun game(context: Context, storeId: String, gameId: String) {
        val activity = context as? AppCompatActivity ?: return
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val view = ComposeView(activity).apply { bindOverlayOwners(activity) }
        val dismiss = { root.removeView(view); Unit }
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        root.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        view.setContent {
            WinZOverlayTheme {
                ModalBottomSheet(
                    onDismissRequest = dismiss,
                    contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                ) {
                    SteamDialogFullscreen()
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StoreSheetContent(context, storeId, gameId, dismiss)
                    }
                }
            }
        }
    }

    @Composable
    private fun StoreSheetContent(context: Context, storeId: String, gameId: String, dismiss: () -> Unit) {
        val isGog = storeId == "gog"
        val gog by GogLibrary.state.collectAsStateWithLifecycle()
        val extraStore = remember(storeId) { LudashiStore.find(storeId) }
        val extra = extraStore?.let { StoreSessions.state(it).collectAsStateWithLifecycle().value }

        val key = remember(gameId) { storeHash(gameId).take(32) }
        val installed = if (isGog) gameId in gog.installed else extra?.installed?.containsKey(key) == true

        val title = remember(isGog, gog, extra, gameId) {
            if (isGog) {
                gog.games.find { it.id == gameId }?.title
                    ?: gog.installed[gameId]?.optString("title")
                    ?: uiStr(R.string.steam_ui_game)
            } else {
                val store = extraStore
                val g = extra?.games?.find { it.id == gameId }
                    ?: if (store != null) ItchCatalog.selected(context, gameId) else null
                g?.title ?: uiStr(R.string.steam_ui_game)
            }
        }

        val artPath = remember(isGog, gameId, key, gog.revision, extra?.revision) {
            if (isGog) {
                File(context.cacheDir, "gog-art/$gameId-cover-v2.jpg").takeIf { it.isFile }?.path
                    ?: File(context.cacheDir, "gog-art/$gameId.jpg").takeIf { it.isFile }?.path
            } else {
                File(context.cacheDir, "$storeId-art/$key.jpg").takeIf { it.isFile }?.path
            }
        }

        val record = remember(isGog, gog, extra, gameId) {
            if (isGog) {
                gog.installed[gameId]
                    ?: gog.games.find { it.id == gameId }?.json()
                    ?: JSONObject().put("id", gameId).put("title", title)
            } else {
                extra?.installed?.get(key)
                    ?: run {
                        val g = extra?.games?.find { it.id == gameId } ?: ItchCatalog.selected(context, gameId)
                        if (g != null) JSONObject().put("game", g.json()) else JSONObject()
                    }
            }
        }

        val prefs = remember(isGog) {
            context.getSharedPreferences(if (isGog) "gog-settings" else "ludashi-store-games", 0)
        }
        val favKey = remember(isGog, storeId, gameId, key) {
            if (isGog) "favorite-$gameId" else "$storeId-$key-favorite"
        }
        var favorite by remember(favKey) { mutableStateOf(prefs.getBoolean(favKey, false)) }

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val bitmap = rememberLibraryArtwork(artPath, null) { LibraryImageCache.loadThumbnail(artPath) }
            if (bitmap != null) {
                Image(
                    remember(bitmap) { bitmap.asImageBitmap() },
                    null,
                    Modifier.size(36.dp, 52.dp).clip(RoundedCornerShape(6.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    Modifier
                        .size(36.dp, 52.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (isGog) "GOG" else extraStore?.title ?: storeId,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            FilledTonalIconButton(onClick = {
                favorite = !favorite
                prefs.edit().putBoolean(favKey, favorite).apply()
                if (isGog) GogLibrary.mutable.update { it.copy(revision = it.revision + 1) }
                else extraStore?.let { store -> StoreSessions.state(store).update { it.copy(revision = it.revision + 1) } }
            }) {
                Icon(
                    if (favorite) Icons.Outlined.Favorite else Icons.Outlined.FavoriteBorder,
                    uiStr(if (favorite) R.string.steam_ui_unfavorite else R.string.steam_ui_favorite),
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (installed) {
            Button(
                onClick = {
                    dismiss()
                    StoreDetailActivity.open(context, storeId, gameId)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(uiStr(R.string.steam_ui_view_game))
            }
        } else {
            StoreInstallOptions(storeId, gameId, record)
        }
    }
}

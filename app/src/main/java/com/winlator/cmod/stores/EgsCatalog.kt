package com.winlator.cmod.stores

import android.content.Context
import android.net.Uri
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Library, catalog metadata, and release build lookup for Epic Games Store.
 */
internal object EgsCatalog {
    private const val LIBRARY_API = "https://library-service.live.use1a.on.epicgames.com/library/api/public/items?includeMetadata=true"
    private const val ASSETS_API = "https://launcher-public-service-prod06.ol.epicgames.com/launcher/api/public/assets/Windows?label=Live"
    private const val CATALOG_BASE = "https://catalog-public-service-prod06.ol.epicgames.com/catalog/api/shared/namespace"
    private const val BUILD_V2_BASE = "https://launcher-public-service-prod06.ol.epicgames.com/launcher/api/public/assets/v2/platform/Windows"

    private data class OwnedAsset(
        val appName: String,
        val namespace: String,
        val catalogItemId: String,
        val buildVersion: String,
        val sandboxName: String
    )

    fun fetchLibrary(context: Context): List<StoreGame> {
        val token = EgsAuth.accessToken(context)
        val assets = fetchWindowsAssets(context, token)
        val libraryItems = runCatching { fetchLibraryRecords(context, token) }.getOrDefault(emptyMap())

        val candidates = assets.filter { asset ->
            asset.namespace != "ue" && asset.appName.isNotBlank() && asset.catalogItemId.isNotBlank()
        }
        if (candidates.isEmpty()) return emptyList()

        val metadataByKey = mutableMapOf<String, JSONObject>()
        candidates.groupBy { it.namespace }.forEach { (namespace, group) ->
            StoreNetwork.check(context, LudashiStore.EPIC)
            group.map { it.catalogItemId }.distinct().chunked(40).forEach { chunk ->
                runCatching {
                    val bulk = fetchCatalogBulk(context, token, namespace, chunk)
                    val keys = bulk.keys()
                    while (keys.hasNext()) {
                        val id = keys.next()
                        bulk.optJSONObject(id)?.let { metadataByKey["$namespace:$id"] = it }
                    }
                }
            }
        }

        val games = mutableListOf<StoreGame>()
        val seen = HashSet<String>()
        for (asset in candidates) {
            if (!seen.add(asset.appName)) continue
            val item = metadataByKey["${asset.namespace}:${asset.catalogItemId}"]
            if (item != null && isNonGameItem(item)) continue

            val libEntry = libraryItems[asset.appName]
            val title = item?.optString("title")?.takeIf { it.isNotBlank() }
                ?: libEntry?.optString("sandboxName")?.takeIf { it.isNotBlank() }
                ?: asset.sandboxName.ifBlank { asset.appName }

            val coverUrl = selectArtwork(item, preferTall = true)
            val heroUrl = selectArtwork(item, preferTall = false)
            val attrs = item?.optJSONObject("customAttributes") ?: JSONObject()
            val cloudFolder = attrs.optJSONObject("CloudSaveFolder")?.optString("value").orEmpty()
            val cloudExclude = attrs.optJSONObject("CloudExcludeList")?.optString("value").orEmpty()
            val cloudInclude = attrs.optJSONObject("CloudIncludeList")?.optString("value").orEmpty()
            val canOffline = attrs.optJSONObject("CanRunOffline")?.optString("value")?.equals("true", true) ?: false
            val folderName = attrs.optJSONObject("FolderName")?.optString("value").orEmpty()

            val releaseDate = item?.optJSONArray("releaseInfo")
                ?.optJSONObject(0)
                ?.optString("dateAdded")
                ?.takeIf { it.isNotBlank() }
                ?: item?.optString("creationDate").orEmpty()
            val description = item?.optString("longDescription")?.takeIf { it.isNotBlank() }
                ?: item?.optString("description").orEmpty()
            val info = JSONObject()
                .put("developer", item?.optString("developer").orEmpty())
                .put("publisher", item?.optString("developer").orEmpty())
                .put("releaseDate", releaseDate)
                .put("description", description)

            val metadata = JSONObject()
                .put("owned", true)
                .put("appName", asset.appName)
                .put("namespace", asset.namespace)
                .put("catalogItemId", asset.catalogItemId)
                .put("buildVersion", asset.buildVersion)
                .put("heroImage", heroUrl)
                .put("folderName", folderName)
                .put("canRunOffline", canOffline)
                .put("cloudSaveFolder", cloudFolder)
                .put("cloudExcludeList", cloudExclude)
                .put("cloudIncludeList", cloudInclude)
                .put("information", info)

            games.add(StoreGame(LudashiStore.EPIC, asset.appName, title, coverUrl.ifBlank { heroUrl }, metadata))
        }
        return games.sortedBy { it.title.lowercase(Locale.ROOT) }
    }

    fun fetchDownloadOptions(context: Context, game: StoreGame): List<StoreUpload> {
        val token = EgsAuth.accessToken(context)
        val ns = game.metadata.optString("namespace")
        val catId = game.metadata.optString("catalogItemId")
        val appName = game.metadata.optString("appName").ifBlank { game.id }
        require(ns.isNotBlank() && catId.isNotBlank()) { "Missing Epic catalog identifiers for ${game.title}" }

        val url = "$BUILD_V2_BASE/namespace/${Uri.encode(ns)}/catalogItem/${Uri.encode(catId)}/app/${Uri.encode(appName)}/label/Live"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", EgsAuth.AGENT)
            .get()
            .build()
        val response = StoreNetwork.request(context, LudashiStore.EPIC, req) { resp ->
            JSONObject(resp.body?.string() ?: error("Empty Epic build response"))
        }

        val elements = response.optJSONArray("elements") ?: error("No Windows build available for ${game.title}")
        val uploads = mutableListOf<StoreUpload>()
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val manifests = el.optJSONArray("manifests") ?: continue
            if (manifests.length() == 0) continue

            val buildVersion = el.optString("buildVersion").ifBlank {
                game.metadata.optString("buildVersion").ifBlank { "Live" }
            }
            val manifestUrls = JSONArray()
            val baseUrls = JSONArray()
            for (m in 0 until manifests.length()) {
                val manifestObj = manifests.optJSONObject(m) ?: continue
                val uri = manifestObj.optString("uri").takeIf { it.isNotBlank() } ?: continue
                val fullUri = appendQueryParams(uri, manifestObj.optJSONArray("queryParams"))
                manifestUrls.put(fullUri)
                val base = uri.substringBeforeLast('/')
                if (base.startsWith("https://")) baseUrls.put(base)
            }
            if (manifestUrls.length() == 0) continue

            val uploadMeta = JSONObject()
                .put("buildVersion", buildVersion)
                .put("manifestUrls", manifestUrls)
                .put("baseUrls", baseUrls)
                .put("appName", appName)
                .put("namespace", ns)
                .put("catalogItemId", catId)

            val label = "Windows · $buildVersion"
            uploads.add(StoreUpload(id = "$appName:$buildVersion", name = label, size = 0L, metadata = uploadMeta))
        }
        return uploads
    }

    private fun fetchWindowsAssets(context: Context, token: String): List<OwnedAsset> {
        val req = Request.Builder()
            .url(ASSETS_API)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", EgsAuth.AGENT)
            .get()
            .build()
        val array = StoreNetwork.request(context, LudashiStore.EPIC, req) { resp ->
            JSONArray(resp.body?.string() ?: "[]")
        }
        val list = mutableListOf<OwnedAsset>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            list.add(
                OwnedAsset(
                    appName = obj.optString("appName"),
                    namespace = obj.optString("namespace"),
                    catalogItemId = obj.optString("catalogItemId"),
                    buildVersion = obj.optString("buildVersion"),
                    sandboxName = obj.optString("sandboxName")
                )
            )
        }
        return list
    }

    private fun fetchLibraryRecords(context: Context, token: String): Map<String, JSONObject> {
        val result = mutableMapOf<String, JSONObject>()
        var cursor: String? = null
        repeat(20) {
            StoreNetwork.check(context, LudashiStore.EPIC)
            val url = if (cursor.isNullOrBlank()) LIBRARY_API else "$LIBRARY_API&cursor=${Uri.encode(cursor)}"
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $token")
                .header("User-Agent", EgsAuth.AGENT)
                .get()
                .build()
            val body = StoreNetwork.request(context, LudashiStore.EPIC, req) { resp ->
                JSONObject(resp.body?.string() ?: "{}")
            }
            val records = body.optJSONArray("records")
            if (records != null) {
                for (i in 0 until records.length()) {
                    val rec = records.optJSONObject(i) ?: continue
                    val app = rec.optString("appName")
                    if (app.isNotBlank()) result[app] = rec
                }
            }
            val next = body.optJSONObject("responseMetadata")?.optString("nextCursor").orEmpty()
            if (next.isBlank() || next == cursor) return result
            cursor = next
        }
        return result
    }

    private fun fetchCatalogBulk(context: Context, token: String, namespace: String, ids: List<String>): JSONObject {
        val query = ids.joinToString("&") { "id=${Uri.encode(it)}" }
        val url = "$CATALOG_BASE/${Uri.encode(namespace)}/bulk/items?$query&includeDLCDetails=true&includeMainGameDetails=true&country=US&locale=en"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", EgsAuth.AGENT)
            .get()
            .build()
        return StoreNetwork.request(context, LudashiStore.EPIC, req) { resp ->
            JSONObject(resp.body?.string() ?: "{}")
        }
    }

    private fun isNonGameItem(item: JSONObject): Boolean {
        val mainGame = item.optJSONObject("mainGameItem")
        if (mainGame != null) return true
        val categories = item.optJSONArray("categories") ?: return false
        var hasGame = false
        var hasNonGame = false
        for (i in 0 until categories.length()) {
            val path = categories.optJSONObject(i)?.optString("path").orEmpty().lowercase(Locale.ROOT)
            if (path == "games" || path.startsWith("games/")) hasGame = true
            if (path in listOf("addons", "addons/dlc", "engines", "plugins", "assets", "mods", "digitalextras")) {
                hasNonGame = true
            }
        }
        return hasNonGame && !hasGame
    }

    private fun selectArtwork(item: JSONObject?, preferTall: Boolean): String {
        val images = item?.optJSONArray("keyImages") ?: return ""
        val order = if (preferTall) {
            listOf("DieselGameBoxTall", "OfferImageTall", "Thumbnail", "DieselGameBox", "OfferImageWide")
        } else {
            listOf("DieselGameBox", "OfferImageWide", "DieselStoreFrontWide", "DieselGameBoxTall")
        }
        val byType = mutableMapOf<String, String>()
        var first = ""
        for (i in 0 until images.length()) {
            val img = images.optJSONObject(i) ?: continue
            val url = img.optString("url")
            if (url.isBlank()) continue
            if (first.isBlank()) first = url
            byType.putIfAbsent(img.optString("type"), url)
        }
        for (type in order) {
            byType[type]?.let { return it }
        }
        return first
    }

    private fun appendQueryParams(uri: String, params: JSONArray?): String {
        if (params == null || params.length() == 0) return uri
        val sb = StringBuilder(uri)
        var sep = if ('?' in uri) '&' else '?'
        for (i in 0 until params.length()) {
            val p = params.optJSONObject(i) ?: continue
            val name = p.optString("name")
            val value = p.optString("value")
            if (name.isNotBlank()) {
                sb.append(sep).append(Uri.encode(name)).append('=').append(Uri.encode(value))
                sep = '&'
            }
        }
        return sb.toString()
    }
}

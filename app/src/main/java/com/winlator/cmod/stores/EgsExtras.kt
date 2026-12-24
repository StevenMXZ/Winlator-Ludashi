package com.winlator.cmod.stores

import android.content.Context
import android.net.Uri
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.container.Shortcut
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.Locale

internal data class EgsAchievementItem(
    val id: String,
    val title: String,
    val description: String,
    val iconUrl: String,
    val unlocked: Boolean,
    val unlockDate: String = "",
    val xp: Int = 0
)

/**
 * Epic Games achievements, cloud saves, and launch argument generation (pure Kotlin, no Wine required).
 */
internal object EgsAchievements {
    private const val GRAPHQL_ENDPOINT = "https://store.epicgames.com/graphql"
    private const val PLAYER_ACHIEVEMENTS_BASE = "https://api.epicgames.dev/epic/achievements/v1/public/accounts"

    fun load(context: Context, namespace: String): List<EgsAchievementItem> {
        if (namespace.isBlank()) return emptyList()
        val cacheFile = File(StoreSessions.root(context, LudashiStore.EPIC), "achievements/${storeHash(namespace).take(24)}.json")
        if (cacheFile.isFile && System.currentTimeMillis() - cacheFile.lastModified() < 30 * 60_000L) {
            runCatching { return parseCached(JSONArray(cacheFile.readText())) }
        }
        val fresh = runCatching { fetchRemote(context, namespace) }.getOrNull()
        if (fresh != null) {
            runCatching { atomicStoreFile(cacheFile, serialize(fresh).toString()) }
            return fresh
        }
        if (cacheFile.isFile) {
            runCatching { return parseCached(JSONArray(cacheFile.readText())) }
        }
        return emptyList()
    }

    private fun fetchRemote(context: Context, namespace: String): List<EgsAchievementItem> {
        val accountId = EgsAuth.accountId(context)
        val token = runCatching { EgsAuth.accessToken(context) }.getOrNull()

        val unlockedMap = mutableMapOf<String, String>()
        if (accountId.isNotBlank() && !token.isNullOrBlank()) {
            runCatching {
                val url = "$PLAYER_ACHIEVEMENTS_BASE/${Uri.encode(accountId)}/product/${Uri.encode(namespace)}/achievements"
                val req = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $token")
                    .header("User-Agent", EgsAuth.AGENT)
                    .get()
                    .build()
                val json = StoreNetwork.request(context, LudashiStore.EPIC, req) { resp ->
                    JSONObject(resp.body?.string() ?: "{}")
                }
                val rows = json.optJSONArray("achievements") ?: json.optJSONArray("data")
                if (rows != null) {
                    for (i in 0 until rows.length()) {
                        val row = rows.optJSONObject(i) ?: continue
                        val name = row.optString("achievementId").ifBlank { row.optString("name") }
                        val unlocked = row.optBoolean("unlocked", false) ||
                            row.optString("unlockTime").isNotBlank() ||
                            row.optDouble("progress", 0.0) >= 1.0
                        if (name.isNotBlank() && unlocked) {
                            unlockedMap[name] = row.optString("unlockTime").ifBlank { row.optString("unlockDate") }
                        }
                    }
                }
            }
        }

        val query = """
            query AchievementQuery(${'$'}sandboxId: String!, ${'$'}locale: String!) {
              Achievement {
                productAchievementsRecordBySandbox(sandboxId: ${'$'}sandboxId, locale: ${'$'}locale) {
                  achievements {
                    achievement {
                      name
                      unlockedDisplayName
                      unlockedDescription
                      lockedDisplayName
                      lockedDescription
                      unlockedIconLink
                      lockedIconLink
                      XP
                      hidden
                    }
                  }
                }
              }
            }
        """.trimIndent()
        val locale = Locale.getDefault().toLanguageTag().ifBlank { "en-US" }
        val payload = JSONObject()
            .put("query", query)
            .put("variables", JSONObject().put("sandboxId", namespace).put("locale", locale))

        val req = Request.Builder()
            .url(GRAPHQL_ENDPOINT)
            .header("User-Agent", EgsAuth.AGENT)
            .header("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        val root = StoreNetwork.request(context, LudashiStore.EPIC, req) { resp ->
            JSONObject(resp.body?.string() ?: "{}")
        }
        val list = root.optJSONObject("data")
            ?.optJSONObject("Achievement")
            ?.optJSONObject("productAchievementsRecordBySandbox")
            ?.optJSONArray("achievements") ?: return emptyList()

        val items = mutableListOf<EgsAchievementItem>()
        for (i in 0 until list.length()) {
            val ach = list.optJSONObject(i)?.optJSONObject("achievement") ?: continue
            val name = ach.optString("name")
            if (name.isBlank()) continue
            val unlockDate = unlockedMap[name]
            val unlocked = unlockDate != null
            val hidden = ach.optBoolean("hidden", false)
            val title = if (unlocked) {
                ach.optString("unlockedDisplayName").ifBlank { ach.optString("lockedDisplayName") }
            } else {
                ach.optString("lockedDisplayName").ifBlank { ach.optString("unlockedDisplayName") }
            }
            val desc = if (unlocked) {
                ach.optString("unlockedDescription").ifBlank { ach.optString("lockedDescription") }
            } else if (hidden) {
                "Hidden achievement"
            } else {
                ach.optString("lockedDescription").ifBlank { ach.optString("unlockedDescription") }
            }
            val icon = if (unlocked) ach.optString("unlockedIconLink") else ach.optString("lockedIconLink").ifBlank { ach.optString("unlockedIconLink") }
            items.add(
                EgsAchievementItem(
                    id = name,
                    title = title.ifBlank { name },
                    description = desc,
                    iconUrl = icon,
                    unlocked = unlocked,
                    unlockDate = unlockDate.orEmpty(),
                    xp = ach.optInt("XP", 0)
                )
            )
        }
        return items.sortedWith(compareByDescending<EgsAchievementItem> { it.unlocked }.thenBy { it.title.lowercase(Locale.ROOT) })
    }

    private fun serialize(items: List<EgsAchievementItem>): JSONArray = JSONArray().apply {
        items.forEach {
            put(
                JSONObject()
                    .put("id", it.id)
                    .put("title", it.title)
                    .put("description", it.description)
                    .put("iconUrl", it.iconUrl)
                    .put("unlocked", it.unlocked)
                    .put("unlockDate", it.unlockDate)
                    .put("xp", it.xp)
            )
        }
    }

    private fun parseCached(arr: JSONArray): List<EgsAchievementItem> = (0 until arr.length()).mapNotNull { i ->
        val obj = arr.optJSONObject(i) ?: return@mapNotNull null
        EgsAchievementItem(
            id = obj.optString("id"),
            title = obj.optString("title"),
            description = obj.optString("description"),
            iconUrl = obj.optString("iconUrl"),
            unlocked = obj.optBoolean("unlocked"),
            unlockDate = obj.optString("unlockDate"),
            xp = obj.optInt("xp")
        )
    }
}

internal object EgsCloudSaves {
    private const val CLOUD_BASE = "https://datastorage-public-service-prod06.ol.epicgames.com/api/v1/access/egstore/savesync"

    fun resolveLocalSaveDir(context: Context, record: JSONObject): File? {
        val game = runCatching { StoreGame.parse(record.getJSONObject("game")) }.getOrNull() ?: return null
        val template = game.metadata.optString("cloudSaveFolder").trim()
        if (template.isBlank()) return null

        val containerId = record.optInt("container", 0)
        val container = ContainerManager(context).getContainerById(containerId) ?: return null
        val driveC = File(container.rootDir, ".wine/drive_c")
        val usersDir = File(driveC, "users")
        val userDir = usersDir.listFiles()?.firstOrNull { it.isDirectory && !it.name.equals("Public", true) }
            ?: File(usersDir, "xuser")
        val installDir = record.optString("path").ifBlank { driveC.path }
        val accountId = EgsAuth.accountId(context)

        var resolved = template
            .replace("{AppData}", File(userDir, "AppData/Roaming").path, ignoreCase = true)
            .replace("{LocalAppData}", File(userDir, "AppData/Local").path, ignoreCase = true)
            .replace("{UserDir}", File(userDir, "Documents").path, ignoreCase = true)
            .replace("{UserSavedGames}", File(userDir, "Saved Games").path, ignoreCase = true)
            .replace("{UserProfile}", userDir.path, ignoreCase = true)
            .replace("{InstallDir}", installDir, ignoreCase = true)
            .replace("{EpicID}", accountId, ignoreCase = true)
            .replace('\\', '/')
            .replace(Regex("/+"), "/")

        if (resolved.contains('{') && resolved.contains('}')) return null
        return File(resolved)
    }

    fun downloadSaves(context: Context, record: JSONObject): Int {
        val localDir = resolveLocalSaveDir(context, record) ?: error("Could not resolve local save folder")
        val game = StoreGame.parse(record.getJSONObject("game"))
        val appName = game.metadata.optString("appName").ifBlank { game.id }
        val accountId = EgsAuth.accountId(context).takeIf { it.isNotBlank() } ?: error("Sign in to Epic Games first")
        val token = EgsAuth.accessToken(context)

        val listUrl = "$CLOUD_BASE/${Uri.encode(accountId)}/${Uri.encode(appName)}/"
        val req = Request.Builder()
            .url(listUrl)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", EgsAuth.AGENT)
            .get()
            .build()
        val json = StoreNetwork.request(context, LudashiStore.EPIC, req) { resp ->
            JSONObject(resp.body?.string() ?: "{}")
        }
        val filesObj = json.optJSONObject("files") ?: return 0
        localDir.mkdirs()

        var downloaded = 0
        val keys = filesObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val entry = filesObj.optJSONObject(key) ?: continue
            val readLink = entry.optString("readLink")
            if (readLink.isBlank()) continue
            val relPath = key.substringAfter("$appName/", key).trimStart('/')
            if (relPath.isBlank() || relPath.endsWith(".manifest", true)) continue
            val target = safeStorePath(localDir, relPath)
            target.parentFile?.mkdirs()
            val bytes = StoreNetwork.bytes(context, LudashiStore.EPIC, readLink, max = 64 * 1024 * 1024)
            target.writeBytes(bytes)
            downloaded++
        }
        return downloaded
    }

    fun uploadSaves(context: Context, record: JSONObject): Int {
        val localDir = resolveLocalSaveDir(context, record) ?: error("Could not resolve local save folder")
        if (!localDir.isDirectory) return 0
        val localFiles = localDir.walkTopDown().filter { it.isFile && it.length() <= 32 * 1024 * 1024 }.toList()
        if (localFiles.isEmpty()) return 0

        val game = StoreGame.parse(record.getJSONObject("game"))
        val appName = game.metadata.optString("appName").ifBlank { game.id }
        val accountId = EgsAuth.accountId(context).takeIf { it.isNotBlank() } ?: error("Sign in to Epic Games first")
        val token = EgsAuth.accessToken(context)

        val relPaths = localFiles.map { it.relativeTo(localDir).invariantSeparatorsPath }
        val requestBody = JSONObject().put("files", JSONArray(relPaths))
        val initUrl = "$CLOUD_BASE/${Uri.encode(accountId)}/${Uri.encode(appName)}/"
        val initReq = Request.Builder()
            .url(initUrl)
            .header("Authorization", "Bearer $token")
            .header("User-Agent", EgsAuth.AGENT)
            .post(requestBody.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val response = StoreNetwork.request(context, LudashiStore.EPIC, initReq) { resp ->
            JSONObject(resp.body?.string() ?: "{}")
        }
        val filesObj = response.optJSONObject("files") ?: return 0

        var uploaded = 0
        for (file in localFiles) {
            val rel = file.relativeTo(localDir).invariantSeparatorsPath
            val writeLink = filesObj.optJSONObject(rel)?.optString("writeLink")
                ?: filesObj.optJSONObject("$appName/$rel")?.optString("writeLink")
                ?: continue
            if (writeLink.isBlank()) continue
            val data = file.readBytes()
            val putReq = Request.Builder()
                .url(writeLink)
                .header("User-Agent", EgsAuth.AGENT)
                .put(data.toRequestBody("application/octet-stream".toMediaType()))
                .build()
            StoreNetwork.request(context, LudashiStore.EPIC, putReq) { it.isSuccessful }
            uploaded++
        }
        return uploaded
    }
}

object EgsLaunch {
    @JvmStatic
    fun launcherArguments(context: Context, shortcut: Shortcut?): String {
        if (shortcut == null) return ""
        if (!LudashiStore.EPIC.id.equals(shortcut.getExtra("ludashiStore"), ignoreCase = true)) return ""
        val appName = shortcut.getExtra("storeGameId").trim()
        if (appName.isEmpty()) return ""

        val key = storeHash(appName).take(32)
        val record = StoreInstalls.installedRecord(context, LudashiStore.EPIC, key)
        val extraCmd = record?.optString("launchCommand").orEmpty().trim()
        val namespace = record?.optJSONObject("game")?.optJSONObject("metadata")?.optString("namespace").orEmpty()

        val accountId = EgsAuth.accountId(context)
        val displayName = EgsAuth.displayName(context)
        val locale = Locale.getDefault().language.ifBlank { "en" }

        val exchangeCode = runCatching {
            if (!LudashiStore.EPIC.enabled(context)) ""
            else EgsAuth.requestExchangeCodeForLaunch(context)
        }.getOrDefault("")
        android.util.Log.i("EgsLaunch", "Launching $appName (exchangeCode=${exchangeCode.isNotBlank()}, sandbox=${namespace.isNotBlank()})")

        val parts = mutableListOf<String>()
        if (extraCmd.isNotBlank()) parts.add(extraCmd)
        if (exchangeCode.isNotBlank()) {
            parts.add("-AUTH_LOGIN=unused")
            parts.add("-AUTH_PASSWORD=$exchangeCode")
            parts.add("-AUTH_TYPE=exchangecode")
        }
        parts.add("-epicapp=$appName")
        parts.add("-epicenv=Prod")
        parts.add("-EpicPortal")
        if (namespace.isNotBlank()) parts.add("-epicsandboxid=$namespace")
        if (displayName.isNotBlank()) parts.add("-epicusername=${displayName.replace(" ", "_")}")
        if (accountId.isNotBlank()) parts.add("-epicuserid=$accountId")
        parts.add("-epiclocale=$locale")
        return parts.joinToString(" ")
    }
}

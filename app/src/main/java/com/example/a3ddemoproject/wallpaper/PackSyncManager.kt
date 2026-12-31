package com.example.a3ddemoproject.wallpaper

import android.content.Context
import android.graphics.BitmapFactory
import android.util.Log
import com.example.a3ddemoproject.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Syncs published wallpaper packs from `<SUPPORT_WEBSITE_URL>/api/packs` into
 * `filesDir/wallpapers/`, preserving bundled `assets/wallpapers/` as the offline fallback.
 *
 * Follows CLAUDE.md section 11:
 * - Sends `If-None-Match` with the saved `ETag`; saves a new `ETag` only after the whole sync succeeds.
 * - Uses exact file URLs from the server (keeping `?tr=orig-true` for lossless depth maps).
 * - Downloads each changed file to a `.tmp` file, verifies HTTP 200, length, and image decoding,
 *   then atomically renames it into place.
 * - Updates a pack's manifest entry only once all of its files succeed.
 * - Rejects an empty `packs` list so a transient server issue never deletes local packs.
 * - Keeps the currently active wallpaper's files even if it is unpublished on the server.
 */
object PackSyncManager {

    private const val TAG = "PackSyncManager"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val BUFFER_SIZE = 16 * 1024

    const val WALLPAPERS_DIR_NAME = "wallpapers"
    const val MANIFEST_FILE_NAME = "manifest.json"
    const val SOURCE_SYNC = "sync"
    const val SOURCE_CODE = "code"

    private val SAFE_ID_REGEX = Regex("^[a-zA-Z0-9._-]+$")
    private val syncMutex = Mutex()

    data class RemotePackFiles(
        val image: String,
        val depth: String,
        val thumb: String,
        val bg: String? = null,
        val loop: String? = null,
    ) {
        fun urlFor(name: String): String? = when (name) {
            FILE_IMAGE -> image
            FILE_DEPTH -> depth
            FILE_THUMB -> thumb
            FILE_BG -> bg
            FILE_LOOP -> loop
            else -> null
        }

        fun toJson(): JSONObject = JSONObject().apply {
            put(FILE_IMAGE_KEY, image)
            put(FILE_DEPTH_KEY, depth)
            put(FILE_THUMB_KEY, thumb)
            put(FILE_BG_KEY, bg ?: JSONObject.NULL)
            put(FILE_LOOP_KEY, loop ?: JSONObject.NULL)
        }

        companion object {
            const val FILE_IMAGE_KEY = "image"
            const val FILE_DEPTH_KEY = "depth"
            const val FILE_THUMB_KEY = "thumb"
            const val FILE_BG_KEY = "bg"
            const val FILE_LOOP_KEY = "loop"

            const val FILE_IMAGE = "image.webp"
            const val FILE_DEPTH = "depth.png"
            const val FILE_THUMB = "thumb.webp"
            const val FILE_BG = "bg.webp"
            const val FILE_LOOP = "loop.mp4"

            fun fromJson(json: JSONObject?): RemotePackFiles? {
                if (json == null) return null
                val image = json.nonBlankString(FILE_IMAGE_KEY) ?: return null
                val depth = json.nonBlankString(FILE_DEPTH_KEY) ?: return null
                val thumb = json.nonBlankString(FILE_THUMB_KEY) ?: return null
                return RemotePackFiles(
                    image = image,
                    depth = depth,
                    thumb = thumb,
                    bg = json.nonBlankString(FILE_BG_KEY),
                    loop = json.nonBlankString(FILE_LOOP_KEY),
                )
            }
        }
    }

    data class ManifestPack(
        val id: String,
        val title: String,
        val category: String,
        val width: Int,
        val height: Int,
        val updatedAt: String,
        val files: RemotePackFiles,
        val minAppVersionCode: Int? = null,
        val source: String = SOURCE_SYNC,
        val unlockCode: String? = null,
    ) {
        val hasBg: Boolean get() = !files.bg.isNullOrBlank()
        val hasLoop: Boolean get() = !files.loop.isNullOrBlank()
        val isCustomUnlocked: Boolean get() = source == SOURCE_CODE

        fun toWallpaperPack(): WallpaperPack = WallpaperPack(
            id = id,
            title = title,
            width = width,
            height = height,
            category = WallpaperPacks.categoryFor(id, category),
            hasBg = hasBg,
            hasLoop = hasLoop,
            updatedAt = updatedAt,
            minAppVersionCode = minAppVersionCode,
            isCustomUnlocked = isCustomUnlocked,
        )

        fun toJson(): JSONObject = JSONObject().apply {
            put("id", id)
            put("title", title)
            put("category", category)
            put("width", width)
            put("height", height)
            put("updatedAt", updatedAt)
            put("hasBg", hasBg)
            put("hasLoop", hasLoop)
            if (minAppVersionCode != null) put("minAppVersionCode", minAppVersionCode)
            if (source == SOURCE_CODE) {
                put("source", SOURCE_CODE)
                if (!unlockCode.isNullOrBlank()) put("code", unlockCode)
            }
            put("files", files.toJson())
        }

        companion object {
            fun fromJson(json: JSONObject): ManifestPack? {
                val id = json.nonBlankString("id") ?: return null
                if (!isSafePackId(id)) return null
                val files = RemotePackFiles.fromJson(json.optJSONObject("files")) ?: return null
                val updatedAt = json.nonBlankString("updatedAt") ?: return null
                val minAppVersionCode = if (json.has("minAppVersionCode") && !json.isNull("minAppVersionCode")) {
                    json.optInt("minAppVersionCode", -1).takeIf { it > 0 }
                } else {
                    null
                }
                val source = if (json.nonBlankString("source") == SOURCE_CODE) SOURCE_CODE else SOURCE_SYNC
                val unlockCode = if (source == SOURCE_CODE) json.nonBlankString("code") else null
                return ManifestPack(
                    id = id,
                    title = json.nonBlankString("title") ?: id,
                    category = WallpaperPacks.categoryFor(id, json.nonBlankString("category")),
                    width = json.optInt("width", 0),
                    height = json.optInt("height", 0),
                    updatedAt = updatedAt,
                    files = files,
                    minAppVersionCode = minAppVersionCode,
                    source = source,
                    unlockCode = unlockCode,
                )
            }
        }
    }

    data class RemotePack(
        val entry: ManifestPack,
        val configJson: JSONObject,
    )

    data class PackManifest(
        val etag: String?,
        val version: String?,
        val packs: List<ManifestPack>,
        val knownPackIds: Set<String>,
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            if (!etag.isNullOrBlank()) put("etag", etag) else put("etag", JSONObject.NULL)
            if (!version.isNullOrBlank()) put("version", version) else put("version", JSONObject.NULL)
            put(
                "knownPackIds",
                JSONArray().apply {
                    knownPackIds.sorted().forEach { put(it) }
                },
            )
            put(
                "packs",
                JSONArray().apply {
                    packs.forEach { put(it.toJson()) }
                },
            )
        }

        companion object {
            fun fromJson(text: String): PackManifest? {
                return try {
                    val json = JSONObject(text)
                    val packsArr = json.optJSONArray("packs") ?: return null
                    val packs = (0 until packsArr.length()).mapNotNull { i ->
                        packsArr.optJSONObject(i)?.let(ManifestPack::fromJson)
                    }
                    val knownArr = json.optJSONArray("knownPackIds")
                    val knownIds = buildSet {
                        if (knownArr != null) {
                            for (i in 0 until knownArr.length()) {
                                knownArr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                            }
                        } else {
                            packs.forEach { add(it.id) }
                        }
                    }
                    PackManifest(
                        etag = json.nonBlankString("etag"),
                        version = json.nonBlankString("version"),
                        packs = packs,
                        knownPackIds = knownIds,
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "could not parse local manifest", e)
                    null
                }
            }
        }
    }

    data class RemotePacksResponse(
        val version: String?,
        val packs: List<RemotePack>,
    )

    data class PackSyncPlan(
        val filesToDownload: List<Pair<String, String>>,
        val filesToDelete: List<String>,
        val configChanged: Boolean,
        val metadataChanged: Boolean,
    ) {
        val hasChanges: Boolean
            get() = filesToDownload.isNotEmpty() || filesToDelete.isNotEmpty() || configChanged || metadataChanged
    }

    enum class SyncStatus {
        SKIPPED_NOT_CONFIGURED,
        NOT_MODIFIED,
        SYNCED,
        PARTIAL_FAILURE,
        ERROR,
    }

    data class SyncResult(
        val status: SyncStatus,
        val changed: Boolean = false,
        val activePackChanged: Boolean = false,
        val activePackFilesChanged: Boolean = false,
        val newPackIds: List<String> = emptyList(),
        val updatedPackIds: List<String> = emptyList(),
        val version: String? = null,
    )

    fun wallpapersDir(context: Context): File = File(context.filesDir, WALLPAPERS_DIR_NAME)

    fun manifestFile(context: Context): File = File(wallpapersDir(context), MANIFEST_FILE_NAME)

    fun readManifest(context: Context): PackManifest? {
        val file = manifestFile(context)
        if (!file.isFile) return null
        return try {
            PackManifest.fromJson(file.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            Log.w(TAG, "could not read manifest at ${file.absolutePath}", e)
            null
        }
    }

    fun isSafePackId(id: String): Boolean = id.isNotBlank() && SAFE_ID_REGEX.matches(id) && id != "." && id != ".."

    /** Parses the JSON body of `GET /api/packs`. Returns null if invalid or empty. */
    fun parseRemoteResponse(text: String): RemotePacksResponse? {
        return try {
            val json = JSONObject(text)
            val packsArr = json.optJSONArray("packs") ?: return null
            if (packsArr.length() == 0) return null
            val packs = (0 until packsArr.length()).mapNotNull { i ->
                val obj = packsArr.optJSONObject(i) ?: return@mapNotNull null
                val entry = ManifestPack.fromJson(obj) ?: return@mapNotNull null
                val configObj = obj.optJSONObject("config") ?: JSONObject()
                RemotePack(entry = entry, configJson = configObj)
            }
            if (packs.isEmpty()) return null
            RemotePacksResponse(
                version = json.nonBlankString("version"),
                packs = packs,
            )
        } catch (e: Exception) {
            Log.w(TAG, "could not parse /api/packs response", e)
            null
        }
    }

    /**
     * Computes which files need downloading or deleting for one pack, so config-only edits
     * never re-download images.
     */
    fun planPackUpdate(
        oldPack: ManifestPack?,
        newPack: ManifestPack,
        existingFiles: Set<String>,
    ): PackSyncPlan {
        val requiredFiles = listOf(
            RemotePackFiles.FILE_IMAGE to newPack.files.image,
            RemotePackFiles.FILE_DEPTH to newPack.files.depth,
            RemotePackFiles.FILE_THUMB to newPack.files.thumb,
        )
        val optionalFiles = listOf(
            RemotePackFiles.FILE_BG to newPack.files.bg,
            RemotePackFiles.FILE_LOOP to newPack.files.loop,
        )

        val sameTimestamp = oldPack != null && oldPack.updatedAt == newPack.updatedAt
        val toDownload = mutableListOf<Pair<String, String>>()
        val toDelete = mutableListOf<String>()

        for ((fileName, url) in requiredFiles) {
            val oldUrl = oldPack?.files?.urlFor(fileName)
            val missing = fileName !in existingFiles
            if (missing || (!sameTimestamp && oldUrl != url)) {
                toDownload += fileName to url
            }
        }

        for ((fileName, url) in optionalFiles) {
            if (url == null) {
                if (fileName in existingFiles) toDelete += fileName
            } else {
                val oldUrl = oldPack?.files?.urlFor(fileName)
                val missing = fileName !in existingFiles
                if (missing || (!sameTimestamp && oldUrl != url)) {
                    toDownload += fileName to url
                }
            }
        }

        val configMissing = "config.json" !in existingFiles
        val configChanged = configMissing || !sameTimestamp
        val metadataChanged = oldPack == null ||
            oldPack.title != newPack.title ||
            oldPack.category != newPack.category ||
            oldPack.width != newPack.width ||
            oldPack.height != newPack.height ||
            oldPack.hasBg != newPack.hasBg ||
            oldPack.hasLoop != newPack.hasLoop ||
            !sameTimestamp

        return PackSyncPlan(
            filesToDownload = toDownload,
            filesToDelete = toDelete,
            configChanged = configChanged,
            metadataChanged = metadataChanged,
        )
    }

    /** Computes newly added pack IDs. Returns empty on the very first sync so install doesn't spam. */
    fun computeNewPackIds(
        oldManifest: PackManifest?,
        serverPackIds: List<String>,
    ): List<String> {
        if (oldManifest == null) return emptyList()
        val unlockedIds = oldManifest.packs.filter { it.isCustomUnlocked }.map { it.id }.toSet()
        return serverPackIds
            .filter { it !in oldManifest.knownPackIds && it !in unlockedIds }
            .distinct()
    }

    /** Computes which removed pack IDs can be deleted from disk (never active or unlocked packs). */
    fun computeDeletablePackIds(
        oldManifest: PackManifest?,
        serverPackIds: Set<String>,
        activePackId: String,
    ): List<String> {
        if (oldManifest == null) return emptyList()
        return oldManifest.packs
            .filter { !it.isCustomUnlocked }
            .map { it.id }
            .filter { it !in serverPackIds && it != activePackId }
            .distinct()
    }

    /**
     * Installs or updates one unlocked custom wallpaper pack (`source = "code"`), reusing the exact
     * same atomic downloader and manifest writer as normal sync.
     */
    suspend fun installOrUpdateUnlockedPack(
        context: Context,
        remote: RemotePack,
    ): Pair<Boolean, Boolean> = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val appContext = context.applicationContext
            val rootDir = wallpapersDir(appContext)
            if (!rootDir.exists() && !rootDir.mkdirs()) {
                Log.w(TAG, "could not create ${rootDir.absolutePath}")
                return@withLock false to false
            }

            val oldManifest = readManifest(appContext)
            val oldPack = oldManifest?.packs?.firstOrNull { it.id == remote.entry.id }
            val packDir = File(rootDir, remote.entry.id)
            val existingFiles = if (packDir.isDirectory) {
                packDir.list()?.toSet().orEmpty()
            } else {
                emptySet()
            }
            val plan = planPackUpdate(oldPack, remote.entry, existingFiles)
            val filesChanged = plan.filesToDownload.isNotEmpty() || plan.filesToDelete.isNotEmpty()

            if (plan.hasChanges || oldPack == null) {
                if (!packDir.exists() && !packDir.mkdirs()) {
                    Log.w(TAG, "could not create pack dir for ${remote.entry.id}")
                    return@withLock false to false
                }
                for ((fileName, url) in plan.filesToDownload) {
                    val isImage = fileName != RemotePackFiles.FILE_LOOP
                    if (!downloadAtomically(url, File(packDir, fileName), verifyImage = isImage)) {
                        return@withLock false to false
                    }
                }
                if (plan.configChanged) {
                    if (!writeTextAtomically(File(packDir, "config.json"), remote.configJson.toString(2))) {
                        return@withLock false to false
                    }
                }
                for (fileName in plan.filesToDelete) {
                    File(packDir, fileName).delete()
                }
            }

            val existingPacks = oldManifest?.packs.orEmpty()
            val replaced = existingPacks.any { it.id == remote.entry.id }
            val nextPacks = if (replaced) {
                existingPacks.map { if (it.id == remote.entry.id) remote.entry else it }
            } else {
                listOf(remote.entry) + existingPacks
            }
            val nextManifest = PackManifest(
                etag = oldManifest?.etag,
                version = oldManifest?.version,
                packs = nextPacks,
                knownPackIds = oldManifest?.knownPackIds.orEmpty(),
            )
            if (!writeTextAtomically(manifestFile(appContext), nextManifest.toJson().toString(2))) {
                return@withLock false to false
            }
            WallpaperPacks.invalidateCache()

            val store = WallpaperStore(appContext)
            val changed = oldPack == null || plan.hasChanges
            if (changed && store.selectedPackId == remote.entry.id) {
                val revision = "${System.currentTimeMillis()}:${if (filesChanged) "files" else "cfg"}"
                store.recordActivePackRevision(revision)
            }
            true to changed
        }
    }

    /**
     * Removes a deleted/revoked unlocked custom wallpaper (`source = "code"`) from `manifest.json`
     * and deletes its local folder unless it is currently set as the active wallpaper.
     */
    suspend fun removeUnlockedPack(
        context: Context,
        packId: String,
    ): Boolean = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val appContext = context.applicationContext
            val oldManifest = readManifest(appContext) ?: return@withLock false
            val target = oldManifest.packs.firstOrNull { it.id == packId && it.isCustomUnlocked }
            if (target == null) {
                runCatching { Log.w(TAG, "removeUnlockedPack: $packId not found as custom unlocked pack") }
                return@withLock false
            }

            val nextPacks = oldManifest.packs.filterNot { it.id == target.id && it.isCustomUnlocked }
            val nextManifest = PackManifest(
                etag = oldManifest.etag,
                version = oldManifest.version,
                packs = nextPacks,
                knownPackIds = oldManifest.knownPackIds - target.id,
            )
            if (!writeTextAtomically(manifestFile(appContext), nextManifest.toJson().toString(2))) {
                runCatching { Log.w(TAG, "removeUnlockedPack: failed to write manifest for $packId") }
                return@withLock false
            }

            val store = WallpaperStore(appContext)
            var deletedDir = false
            if (store.selectedPackId != target.id) {
                val packDir = File(wallpapersDir(appContext), target.id)
                if (packDir.exists()) {
                    deletedDir = packDir.deleteRecursively()
                }
            }
            WallpaperPacks.invalidateCache()
            runCatching {
                Log.i(TAG, "removed unlocked pack $packId (remaining=${nextPacks.size}, deletedDir=$deletedDir)")
            }
            true
        }
    }

    suspend fun sync(
        context: Context,
        baseUrl: String = BuildConfig.SUPPORT_WEBSITE_URL,
    ): SyncResult = withContext(Dispatchers.IO) {
        syncMutex.withLock {
            val normalizedBase = baseUrl.trim().trimEnd('/')
            if (!normalizedBase.startsWith("https://")) {
                return@withLock SyncResult(SyncStatus.SKIPPED_NOT_CONFIGURED)
            }

            val appContext = context.applicationContext
            val rootDir = wallpapersDir(appContext)
            if (!rootDir.exists() && !rootDir.mkdirs()) {
                Log.w(TAG, "could not create ${rootDir.absolutePath}")
                return@withLock SyncResult(SyncStatus.ERROR)
            }

            val store = WallpaperStore(appContext)
            val activePackId = store.selectedPackId
            val oldManifest = readManifest(appContext)
            val oldUnlockedPacks = oldManifest?.packs?.filter { it.isCustomUnlocked }.orEmpty()
            val oldUnlockedIds = oldUnlockedPacks.map { it.id }.toSet()
            val oldById = oldManifest?.packs?.filter { !it.isCustomUnlocked }?.associateBy { it.id }.orEmpty()

            val fetch = fetchPacks(normalizedBase, oldManifest?.etag) ?: return@withLock SyncResult(SyncStatus.ERROR)
            if (fetch.notModified) {
                return@withLock SyncResult(SyncStatus.NOT_MODIFIED, version = oldManifest?.version)
            }

            val response = fetch.body?.let(::parseRemoteResponse)
                ?: return@withLock SyncResult(SyncStatus.ERROR)

            val serverPacks = response.packs.filter { it.entry.id !in oldUnlockedIds }
            val serverIds = serverPacks.map { it.entry.id }
            val serverIdSet = serverIds.toSet()
            val updatedEntries = mutableListOf<ManifestPack>()
            val existingUpdatedIds = mutableListOf<String>()
            var allSucceeded = true
            var anyManifestChange = false
            var activePackChanged = false
            var activePackFilesChanged = false

            val oldOrder = oldManifest?.packs?.filter { !it.isCustomUnlocked }?.map { it.id }.orEmpty()
            val orderChanged = oldOrder != serverIds

            for (remote in serverPacks) {
                val entry = remote.entry
                val oldPack = oldById[entry.id]
                val packDir = File(rootDir, entry.id)
                val existingFiles = if (packDir.isDirectory) {
                    packDir.list()?.toSet().orEmpty()
                } else {
                    emptySet()
                }
                val plan = planPackUpdate(oldPack, entry, existingFiles)
                if (!plan.hasChanges && oldPack != null) {
                    updatedEntries += oldPack
                    continue
                }

                if (!packDir.exists() && !packDir.mkdirs()) {
                    Log.w(TAG, "could not create pack dir for ${entry.id}")
                    allSucceeded = false
                    if (oldPack != null) updatedEntries += oldPack
                    continue
                }

                var packOk = true
                for ((fileName, url) in plan.filesToDownload) {
                    val isImage = fileName != RemotePackFiles.FILE_LOOP
                    if (!downloadAtomically(url, File(packDir, fileName), verifyImage = isImage)) {
                        packOk = false
                        break
                    }
                }

                if (packOk && plan.configChanged) {
                    packOk = writeTextAtomically(
                        File(packDir, "config.json"),
                        remote.configJson.toString(2),
                    )
                }

                if (packOk) {
                    for (fileName in plan.filesToDelete) {
                        File(packDir, fileName).delete()
                    }
                    updatedEntries += entry
                    anyManifestChange = true
                    if (oldPack != null) {
                        existingUpdatedIds += entry.id
                    }
                    if (entry.id == activePackId) {
                        activePackChanged = true
                        if (plan.filesToDownload.isNotEmpty() || plan.filesToDelete.isNotEmpty()) {
                            activePackFilesChanged = true
                        }
                    }
                } else {
                    allSucceeded = false
                    // Keep the old manifest entry so the next sync retries this pack without mixing files.
                    if (oldPack != null) updatedEntries += oldPack
                }
            }

            // Delete removed packs only when the full sync succeeded, and never delete the active wallpaper.
            if (allSucceeded) {
                val deletable = computeDeletablePackIds(oldManifest, serverIdSet, activePackId)
                for (removedId in deletable) {
                    val removedDir = File(rootDir, removedId)
                    if (removedDir.exists()) {
                        removedDir.deleteRecursively()
                        anyManifestChange = true
                    }
                }
            }

            val knownIds = if (oldManifest == null) {
                updatedEntries.map { it.id }.toSet()
            } else {
                oldManifest.knownPackIds + updatedEntries.map { it.id }
            }
            val newPackIds = if (oldManifest == null) {
                emptyList()
            } else {
                computeNewPackIds(oldManifest, updatedEntries.map { it.id })
            }

            val nextManifest = PackManifest(
                // Save the new ETag only after every pack succeeded so failed downloads are retried.
                etag = if (allSucceeded) fetch.etag ?: oldManifest?.etag else oldManifest?.etag,
                version = if (allSucceeded) response.version ?: oldManifest?.version else oldManifest?.version,
                // Always keep unlocked custom packs untouched in the manifest (CLAUDE.md section 12).
                packs = oldUnlockedPacks + updatedEntries,
                knownPackIds = knownIds,
            )

            val shouldWriteManifest = oldManifest == null ||
                anyManifestChange ||
                orderChanged ||
                nextManifest.etag != oldManifest.etag ||
                nextManifest.version != oldManifest.version ||
                nextManifest.knownPackIds != oldManifest.knownPackIds

            if (shouldWriteManifest) {
                val wrote = writeTextAtomically(
                    manifestFile(appContext),
                    nextManifest.toJson().toString(2),
                )
                if (!wrote) {
                    return@withLock SyncResult(SyncStatus.ERROR)
                }
                WallpaperPacks.invalidateCache()
            }

            val listChanged = oldManifest == null || anyManifestChange || orderChanged
            if (activePackChanged) {
                val revision = "${System.currentTimeMillis()}:${if (activePackFilesChanged) "files" else "cfg"}"
                store.recordActivePackRevision(revision)
            }

            SyncResult(
                status = if (allSucceeded) SyncStatus.SYNCED else SyncStatus.PARTIAL_FAILURE,
                changed = listChanged,
                activePackChanged = activePackChanged,
                activePackFilesChanged = activePackFilesChanged,
                newPackIds = newPackIds,
                updatedPackIds = if (oldManifest == null) emptyList() else existingUpdatedIds.distinct(),
                version = nextManifest.version,
            )
        }
    }

    private data class FetchResult(
        val notModified: Boolean,
        val etag: String?,
        val body: String?,
    )

    private fun fetchPacks(baseUrl: String, etag: String?): FetchResult? {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL("$baseUrl/api/packs")
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                if (!etag.isNullOrBlank()) {
                    setRequestProperty("If-None-Match", etag)
                }
            }
            val code = connection.responseCode
            when (code) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> FetchResult(
                    notModified = true,
                    etag = connection.getHeaderField("ETag") ?: etag,
                    body = null,
                )
                HttpURLConnection.HTTP_OK -> {
                    val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    FetchResult(
                        notModified = false,
                        etag = connection.getHeaderField("ETag"),
                        body = body,
                    )
                }
                else -> {
                    Log.w(TAG, "/api/packs returned HTTP $code")
                    null
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "/api/packs request failed", e)
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun downloadAtomically(urlString: String, target: File, verifyImage: Boolean): Boolean {
        if (!urlString.startsWith("https://")) {
            Log.w(TAG, "refusing non-https download URL for ${target.name}")
            return false
        }
        val tmp = File(target.parentFile, "${target.name}.tmp")
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
            }
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "download ${target.name} returned HTTP $code")
                return false
            }
            val expectedLength = connection.contentLengthLong
            var totalRead = 0L
            connection.inputStream.use { input ->
                FileOutputStream(tmp).use { output ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        totalRead += read
                    }
                    output.fd.sync()
                }
            }
            if (totalRead == 0L || (expectedLength > 0L && totalRead != expectedLength)) {
                Log.w(TAG, "incomplete download for ${target.name}: read=$totalRead expected=$expectedLength")
                tmp.delete()
                return false
            }
            if (verifyImage) {
                val opts = BitmapFactory.Options().apply {
                    inJustDecodeBounds = true
                    inScaled = false
                }
                BitmapFactory.decodeFile(tmp.absolutePath, opts)
                if (opts.outWidth <= 0 || opts.outHeight <= 0) {
                    Log.w(TAG, "downloaded ${target.name} did not decode as an image")
                    tmp.delete()
                    return false
                }
            }
            if (!tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) {
                    throw IOException("could not rename ${tmp.name} to ${target.name}")
                }
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "download failed for ${target.name}", e)
            tmp.delete()
            false
        } finally {
            connection?.disconnect()
        }
    }

    private fun writeTextAtomically(target: File, content: String): Boolean {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        return try {
            FileOutputStream(tmp).use { output ->
                output.write(content.toByteArray(Charsets.UTF_8))
                output.fd.sync()
            }
            if (!tmp.renameTo(target)) {
                target.delete()
                if (!tmp.renameTo(target)) {
                    throw IOException("could not rename ${tmp.name} to ${target.name}")
                }
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "could not write ${target.name}", e)
            tmp.delete()
            false
        }
    }

    private fun JSONObject.nonBlankString(name: String): String? {
        if (!has(name) || isNull(name)) return null
        return optString(name, "").trim().takeIf { it.isNotEmpty() }
    }
}

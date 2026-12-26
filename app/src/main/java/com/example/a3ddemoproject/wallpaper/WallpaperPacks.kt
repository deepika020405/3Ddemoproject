package com.example.a3ddemoproject.wallpaper

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.example.a3ddemoproject.BuildConfig
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.Locale
import org.json.JSONArray

/** One wallpaper pack, from `filesDir/wallpapers/manifest.json` or bundled `assets/wallpapers/index.json`. */
data class WallpaperPack(
    val id: String,
    val title: String,
    val width: Int,
    val height: Int,
    val category: String = WallpaperPacks.categoryFor(id),
    val hasBg: Boolean = false,
    val hasLoop: Boolean = false,
    val updatedAt: String = "",
    val minAppVersionCode: Int? = null,
    val isCustomUnlocked: Boolean = false,
) {
    val aspect: Float get() = if (height > 0) width.toFloat() / height.toFloat() else 9f / 16f

    /** True when this app version supports the pack's required native features. */
    fun isCompatibleWith(appVersionCode: Int): Boolean =
        minAppVersionCode == null || appVersionCode >= minAppVersionCode
}

/** A folder of wallpaper packs sharing the same [id] category. */
data class WallpaperCategory(
    val id: String,
    val title: String,
    val packs: List<WallpaperPack>,
)

/**
 * Reads the wallpaper pack list and opens pack files cache-first (`filesDir/wallpapers/<id>/`
 * before bundled `assets/wallpapers/<id>/`).
 *
 * Once a server sync succeeds, [all] returns the server's published list so unpublished packs
 * disappear from the picker while `assets/` stays as the offline fallback.
 */
object WallpaperPacks {

    private const val TAG = "WallpaperPacks"
    private const val DIR = "wallpapers"
    private const val INDEX = "$DIR/index.json"

    @Volatile
    private var cachedAssets: List<WallpaperPack>? = null

    @Volatile
    private var cachedResolved: List<WallpaperPack>? = null

    @Volatile
    private var cachedManifestById: Map<String, PackSyncManager.ManifestPack>? = null

    fun imagePath(packId: String) = "$DIR/$packId/image.webp"

    fun depthPath(packId: String) = "$DIR/$packId/depth.png"

    fun bgPath(packId: String) = "$DIR/$packId/bg.webp"

    fun loopPath(packId: String) = "$DIR/$packId/loop.mp4"

    fun thumbnailPath(packId: String) = "$DIR/$packId/thumb.webp"

    fun configPath(packId: String) = "$DIR/$packId/config.json"

    /** Drop in-memory pack list caches after a successful sync. */
    fun invalidateCache() {
        synchronized(this) {
            cachedResolved = null
            cachedManifestById = null
        }
    }

    /** Cache-first list: synced server manifest when present, otherwise bundled `assets/`. */
    fun all(context: Context): List<WallpaperPack> =
        cachedResolved ?: synchronized(this) {
            cachedResolved ?: run {
                val manifest = PackSyncManager.readManifest(context.applicationContext)
                if (manifest != null && manifest.packs.isNotEmpty()) {
                    cachedManifestById = manifest.packs.associateBy { it.id }
                    manifest.packs
                        .map { it.toWallpaperPack() }
                        .filter { it.isCompatibleWith(BuildConfig.VERSION_CODE) }
                } else {
                    cachedManifestById = null
                    all(context.applicationContext.assets)
                }.also { cachedResolved = it }
            }
        }

    fun all(assets: AssetManager): List<WallpaperPack> =
        cachedAssets ?: synchronized(this) { cachedAssets ?: read(assets).also { cachedAssets = it } }

    fun firstId(context: Context): String =
        all(context).firstOrNull()?.id ?: FALLBACK_ID

    fun firstId(assets: AssetManager): String =
        all(assets).firstOrNull()?.id ?: FALLBACK_ID

    /** Falls back to the first pack if the stored id no longer ships with the app. */
    fun resolve(assets: AssetManager, id: String?): WallpaperPack? {
        val packs = all(assets)
        return packs.firstOrNull { it.id == id } ?: packs.firstOrNull()
    }

    /**
     * Opens a pack file from internal storage (`filesDir/wallpapers/...`) if downloaded,
     * falling back to bundled `assets/wallpapers/...`.
     */
    fun openPackStream(context: Context, path: String): InputStream {
        val localFile = File(context.applicationContext.filesDir, path)
        if (localFile.isFile) {
            return FileInputStream(localFile)
        }
        return context.applicationContext.assets.open(path)
    }

    /**
     * Whether a pack should load `bg.webp`. If the pack is tracked in the server manifest,
     * the server's `bg` field is authoritative (`bg: null` means `uHasBg = 0`, even if an
     * older bundled `assets/` copy has a `bg.webp`).
     */
    fun shouldLoadBg(context: Context, packId: String): Boolean {
        val appContext = context.applicationContext
        val manifestMap = cachedManifestById ?: run {
            all(appContext)
            cachedManifestById
        }
        val manifestPack = manifestMap?.get(packId)
        if (manifestPack != null) {
            return manifestPack.hasBg
        }
        return File(appContext.filesDir, bgPath(packId)).isFile ||
            hasAsset(appContext.assets, bgPath(packId))
    }

    /** The small preview thumbnail used by the gallery grid (cache-first, no density scaling). */
    fun loadThumbnail(context: Context, packId: String): Bitmap? = try {
        val options = BitmapFactory.Options().apply { inScaled = false }
        openPackStream(context, thumbnailPath(packId)).use {
            BitmapFactory.decodeStream(it, null, options)
        }
    } catch (e: Exception) {
        Log.w(TAG, "no thumbnail for $packId", e)
        null
    }

    /** The small 180x320 preview image used by the gallery grid (assets only). */
    fun loadThumbnail(assets: AssetManager, packId: String): Bitmap? = try {
        val options = BitmapFactory.Options().apply { inScaled = false }
        assets.open(thumbnailPath(packId)).use { BitmapFactory.decodeStream(it, null, options) }
    } catch (e: Exception) {
        Log.w(TAG, "no thumbnail for $packId", e)
        null
    }

    private fun hasAsset(assets: AssetManager, path: String): Boolean = try {
        assets.open(path).use { true }
    } catch (_: Exception) {
        false
    }

    /** Derives a normalized category id from an explicit field or the `<category>-...` pack id. */
    fun categoryFor(packId: String, explicitCategory: String? = null): String {
        val cleaned = explicitCategory?.trim()?.lowercase(Locale.ROOT)
        if (!cleaned.isNullOrEmpty()) return cleaned
        return packId.substringBefore('-', missingDelimiterValue = "other")
            .trim()
            .lowercase(Locale.ROOT)
            .ifEmpty { "other" }
    }

    /** Human-readable folder title for a category id (e.g. `cybercity` -> `Cybercity`). */
    fun categoryTitle(categoryId: String): String =
        categoryId.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
        }

    const val MY_WALLPAPERS_CATEGORY_ID = "my_wallpapers"
    const val MY_WALLPAPERS_CATEGORY_TITLE = "My wallpapers"

    /**
     * Groups packs into category folders while preserving pack order.
     * Unlocked custom wallpapers (`source == "code"`) appear first in their own
     * **My wallpapers** folder, omitted when empty (CLAUDE.md section 12).
     */
    fun groupedByCategory(packs: List<WallpaperPack>): List<WallpaperCategory> {
        val custom = packs.filter { it.isCustomUnlocked }
        val publicPacks = packs.filter { !it.isCustomUnlocked }
        val result = mutableListOf<WallpaperCategory>()
        if (custom.isNotEmpty()) {
            result += WallpaperCategory(
                id = MY_WALLPAPERS_CATEGORY_ID,
                title = MY_WALLPAPERS_CATEGORY_TITLE,
                packs = custom,
            )
        }
        publicPacks.groupBy { it.category }.forEach { (categoryId, items) ->
            result += WallpaperCategory(
                id = categoryId,
                title = categoryTitle(categoryId),
                packs = items,
            )
        }
        return result
    }

    private fun read(assets: AssetManager): List<WallpaperPack> = try {
        val text = assets.open(INDEX).use { it.readBytes().decodeToString() }
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val id = item.optString("id").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val explicitCategory = item.optString("category").takeIf { it.isNotBlank() }
            WallpaperPack(
                id = id,
                title = item.optString("title", id),
                width = item.optInt("width", 0),
                height = item.optInt("height", 0),
                category = categoryFor(id, explicitCategory),
                hasBg = item.optBoolean("bg", false),
                hasLoop = item.optBoolean("loop", false),
            )
        }
    } catch (e: Exception) {
        Log.e(TAG, "could not read $INDEX", e)
        emptyList()
    }

    /** Used only if the index is missing or empty. */
    const val FALLBACK_ID = "cybercity-hovercar"
}

package com.example.a3ddemoproject.wallpaper

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import java.util.Locale
import org.json.JSONArray

/** One wallpaper pack, as listed in `assets/wallpapers/index.json`. */
data class WallpaperPack(
    val id: String,
    val title: String,
    val width: Int,
    val height: Int,
    val category: String = WallpaperPacks.categoryFor(id),
    val hasBg: Boolean = false,
    val hasLoop: Boolean = false,
) {
    val aspect: Float get() = if (height > 0) width.toFloat() / height.toFloat() else 9f / 16f
}

/** A folder of wallpaper packs sharing the same [id] category. */
data class WallpaperCategory(
    val id: String,
    val title: String,
    val packs: List<WallpaperPack>,
)

/**
 * Reads the pack index that ships with the app.
 *
 * A pack is `image.webp` + `depth.png` + `thumb.webp` + `config.json` (plus optional
 * `bg.webp` / `loop.mp4`) in `assets/wallpapers/<id>/`, copied from `public/packs/<id>/`.
 * [WallpaperConfig.forPack] reads the shipped config; anything tuned on the device is
 * kept separately by [WallpaperStore] as an override.
 */
object WallpaperPacks {

    private const val TAG = "WallpaperPacks"
    private const val DIR = "wallpapers"
    private const val INDEX = "$DIR/index.json"

    @Volatile
    private var cached: List<WallpaperPack>? = null

    fun imagePath(packId: String) = "$DIR/$packId/image.webp"

    fun depthPath(packId: String) = "$DIR/$packId/depth.png"

    fun bgPath(packId: String) = "$DIR/$packId/bg.webp"

    fun loopPath(packId: String) = "$DIR/$packId/loop.mp4"

    fun thumbnailPath(packId: String) = "$DIR/$packId/thumb.webp"

    fun configPath(packId: String) = "$DIR/$packId/config.json"

    fun all(assets: AssetManager): List<WallpaperPack> =
        cached ?: synchronized(this) { cached ?: read(assets).also { cached = it } }

    fun firstId(assets: AssetManager): String =
        all(assets).firstOrNull()?.id ?: FALLBACK_ID

    /** Falls back to the first pack if the stored id no longer ships with the app. */
    fun resolve(assets: AssetManager, id: String?): WallpaperPack? {
        val packs = all(assets)
        return packs.firstOrNull { it.id == id } ?: packs.firstOrNull()
    }

    /** The small 180x320 preview image used by the gallery grid. */
    fun loadThumbnail(assets: AssetManager, packId: String): Bitmap? = try {
        assets.open(thumbnailPath(packId)).use { BitmapFactory.decodeStream(it) }
    } catch (e: Exception) {
        Log.w(TAG, "no thumbnail for $packId", e)
        null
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

    /** Groups packs into category folders while preserving the pack index order. */
    fun groupedByCategory(packs: List<WallpaperPack>): List<WallpaperCategory> =
        packs.groupBy { it.category }.map { (categoryId, items) ->
            WallpaperCategory(
                id = categoryId,
                title = categoryTitle(categoryId),
                packs = items,
            )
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

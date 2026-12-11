package com.example.a3ddemoproject.wallpaper

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import org.json.JSONArray

/** One wallpaper pack, as listed in `assets/wallpapers/index.json`. */
data class WallpaperPack(
    val id: String,
    val title: String,
    val width: Int,
    val height: Int,
) {
    val aspect: Float get() = if (height > 0) width.toFloat() / height.toFloat() else 9f / 16f
}

/**
 * Reads the pack index that ships with the app.
 *
 * A pack is `image.webp` + `depth.png` + `thumb.webp` + `config.json` in
 * `assets/wallpapers/<id>/`, copied from the web repo's `public/packs/<id>/`.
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

    private fun read(assets: AssetManager): List<WallpaperPack> = try {
        val text = assets.open(INDEX).use { it.readBytes().decodeToString() }
        val array = JSONArray(text)
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val id = item.optString("id").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            WallpaperPack(
                id = id,
                title = item.optString("title", id),
                width = item.optInt("width", 0),
                height = item.optInt("height", 0),
            )
        }
    } catch (e: Exception) {
        Log.e(TAG, "could not read $INDEX", e)
        emptyList()
    }

    /** Used only if the index is missing or empty. */
    const val FALLBACK_ID = "cybercity-hovercar"
}

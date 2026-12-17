package com.example.a3ddemoproject

import com.example.a3ddemoproject.wallpaper.WallpaperPack
import com.example.a3ddemoproject.wallpaper.WallpaperPacks
import org.junit.Assert.assertEquals
import org.junit.Test

class WallpaperPacksTest {

    @Test
    fun categoryFor_derivesFromPackIdPrefixAndRespectsExplicitCategory() {
        assertEquals("anime", WallpaperPacks.categoryFor("anime-sakura"))
        assertEquals("cybercity", WallpaperPacks.categoryFor("cybercity-hovercar"))
        assertEquals("nature", WallpaperPacks.categoryFor("nature-fox"))
        assertEquals("space", WallpaperPacks.categoryFor("space-astronaut"))
        assertEquals("water", WallpaperPacks.categoryFor("water-wave"))
        assertEquals("other", WallpaperPacks.categoryFor("standalone"))
        assertEquals("custom", WallpaperPacks.categoryFor("nature-fox", "  Custom "))
    }

    @Test
    fun groupedByCategory_groupsIntoFoldersInOrder() {
        val packs = listOf(
            WallpaperPack("anime-island", "Anime Island", 887, 1774),
            WallpaperPack("cybercity-hovercar", "Cybercity Hovercar", 941, 1672),
            WallpaperPack("cybercity-window", "Cybercity Window", 941, 1672),
            WallpaperPack("nature-arch", "Nature Arch", 887, 1774),
            WallpaperPack("space-nebula", "Space Nebula", 941, 1671),
            WallpaperPack("water-wave", "Water Wave", 941, 1672),
        )

        val categories = WallpaperPacks.groupedByCategory(packs)

        assertEquals(listOf("anime", "cybercity", "nature", "space", "water"), categories.map { it.id })
        assertEquals(listOf("Anime", "Cybercity", "Nature", "Space", "Water"), categories.map { it.title })
        assertEquals(listOf(1, 2, 1, 1, 1), categories.map { it.packs.size })
    }
}

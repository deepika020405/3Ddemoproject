package com.example.a3ddemoproject.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.a3ddemoproject.ui.theme.OnScrim
import com.example.a3ddemoproject.wallpaper.WallpaperCategory
import com.example.a3ddemoproject.wallpaper.WallpaperPack
import com.example.a3ddemoproject.wallpaper.WallpaperPacks

/**
 * One shape for every grid cell.
 *
 * The packs are not all the same shape (9:16 for cybercity and water, 1:2 for nature), and
 * in a two-column grid every cell in a row is stretched to the tallest one — mixed shapes
 * leave ragged gaps. The thumbnails draw with [ContentScale.Crop], so a single ratio crops
 * them slightly instead of distorting them.
 */
private const val CARD_ASPECT = 9f / 16f

/**
 * The wallpaper gallery: shows category folders at the root level, and the packs inside the
 * selected folder once opened so users don't have to scroll through every pack at once.
 */
@Composable
fun GalleryScreen(
    categories: List<WallpaperCategory>,
    openCategory: WallpaperCategory?,
    selectedPackId: String,
    tunedPackIds: Set<String>,
    onOpenCategory: (WallpaperCategory) -> Unit,
    onCloseCategory: () -> Unit,
    onOpenPack: (WallpaperPack) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (openCategory == null) {
        val totalPacks = remember(categories) { categories.sumOf { it.packs.size } }
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(modifier = Modifier.padding(bottom = 8.dp)) {
                    Text(
                        text = "Depth Wallpapers",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${categories.size} categories · $totalPacks wallpapers.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            items(categories, key = { it.id }) { category ->
                CategoryFolderCard(
                    category = category,
                    hasLivePack = category.packs.any { it.id == selectedPackId },
                    hasTunedPack = category.packs.any { it.id in tunedPackIds },
                    onClick = { onOpenCategory(category) },
                )
            }
        }
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackButton(onClick = onCloseCategory)
                Column(modifier = Modifier.padding(start = 4.dp)) {
                    Text(
                        text = openCategory.title,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${openCategory.packs.size} wallpapers that move as you tilt the phone.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        items(openCategory.packs, key = { it.id }) { pack ->
            PackCard(
                pack = pack,
                isLive = pack.id == selectedPackId,
                isTuned = pack.id in tunedPackIds,
                onClick = { onOpenPack(pack) },
            )
        }
    }
}

@Composable
private fun CategoryFolderCard(
    category: WallpaperCategory,
    hasLivePack: Boolean,
    hasTunedPack: Boolean,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val previewPacks = remember(category.id) { category.packs.take(4) }
    val thumbnails = remember(category.id) {
        previewPacks.map { WallpaperPacks.loadThumbnail(context.assets, it.id)?.asImageBitmap() }
    }

    // Taken from the card itself so the tab above it is exactly the same colour.
    val folderColor = CardDefaults.cardColors().containerColor

    Column(modifier = Modifier.clickable(onClick = onClick)) {
        // Folder tab above the card so each category reads as a folder.
        Box(
            modifier = Modifier
                .width(64.dp)
                .height(10.dp)
                .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                .background(folderColor),
        )
        Card(
            shape = RoundedCornerShape(
                topStart = 0.dp,
                topEnd = 16.dp,
                bottomStart = 16.dp,
                bottomEnd = 16.dp,
            ),
            colors = CardDefaults.cardColors(containerColor = folderColor),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(CARD_ASPECT)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    for (row in 0 until 2) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            for (col in 0 until 2) {
                                val index = row * 2 + col
                                val bitmap = thumbnails.getOrNull(index)
                                if (bitmap != null) {
                                    Image(
                                        bitmap = bitmap,
                                        // Decorative: the folder below announces itself.
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight(),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                            .background(MaterialTheme.colorScheme.surfaceVariant),
                                    )
                                }
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.65f))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = category.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = OnScrim,
                    )
                    val meta = buildList {
                        add("${category.packs.size} wallpapers")
                        if (hasLivePack) add("live")
                        if (hasTunedPack) add("tuned")
                    }.joinToString(" · ")
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = OnScrim,
                    )
                }
            }
        }
    }
}

@Composable
private fun PackCard(
    pack: WallpaperPack,
    isLive: Boolean,
    isTuned: Boolean,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    // 180px-wide thumbnails, decoded as the cell scrolls into view.
    val thumbnail = remember(pack.id) {
        WallpaperPacks.loadThumbnail(context.assets, pack.id)?.asImageBitmap()
    }

    Card(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
    ) {
        Box {
            if (thumbnail != null) {
                Image(
                    bitmap = thumbnail,
                    contentDescription = pack.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(CARD_ASPECT)
                        .clip(RoundedCornerShape(16.dp)),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(CARD_ASPECT)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    text = pack.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = OnScrim,
                )
                val badges = buildList {
                    if (isLive) add("live")
                    if (isTuned) add("tuned")
                }
                if (badges.isNotEmpty()) {
                    Text(
                        text = badges.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = OnScrim,
                    )
                }
            }
        }
    }
}

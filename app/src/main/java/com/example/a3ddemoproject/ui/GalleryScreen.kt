package com.example.a3ddemoproject.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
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

/** The wallpaper grid: tap one to open its live preview. */
@Composable
fun GalleryScreen(
    packs: List<WallpaperPack>,
    selectedPackId: String,
    tunedPackIds: Set<String>,
    onOpen: (WallpaperPack) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
            Column(modifier = Modifier.padding(bottom = 8.dp)) {
                Text(
                    text = "Depth Wallpapers",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${packs.size} wallpapers that move as you tilt the phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        items(packs, key = { it.id }) { pack ->
            PackCard(
                pack = pack,
                isLive = pack.id == selectedPackId,
                isTuned = pack.id in tunedPackIds,
                onClick = { onOpen(pack) },
            )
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
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                )
                val badges = buildList {
                    if (isLive) add("live")
                    if (isTuned) add("tuned")
                }
                if (badges.isNotEmpty()) {
                    Text(
                        text = badges.joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                    )
                }
            }
        }
    }
}

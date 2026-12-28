package com.example.a3ddemoproject.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.a3ddemoproject.community.Reaction
import com.example.a3ddemoproject.ui.theme.AuraBlue
import com.example.a3ddemoproject.ui.theme.AuraCyan
import com.example.a3ddemoproject.ui.theme.AuraMagenta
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

private val CardScrimBottom = Color(0xE6050919)

/**
 * The wallpaper gallery: shows category folders at the root level, and the packs inside the
 * selected folder once opened so users don't have to scroll through every pack at once.
 */
@Composable
fun GalleryScreen(
    categories: List<WallpaperCategory>,
    openCategory: WallpaperCategory?,
    selectedPackId: String?,
    tunedPackIds: Set<String>,
    likeCounts: Map<String, Long>,
    userReactions: Map<String, Reaction>,
    onOpenCategory: (WallpaperCategory) -> Unit,
    onCloseCategory: () -> Unit,
    onOpenPack: (WallpaperPack) -> Unit,
    onOpenPolls: () -> Unit,
    onOpenRedeemCode: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (openCategory == null) {
        val allPacks = remember(categories) { categories.flatMap { it.packs } }
        val totalPacks = allPacks.size
        val heroPack = remember(allPacks, selectedPackId) {
            allPacks.firstOrNull { it.id == selectedPackId } ?: allPacks.firstOrNull()
        }
        val featuredPacks = remember(categories, heroPack?.id) {
            categories
                .flatMap { it.packs.take(2) }
                .filter { it.id != heroPack?.id }
                .ifEmpty { allPacks.take(4) }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AuraDepthLogoBadge(size = 48.dp, cornerRadius = 13.dp)
                        Column {
                            Text(
                                text = "Auradepth",
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "3D Wallpaper Platform · $totalPacks live packs",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    CategoryChipRow(
                        categories = categories,
                        selectedCategoryId = null,
                        onSelectAll = onCloseCategory,
                        onSelectCategory = onOpenCategory,
                    )
                }
            }

            if (heroPack != null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LiveHeroBanner(
                        pack = heroPack,
                        isLive = heroPack.id == selectedPackId,
                        isTuned = heroPack.id in tunedPackIds,
                        onClick = { onOpenPack(heroPack) },
                    )
                }
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                HomeSectionHeader(
                    title = "Collections",
                    subtitle = "${categories.size} categories",
                )
            }

            items(categories, key = { it.id }) { category ->
                CategoryFolderCard(
                    category = category,
                    hasLivePack = category.packs.any { it.id == selectedPackId },
                    hasTunedPack = category.packs.any { it.id in tunedPackIds },
                    onClick = { onOpenCategory(category) },
                )
            }

            if (featuredPacks.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    HomeSectionHeader(
                        title = "Featured 3D Picks",
                        subtitle = "Tilt-ready highlights",
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                item(span = { GridItemSpan(maxLineSpan) }) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        items(featuredPacks, key = { it.id }) { pack ->
                            PackCard(
                                pack = pack,
                                isLive = pack.id == selectedPackId,
                                isTuned = pack.id in tunedPackIds,
                                likeCount = likeCounts[pack.id] ?: 0L,
                                isLikedByUser = userReactions[pack.id] == Reaction.LIKE,
                                onClick = { onOpenPack(pack) },
                                modifier = Modifier.width(142.dp),
                            )
                        }
                    }
                }
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                RedeemCodeHomeCard(
                    onClick = onOpenRedeemCode,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            item(span = { GridItemSpan(maxLineSpan) }) {
                PollsHomeCard(
                    onClick = onOpenPolls,
                    modifier = Modifier.padding(top = 4.dp),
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
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BackButton(onClick = onCloseCategory)
                    Column(modifier = Modifier.padding(start = 4.dp)) {
                        Text(
                            text = openCategory.title,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "${openCategory.packs.size} wallpapers · tilt to preview 3D depth",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                CategoryChipRow(
                    categories = categories,
                    selectedCategoryId = openCategory.id,
                    onSelectAll = onCloseCategory,
                    onSelectCategory = onOpenCategory,
                )
            }
        }

        items(openCategory.packs, key = { it.id }) { pack ->
            PackCard(
                pack = pack,
                isLive = pack.id == selectedPackId,
                isTuned = pack.id in tunedPackIds,
                likeCount = likeCounts[pack.id] ?: 0L,
                isLikedByUser = userReactions[pack.id] == Reaction.LIKE,
                onClick = { onOpenPack(pack) },
            )
        }
    }
}

@Composable
private fun RedeemCodeHomeCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Have a custom wallpaper code?",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Enter your WhatsApp unlock code to download your private 3D wallpaper.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = onClick,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
            ) {
                Text("Redeem code")
            }
        }
    }
}

@Composable
private fun PollsHomeCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Vote: what should we build next?",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "Pick the next 3D wallpaper pack category in our community poll.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
                onClick = onClick,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp),
            ) {
                Text("Open polls")
            }
        }
    }
}

@Composable
private fun HomeSectionHeader(
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LiveHeroBanner(
    pack: WallpaperPack,
    isLive: Boolean,
    isTuned: Boolean,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val thumbnail = remember(pack.id, pack.updatedAt) {
        WallpaperPacks.loadThumbnail(context, pack.id)?.asImageBitmap()
    }

    Card(
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(
            width = 1.5.dp,
            brush = Brush.linearGradient(colors = listOf(AuraCyan, AuraBlue, AuraMagenta)),
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(196.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (thumbnail != null) {
                Image(
                    bitmap = thumbnail,
                    contentDescription = pack.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xEB04081D),
                                Color(0xB304081D),
                                Color(0x3304081D),
                            )
                        )
                    ),
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                StatusBadgesRow(
                    isLive = isLive,
                    isTuned = isTuned,
                    show3dFallback = true,
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (isLive) "Active Live Wallpaper" else "Featured 3D Wallpaper",
                        style = MaterialTheme.typography.labelSmall,
                        color = AuraCyan,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = pack.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = OnScrim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${WallpaperPacks.categoryTitle(pack.category)} · ${pack.width}×${pack.height}",
                            style = MaterialTheme.typography.labelMedium,
                            color = OnScrim.copy(alpha = 0.80f),
                        )
                        Surface(
                            shape = CircleShape,
                            color = Color.White,
                        ) {
                            Text(
                                text = "Preview & Tune",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF060B24),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryChipRow(
    categories: List<WallpaperCategory>,
    selectedCategoryId: String?,
    onSelectAll: () -> Unit,
    onSelectCategory: (WallpaperCategory) -> Unit,
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        item {
            CategoryPill(
                label = "All Folders",
                selected = selectedCategoryId == null,
                onClick = onSelectAll,
            )
        }
        items(categories, key = { it.id }) { category ->
            CategoryPill(
                label = "${category.title} (${category.packs.size})",
                selected = selectedCategoryId == category.id,
                onClick = { onSelectCategory(category) },
            )
        }
    }
}

@Composable
private fun CategoryPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = if (selected) AuraBlue else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) AuraCyan else MaterialTheme.colorScheme.outline,
        ),
        modifier = Modifier
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
        )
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
    val previewPacks = remember(category.id, category.packs) { category.packs.take(4) }
    val thumbnails = remember(category.id, previewPacks) {
        previewPacks.map { WallpaperPacks.loadThumbnail(context, it.id)?.asImageBitmap() }
    }

    val folderTabColor = if (hasLivePack) {
        AuraCyan
    } else {
        MaterialTheme.colorScheme.outline
    }

    Column(modifier = Modifier.clickable(onClick = onClick)) {
        // Folder tab above the card so each category reads as a folder.
        Box(
            modifier = Modifier
                .width(72.dp)
                .height(10.dp)
                .clip(RoundedCornerShape(topStart = 10.dp, topEnd = 10.dp))
                .background(folderTabColor.copy(alpha = if (hasLivePack) 0.9f else 0.7f)),
        )
        Card(
            shape = RoundedCornerShape(
                topStart = 0.dp,
                topEnd = 18.dp,
                bottomStart = 18.dp,
                bottomEnd = 18.dp,
            ),
            border = BorderStroke(
                width = if (hasLivePack) 1.5.dp else 1.dp,
                color = folderTabColor,
            ),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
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

                StatusBadgesRow(
                    isLive = hasLivePack,
                    isTuned = hasTunedPack,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                )

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, CardScrimBottom)
                            )
                        )
                        .padding(start = 12.dp, end = 12.dp, top = 26.dp, bottom = 10.dp),
                ) {
                    Text(
                        text = category.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = OnScrim,
                    )
                    Text(
                        text = "${category.packs.size} wallpapers",
                        style = MaterialTheme.typography.labelSmall,
                        color = OnScrim.copy(alpha = 0.85f),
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
    likeCount: Long,
    isLikedByUser: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // 180px-wide thumbnails, decoded as the cell scrolls into view.
    val thumbnail = remember(pack.id, pack.updatedAt) {
        WallpaperPacks.loadThumbnail(context, pack.id)?.asImageBitmap()
    }

    Card(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(
            width = if (isLive) 1.5.dp else 1.dp,
            color = if (isLive) AuraCyan else MaterialTheme.colorScheme.outline,
        ),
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
                        .clip(RoundedCornerShape(18.dp)),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(CARD_ASPECT)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
            }

            // Like count badge only (dislike counts are intentionally hidden from users).
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = if (isLikedByUser) ThumbUpFilledIcon else ThumbUpOutlineIcon,
                        contentDescription = "Likes",
                        tint = if (isLikedByUser) AuraCyan else OnScrim,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = likeCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isLikedByUser) AuraCyan else OnScrim,
                    )
                }
            }

            StatusBadgesRow(
                isLive = isLive,
                isTuned = isTuned,
                show3dFallback = true,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, CardScrimBottom)
                        )
                    )
                    .padding(start = 12.dp, end = 12.dp, top = 28.dp, bottom = 10.dp),
            ) {
                Text(
                    text = pack.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = OnScrim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (pack.width > 0 && pack.height > 0) {
                    Text(
                        text = "${pack.width}×${pack.height} · 3D",
                        style = MaterialTheme.typography.labelSmall,
                        color = OnScrim.copy(alpha = 0.80f),
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusBadgesRow(
    isLive: Boolean,
    isTuned: Boolean,
    show3dFallback: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (isLive) {
            BadgePill(text = "LIVE", bgColor = AuraCyan, textColor = Color(0xFF031226))
        }
        if (isTuned) {
            BadgePill(text = "TUNED", bgColor = AuraMagenta, textColor = Color.White)
        }
        if (!isLive && !isTuned && show3dFallback) {
            BadgePill(
                text = "3D",
                bgColor = Color(0x9904081D),
                textColor = OnScrim,
            )
        }
    }
}

@Composable
private fun BadgePill(
    text: String,
    bgColor: Color,
    textColor: Color,
) {
    Surface(
        shape = CircleShape,
        color = bgColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = textColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

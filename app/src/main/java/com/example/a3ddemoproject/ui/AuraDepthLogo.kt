package com.example.a3ddemoproject.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.a3ddemoproject.R
import com.example.a3ddemoproject.ui.theme.AuraCyan
import com.example.a3ddemoproject.ui.theme.AuraIndigo
import com.example.a3ddemoproject.ui.theme.AuraViolet

/**
 * Displays the Auradepth prism icon inside a rounded glow frame.
 */
@Composable
fun AuraDepthLogoBadge(
    modifier: Modifier = Modifier,
    size: Dp = 76.dp,
    cornerRadius: Dp = 20.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(cornerRadius))
            .border(
                width = 1.5.dp,
                brush = Brush.linearGradient(
                    colors = listOf(AuraCyan, AuraIndigo, AuraViolet)
                ),
                shape = RoundedCornerShape(cornerRadius),
            ),
    ) {
        Image(
            painter = painterResource(id = R.drawable.appicon_img),
            contentDescription = "Auradepth logo",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

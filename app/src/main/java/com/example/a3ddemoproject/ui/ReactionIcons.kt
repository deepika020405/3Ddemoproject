package com.example.a3ddemoproject.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

val ThumbUpFilledIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ThumbUpFilled",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(1f, 21f)
            horizontalLineToRelative(4f)
            verticalLineTo(9f)
            horizontalLineTo(1f)
            verticalLineTo(21f)
            close()
            moveTo(23f, 10f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            horizontalLineToRelative(-6.31f)
            lineToRelative(0.95f, -4.57f)
            lineToRelative(0.03f, -0.32f)
            curveToRelative(0f, -0.41f, -0.17f, -0.79f, -0.44f, -1.06f)
            lineTo(14.17f, 1f)
            lineTo(7.59f, 7.59f)
            curveTo(7.22f, 7.95f, 7f, 8.45f, 7f, 9f)
            verticalLineToRelative(10f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(9f)
            curveToRelative(0.83f, 0f, 1.54f, -0.5f, 1.84f, -1.22f)
            lineToRelative(3.02f, -7.05f)
            curveToRelative(0.09f, -0.23f, 0.14f, -0.47f, 0.14f, -0.73f)
            verticalLineTo(10f)
            close()
        }
    }.build()
}

val ThumbUpOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ThumbUpOutline",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(9f, 21f)
            horizontalLineToRelative(9f)
            curveToRelative(0.83f, 0f, 1.54f, -0.5f, 1.84f, -1.22f)
            lineToRelative(3.02f, -7.05f)
            curveToRelative(0.09f, -0.23f, 0.14f, -0.47f, 0.14f, -0.73f)
            verticalLineToRelative(-2f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            horizontalLineToRelative(-6.31f)
            lineToRelative(0.95f, -4.57f)
            lineToRelative(0.03f, -0.32f)
            curveToRelative(0f, -0.41f, -0.17f, -0.79f, -0.44f, -1.06f)
            lineTo(14.17f, 1f)
            lineTo(7.58f, 7.59f)
            curveTo(7.22f, 7.95f, 7f, 8.45f, 7f, 9f)
            verticalLineToRelative(10f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            close()
            moveTo(9f, 9f)
            lineToRelative(4.34f, -4.34f)
            lineTo(12f, 10f)
            horizontalLineToRelative(9f)
            verticalLineToRelative(2f)
            lineToRelative(-3f, 7f)
            horizontalLineTo(9f)
            verticalLineTo(9f)
            close()
            moveTo(1f, 9f)
            horizontalLineToRelative(4f)
            verticalLineToRelative(12f)
            horizontalLineTo(1f)
            close()
        }
    }.build()
}

val ThumbDownFilledIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ThumbDownFilled",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(15f, 3f)
            horizontalLineTo(6f)
            curveToRelative(-0.83f, 0f, -1.54f, 0.5f, -1.84f, 1.22f)
            lineTo(1.14f, 11.27f)
            curveTo(1.05f, 11.5f, 1f, 11.74f, 1f, 12f)
            verticalLineToRelative(2f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(6.31f)
            lineToRelative(-0.95f, 4.57f)
            lineToRelative(-0.03f, 0.32f)
            curveToRelative(0f, 0.41f, 0.17f, 0.79f, 0.44f, 1.06f)
            lineTo(9.83f, 23f)
            lineToRelative(6.59f, -6.59f)
            curveToRelative(0.36f, -0.36f, 0.58f, -0.86f, 0.58f, -1.41f)
            verticalLineTo(5f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            close()
            moveTo(19f, 3f)
            verticalLineToRelative(12f)
            horizontalLineToRelative(4f)
            verticalLineTo(3f)
            horizontalLineToRelative(-4f)
            close()
        }
    }.build()
}

val ThumbDownOutlineIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ThumbDownOutline",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(15f, 3f)
            horizontalLineTo(6f)
            curveToRelative(-0.83f, 0f, -1.54f, 0.5f, -1.84f, 1.22f)
            lineTo(1.14f, 11.27f)
            curveTo(1.05f, 11.5f, 1f, 11.74f, 1f, 12f)
            verticalLineToRelative(2f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(6.31f)
            lineToRelative(-0.95f, 4.57f)
            lineToRelative(-0.03f, 0.32f)
            curveToRelative(0f, 0.41f, 0.17f, 0.79f, 0.44f, 1.06f)
            lineTo(9.83f, 23f)
            lineToRelative(6.59f, -6.59f)
            curveToRelative(0.36f, -0.36f, 0.58f, -0.86f, 0.58f, -1.41f)
            verticalLineTo(5f)
            curveToRelative(0f, -1.1f, -0.9f, -2f, -2f, -2f)
            close()
            moveTo(15f, 15f)
            lineToRelative(-4.34f, 4.34f)
            lineTo(12f, 14f)
            horizontalLineTo(3f)
            verticalLineToRelative(-2f)
            lineToRelative(3f, -7f)
            horizontalLineToRelative(9f)
            verticalLineToRelative(10f)
            close()
            moveTo(19f, 3f)
            verticalLineToRelative(12f)
            horizontalLineToRelative(4f)
            verticalLineTo(3f)
            horizontalLineToRelative(-4f)
            close()
        }
    }.build()
}

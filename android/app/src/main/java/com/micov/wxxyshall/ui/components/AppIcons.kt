package com.micov.wxxyshall.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Custom lightweight Material 24dp vectors so the app does not need `material-icons-extended`.
 */
object AppIcons {
    val CreditCardOutlined: ImageVector by lazy {
        ImageVector.Builder(
                name = "CreditCardOutlined",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(
                    fill = SolidColor(Color.Black),
                    pathFillType = PathFillType.EvenOdd,
                ) {
                    // Outer rounded card body (2,4)-(22,20), radius 2
                    moveTo(20f, 4f)
                    horizontalLineTo(4f)
                    curveTo(2.89f, 4f, 2f, 4.89f, 2f, 6f)
                    verticalLineTo(18f)
                    curveTo(2f, 19.11f, 2.89f, 20f, 4f, 20f)
                    horizontalLineTo(20f)
                    curveTo(21.11f, 20f, 22f, 19.11f, 22f, 18f)
                    verticalLineTo(6f)
                    curveTo(22f, 4.89f, 21.11f, 4f, 20f, 4f)
                    close()

                    // Upper interior slot above magnetic stripe
                    moveTo(4f, 6f)
                    horizontalLineTo(20f)
                    verticalLineTo(8f)
                    horizontalLineTo(4f)
                    close()

                    // Lower interior slot below magnetic stripe
                    moveTo(4f, 12f)
                    horizontalLineTo(20f)
                    verticalLineTo(18f)
                    horizontalLineTo(4f)
                    close()
                }
            }
            .build()
    }

    val CreditCardFilled: ImageVector by lazy {
        ImageVector.Builder(
                name = "CreditCardFilled",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(
                    fill = SolidColor(Color.Black),
                    pathFillType = PathFillType.EvenOdd,
                ) {
                    // Solid rounded card body (2,4)-(22,20), radius 2
                    moveTo(20f, 4f)
                    horizontalLineTo(4f)
                    curveTo(2.89f, 4f, 2f, 4.89f, 2f, 6f)
                    verticalLineTo(18f)
                    curveTo(2f, 19.11f, 2.89f, 20f, 4f, 20f)
                    horizontalLineTo(20f)
                    curveTo(21.11f, 20f, 22f, 19.11f, 22f, 18f)
                    verticalLineTo(6f)
                    curveTo(22f, 4.89f, 21.11f, 4f, 20f, 4f)
                    close()

                    // Cutout magnetic stripe
                    moveTo(4f, 8.5f)
                    horizontalLineTo(20f)
                    verticalLineTo(11f)
                    horizontalLineTo(4f)
                    close()

                    // Cutout detail chip line
                    moveTo(6f, 14.5f)
                    horizontalLineTo(11.5f)
                    verticalLineTo(16.2f)
                    horizontalLineTo(6f)
                    close()
                }
            }
            .build()
    }

    val PaletteOutlined: ImageVector by lazy {
        ImageVector.Builder(
                name = "PaletteOutlined",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(
                    fill = SolidColor(Color.Black),
                    pathFillType = PathFillType.EvenOdd,
                ) {
                    // Palette circle outline + artist thumb cutout + 3 paint dots
                    moveTo(12f, 3f)
                    curveTo(7.03f, 3f, 3f, 7.03f, 3f, 12f)
                    curveTo(3f, 16.97f, 7.03f, 21f, 12f, 21f)
                    curveTo(12.83f, 21f, 13.5f, 20.33f, 13.5f, 19.5f)
                    curveTo(13.5f, 19.11f, 13.35f, 18.76f, 13.11f, 18.49f)
                    curveTo(12.88f, 18.23f, 12.73f, 17.88f, 12.73f, 17.5f)
                    curveTo(12.73f, 16.67f, 13.4f, 16f, 14.23f, 16f)
                    horizontalLineTo(16f)
                    curveTo(18.76f, 16f, 21f, 13.76f, 21f, 11f)
                    curveTo(21f, 6.58f, 16.97f, 3f, 12f, 3f)
                    close()

                    moveTo(6.5f, 11.5f)
                    curveTo(5.67f, 11.5f, 5f, 10.83f, 5f, 10f)
                    curveTo(5f, 9.17f, 5.67f, 8.5f, 6.5f, 8.5f)
                    curveTo(7.33f, 8.5f, 8f, 9.17f, 8f, 10f)
                    curveTo(8f, 10.83f, 7.33f, 11.5f, 6.5f, 11.5f)
                    close()

                    moveTo(9.5f, 7.5f)
                    curveTo(8.67f, 7.5f, 8f, 6.83f, 8f, 6f)
                    curveTo(8f, 5.17f, 8.67f, 4.5f, 9.5f, 4.5f)
                    curveTo(10.33f, 4.5f, 11f, 5.17f, 11f, 6f)
                    curveTo(11f, 6.83f, 10.33f, 7.5f, 9.5f, 7.5f)
                    close()

                    moveTo(14.5f, 7.5f)
                    curveTo(13.67f, 7.5f, 13f, 6.83f, 13f, 6f)
                    curveTo(13f, 5.17f, 13.67f, 4.5f, 14.5f, 4.5f)
                    curveTo(15.33f, 4.5f, 16f, 5.17f, 16f, 6f)
                    curveTo(16f, 6.83f, 15.33f, 7.5f, 14.5f, 7.5f)
                    close()

                    moveTo(17.5f, 11.5f)
                    curveTo(16.67f, 11.5f, 16f, 10.83f, 16f, 10f)
                    curveTo(16f, 9.17f, 16.67f, 8.5f, 17.5f, 8.5f)
                    curveTo(18.33f, 8.5f, 19f, 9.17f, 19f, 10f)
                    curveTo(19f, 10.83f, 18.33f, 11.5f, 17.5f, 11.5f)
                    close()
                }
            }
            .build()
    }

    val AnalyticsOutlined: ImageVector by lazy {
        ImageVector.Builder(
                name = "AnalyticsOutlined",
                defaultWidth = 24.dp,
                defaultHeight = 24.dp,
                viewportWidth = 24f,
                viewportHeight = 24f,
            )
            .apply {
                path(
                    fill = SolidColor(Color.Black),
                    pathFillType = PathFillType.EvenOdd,
                ) {
                    moveTo(19f, 3f)
                    horizontalLineTo(5f)
                    curveTo(3.9f, 3f, 3f, 3.9f, 3f, 5f)
                    verticalLineTo(19f)
                    curveTo(3f, 20.1f, 3.9f, 21f, 5f, 21f)
                    horizontalLineTo(19f)
                    curveTo(20.1f, 21f, 21f, 20.1f, 21f, 19f)
                    verticalLineTo(5f)
                    curveTo(21f, 3.9f, 20.1f, 3f, 19f, 3f)
                    close()

                    moveTo(5f, 5f)
                    horizontalLineTo(19f)
                    verticalLineTo(19f)
                    horizontalLineTo(5f)
                    close()

                    moveTo(7f, 12f)
                    horizontalLineTo(9f)
                    verticalLineTo(17f)
                    horizontalLineTo(7f)
                    close()

                    moveTo(11f, 7f)
                    horizontalLineTo(13f)
                    verticalLineTo(17f)
                    horizontalLineTo(11f)
                    close()

                    moveTo(15f, 10f)
                    horizontalLineTo(17f)
                    verticalLineTo(17f)
                    horizontalLineTo(15f)
                    close()
                }
            }
            .build()
    }
}

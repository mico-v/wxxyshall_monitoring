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
}

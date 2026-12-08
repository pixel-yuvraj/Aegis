package com.aegis.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object AegisIcons {
    val Lock: ImageVector = ImageVector.Builder(
        name = "Lock",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(19f, 11f)
        horizontalLineTo(5f)
        arcTo(2f, 2f, 0f, false, false, 3f, 13f)
        verticalLineTo(20f)
        arcTo(2f, 2f, 0f, false, false, 5f, 22f)
        horizontalLineTo(19f)
        arcTo(2f, 2f, 0f, false, false, 21f, 20f)
        verticalLineTo(13f)
        arcTo(2f, 2f, 0f, false, false, 19f, 11f)
        close()
        moveTo(7f, 11f)
        verticalLineTo(7f)
        arcTo(5f, 5f, 0f, false, true, 17f, 7f)
        verticalLineTo(11f)
    }.build()

    val Refresh: ImageVector = ImageVector.Builder(
        name = "Refresh",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(21f, 2f)
        verticalLineTo(8f)
        horizontalLineTo(15f)
        moveTo(3f, 12f)
        arcTo(9f, 9f, 0f, false, true, 20.49f, 8.15f)
        moveTo(3f, 22f)
        verticalLineTo(16f)
        horizontalLineTo(9f)
        moveTo(21f, 12f)
        arcTo(9f, 9f, 0f, false, true, 3.51f, 15.85f)
    }.build()

    val Copy: ImageVector = ImageVector.Builder(
        name = "Copy",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(9f, 9f)
        horizontalLineTo(19f)
        arcTo(2f, 2f, 0f, false, true, 21f, 11f)
        verticalLineTo(19f)
        arcTo(2f, 2f, 0f, false, true, 19f, 21f)
        horizontalLineTo(9f)
        arcTo(2f, 2f, 0f, false, true, 7f, 19f)
        verticalLineTo(11f)
        arcTo(2f, 2f, 0f, false, true, 9f, 9f)
        close()
        moveTo(5f, 15f)
        horizontalLineTo(4f)
        arcTo(2f, 2f, 0f, false, true, 2f, 13f)
        verticalLineTo(5f)
        arcTo(2f, 2f, 0f, false, true, 4f, 3f)
        horizontalLineTo(12f)
        arcTo(2f, 2f, 0f, false, true, 14f, 5f)
        verticalLineTo(6f)
    }.build()

    val Camera: ImageVector = ImageVector.Builder(
        name = "Camera",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(23f, 19f)
        arcTo(2f, 2f, 0f, false, true, 21f, 21f)
        horizontalLineTo(3f)
        arcTo(2f, 2f, 0f, false, true, 1f, 19f)
        verticalLineTo(8f)
        arcTo(2f, 2f, 0f, false, true, 3f, 6f)
        horizontalLineTo(7f)
        lineTo(9f, 4f)
        horizontalLineTo(15f)
        lineTo(17f, 6f)
        horizontalLineTo(21f)
        arcTo(2f, 2f, 0f, false, true, 23f, 8f)
        close()
        moveTo(12f, 13f)
        arcTo(3f, 3f, 0f, true, false, 12f, 7f)
        arcTo(3f, 3f, 0f, true, false, 12f, 13f)
        close()
    }.build()

    val Add: ImageVector = ImageVector.Builder(
        name = "Add",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(12f, 5f)
        verticalLineTo(19f)
        moveTo(5f, 12f)
        horizontalLineTo(19f)
    }.build()

    val Shield: ImageVector = ImageVector.Builder(
        name = "Shield",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(12f, 22f)
        reflectiveCurveTo(20f, 18f, 20f, 12f)
        verticalLineTo(5f)
        lineTo(12f, 2f)
        lineTo(4f, 5f)
        verticalLineTo(12f)
        reflectiveCurveTo(4f, 18f, 12f, 22f)
        close()
    }.build()

    val Person: ImageVector = ImageVector.Builder(
        name = "Person",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(20f, 21f)
        verticalLineTo(19f)
        arcTo(4f, 4f, 0f, false, false, 16f, 15f)
        horizontalLineTo(8f)
        arcTo(4f, 4f, 0f, false, false, 4f, 19f)
        verticalLineTo(21f)
        moveTo(12f, 11f)
        arcTo(4f, 4f, 0f, true, false, 12f, 3f)
        arcTo(4f, 4f, 0f, true, false, 12f, 11f)
        close()
    }.build()

    val Back: ImageVector = ImageVector.Builder(
        name = "Back",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(19f, 12f)
        horizontalLineTo(5f)
        moveTo(12f, 19f)
        lineTo(5f, 12f)
        lineTo(12f, 5f)
    }.build()

    val Settings: ImageVector = ImageVector.Builder(
        name = "Settings",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(19.14f, 12.94f)
        lineTo(20.75f, 11.7f)
        arcTo(1f, 1f, 0f, false, false, 21f, 10.3f)
        lineTo(19.5f, 7.7f)
        arcTo(1f, 1f, 0f, false, false, 18.27f, 7.21f)
        lineTo(16.31f, 8.01f)
        arcTo(7.1f, 7.1f, 0f, false, false, 15f, 7.07f)
        lineTo(14.71f, 5.05f)
        arcTo(1f, 1f, 0f, false, false, 13.78f, 4.2f)
        horizontalLineTo(10.22f)
        arcTo(1f, 1f, 0f, false, false, 9.29f, 5.05f)
        lineTo(9f, 7.07f)
        arcTo(7.1f, 7.1f, 0f, false, false, 7.69f, 8.01f)
        lineTo(5.73f, 7.21f)
        arcTo(1f, 1f, 0f, false, false, 4.5f, 7.7f)
        lineTo(3f, 10.3f)
        arcTo(1f, 1f, 0f, false, false, 3.25f, 11.7f)
        lineTo(4.86f, 12.94f)
        arcTo(7.34f, 7.34f, 0f, false, false, 4.86f, 15.06f)
        lineTo(3.25f, 16.3f)
        arcTo(1f, 1f, 0f, false, false, 3f, 17.7f)
        lineTo(4.5f, 20.3f)
        arcTo(1f, 1f, 0f, false, false, 5.73f, 20.79f)
        lineTo(7.69f, 19.99f)
        arcTo(7.1f, 7.1f, 0f, false, false, 9f, 20.93f)
        lineTo(9.29f, 22.95f)
        arcTo(1f, 1f, 0f, false, false, 10.22f, 23.8f)
        horizontalLineTo(13.78f)
        arcTo(1f, 1f, 0f, false, false, 14.71f, 22.95f)
        lineTo(15f, 20.93f)
        arcTo(7.1f, 7.1f, 0f, false, false, 16.31f, 19.99f)
        lineTo(18.27f, 20.79f)
        arcTo(1f, 1f, 0f, false, false, 19.5f, 20.3f)
        lineTo(21f, 17.7f)
        arcTo(1f, 1f, 0f, false, false, 20.75f, 16.3f)
        lineTo(19.14f, 12.94f)
        close()
        moveTo(12f, 15.5f)
        arcTo(3.5f, 3.5f, 0f, true, true, 12f, 8.5f)
        arcTo(3.5f, 3.5f, 0f, true, true, 12f, 15.5f)
        close()
    }.build()

    val ChevronLeft: ImageVector = ImageVector.Builder(
        name = "ChevronLeft",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(15f, 18f)
        lineTo(9f, 12f)
        lineTo(15f, 6f)
    }.build()

    val Eye: ImageVector = ImageVector.Builder(
        name = "Eye",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(1f, 12f)
        reflectiveCurveTo(5f, 5f, 12f, 5f)
        reflectiveCurveTo(23f, 12f, 23f, 12f)
        reflectiveCurveTo(19f, 19f, 12f, 19f)
        reflectiveCurveTo(1f, 12f, 1f, 12f)
        close()
        moveTo(12f, 15f)
        arcTo(3f, 3f, 0f, true, false, 12f, 9f)
        arcTo(3f, 3f, 0f, true, false, 12f, 15f)
        close()
    }.build()

    val EyeOff: ImageVector = ImageVector.Builder(
        name = "EyeOff",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(17.94f, 17.94f)
        arcTo(10.07f, 10.07f, 0f, false, true, 12f, 19f)
        reflectiveCurveTo(1f, 12f, 1f, 12f)
        arcTo(18.45f, 18.45f, 0f, false, true, 5.06f, 7.06f)
        moveTo(9.9f, 4.24f)
        arcTo(9.12f, 9.12f, 0f, false, true, 12f, 5f)
        reflectiveCurveTo(23f, 12f, 23f, 12f)
        arcTo(18.6f, 18.6f, 0f, false, true, 19.35f, 16.35f)
        moveTo(1f, 1f)
        lineTo(23f, 23f)
    }.build()

    val PersonAdd: ImageVector = ImageVector.Builder(
        name = "PersonAdd",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(16f, 21f)
        verticalLineTo(19f)
        arcTo(4f, 4f, 0f, false, false, 12f, 15f)
        horizontalLineTo(5f)
        arcTo(4f, 4f, 0f, false, false, 1f, 19f)
        verticalLineTo(21f)
        moveTo(8.5f, 11f)
        arcTo(4f, 4f, 0f, true, false, 8.5f, 3f)
        arcTo(4f, 4f, 0f, true, false, 8.5f, 11f)
        close()
        moveTo(20f, 8f)
        verticalLineTo(14f)
        moveTo(17f, 11f)
        horizontalLineTo(23f)
    }.build()

    val ShieldLock: ImageVector = ImageVector.Builder(
        name = "ShieldLock",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(12f, 22f)
        reflectiveCurveTo(20f, 18f, 20f, 12f)
        verticalLineTo(5f)
        lineTo(12f, 2f)
        lineTo(4f, 5f)
        verticalLineTo(12f)
        reflectiveCurveTo(4f, 18f, 12f, 22f)
        close()
        moveTo(9f, 12f)
        horizontalLineTo(15f)
        verticalLineTo(16f)
        horizontalLineTo(9f)
        close()
        moveTo(10f, 12f)
        verticalLineTo(10f)
        arcTo(2f, 2f, 0f, false, true, 14f, 10f)
        verticalLineTo(12f)
    }.build()

    val Warning: ImageVector = ImageVector.Builder(
        name = "Warning",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(10.29f, 3.86f)
        lineTo(1.82f, 18f)
        arcTo(2f, 2f, 0f, false, false, 3.54f, 21f)
        horizontalLineTo(20.46f)
        arcTo(2f, 2f, 0f, false, false, 22.18f, 18f)
        lineTo(13.71f, 3.86f)
        arcTo(2f, 2f, 0f, false, false, 10.29f, 3.86f)
        close()
        moveTo(12f, 9f)
        verticalLineTo(13f)
        moveTo(12f, 17f)
        horizontalLineTo(12.01f)
    }.build()
}

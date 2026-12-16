package com.aegis.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

object AegisIcons {
    val Translate: ImageVector = ImageVector.Builder(
        name = "Translate",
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
        moveTo(5f, 8f)
        lineTo(11f, 8f)
        moveTo(8f, 5f)
        lineTo(8f, 11f)
        moveTo(14f, 15f)
        lineTo(17f, 12f)
        lineTo(20f, 15f)
        moveTo(17f, 12f)
        lineTo(17f, 20f)
    }.build()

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

    val Key: ImageVector = ImageVector.Builder(
        name = "Key",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.5f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(21f, 2f)
        lineTo(14.5f, 8.5f)
        moveTo(21f, 2f)
        lineTo(21f, 6f)
        lineTo(19f, 6f)
        lineTo(19f, 8f)
        lineTo(17f, 8f)
        lineTo(17f, 10f)
        lineTo(14.5f, 8.5f)
        moveTo(14.5f, 8.5f)
        arcTo(5.5f, 5.5f, 0f, true, false, 3f, 14.5f)
        arcTo(5.5f, 5.5f, 0f, false, false, 14.5f, 8.5f)
        close()
        moveTo(7.5f, 10.5f)
        arcTo(1.5f, 1.5f, 0f, true, true, 7.5f, 13.5f)
        arcTo(1.5f, 1.5f, 0f, true, true, 7.5f, 10.5f)
        close()
    }.build()

    val Edit: ImageVector = ImageVector.Builder(
        name = "Edit",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.5f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(17f, 3f)
        lineTo(21f, 7f)
        lineTo(7.5f, 20.5f)
        lineTo(2f, 22f)
        lineTo(3.5f, 16.5f)
        lineTo(17f, 3f)
        close()
        moveTo(14f, 6f)
        lineTo(18f, 10f)
    }.build()

    val ArrowUpward: ImageVector = ImageVector.Builder(
        name = "ArrowUpward",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.5f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(12f, 19f)
        lineTo(12f, 5f)
        moveTo(5f, 12f)
        lineTo(12f, 5f)
        lineTo(19f, 12f)
    }.build()

    val Refresh: ImageVector = ImageVector.Builder(
        name = "Refresh",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = SolidColor(Color.Black),
    ) {
        moveTo(17.65f, 6.35f)
        curveTo(16.2f, 4.9f, 14.21f, 4f, 12f, 4f)
        curveTo(7.58f, 4f, 4f, 7.58f, 4f, 12f)
        curveTo(4f, 16.42f, 7.58f, 20f, 12f, 20f)
        curveTo(15.73f, 20f, 18.84f, 17.45f, 19.73f, 14f)
        horizontalLineTo(17.65f)
        curveTo(16.83f, 16.33f, 14.61f, 18f, 12f, 18f)
        curveTo(8.69f, 18f, 6f, 15.31f, 6f, 12f)
        curveTo(6f, 8.69f, 8.69f, 6f, 12f, 6f)
        curveTo(13.66f, 6f, 15.14f, 6.69f, 16.22f, 7.78f)
        lineTo(13f, 11f)
        horizontalLineTo(21f)
        verticalLineTo(3f)
        lineTo(17.65f, 6.35f)
        close()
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

    val Vault: ImageVector = ImageVector.Builder(
        name = "Vault",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.75f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(5f, 4f)
        horizontalLineTo(19f)
        arcTo(2f, 2f, 0f, false, true, 21f, 6f)
        verticalLineTo(18f)
        arcTo(2f, 2f, 0f, false, true, 19f, 20f)
        horizontalLineTo(5f)
        arcTo(2f, 2f, 0f, false, true, 3f, 18f)
        verticalLineTo(6f)
        arcTo(2f, 2f, 0f, false, true, 5f, 4f)
        close()
        moveTo(12f, 8.5f)
        arcTo(3.5f, 3.5f, 0f, true, true, 12f, 15.5f)
        arcTo(3.5f, 3.5f, 0f, true, true, 12f, 8.5f)
        close()
        moveTo(12f, 6.5f)
        lineTo(12f, 8.5f)
        moveTo(12f, 15.5f)
        lineTo(12f, 17.5f)
        moveTo(6.5f, 12f)
        lineTo(8.5f, 12f)
        moveTo(15.5f, 12f)
        lineTo(17.5f, 12f)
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
        strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(12f, 2f)
        lineTo(4f, 5f)
        verticalLineTo(11f)
        curveTo(4f, 16.55f, 7.4f, 20.74f, 12f, 22f)
        curveTo(16.6f, 20.74f, 20f, 16.55f, 20f, 11f)
        verticalLineTo(5f)
        lineTo(12f, 2f)
        close()
    }.build()

    val ShieldCheck: ImageVector = ImageVector.Builder(
        name = "ShieldCheck",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(12f, 2f)
        lineTo(4f, 5f)
        verticalLineTo(11f)
        curveTo(4f, 16.55f, 7.4f, 20.74f, 12f, 22f)
        curveTo(16.6f, 20.74f, 20f, 16.55f, 20f, 11f)
        verticalLineTo(5f)
        lineTo(12f, 2f)
        close()
        moveTo(10f, 15.5f)
        lineTo(6f, 11.5f)
        lineTo(7.41f, 10.09f)
        lineTo(10f, 12.67f)
        lineTo(16.59f, 6.09f)
        lineTo(18f, 7.5f)
        lineTo(10f, 15.5f)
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
        strokeLineWidth = 1.5f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(12f, 15f)
        arcTo(3f, 3f, 0f, true, false, 12f, 9f)
        arcTo(3f, 3f, 0f, false, false, 12f, 15f)
        close()
        moveTo(19.43f, 12.98f)
        curveTo(19.47f, 12.66f, 19.5f, 12.34f, 19.5f, 12f)
        curveTo(19.5f, 11.66f, 19.47f, 11.34f, 19.43f, 11.02f)
        lineTo(21.54f, 9.37f)
        curveTo(21.73f, 9.22f, 21.78f, 8.95f, 21.66f, 8.73f)
        lineTo(19.66f, 5.27f)
        curveTo(19.54f, 5.05f, 19.27f, 4.96f, 19.05f, 5.05f)
        lineTo(16.56f, 6.05f)
        curveTo(16.04f, 5.66f, 15.48f, 5.32f, 14.87f, 5.07f)
        lineTo(14.49f, 2.42f)
        curveTo(14.46f, 2.18f, 14.25f, 2f, 14f, 2f)
        horizontalLineTo(10f)
        curveTo(9.75f, 2f, 9.54f, 2.18f, 9.51f, 2.42f)
        lineTo(9.13f, 5.07f)
        curveTo(8.52f, 5.32f, 7.96f, 5.66f, 7.44f, 6.05f)
        lineTo(4.95f, 5.05f)
        curveTo(4.73f, 4.96f, 4.46f, 5.05f, 4.34f, 5.27f)
        lineTo(2.34f, 8.73f)
        curveTo(2.21f, 8.95f, 2.27f, 9.22f, 2.46f, 9.37f)
        lineTo(4.57f, 11.02f)
        curveTo(4.53f, 11.34f, 4.5f, 11.67f, 4.5f, 12f)
        curveTo(4.5f, 12.33f, 4.53f, 12.66f, 4.57f, 12.98f)
        lineTo(2.46f, 14.63f)
        curveTo(2.27f, 14.78f, 2.21f, 15.05f, 2.34f, 15.27f)
        lineTo(4.34f, 18.73f)
        curveTo(4.46f, 18.95f, 4.73f, 19.03f, 4.95f, 18.95f)
        lineTo(7.44f, 17.95f)
        curveTo(7.96f, 18.34f, 8.52f, 18.68f, 9.13f, 18.93f)
        lineTo(9.51f, 21.58f)
        curveTo(9.54f, 21.82f, 9.75f, 22f, 10f, 22f)
        horizontalLineTo(14f)
        curveTo(14.25f, 22f, 14.46f, 21.82f, 14.49f, 21.58f)
        lineTo(14.87f, 18.93f)
        curveTo(15.48f, 18.68f, 16.04f, 18.34f, 16.56f, 17.95f)
        lineTo(19.05f, 18.95f)
        curveTo(19.27f, 19.03f, 19.54f, 18.95f, 19.66f, 18.73f)
        lineTo(21.66f, 15.27f)
        curveTo(21.78f, 15.05f, 21.73f, 14.78f, 21.54f, 14.63f)
        lineTo(19.43f, 12.98f)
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

    val Search: ImageVector = ImageVector.Builder(
        name = "Search",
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
        moveTo(11f, 19f)
        arcTo(8f, 8f, 0f, true, false, 11f, 3f)
        arcTo(8f, 8f, 0f, false, false, 11f, 19f)
        close()
        moveTo(21f, 21f)
        lineTo(16.65f, 16.65f)
    }.build()

    val VerifiedUser: ImageVector = ImageVector.Builder(
        name = "VerifiedUser",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.5f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(12f, 1f)
        lineTo(3f, 5f)
        verticalLineTo(11f)
        reflectiveCurveTo(3f, 18f, 12f, 22f)
        reflectiveCurveTo(21f, 18f, 21f, 11f)
        verticalLineTo(5f)
        lineTo(12f, 1f)
        close()
        moveTo(10f, 15.5f)
        lineTo(6f, 11.5f)
        lineTo(7.41f, 10.09f)
        lineTo(10f, 12.67f)
        lineTo(16.59f, 6.09f)
        lineTo(18f, 7.5f)
        lineTo(10f, 15.5f)
        close()
    }.build()

    val ChevronRight: ImageVector = ImageVector.Builder(
        name = "ChevronRight",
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
        moveTo(9f, 18f)
        lineTo(15f, 12f)
        lineTo(9f, 6f)
    }.build()

    val QrCodeScanner: ImageVector = ImageVector.Builder(
        name = "QrCodeScanner",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round
    ) {
        moveTo(4f, 8f)
        verticalLineTo(5f)
        arcTo(1f, 1f, 0f, false, true, 5f, 4f)
        horizontalLineTo(8f)

        moveTo(16f, 4f)
        horizontalLineTo(19f)
        arcTo(1f, 1f, 0f, false, true, 20f, 5f)
        verticalLineTo(8f)

        moveTo(4f, 16f)
        verticalLineTo(19f)
        arcTo(1f, 1f, 0f, false, false, 5f, 20f)
        horizontalLineTo(8f)

        moveTo(16f, 20f)
        horizontalLineTo(19f)
        arcTo(1f, 1f, 0f, false, false, 20f, 19f)
        verticalLineTo(16f)

        moveTo(2f, 12f)
        horizontalLineTo(22f)
    }.build()

    val Check: ImageVector = ImageVector.Builder(
        name = "Check",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = SolidColor(Color.Black),
    ) {
        moveTo(9f, 16.17f)
        lineTo(4.83f, 12f)
        lineTo(3.41f, 13.41f)
        lineTo(9f, 19f)
        lineTo(21f, 7f)
        lineTo(19.59f, 5.59f)
        close()
    }.build()

    val PersonRemove: ImageVector = ImageVector.Builder(
        name = "PersonRemove",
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
        moveTo(17f, 11f)
        horizontalLineTo(23f)
    }.build()

    val Minimize: ImageVector = ImageVector.Builder(
        name = "Minimize",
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
        moveTo(4f, 14f)
        horizontalLineTo(10f)
        verticalLineTo(20f)
        moveTo(20f, 10f)
        horizontalLineTo(14f)
        verticalLineTo(4f)
    }.build()

    val Globe: ImageVector = ImageVector.Builder(
        name = "Globe",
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
        arcTo(10f, 10f, 0f, true, false, 12f, 2f)
        arcTo(10f, 10f, 0f, true, false, 12f, 22f)
        close()
        moveTo(2f, 12f)
        horizontalLineTo(22f)
        moveTo(12f, 2f)
        arcTo(15.3f, 15.3f, 0f, false, true, 16.5f, 12f)
        arcTo(15.3f, 15.3f, 0f, false, true, 12f, 22f)
        arcTo(15.3f, 15.3f, 0f, false, true, 7.5f, 12f)
        arcTo(15.3f, 15.3f, 0f, false, true, 12f, 2f)
        close()
    }.build()

    val Close: ImageVector = ImageVector.Builder(
        name = "Close",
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
        moveTo(18f, 6f)
        lineTo(6f, 18f)
        moveTo(6f, 6f)
        lineTo(18f, 18f)
    }.build()

    val StarFilled: ImageVector = ImageVector.Builder(
        name = "StarFilled",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).path(
        fill = SolidColor(Color(0xFFFFB300)),
        stroke = SolidColor(Color(0xFFFFB300)),
        strokeLineWidth = 1f
    ) {
        moveTo(12f, 2f)
        lineTo(15.09f, 8.26f)
        lineTo(22f, 9.27f)
        lineTo(17f, 14.14f)
        lineTo(18.18f, 21.02f)
        lineTo(12f, 17.77f)
        lineTo(5.82f, 21.02f)
        lineTo(7f, 14.14f)
        lineTo(2f, 9.27f)
        lineTo(8.91f, 8.26f)
        close()
    }.build()

    val StarOutline: ImageVector = ImageVector.Builder(
        name = "StarOutline",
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
        moveTo(12f, 2f)
        lineTo(15.09f, 8.26f)
        lineTo(22f, 9.27f)
        lineTo(17f, 14.14f)
        lineTo(18.18f, 21.02f)
        lineTo(12f, 17.77f)
        lineTo(5.82f, 21.02f)
        lineTo(7f, 14.14f)
        lineTo(2f, 9.27f)
        lineTo(8.91f, 8.26f)
        close()
    }.build()
}

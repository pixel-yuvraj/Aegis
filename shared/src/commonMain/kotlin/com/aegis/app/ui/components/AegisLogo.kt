package com.aegis.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.aegis.app.ui.theme.AegisTheme

/**
 * The Aegis mark: a sealed envelope closed with a glossy dot of wax.
 *
 * Drawn rather than shipped as a static vector so the wax keeps a real radial highlight
 * that tracks the seal colour, and so the line weight stays optically even at every size.
 * All geometry is expressed in a 100x100 space and scaled, so the mark is resolution
 * independent and renders identically on both platforms.
 */
@Composable
fun AegisLogo(
    modifier: Modifier = Modifier.size(96.dp),
    lineColor: Color = MaterialTheme.colorScheme.onSurface,
    sealColor: Color = AegisTheme.colors.seal,
    sealHighlightColor: Color = AegisTheme.colors.sealHighlight,
) {
    Canvas(modifier = modifier) {
        val s = size.minDimension / 100f
        fun p(v: Float) = v * s

        // Centre the 100x100 artboard inside whatever box we were given.
        val ox = (size.width - 100f * s) / 2f
        val oy = (size.height - 100f * s) / 2f
        fun x(v: Float) = ox + p(v)
        fun y(v: Float) = oy + p(v)

        val stroke = Stroke(
            width = p(5.5f),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )

        // Envelope body.
        drawRoundRect(
            color = lineColor,
            topLeft = Offset(x(9f), y(25f)),
            size = Size(p(82f), p(52f)),
            cornerRadius = CornerRadius(p(9f), p(9f)),
            style = stroke,
        )

        // The closed flap: two creases meeting at the point where the wax lands.
        val flap = Path().apply {
            moveTo(x(12f), y(31f))
            lineTo(x(50f), y(58f))
            lineTo(x(88f), y(31f))
        }
        drawPath(path = flap, color = lineColor, style = stroke)

        // Wax seal, sitting over the join so it visibly closes the envelope.
        val sealCentre = Offset(x(50f), y(58f))
        val sealRadius = p(15f)

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(sealHighlightColor, sealColor),
                center = Offset(sealCentre.x - sealRadius * 0.35f, sealCentre.y - sealRadius * 0.4f),
                radius = sealRadius * 1.7f,
            ),
            radius = sealRadius,
            center = sealCentre,
        )

        // Specular glint — what makes the wax read as glossy rather than as a flat dot.
        drawCircle(
            color = Color.White.copy(alpha = 0.38f),
            radius = sealRadius * 0.26f,
            center = Offset(sealCentre.x - sealRadius * 0.38f, sealCentre.y - sealRadius * 0.44f),
        )
    }
}

package ru.siriusbiotech.app.design

import androidx.compose.foundation.background
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * Shared brand backdrop: the teal gradient with the faint wave mesh used by
 * the welcome screen and references. Keeping it in one place makes AUTH-02,
 * SYS-01 and the NEWS-01 hero feel like one surface.
 */
fun Modifier.brandGradientMesh(
    colors: List<Color> = SiriusColors.HeroGradientColors,
    meshAlpha: Float = 0.13f,
): Modifier = this
    .background(
        if (colors == SiriusColors.HeroGradientColors) SiriusColors.HeroGradient
        else Brush.linearGradient(colors),
    )
    .drawBehind { drawBrandMesh(meshAlpha) }

private fun DrawScope.drawBrandMesh(alpha: Float) {
    if (size.width <= 0f || size.height <= 0f) return

    val strokeWidth = 1.1.dp.toPx()
    val color = Color.White.copy(alpha = alpha)
    val spacingX = 88.dp.toPx()
    val spacingY = 88.dp.toPx()
    val amplitude = 19.dp.toPx()
    val step = 18.dp.toPx()
    val topOverflow = spacingY * 0.35f
    val sideOverflow = spacingX * 0.4f

    // Vertical wave family
    var columnIndex = -1
    var baseX = -spacingX * 0.55f
    while (baseX <= size.width + spacingX) {
        val path = Path()
        var y = -topOverflow
        var first = true
        while (y <= size.height + topOverflow) {
            val verticalWave = sin((y / (spacingY * 4.4f)) * 2f * PI.toFloat() + columnIndex * 0.85f) * amplitude
            val secondaryWave =
                sin((y / (spacingY * 2.35f)) * 2f * PI.toFloat() + columnIndex * 0.6f) * amplitude * 0.28f
            val x = baseX + verticalWave + secondaryWave
            if (first) {
                path.moveTo(x, y)
                first = false
            } else {
                path.lineTo(x, y)
            }
            y += step
        }
        drawPath(path, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        columnIndex += 1
        baseX += spacingX
    }

    // Horizontal wave family
    var rowIndex = -1
    var baseY = -topOverflow
    while (baseY <= size.height + spacingY) {
        val path = Path()
        var x = -sideOverflow
        var first = true
        while (x <= size.width + sideOverflow) {
            val horizontalWave =
                sin((x / (spacingX * 5.2f)) * 2f * PI.toFloat() + rowIndex * 0.72f) * amplitude * 0.82f
            val secondaryWave =
                sin((x / (spacingX * 2.4f)) * 2f * PI.toFloat() + rowIndex * 0.5f) * amplitude * 0.22f
            val y = baseY + horizontalWave + secondaryWave
            if (first) {
                path.moveTo(x, y)
                first = false
            } else {
                path.lineTo(x, y)
            }
            x += step
        }
        drawPath(path, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        rowIndex += 1
        baseY += spacingY
    }
}

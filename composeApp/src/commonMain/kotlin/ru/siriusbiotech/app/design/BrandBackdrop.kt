package ru.siriusbiotech.app.design

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

/**
 * Shared brand backdrop: teal gradient + wave mesh. Variant changes spacing,
 * amplitude and wave phases, used to give onboarding steps distinct patterns.
 * The default alpha is intentionally low so foreground text stays readable.
 */
fun Modifier.brandGradientMesh(
    colors: List<Color> = SiriusColors.HeroGradientColors,
    meshAlpha: Float = 0.08f,
    meshVariant: Int = 0,
): Modifier {
    val brush = if (colors == SiriusColors.HeroGradientColors) {
        SiriusColors.HeroGradient
    } else {
        Brush.linearGradient(colors)
    }
    return this
        .background(brush)
        .drawBehind { drawBrandMesh(meshAlpha, meshVariant) }
}

/** Distinct brand gradient palettes for onboarding/authentication steps. */
fun onboardingGradientColors(variant: Int): List<Color> {
    val palettes = listOf(
        listOf(Color(0xFF007D9D), Color(0xFF00A39E), Color(0xFF00AF92)),
        listOf(Color(0xFF007377), Color(0xFF008F98), Color(0xFF00A99A)),
        listOf(Color(0xFF005E62), Color(0xFF008C93), Color(0xFF00A88E)),
        listOf(Color(0xFF006A8A), Color(0xFF009DA1), Color(0xFF00B39A)),
        listOf(Color(0xFF007A83), Color(0xFF007D9D), Color(0xFF00A39E)),
        listOf(Color(0xFF006C7A), Color(0xFF009DA1), Color(0xFF00AF92)),
    )
    val index = ((variant % palettes.size) + palettes.size) % palettes.size
    return palettes[index]
}

/** Ambient teal mesh on the normal white/dark app canvas. */
@Composable
fun Modifier.siriusBackground(): Modifier {
    val background = SiriusColors.Background
    val mesh = if (SiriusColors.isDark) {
        Color(0xFF2EC4C9).copy(alpha = 0.085f)
    } else {
        Color(0xFF009DA1).copy(alpha = 0.055f)
    }
    return this
        .background(background)
        .drawBehind {
            drawWaveMesh(
                color = mesh,
                spacingX = 108.dp.toPx(),
                spacingY = 100.dp.toPx(),
                amplitude = 15.dp.toPx(),
                phaseShift = 1.7f,
                verticalScale = 4.9f,
                horizontalScale = 5.8f,
                strokeWidth = 1.0.dp.toPx(),
            )
        }
}

/**
 * Scrollable NEWS-01 hero background: gradient + white mesh, with a soft fade
 * to the normal light/dark canvas at the bottom so it blends into the teal
 * mesh of the news surface.
 */
@Composable
fun Modifier.homeHeroBackdrop(): Modifier {
    val colors = SiriusColors.HeroGradientColors
    val brush = SiriusColors.HeroGradient
    val canvas = SiriusColors.Background
    return this
        .background(brush)
        .drawBehind {
            drawWaveMesh(
                color = Color.White.copy(alpha = 0.08f),
                spacingX = 88.dp.toPx(),
                spacingY = 88.dp.toPx(),
                amplitude = 19.dp.toPx(),
                phaseShift = 0f,
                verticalScale = 4.4f,
                horizontalScale = 5.2f,
                strokeWidth = 1.1.dp.toPx(),
            )
            val fadeHeight = 96.dp.toPx().coerceAtMost(size.height)
            val fadeTop = size.height - fadeHeight
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color.Transparent, canvas.copy(alpha = 0.74f), canvas),
                    startY = fadeTop,
                    endY = size.height,
                ),
                topLeft = Offset(0f, fadeTop),
                size = Size(size.width, fadeHeight),
            )
        }
}

/**
 * Underline under the year "2027", styled after the reference banner:
 * it starts at the lower-left foot of "2" and ends at the base/foot of "7".
 * Fractions are relative to the text layout width for Montserrat Light digits.
 */
fun Modifier.yearUnderline(
    color: Color = Color.White,
    strokeWidth: Dp = 1.5.dp,
    lineYFraction: Float = 0.895f,
    startFraction: Float = 0.017f,
    endFraction: Float = 0.854f,
): Modifier = drawBehind {
    val stroke = strokeWidth.toPx()
    val lineY = (size.height * lineYFraction).coerceAtMost(size.height - stroke / 2f)
    drawLine(
        color = color,
        start = Offset(size.width * startFraction, lineY),
        end = Offset(size.width * endFraction, lineY),
        strokeWidth = stroke,
        cap = StrokeCap.Round,
    )
}

private fun DrawScope.drawBrandMesh(alpha: Float, variant: Int) {
    val v = ((variant % 6) + 6) % 6
    val spacingX = (88f + ((v % 3) - 1) * 12f).dp.toPx()
    val spacingY = (88f + (((v * 2) % 3) - 1) * 10f).dp.toPx()
    val amplitude = (19f + (v % 3) * 2.5f).dp.toPx()
    drawWaveMesh(
        color = Color.White.copy(alpha = alpha.coerceIn(0f, 1f)),
        spacingX = spacingX,
        spacingY = spacingY,
        amplitude = amplitude,
        phaseShift = v * 0.83f,
        verticalScale = if (v % 2 == 0) 4.4f else 3.8f,
        horizontalScale = if (v % 2 == 0) 5.2f else 6.1f,
        strokeWidth = 1.1.dp.toPx(),
    )
}

private fun DrawScope.drawWaveMesh(
    color: Color,
    spacingX: Float,
    spacingY: Float,
    amplitude: Float,
    phaseShift: Float,
    verticalScale: Float,
    horizontalScale: Float,
    strokeWidth: Float,
) {
    if (size.width <= 0f || size.height <= 0f) return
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
            val verticalWave =
                sin((y / (spacingY * verticalScale)) * 2f * PI.toFloat() + columnIndex * 0.85f + phaseShift) * amplitude
            val secondaryWave =
                sin((y / (spacingY * (verticalScale * 0.53f))) * 2f * PI.toFloat() + columnIndex * 0.6f + phaseShift) *
                    amplitude * 0.28f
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
                sin((x / (spacingX * horizontalScale)) * 2f * PI.toFloat() + rowIndex * 0.72f + phaseShift) * amplitude * 0.82f
            val secondaryWave =
                sin((x / (spacingX * (horizontalScale * 0.46f))) * 2f * PI.toFloat() + rowIndex * 0.5f + phaseShift) *
                    amplitude * 0.22f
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

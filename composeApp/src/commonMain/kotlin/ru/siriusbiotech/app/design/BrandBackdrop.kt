package ru.siriusbiotech.app.design

import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.RepeatMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sin

/**
 * Shared brand backdrop: teal gradient + wave mesh. Variant changes spacing,
 * amplitude and wave phases, used to give onboarding steps distinct patterns.
 * The default alpha is intentionally low so foreground text stays readable.
 */
@Composable
fun Modifier.brandGradientMesh(
    colors: List<Color> = SiriusColors.HeroGradientColors,
    meshAlpha: Float = 0.08f,
    meshVariant: Int = 0,
    animateBackground: Boolean = false,
): Modifier {
    val brush = if (colors == SiriusColors.HeroGradientColors) {
        SiriusColors.HeroGradient
    } else {
        Brush.linearGradient(colors)
    }
    if (!animateBackground) {
        return this
            .clipToBounds()
            .background(brush)
            .drawBehind { drawBrandMesh(meshAlpha, meshVariant) }
    }
    val transition = rememberInfiniteTransition(label = "backdropDrift")
    val phase = transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 8500, easing = AppEaseInOut),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "backdropPhase",
    )
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val drawDensity = Density(density.density, density.fontScale)
    val driftX = with(density) { 10.dp.toPx() }
    val driftY = with(density) { 14.dp.toPx() }
    val layer = rememberGraphicsLayer()
    val cache = remember { BackdropLayerCache() }
    return this
        .clipToBounds()
        .drawBehind {
            val t = phase.value
            val dx = (t * 2f - 1f) * driftX
            val dy = (t * 2f - 1f) * driftY
            val targetSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1))
            val key = BackdropRecordKey(targetSize, colors.hashCode(), meshAlpha, meshVariant)
            if (cache.key != key) {
                cache.key = key
                layer.record(
                    density = drawDensity,
                    layoutDirection = layoutDirection,
                    size = targetSize,
                ) {
                    drawRect(
                        brush = brush,
                        size = Size(targetSize.width.toFloat(), targetSize.height.toFloat()),
                    )
                    drawBrandMesh(meshAlpha, meshVariant)
                }
            }
            scale(scaleX = 1.06f, scaleY = 1.06f, pivot = Offset(size.width / 2f, size.height / 2f)) {
                translate(left = dx, top = dy) {
                    drawLayer(layer)
                }
            }
        }
}

private data class BackdropRecordKey(
    val size: IntSize,
    val colorsHash: Int,
    val meshAlpha: Float,
    val meshVariant: Int,
)

private class BackdropLayerCache {
    var key: BackdropRecordKey? = null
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
        listOf(Color(0xFF005C7A), Color(0xFF0089A8), Color(0xFF00A39E)),
    )
    val index = ((variant % palettes.size) + palettes.size) % palettes.size
    return palettes[index]
}

/** Ambient teal mesh on the normal white/dark app canvas. */
@Composable
fun Modifier.siriusBackground(
    meshOffsetY: Float = 0f,
    meshVariant: Int = 0,
    meshAlpha: Float? = null,
): Modifier {
    val background = SiriusColors.Background
    val meshColor = if (SiriusColors.isDark) {
        Color(0xFF2EC4C9).copy(alpha = meshAlpha ?: 0.075f)
    } else {
        Color(0xFF009DA1).copy(alpha = meshAlpha ?: 0.050f)
    }
    return this
        .clipToBounds()
        .background(background)
        .drawBehind {
            drawBrandMesh(
                alpha = 1f,
                variant = meshVariant,
                offsetY = meshOffsetY,
                colorOverride = meshColor,
            )
        }
}

/**
 * Scrollable NEWS-01 hero background: gradient + white mesh with a crisp
 * hard edge before the light/dark news surface. The mesh uses the same global
 * geometry as [siriusBackground], so it continues seamlessly below the hero.
 */
@Composable
fun Modifier.homeHeroBackdrop(): Modifier {
    val brush = SiriusColors.HeroGradient
    return this
        .clipToBounds()
        .background(brush)
        .drawBehind {
            drawBrandMesh(
                alpha = 0.08f,
                variant = 0,
                offsetY = 0f,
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
    lineTopFraction: Float = 0.86f,
    startFraction: Float = 0.017f,
    endFraction: Float = 0.833f,
    roundStart: Boolean = true,
): Modifier = drawBehind {
    val stroke = strokeWidth.toPx()
    val lineY = (size.height * lineTopFraction + stroke / 2f)
        .coerceAtMost(size.height - stroke / 2f)
    val start = Offset(size.width * startFraction, lineY)
    val end = Offset(size.width * endFraction, lineY)
    drawLine(
        color = color,
        start = start,
        end = end,
        strokeWidth = stroke,
        cap = StrokeCap.Butt,
    )
    if (roundStart) {
        drawCircle(
            color = color,
            radius = stroke / 2f,
            center = start,
        )
    }
}

private fun DrawScope.drawBrandMesh(
    alpha: Float,
    variant: Int,
    offsetY: Float = 0f,
    colorOverride: Color? = null,
) {
    val v = ((variant % 6) + 6) % 6
    val spacingX = (88f + ((v % 3) - 1) * 12f).dp.toPx()
    val spacingY = (88f + (((v * 2) % 3) - 1) * 10f).dp.toPx()
    val amplitude = (19f + (v % 3) * 2.5f).dp.toPx()
    drawWaveMesh(
        color = colorOverride ?: Color.White.copy(alpha = alpha.coerceIn(0f, 1f)),
        spacingX = spacingX,
        spacingY = spacingY,
        amplitude = amplitude,
        phaseShift = v * 0.83f,
        verticalScale = if (v % 2 == 0) 4.4f else 3.8f,
        horizontalScale = if (v % 2 == 0) 5.2f else 6.1f,
        strokeWidth = 1.1.dp.toPx(),
        offsetY = offsetY,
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
    offsetY: Float = 0f,
) {
    if (size.width <= 0f || size.height <= 0f) return
    val step = 18.dp.toPx()
    val topOverflow = spacingY * 0.35f
    val sideOverflow = spacingX * 0.4f

    // Vertical wave family. Content coordinates are shifted by offsetY so
    // adjacent blocks (hero + news) draw the exact same global wave lines.
    var columnIndex = -1
    var baseX = -spacingX * 0.55f
    while (baseX <= size.width + spacingX) {
        val path = Path()
        val contentStart = floor((offsetY - topOverflow) / step) * step
        val contentEnd = ceil((offsetY + size.height + topOverflow) / step) * step
        var contentY = contentStart
        var first = true
        while (contentY <= contentEnd) {
            val verticalWave =
                sin((contentY / (spacingY * verticalScale)) * 2f * PI.toFloat() + columnIndex * 0.85f + phaseShift) * amplitude
            val secondaryWave =
                sin((contentY / (spacingY * (verticalScale * 0.53f))) * 2f * PI.toFloat() + columnIndex * 0.6f + phaseShift) *
                    amplitude * 0.28f
            val x = baseX + verticalWave + secondaryWave
            val localY = contentY - offsetY
            if (first) {
                path.moveTo(x, localY)
                first = false
            } else {
                path.lineTo(x, localY)
            }
            contentY += step
        }
        drawPath(path, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        columnIndex += 1
        baseX += spacingX
    }

    // Horizontal wave family aligned to global content rows.
    val firstRow = floor((offsetY - topOverflow) / spacingY).toInt() - 1
    val lastRow = ceil((offsetY + size.height + topOverflow) / spacingY).toInt() + 1
    for (rowIndex in firstRow..lastRow) {
        val path = Path()
        var x = -sideOverflow
        var first = true
        val localBaseY = rowIndex * spacingY - offsetY
        while (x <= size.width + sideOverflow) {
            val horizontalWave =
                sin((x / (spacingX * horizontalScale)) * 2f * PI.toFloat() + rowIndex * 0.72f + phaseShift) * amplitude * 0.82f
            val secondaryWave =
                sin((x / (spacingX * (horizontalScale * 0.46f))) * 2f * PI.toFloat() + rowIndex * 0.5f + phaseShift) *
                    amplitude * 0.22f
            val y = localBaseY + horizontalWave + secondaryWave
            if (first) {
                path.moveTo(x, y)
                first = false
            } else {
                path.lineTo(x, y)
            }
            x += step
        }
        drawPath(path, color, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
    }
}

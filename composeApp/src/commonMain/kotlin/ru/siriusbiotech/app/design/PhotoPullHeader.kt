package ru.siriusbiotech.app.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import ru.siriusbiotech.app.AppFontFamily
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars

data class PhotoHeaderNameLine(
    val text: String,
    val collapsedSize: TextUnit,
    val expandedSize: TextUnit,
    val collapsedLineHeight: TextUnit,
    val expandedLineHeight: TextUnit,
    val weight: FontWeight = FontWeight.Bold,
)

data class PhotoHeaderSubtitle(
    val text: String,
    val collapsedSize: TextUnit,
    val expandedSize: TextUnit,
    val collapsedLineHeight: TextUnit,
    val expandedLineHeight: TextUnit,
)

private data class MeasuredHeaderLine(
    val text: String,
    val style: TextStyle,
    val width: Dp,
    val height: Dp,
    val x: Dp,
)

private fun lerpUnit(start: TextUnit, stop: TextUnit, fraction: Float): TextUnit =
    (start.value + (stop.value - start.value) * fraction).sp

/**
 * Header that continuously morphs the circular avatar into the full-width square photo.
 * Names and subtitle are one layer that smoothly moves, resizes and recolors from the
 * collapsed position to the expanded overlay.
 */
@Composable
fun PhotoPullHeader(
    state: PhotoPullState,
    compact: Boolean,
    imageUrl: String?,
    nameLines: List<PhotoHeaderNameLine>,
    subtitle: PhotoHeaderSubtitle?,
    avatarSize: Dp = if (compact) 100.dp else 112.dp,
    collapsedTop: @Composable RowScope.() -> Unit,
    expandedTop: @Composable RowScope.() -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = state.progress.coerceIn(0f, 1f)
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val avatarTop = statusTop + 54.dp
    val bottomPadding = if (compact) 16.dp else 20.dp
    val collapsedControlsAlpha = (1f - p / 0.42f).coerceIn(0f, 1f)
    val expandedControlsAlpha = ((p - 0.22f) / 0.48f).coerceIn(0f, 1f)

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val screenWidth = maxWidth
        val maxTextWidthPx = with(density) { (screenWidth - 36.dp).coerceAtLeast(0.dp).roundToPx() }

        fun measureBlock(progress: Float, screenWidthDp: Dp): List<MeasuredHeaderLine> {
            val nameColor = lerp(SiriusColors.Ink, Color.White, progress)
            val subtitleColor = lerp(SiriusColors.Muted, Color.White.copy(alpha = 0.82f), progress)
            val result = mutableListOf<MeasuredHeaderLine>()
            nameLines.forEach { line ->
                val style = TextStyle(
                    fontFamily = AppFontFamily,
                    fontSize = lerpUnit(line.collapsedSize, line.expandedSize, progress),
                    lineHeight = lerpUnit(line.collapsedLineHeight, line.expandedLineHeight, progress),
                    fontWeight = line.weight,
                    color = nameColor,
                )
                val layout = measurer.measure(
                    text = line.text,
                    style = style,
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 2,
                    constraints = Constraints(maxWidth = maxTextWidthPx),
                )
                val width = with(density) { layout.size.width.toDp() }
                val height = with(density) { layout.size.height.toDp() }
                val x = lerp((screenWidthDp - width) / 2, 18.dp, progress)
                result += MeasuredHeaderLine(line.text, style, width, height, x)
            }
            subtitle?.let { sub ->
                if (sub.text.isNotBlank()) {
                    val style = TextStyle(
                        fontFamily = AppFontFamily,
                        fontSize = lerpUnit(sub.collapsedSize, sub.expandedSize, progress),
                        lineHeight = lerpUnit(sub.collapsedLineHeight, sub.expandedLineHeight, progress),
                        fontWeight = FontWeight.Normal,
                        color = subtitleColor,
                    )
                    val layout = measurer.measure(
                        text = sub.text,
                        style = style,
                        overflow = TextOverflow.Ellipsis,
                        maxLines = 2,
                        constraints = Constraints(maxWidth = maxTextWidthPx),
                    )
                    val width = with(density) { layout.size.width.toDp() }
                    val height = with(density) { layout.size.height.toDp() }
                    val x = lerp((screenWidthDp - width) / 2, 18.dp, progress)
                    result += MeasuredHeaderLine(sub.text, style, width, height, x)
                }
            }
            return result
        }

        val gap = lerp(6.dp, 5.dp, p)
        val collapsedMeasureBlock = remember(nameLines, subtitle, maxTextWidthPx, density, screenWidth) {
            measureBlock(0f, screenWidth)
        }
        val collapsedBlockHeight = collapsedMeasureBlock
            .fold(0.dp) { acc, line -> acc + line.height } +
            if (subtitle?.text?.isNotBlank() == true && collapsedMeasureBlock.size > nameLines.size) 6.dp else 0.dp
        val collapsedHeight = avatarTop + avatarSize + 14.dp + collapsedBlockHeight
        val headerHeight = lerp(collapsedHeight, screenWidth, p)

        val measured = measureBlock(p, screenWidth)
        val nameCount = minOf(nameLines.size, measured.size)
        val nameHeight = measured.take(nameCount).fold(0.dp) { acc, line -> acc + line.height }
        val hasSubtitle = measured.size > nameCount
        val subtitleHeight = if (hasSubtitle) measured.last().height else 0.dp
        val blockHeight = nameHeight + if (hasSubtitle) gap + subtitleHeight else 0.dp
        val collapsedTextTop = avatarTop + avatarSize + 14.dp
        val expandedTextTop = screenWidth - bottomPadding - blockHeight
        val blockTop = lerp(collapsedTextTop, expandedTextTop, p)

        val photoSize = lerp(avatarSize, screenWidth, p)
        val photoX = (screenWidth - photoSize) / 2
        val photoY = lerp(avatarTop, 0.dp, p)
        val photoShape = RoundedCornerShape(lerp(avatarSize / 2, 0.dp, p))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(headerHeight)
                .clipToBounds(),
        ) {
            PhotoHero(
                modifier = Modifier
                    .offset(x = photoX, y = photoY)
                    .size(photoSize)
                    .clip(photoShape),
                darkenFraction = p,
                imageUrl = imageUrl,
            )

            // Single morphing text block: names then subtitle.
            var y = blockTop
            measured.forEachIndexed { index, line ->
                if (index == nameCount) y += gap
                Text(
                    text = line.text,
                    style = line.style,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .offset(x = line.x, y = y)
                        .width(line.width),
                )
                y += line.height
            }

            // Top action buttons crossfade between collapsed and hero styles.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 17.dp, end = 17.dp, top = 10.dp)
                    .height(38.dp),
            ) {
                if (collapsedControlsAlpha > 0.01f) {
                    Row(
                        modifier = Modifier.fillMaxWidth().align(Alignment.CenterStart).alpha(collapsedControlsAlpha),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        content = collapsedTop,
                    )
                }
                if (expandedControlsAlpha > 0.01f) {
                    Row(
                        modifier = Modifier.fillMaxWidth().align(Alignment.CenterStart).alpha(expandedControlsAlpha),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        content = expandedTop,
                    )
                }
            }
        }
    }
}

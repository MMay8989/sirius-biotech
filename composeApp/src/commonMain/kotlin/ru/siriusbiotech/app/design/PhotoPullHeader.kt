package ru.siriusbiotech.app.design

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp

/**
 * Header that continuously morphs the circular avatar into the full-width square photo.
 * Collapsed content remains laid out for natural height when progress == 0; during the pull
 * the header height, photo position/size, corner radius and foreground layers interpolate.
 */
@Composable
fun PhotoPullHeader(
    progress: Float,
    compact: Boolean,
    imageUrl: String?,
    avatarSize: Dp = if (compact) 100.dp else 112.dp,
    collapsedTop: @Composable RowScope.() -> Unit,
    expandedTop: @Composable RowScope.() -> Unit,
    collapsedText: @Composable ColumnScope.() -> Unit,
    expandedText: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = progress.coerceIn(0f, 1f)
    val density = LocalDensity.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val avatarTop = statusTop + 54.dp
    var measuredCollapsedPx by remember { mutableIntStateOf(0) }
    val collapsedTextAlpha = (1f - p / 0.35f).coerceIn(0f, 1f)
    val expandedTextAlpha = ((p - 0.55f) / 0.4f).coerceIn(0f, 1f)
    val collapsedControlsAlpha = (1f - p / 0.42f).coerceIn(0f, 1f)
    val expandedControlsAlpha = ((p - 0.22f) / 0.48f).coerceIn(0f, 1f)

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val widthDp = maxWidth
        val targetSquarePx = with(density) { widthDp.toPx() }
        val animatedHeight = if (p > 0.0005f && measuredCollapsedPx > 0) {
            val px = measuredCollapsedPx + (targetSquarePx - measuredCollapsedPx) * p
            Modifier.height(with(density) { px.toDp() })
        } else {
            Modifier
        }
        val photoSize = lerp(avatarSize, widthDp, p)
        val photoX = (widthDp - photoSize) / 2
        val photoY = lerp(avatarTop, 0.dp, p)
        val cornerRadius = lerp(avatarSize / 2, 0.dp, p)
        val photoShape = RoundedCornerShape(cornerRadius)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(animatedHeight)
                .clipToBounds()
                .onSizeChanged { size ->
                    if (p <= 0.0005f) measuredCollapsedPx = size.height
                },
        ) {
            // Natural collapsed layout and fading centered names under the avatar.
            Column(modifier = Modifier.fillMaxWidth()) {
                Spacer(Modifier.height(statusTop + 54.dp))
                Spacer(Modifier.height(avatarSize + 14.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 17.dp)
                        .alpha(collapsedTextAlpha),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    content = collapsedText,
                )
            }

            // Single photo layer: circle at 0 → full square at 1.
            PhotoHero(
                modifier = Modifier
                    .offset(x = photoX, y = photoY)
                    .size(photoSize)
                    .clip(photoShape),
                darkenFraction = p,
                imageUrl = imageUrl,
            )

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

            // Expanded names over the photo.
            if (expandedTextAlpha > 0.01f) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, bottom = if (compact) 16.dp else 20.dp)
                        .alpha(expandedTextAlpha),
                    content = expandedText,
                )
            }
        }
    }
}

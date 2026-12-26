package ru.siriusbiotech.app.design

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.launch

/** Scales/fades popup or sheet content up from [origin] without delaying layout measurement. */
@Composable
fun ScaleInFromOrigin(
    origin: TransformOrigin = TransformOrigin(0.5f, 0f),
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scale = remember { Animatable(0.86f) }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { scale.animateTo(1f, appTween(durationMillis = 180)) }
        launch { alpha.animateTo(1f, appTween(durationMillis = 140)) }
    }
    Box(
        modifier = modifier.graphicsLayer {
            scaleX = scale.value
            scaleY = scale.value
            this.alpha = alpha.value
            transformOrigin = origin
        },
    ) {
        content()
    }
}

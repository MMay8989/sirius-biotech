package ru.siriusbiotech.app.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Global mirror of the currently active text input. It only surfaces when the
 * focused field is hidden by the software keyboard, so the user can always see
 * what is being typed without changing the original field.
 */
@Stable
class ImeMirrorState {
    var text by mutableStateOf("")
        private set
    var masked by mutableStateOf(false)
        private set
    var focusedId: Any? = null
        private set
    var focusedBounds by mutableStateOf<Rect?>(null)
        private set

    fun onFocus(id: Any, value: String, isPassword: Boolean) {
        focusedId = id
        text = value
        masked = isPassword
    }

    fun onValueChange(id: Any, value: String, isPassword: Boolean) {
        if (focusedId === id) {
            text = value
            masked = isPassword
        }
    }

    fun updateBounds(id: Any, bounds: Rect) {
        if (focusedId === id) focusedBounds = bounds
    }

    fun onBlur(id: Any) {
        if (focusedId === id) {
            focusedId = null
            focusedBounds = null
            text = ""
            masked = false
        }
    }
}

val LocalImeMirror = staticCompositionLocalOf { ImeMirrorState() }

@Composable
fun rememberImeMirrorModifier(
    value: String,
    isPassword: Boolean,
    focused: Boolean,
): Modifier {
    val mirror = LocalImeMirror.current
    val id = remember { Any() }
    var localBounds by remember { mutableStateOf<Rect?>(null) }

    LaunchedEffect(focused) {
        if (focused) {
            mirror.onFocus(id, value, isPassword)
            localBounds?.let { mirror.updateBounds(id, it) }
        } else {
            mirror.onBlur(id)
        }
    }
    LaunchedEffect(value, isPassword, focused) {
        if (focused) mirror.onValueChange(id, value, isPassword)
    }
    DisposableEffect(id) {
        onDispose { mirror.onBlur(id) }
    }
    return Modifier.onGloballyPositioned { coordinates ->
        val rect = coordinates.boundsInRoot()
        localBounds = rect
        mirror.updateBounds(id, rect)
    }
}

@Composable
fun ImeMirrorOverlay(
    state: ImeMirrorState,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val imeBottomDp = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
    val imeBottomPx = with(density) { imeBottomDp.toPx() }
    var rootHeightPx by remember { mutableStateOf(0) }
    val bounds = state.focusedBounds
    val coveredByKeyboard = bounds != null && rootHeightPx > 0 &&
        bounds.bottom > (rootHeightPx - imeBottomPx) + with(density) { 2.dp.toPx() }
    val displayText = if (state.masked) {
        "•".repeat(state.text.length.coerceAtMost(32))
    } else {
        state.text
    }
    Box(
        modifier = modifier.fillMaxSize().onSizeChanged { rootHeightPx = it.height },
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (imeBottomPx > 0f && displayText.isNotEmpty() && coveredByKeyboard) {
            Box(
                modifier = Modifier
                    .padding(bottom = imeBottomDp + 8.dp)
                    .widthIn(max = 300.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(SiriusColors.TealDark)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                WireText(
                    text = displayText,
                    size = 13.5.sp,
                    lineHeight = 17.sp,
                    weight = FontWeight.Medium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

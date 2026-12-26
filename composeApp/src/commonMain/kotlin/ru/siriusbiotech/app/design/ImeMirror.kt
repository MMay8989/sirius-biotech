package ru.siriusbiotech.app.design

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.draw.shadow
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
 * focused field is hidden by the software keyboard. The whole field is mirrored:
 * label, frame, placeholder and current value, without stealing focus.
 */
@Stable
class ImeMirrorState {
    var text by mutableStateOf("")
        private set
    var masked by mutableStateOf(false)
        private set
    var label by mutableStateOf("")
        private set
    var placeholder by mutableStateOf("")
        private set
    var onDark by mutableStateOf(false)
        private set
    var singleLine by mutableStateOf(true)
        private set
    var focusedId: Any? = null
        private set
    var focusedBounds by mutableStateOf<Rect?>(null)
        private set

    fun onFocus(
        id: Any,
        value: String,
        isPassword: Boolean,
        label: String,
        placeholder: String,
        onDark: Boolean,
        singleLine: Boolean,
    ) {
        focusedId = id
        text = value
        masked = isPassword
        this.label = label
        this.placeholder = placeholder
        this.onDark = onDark
        this.singleLine = singleLine
    }

    fun onValueChange(id: Any, value: String, isPassword: Boolean) {
        if (focusedId === id) {
            text = value
            masked = isPassword
        }
    }

    fun updatePresentation(
        id: Any,
        label: String,
        placeholder: String,
        onDark: Boolean,
        singleLine: Boolean,
    ) {
        if (focusedId === id) {
            this.label = label
            this.placeholder = placeholder
            this.onDark = onDark
            this.singleLine = singleLine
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
            label = ""
            placeholder = ""
            onDark = false
            singleLine = true
        }
    }
}

val LocalImeMirror = staticCompositionLocalOf { ImeMirrorState() }

@Composable
fun rememberImeMirrorModifier(
    value: String,
    isPassword: Boolean,
    focused: Boolean,
    label: String = "",
    placeholder: String = "",
    onDark: Boolean = false,
    singleLine: Boolean = true,
): Modifier {
    val mirror = LocalImeMirror.current
    val id = remember { Any() }
    var localBounds by remember { mutableStateOf<Rect?>(null) }

    LaunchedEffect(focused) {
        if (focused) {
            mirror.onFocus(id, value, isPassword, label, placeholder, onDark, singleLine)
            localBounds?.let { mirror.updateBounds(id, it) }
        } else {
            mirror.onBlur(id)
        }
    }
    LaunchedEffect(label, placeholder, onDark, singleLine) {
        if (focused) mirror.updatePresentation(id, label, placeholder, onDark, singleLine)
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
    val show = imeBottomPx > 0f && coveredByKeyboard
    val displayText = if (state.masked) {
        "•".repeat(state.text.length.coerceAtMost(32))
    } else {
        state.text
    }
    Box(
        modifier = modifier.fillMaxSize().onSizeChanged { rootHeightPx = it.height },
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = show,
            enter = fadeIn(animationSpec = appTween(durationMillis = AppMotionFastMs)),
            exit = fadeOut(animationSpec = appTween(durationMillis = AppMotionFastMs)),
        ) {
            val densityValue = LocalDensity.current
            val boundsWidth = bounds?.width ?: 0f
            val mirrorWidth = with(densityValue) { boundsWidth.toDp() }
                .coerceIn(240.dp, 360.dp)
            val labelColor = if (state.onDark) Color.White.copy(alpha = 0.94f) else SiriusColors.Muted
            val fieldBackground = if (state.onDark) Color.White.copy(alpha = 0.97f) else SiriusColors.Surface
            val fieldBorder = if (state.onDark) Color.White else SiriusColors.Teal
            Column(
                modifier = Modifier
                    .padding(bottom = imeBottomDp + 8.dp, start = 12.dp, end = 12.dp)
                    .width(mirrorWidth),
            ) {
                if (state.label.isNotBlank()) {
                    WireText(
                        text = state.label,
                        size = 11.sp,
                        lineHeight = 14.sp,
                        weight = if (state.onDark) FontWeight.SemiBold else FontWeight.Normal,
                        color = labelColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 6.dp, start = 2.dp),
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp, max = 118.dp)
                        .shadow(
                            elevation = 8.dp,
                            shape = SiriusShape,
                            clip = false,
                            ambientColor = Color(0x330F1F21),
                            spotColor = Color(0x330F1F21),
                        )
                        .clip(SiriusShape)
                        .background(fieldBackground)
                        .border(if (state.onDark) 2.dp else 1.5.dp, fieldBorder, SiriusShape)
                        .padding(horizontal = 15.dp, vertical = 15.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (displayText.isEmpty() && state.placeholder.isNotBlank()) {
                        WireText(
                            text = state.placeholder,
                            size = 14.sp,
                            lineHeight = 18.sp,
                            color = if (state.onDark) Color(0xFF8C9A9C) else SiriusColors.Placeholder,
                            maxLines = if (state.singleLine) 1 else 3,
                            overflow = TextOverflow.Ellipsis,
                            softWrap = !state.singleLine,
                        )
                    }
                    WireText(
                        text = displayText,
                        size = 14.sp,
                        lineHeight = 18.sp,
                        color = if (state.onDark) Color(0xFF1F2A2C) else SiriusColors.Ink,
                        maxLines = if (state.singleLine) 1 else 3,
                        overflow = TextOverflow.Ellipsis,
                        softWrap = !state.singleLine,
                    )
                }
            }
        }
    }
}

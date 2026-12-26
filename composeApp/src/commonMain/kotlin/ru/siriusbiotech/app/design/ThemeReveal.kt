package ru.siriusbiotech.app.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset

/**
 * Platform hook for the circular theme-change reveal. The origin is in window pixels.
 * The action applies the theme change; the platform layer captures the old frame first.
 */
interface ThemeRevealController {
    val isRevealing: Boolean
    fun reveal(originInWindowPx: Offset, action: () -> Unit)
}

object NoOpThemeRevealController : ThemeRevealController {
    override val isRevealing: Boolean = false
    override fun reveal(originInWindowPx: Offset, action: () -> Unit) = action()
}

val LocalThemeRevealController = staticCompositionLocalOf<ThemeRevealController> {
    NoOpThemeRevealController
}

@Composable
expect fun rememberThemeRevealController(): ThemeRevealController

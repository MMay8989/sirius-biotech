package ru.siriusbiotech.app.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider

@Composable
actual fun PlatformDialogDim(amount: Float) {
    val view = LocalView.current
    SideEffect {
        val provider = view.parent as? DialogWindowProvider ?: return@SideEffect
        provider.window.setDimAmount(amount.coerceIn(0f, 1f))
    }
}

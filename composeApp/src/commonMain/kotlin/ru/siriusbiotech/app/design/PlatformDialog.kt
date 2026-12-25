package ru.siriusbiotech.app.design

import androidx.compose.runtime.Composable

/**
 * Lets the custom bottom sheets control the dim of their own dialog window
 * instead of relying on the platform's very dark default scrim.
 */
@Composable
expect fun PlatformDialogDim(amount: Float)

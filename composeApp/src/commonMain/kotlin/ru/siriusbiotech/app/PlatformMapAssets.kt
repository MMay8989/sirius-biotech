package ru.siriusbiotech.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap

@Composable
expect fun rememberMapBaseBitmap(): ImageBitmap?

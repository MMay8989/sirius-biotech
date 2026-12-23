package ru.siriusbiotech.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource

@Composable
actual fun rememberMapBaseBitmap(): ImageBitmap? =
    runCatching { ImageBitmap.imageResource(R.drawable.map_venue_2027) }.getOrNull()

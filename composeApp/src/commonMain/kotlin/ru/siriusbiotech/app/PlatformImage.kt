package ru.siriusbiotech.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap

@Composable
expect fun rememberRemoteBitmap(url: String): ImageBitmap?

@Composable
expect fun rememberImageBitmap(bytes: ByteArray?): ImageBitmap?

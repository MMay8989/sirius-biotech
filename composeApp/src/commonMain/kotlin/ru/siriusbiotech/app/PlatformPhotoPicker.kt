package ru.siriusbiotech.app

import androidx.compose.runtime.Composable

class PickedPhoto(val bytes: ByteArray, val mimeType: String)

class PickedFile(val bytes: ByteArray, val name: String, val mimeType: String)

/**
 * Opens the system image picker and returns an already downscaled JPEG so the
 * backend accepts it without hitting the 4 MiB compressed-avatar limit.
 */
@Composable
expect fun rememberPhotoPicker(onPicked: (PickedPhoto?) -> Unit): () -> Unit

@Composable
expect fun rememberCameraPicker(onPicked: (PickedPhoto?) -> Unit): () -> Unit

@Composable
expect fun rememberFilePicker(onPicked: (PickedFile?) -> Unit): () -> Unit

@Composable
expect fun rememberFileOpener(): (PickedFile) -> Boolean

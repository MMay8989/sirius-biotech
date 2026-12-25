package ru.siriusbiotech.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

private const val MAX_PHOTO_SIDE_PX = 2048
private const val TARGET_MAX_PHOTO_BYTES = 3_600_000

private fun decodeExifOrientation(bytes: ByteArray): Int =
    runCatching {
        ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

private fun applyExifTransform(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> {
            matrix.postRotate(90f)
            matrix.postScale(-1f, 1f)
        }
        ExifInterface.ORIENTATION_TRANSVERSE -> {
            matrix.postRotate(270f)
            matrix.postScale(-1f, 1f)
        }
        else -> return bitmap
    }
    return runCatching {
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrDefault(bitmap)
}

private fun bitmapToPicked(bitmap: Bitmap): PickedPhoto {
    var quality = 94
    var bytes: ByteArray
    while (true) {
        val output = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
        bytes = output.toByteArray()
        if (bytes.size <= TARGET_MAX_PHOTO_BYTES || quality <= 82) break
        quality -= 4
    }
    return PickedPhoto(bytes, "image/jpeg")
}

private fun decodeHighQualityPhoto(raw: ByteArray): PickedPhoto {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("unsupported image")

    // Subsample only aggressively huge camera captures (e.g. 12MP–200MP) down near 2x target
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= MAX_PHOTO_SIDE_PX ||
        bounds.outHeight / (sample * 2) >= MAX_PHOTO_SIDE_PX
    ) {
        sample *= 2
    }

    val options = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size, options)
        ?: error("unsupported image")
    val oriented = applyExifTransform(decoded, decodeExifOrientation(raw))
    if (oriented !== decoded) decoded.recycle()

    val maxDim = maxOf(oriented.width, oriented.height)
    val finalBitmap = if (maxDim > MAX_PHOTO_SIDE_PX) {
        val scale = MAX_PHOTO_SIDE_PX.toFloat() / maxDim.toFloat()
        val scaled = Bitmap.createScaledBitmap(
            oriented,
            (oriented.width * scale).roundToInt().coerceAtLeast(1),
            (oriented.height * scale).roundToInt().coerceAtLeast(1),
            true,
        )
        if (scaled !== oriented) oriented.recycle()
        scaled
    } else {
        oriented
    }

    return try {
        bitmapToPicked(finalBitmap)
    } finally {
        finalBitmap.recycle()
    }
}

private fun createTempCameraFile(context: Context): File {
    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
    return File(dir, "cam_${UUID.randomUUID()}.jpg")
}

@Composable
actual fun rememberPhotoPicker(onPicked: (PickedPhoto?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestOnPicked by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val picked = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("empty image")
                    decodeHighQualityPhoto(raw)
                }.getOrNull()
            }
            latestOnPicked(picked)
        }
    }
    return { launcher.launch("image/*") }
}

@Composable
actual fun rememberCameraPicker(onPicked: (PickedPhoto?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestOnPicked by rememberUpdatedState(onPicked)
    var pendingFile by remember { mutableStateOf<File?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = pendingFile
        pendingFile = null
        if (!success || file == null) {
            file?.delete()
            latestOnPicked(null)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val picked = withContext(Dispatchers.IO) {
                try {
                    runCatching {
                        val raw = file.readBytes()
                        if (raw.isEmpty()) error("empty camera photo")
                        decodeHighQualityPhoto(raw)
                    }.getOrNull()
                } finally {
                    file.delete()
                }
            }
            latestOnPicked(picked)
        }
    }
    return {
        runCatching {
            val file = createTempCameraFile(context)
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
            pendingFile = file
            launcher.launch(uri)
        }.onFailure {
            pendingFile?.delete()
            pendingFile = null
            latestOnPicked(null)
        }
    }
}

@Composable
actual fun rememberFilePicker(onPicked: (PickedFile?) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val latestOnPicked by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val picked = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: error("empty file")
                    if (raw.size > 10 * 1024 * 1024) error("file too large")
                    var name = "file"
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (index >= 0) cursor.getString(index)?.takeIf { it.isNotBlank() }?.let { name = it }
                        }
                    }
                    val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                    PickedFile(raw, name, mime)
                }.getOrNull()
            }
            latestOnPicked(picked)
        }
    }
    return { launcher.launch(arrayOf("*/*")) }
}

@Composable
actual fun rememberFileOpener(): (PickedFile) -> Boolean {
    val context = LocalContext.current
    return remember(context) {
        { picked ->
            runCatching {
                val safeName = picked.name.replace(Regex("""[\\/:*?"<>|]"""), "_").ifBlank { "file" }
                val dir = File(context.cacheDir, "shared").apply { mkdirs() }
                val target = File(dir, safeName)
                target.writeBytes(picked.bytes)
                val uri = FileProvider.getUriForFile(context, context.packageName + ".files", target)
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, picked.mimeType)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "Открыть файл"))
                true
            }.getOrDefault(false)
        }
    }
}

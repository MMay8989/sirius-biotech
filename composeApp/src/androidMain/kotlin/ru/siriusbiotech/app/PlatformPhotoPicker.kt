package ru.siriusbiotech.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import android.media.ExifInterface
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

private fun bitmapToPicked(bitmap: Bitmap): PickedPhoto {
    val output = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output)
    return PickedPhoto(output.toByteArray(), "image/jpeg")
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
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
                    var sample = 1
                    while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
                    val options = BitmapFactory.Options().apply { inSampleSize = sample }
                    val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size, options)
                        ?: error("unsupported image")
                    val maxSide = 1024
                    val scale = minOf(1f, maxSide.toFloat() / maxOf(decoded.width, decoded.height))
                    val scaled = if (scale < 1f) {
                        Bitmap.createScaledBitmap(
                            decoded,
                            (decoded.width * scale).roundToInt().coerceAtLeast(1),
                            (decoded.height * scale).roundToInt().coerceAtLeast(1),
                            true,
                        )
                    } else decoded
                    bitmapToPicked(scaled)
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
        if (!success || file == null || !file.exists()) {
            runCatching { file?.delete() }
            latestOnPicked(null)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val picked = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = file.readBytes()
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
                    var sample = 1
                    while (bounds.outWidth / sample > 3200 || bounds.outHeight / sample > 3200) sample *= 2
                    val decoded = BitmapFactory.decodeByteArray(
                        raw,
                        0,
                        raw.size,
                        BitmapFactory.Options().apply { inSampleSize = sample },
                    ) ?: error("camera image")
                    val rotation = runCatching {
                        when (ExifInterface(file.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                            else -> 0f
                        }
                    }.getOrDefault(0f)
                    val oriented = if (rotation != 0f) {
                        val matrix = Matrix().apply { postRotate(rotation) }
                        Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                    } else decoded
                    val maxSide = 1600
                    val scale = minOf(1f, maxSide.toFloat() / maxOf(oriented.width, oriented.height))
                    val scaled = if (scale < 1f) {
                        Bitmap.createScaledBitmap(
                            oriented,
                            (oriented.width * scale).roundToInt().coerceAtLeast(1),
                            (oriented.height * scale).roundToInt().coerceAtLeast(1),
                            true,
                        )
                    } else oriented
                    val output = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 92, output)
                    PickedPhoto(output.toByteArray(), "image/jpeg")
                }.getOrNull().also { runCatching { file.delete() } }
            }
            latestOnPicked(picked)
        }
    }
    return {
        val dir = File(context.cacheDir, "shared/camera").apply { mkdirs() }
        val photoFile = File(dir, "camera_${System.currentTimeMillis()}.jpg")
        pendingFile = photoFile
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", photoFile)
        launcher.launch(uri)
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

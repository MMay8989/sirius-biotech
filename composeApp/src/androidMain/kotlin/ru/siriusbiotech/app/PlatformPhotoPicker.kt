package ru.siriusbiotech.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import kotlin.math.roundToInt

private const val MAX_PHOTO_SIDE_PX = 2048
private const val TARGET_MAX_PHOTO_BYTES = 3_600_000
private const val MAX_PICKED_FILE_BYTES = 10 * 1024 * 1024
private const val MAX_PICKED_IMAGE_FILE_BYTES = 40 * 1024 * 1024
private val JPEG_QUALITY_STEPS = intArrayOf(94, 90, 86, 82, 76, 70, 62, 55)
private val DOWNSCALED_JPEG_QUALITY_STEPS = intArrayOf(76, 70, 62, 55)
private val SUPPORTED_CHAT_IMAGE_MIMES = setOf("image/jpeg", "image/png", "image/webp")
private val SUPPORTED_CHAT_IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp")

private fun detectRasterImageMime(bytes: ByteArray): String? {
    if (bytes.size >= 3 &&
        bytes[0] == 0xFF.toByte() &&
        bytes[1] == 0xD8.toByte() &&
        bytes[2] == 0xFF.toByte()
    ) {
        return "image/jpeg"
    }
    if (bytes.size >= 8 &&
        bytes[0] == 0x89.toByte() &&
        bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() &&
        bytes[3] == 0x47.toByte() &&
        bytes[4] == 0x0D.toByte() &&
        bytes[5] == 0x0A.toByte() &&
        bytes[6] == 0x1A.toByte() &&
        bytes[7] == 0x0A.toByte()
    ) {
        return "image/png"
    }
    if (bytes.size >= 12 &&
        bytes[0] == 'R'.code.toByte() &&
        bytes[1] == 'I'.code.toByte() &&
        bytes[2] == 'F'.code.toByte() &&
        bytes[3] == 'F'.code.toByte() &&
        bytes[8] == 'W'.code.toByte() &&
        bytes[9] == 'E'.code.toByte() &&
        bytes[10] == 'B'.code.toByte() &&
        bytes[11] == 'P'.code.toByte()
    ) {
        return "image/webp"
    }
    return null
}

private fun isGifBytes(bytes: ByteArray): Boolean =
    bytes.size >= 6 &&
        bytes[0] == 'G'.code.toByte() &&
        bytes[1] == 'I'.code.toByte() &&
        bytes[2] == 'F'.code.toByte() &&
        bytes[3] == '8'.code.toByte() &&
        (bytes[4] == '7'.code.toByte() || bytes[4] == '9'.code.toByte()) &&
        bytes[5] == 'a'.code.toByte()

private fun ensureJpgFileName(name: String): String {
    val trimmed = name.trim().ifBlank { "photo.jpg" }
    val dot = trimmed.lastIndexOf('.')
    val base = if (dot > 0) trimmed.substring(0, dot) else trimmed
    return "$base.jpg"
}

private fun isLikelySupportedImage(mime: String?, name: String): Boolean {
    val normMime = mime?.substringBefore(';')?.trim()?.lowercase()?.let {
        if (it == "image/jpg") "image/jpeg" else it
    }.orEmpty()
    if (normMime in SUPPORTED_CHAT_IMAGE_MIMES) return true
    val ext = name.substringAfterLast('.', "").lowercase()
    return ext in SUPPORTED_CHAT_IMAGE_EXTS
}

private fun flattenAlphaOnWhite(source: Bitmap): Bitmap {
    if (!source.hasAlpha()) return source
    val flattened = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(flattened)
    canvas.drawColor(Color.WHITE)
    canvas.drawBitmap(source, 0f, 0f, null)
    return flattened
}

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

private fun compressWithQualitySteps(bitmap: Bitmap, steps: IntArray): ByteArray {
    var bytes = ByteArray(0)
    for (quality in steps) {
        val output = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
        bytes = output.toByteArray()
        if (bytes.size <= TARGET_MAX_PHOTO_BYTES) return bytes
    }
    return bytes
}

private fun bitmapToPicked(bitmap: Bitmap): PickedPhoto {
    var current = bitmap
    try {
        var bytes = compressWithQualitySteps(current, JPEG_QUALITY_STEPS)
        while (bytes.size > TARGET_MAX_PHOTO_BYTES && (current.width > 64 || current.height > 64)) {
            val nextWidth = (current.width * 0.8f).roundToInt().coerceAtLeast(1)
            val nextHeight = (current.height * 0.8f).roundToInt().coerceAtLeast(1)
            if (nextWidth == current.width && nextHeight == current.height) break
            val scaled = Bitmap.createScaledBitmap(current, nextWidth, nextHeight, true)
            if (current !== bitmap && scaled !== current) {
                current.recycle()
            }
            current = scaled
            bytes = compressWithQualitySteps(current, DOWNSCALED_JPEG_QUALITY_STEPS)
        }
        if (bytes.isEmpty() || bytes.size > TARGET_MAX_PHOTO_BYTES) {
            error("compressed photo exceeds upload limit")
        }
        return PickedPhoto(bytes, "image/jpeg")
    } finally {
        if (current !== bitmap && !current.isRecycled) {
            current.recycle()
        }
    }
}

private fun computeSampleSize(width: Int, height: Int): Int {
    var sample = 1
    while (width / (sample * 2) >= MAX_PHOTO_SIDE_PX ||
        height / (sample * 2) >= MAX_PHOTO_SIDE_PX
    ) {
        sample *= 2
    }
    return sample
}

private fun finalizeDecodedPhoto(decoded: Bitmap, orientation: Int): PickedPhoto {
    val oriented = applyExifTransform(decoded, orientation)
    if (oriented !== decoded) decoded.recycle()

    val maxDim = maxOf(oriented.width, oriented.height)
    val scaledBitmap = if (maxDim > MAX_PHOTO_SIDE_PX) {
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

    // P2-39: Composite transparent PNG/WebP onto white before JPEG compression (matching iOS).
    val finalBitmap = flattenAlphaOnWhite(scaledBitmap)
    if (finalBitmap !== scaledBitmap && !scaledBitmap.isRecycled) {
        scaledBitmap.recycle()
    }

    return try {
        bitmapToPicked(finalBitmap)
    } finally {
        if (!finalBitmap.isRecycled) {
            finalBitmap.recycle()
        }
    }
}

private fun decodeHighQualityPhotoFromUri(context: Context, uri: Uri): PickedPhoto {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, bounds)
    } ?: error("empty image")
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("unsupported image")

    val orientation = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }
    }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

    val options = BitmapFactory.Options().apply {
        inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight)
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream, null, options)
    } ?: error("unsupported image")

    return finalizeDecodedPhoto(decoded, orientation)
}

private fun decodeHighQualityPhotoFromFile(file: File): PickedPhoto {
    if (!file.isFile || file.length() <= 0L) error("empty camera photo")
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("unsupported image")

    val orientation = runCatching {
        ExifInterface(file.absolutePath).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    val options = BitmapFactory.Options().apply {
        inSampleSize = computeSampleSize(bounds.outWidth, bounds.outHeight)
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = BitmapFactory.decodeFile(file.absolutePath, options)
        ?: error("unsupported image")

    return finalizeDecodedPhoto(decoded, orientation)
}

private fun readStreamBounded(input: InputStream, maxBytes: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0L
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) error("file too large")
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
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
                    decodeHighQualityPhotoFromUri(context, uri)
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
    // P1-64: Persist temp camera file path across Activity recreation / config changes.
    var pendingFilePath by rememberSaveable { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val path = pendingFilePath
        pendingFilePath = null
        val file = path?.let(::File)
        if (!success) {
            file?.delete()
            return@rememberLauncherForActivityResult
        }
        if (file == null) {
            latestOnPicked(null)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            val picked = withContext(Dispatchers.IO) {
                try {
                    runCatching {
                        decodeHighQualityPhotoFromFile(file)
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
            pendingFilePath?.let { File(it).delete() }
            pendingFilePath = null
            val file = createTempCameraFile(context)
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
            pendingFilePath = file.absolutePath
            launcher.launch(uri)
        }.onFailure {
            pendingFilePath?.let { File(it).delete() }
            pendingFilePath = null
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
                    var name = "file"
                    var reportedSize = -1L
                    context.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (nameIndex >= 0) {
                                cursor.getString(nameIndex)?.takeIf { it.isNotBlank() }?.let { name = it }
                            }
                            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                                reportedSize = cursor.getLong(sizeIndex)
                            }
                        }
                    }
                    val rawMime = context.contentResolver.getType(uri)
                    // P1-65: Compress oversized raster images (>3.6 MiB) before hitting the 4 MiB image endpoint.
                    if (isLikelySupportedImage(rawMime, name) &&
                        reportedSize > TARGET_MAX_PHOTO_BYTES &&
                        reportedSize <= MAX_PICKED_IMAGE_FILE_BYTES
                    ) {
                        val compressed = runCatching { decodeHighQualityPhotoFromUri(context, uri) }.getOrNull()
                        if (compressed != null) {
                            return@runCatching PickedFile(
                                bytes = compressed.bytes,
                                name = ensureJpgFileName(name),
                                mimeType = compressed.mimeType,
                            )
                        }
                    }
                    if (reportedSize > MAX_PICKED_FILE_BYTES) error("file too large")
                    val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
                        readStreamBounded(stream, MAX_PICKED_FILE_BYTES)
                    } ?: error("empty file")
                    if (raw.isEmpty() || raw.size > MAX_PICKED_FILE_BYTES) error("file too large")
                    val detectedImageMime = detectRasterImageMime(raw)
                    if (detectedImageMime != null) {
                        if (raw.size > TARGET_MAX_PHOTO_BYTES) {
                            val compressed = decodeHighQualityPhotoFromUri(context, uri)
                            PickedFile(
                                bytes = compressed.bytes,
                                name = ensureJpgFileName(name),
                                mimeType = compressed.mimeType,
                            )
                        } else {
                            // P1-65: Use magic-byte MIME so ContentResolver mismatches never cause HTTP 415.
                            PickedFile(raw, name, detectedImageMime)
                        }
                    } else {
                        val normalizedRawMime = rawMime?.substringBefore(';')?.trim()?.lowercase()?.let {
                            if (it == "image/jpg") "image/jpeg" else it
                        }.orEmpty()
                        val safeMime = when {
                            isGifBytes(raw) -> "image/gif"
                            normalizedRawMime in SUPPORTED_CHAT_IMAGE_MIMES -> "application/octet-stream"
                            normalizedRawMime.isNotBlank() -> normalizedRawMime
                            else -> "application/octet-stream"
                        }
                        PickedFile(raw, name, safeMime)
                    }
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

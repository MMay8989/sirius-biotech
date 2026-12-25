@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package ru.siriusbiotech.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGContextSetInterpolationQuality
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreGraphics.kCGInterpolationHigh
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUUID
import platform.Foundation.dataWithBytes
import platform.Foundation.dataWithContentsOfURL
import platform.Foundation.writeToURL
import platform.PhotosUI.PHPickerConfiguration
import platform.PhotosUI.PHPickerConfigurationAssetRepresentationModeCurrent
import platform.PhotosUI.PHPickerFilter
import platform.PhotosUI.PHPickerResult
import platform.PhotosUI.PHPickerViewController
import platform.PhotosUI.PHPickerViewControllerDelegateProtocol
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIColor
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIGraphicsImageRenderer
import platform.UIKit.UIGraphicsImageRendererFormat
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePickerController
import platform.UIKit.UIImagePickerControllerDelegateProtocol
import platform.UIKit.UIImagePickerControllerOriginalImage
import platform.UIKit.UIImagePickerControllerSourceType
import platform.UIKit.UINavigationControllerDelegateProtocol
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.UIKit.popoverPresentationController
import platform.UniformTypeIdentifiers.UTType
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.darwin.DISPATCH_QUEUE_PRIORITY_DEFAULT
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_global_queue
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy
import kotlin.math.max
import kotlin.math.roundToInt

private const val MAX_PHOTO_SIDE_PX = 2048.0
private const val TARGET_MAX_PHOTO_BYTES = 3_600_000
private const val MAX_PICKED_FILE_BYTES = 10 * 1024 * 1024
private const val MAX_PICKED_IMAGE_FILE_BYTES: ULong = 41_943_040UL
private const val PHOTO_DOWNSCALE_FACTOR = 0.8
private const val MIN_DOWNSCALED_SIDE_PX = 256.0
private val JPEG_QUALITY_STEPS = doubleArrayOf(0.94, 0.88, 0.82, 0.74, 0.65, 0.55)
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

/**
 * Retains the active UIKit picker delegate strongly until the picker finishes or is cancelled,
 * preventing ARC from collecting the Kotlin/ObjC delegate before the callback fires.
 */
private object ActivePickerHolder {
    var activeDelegate: NSObject? = null
}

internal fun findTopIosViewController(): UIViewController? {
    val app = UIApplication.sharedApplication
    val keyWindow = app.connectedScenes
        .mapNotNull { it as? UIWindowScene }
        .flatMap { scene -> scene.windows.mapNotNull { it as? UIWindow } }
        .firstOrNull { it.isKeyWindow() }
        ?: app.connectedScenes
            .mapNotNull { it as? UIWindowScene }
            .flatMap { scene -> scene.windows.mapNotNull { it as? UIWindow } }
            .firstOrNull()
        ?: app.keyWindow
    var current = keyWindow?.rootViewController ?: return null
    while (true) {
        val presented = current.presentedViewController ?: break
        current = presented
    }
    return current
}

private fun NSData.toPickerByteArray(): ByteArray {
    val len = length.toInt()
    if (len <= 0) return ByteArray(0)
    val ptr = bytes ?: return ByteArray(0)
    val out = ByteArray(len)
    out.usePinned { pinned ->
        memcpy(pinned.addressOf(0), ptr, length)
    }
    return out
}

private fun ByteArray.toPickerNSData(): NSData {
    if (isEmpty()) return NSData()
    return usePinned { pinned ->
        NSData.dataWithBytes(pinned.addressOf(0), size.convert())
    }
}

private fun renderNormalizedUiImage(image: UIImage, targetWidth: Double, targetHeight: Double): UIImage {
    val size = CGSizeMake(targetWidth, targetHeight)
    val format = UIGraphicsImageRendererFormat().apply {
        scale = 1.0
        opaque = true
    }
    val renderer = UIGraphicsImageRenderer(size = size, format = format)
    return renderer.imageWithActions { ctx ->
        val rect = CGRectMake(0.0, 0.0, targetWidth, targetHeight)
        UIColor.whiteColor.setFill()
        ctx?.fillRect(rect)
        ctx?.CGContext?.let { cg ->
            CGContextSetInterpolationQuality(cg, kCGInterpolationHigh)
        }
        image.drawInRect(rect)
    }
}

private fun encodeUiImageToPickedPhoto(image: UIImage): PickedPhoto? {
    val pixelWidth = image.size.useContents { width } * image.scale
    val pixelHeight = image.size.useContents { height } * image.scale
    if (pixelWidth <= 0.0 || pixelHeight <= 0.0) return null

    val maxSide = max(pixelWidth, pixelHeight)
    var targetWidth: Double
    var targetHeight: Double
    if (maxSide > MAX_PHOTO_SIDE_PX) {
        val ratio = MAX_PHOTO_SIDE_PX / maxSide
        targetWidth = max(1.0, (pixelWidth * ratio).roundToInt().toDouble())
        targetHeight = max(1.0, (pixelHeight * ratio).roundToInt().toDouble())
    } else {
        targetWidth = max(1.0, pixelWidth.roundToInt().toDouble())
        targetHeight = max(1.0, pixelHeight.roundToInt().toDouble())
    }

    fun compressWithinTarget(candidate: UIImage): ByteArray? {
        var best: ByteArray? = null
        for (quality in JPEG_QUALITY_STEPS) {
            val data = UIImageJPEGRepresentation(candidate, quality) ?: return null
            val bytes = data.toPickerByteArray()
            best = bytes
            if (bytes.size <= TARGET_MAX_PHOTO_BYTES) return bytes
        }
        return best
    }

    // Re-rendering with scale = 1.0 & opaque = true downscales oversized captures crisply,
    // bakes EXIF orientation, and prevents transparent PNGs from turning black in JPEG.
    var normalized = renderNormalizedUiImage(image, targetWidth, targetHeight)
    var jpegBytes = compressWithinTarget(normalized) ?: return null

    // Safety cap (BUG-CC-15): if a high-entropy 2048px photo still exceeds 3.6 MB even after
    // stepping JPEG quality down to 0.55, downscale by 0.8x per pass and re-run quality steps.
    var guard = 0
    while (jpegBytes.size > TARGET_MAX_PHOTO_BYTES && guard < 8 && max(targetWidth, targetHeight) > MIN_DOWNSCALED_SIDE_PX) {
        guard++
        targetWidth = max(1.0, (targetWidth * PHOTO_DOWNSCALE_FACTOR).roundToInt().toDouble())
        targetHeight = max(1.0, (targetHeight * PHOTO_DOWNSCALE_FACTOR).roundToInt().toDouble())
        normalized = renderNormalizedUiImage(normalized, targetWidth, targetHeight)
        jpegBytes = compressWithinTarget(normalized) ?: break
    }
    if (jpegBytes.isEmpty() || jpegBytes.size > TARGET_MAX_PHOTO_BYTES) return null
    return PickedPhoto(jpegBytes, "image/jpeg")
}

private class PhPickerDelegate(
    private val onResult: (PickedPhoto?) -> Unit,
) : NSObject(), PHPickerViewControllerDelegateProtocol {
    override fun picker(picker: PHPickerViewController, didFinishPicking: List<*>) {
        picker.dismissViewControllerAnimated(true, completion = null)
        val first = didFinishPicking.firstOrNull() as? PHPickerResult
        if (first == null) {
            // P2-31: User cancelled PHPicker — do not invoke onResult(null) (matches Android).
            ActivePickerHolder.activeDelegate = null
            return
        }
        val provider = first.itemProvider
        provider.loadDataRepresentationForTypeIdentifier("public.image") { data, _ ->
            val picked = data?.let { UIImage.imageWithData(it) }?.let(::encodeUiImageToPickedPhoto)
            dispatch_async(dispatch_get_main_queue()) {
                ActivePickerHolder.activeDelegate = null
                onResult(picked)
            }
        }
    }
}

private class ImagePickerDelegate(
    private val onResult: (PickedPhoto?) -> Unit,
) : NSObject(), UIImagePickerControllerDelegateProtocol, UINavigationControllerDelegateProtocol {
    override fun imagePickerController(
        picker: UIImagePickerController,
        didFinishPickingMediaWithInfo: Map<Any?, *>,
    ) {
        picker.dismissViewControllerAnimated(true, completion = null)
        val image = didFinishPickingMediaWithInfo[UIImagePickerControllerOriginalImage] as? UIImage
        if (image == null) {
            ActivePickerHolder.activeDelegate = null
            dispatch_async(dispatch_get_main_queue()) { onResult(null) }
            return
        }
        dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.convert(), 0u)) {
            val picked = encodeUiImageToPickedPhoto(image)
            dispatch_async(dispatch_get_main_queue()) {
                ActivePickerHolder.activeDelegate = null
                onResult(picked)
            }
        }
    }

    override fun imagePickerControllerDidCancel(picker: UIImagePickerController) {
        picker.dismissViewControllerAnimated(true, completion = null)
        // P2-31: User cancelled camera — do not invoke onResult(null).
        ActivePickerHolder.activeDelegate = null
    }
}

private class DocumentPickerDelegate(
    private val onResult: (PickedFile?) -> Unit,
) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        controller.dismissViewControllerAnimated(true, completion = null)
        val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL
        if (url == null) {
            ActivePickerHolder.activeDelegate = null
            return
        }
        dispatch_async(dispatch_get_global_queue(DISPATCH_QUEUE_PRIORITY_DEFAULT.convert(), 0u)) {
            val picked = run {
                val accessed = url.startAccessingSecurityScopedResource()
                try {
                    val data = NSData.dataWithContentsOfURL(url) ?: return@run null
                    if (data.length == 0UL) return@run null
                    val name = url.lastPathComponent?.takeIf { it.isNotBlank() } ?: "file"
                    val ext = url.pathExtension?.lowercase().orEmpty()
                    val rawMime = if (ext.isNotEmpty()) {
                        UTType.typeWithFilenameExtension(ext)?.preferredMIMEType ?: "application/octet-stream"
                    } else {
                        "application/octet-stream"
                    }
                    val normalizedRawMime = rawMime.substringBefore(';').trim().lowercase().let {
                        if (it == "image/jpg") "image/jpeg" else it
                    }
                    // P1-65: Compress oversized raster images (>3.6 MiB) before hitting the 4 MiB image endpoint.
                    val isLikelyImage = ext in SUPPORTED_CHAT_IMAGE_EXTS || normalizedRawMime in SUPPORTED_CHAT_IMAGE_MIMES
                    if (isLikelyImage && data.length > TARGET_MAX_PHOTO_BYTES.toULong() && data.length <= MAX_PICKED_IMAGE_FILE_BYTES) {
                        val compressed = UIImage.imageWithData(data)?.let(::encodeUiImageToPickedPhoto)
                        if (compressed != null) {
                            return@run PickedFile(
                                bytes = compressed.bytes,
                                name = ensureJpgFileName(name),
                                mimeType = compressed.mimeType,
                            )
                        }
                    }
                    if (data.length > MAX_PICKED_FILE_BYTES.toULong()) return@run null
                    val bytes = data.toPickerByteArray()
                    if (bytes.isEmpty() || bytes.size > MAX_PICKED_FILE_BYTES) return@run null
                    val detectedImageMime = detectRasterImageMime(bytes)
                    if (detectedImageMime != null) {
                        if (bytes.size > TARGET_MAX_PHOTO_BYTES) {
                            val compressed = UIImage.imageWithData(data)?.let(::encodeUiImageToPickedPhoto)
                                ?: return@run null
                            PickedFile(
                                bytes = compressed.bytes,
                                name = ensureJpgFileName(name),
                                mimeType = compressed.mimeType,
                            )
                        } else {
                            PickedFile(bytes = bytes, name = name, mimeType = detectedImageMime)
                        }
                    } else {
                        val safeMime = when {
                            isGifBytes(bytes) -> "image/gif"
                            normalizedRawMime in SUPPORTED_CHAT_IMAGE_MIMES -> "application/octet-stream"
                            normalizedRawMime.isNotBlank() -> normalizedRawMime
                            else -> "application/octet-stream"
                        }
                        PickedFile(bytes = bytes, name = name, mimeType = safeMime)
                    }
                } finally {
                    if (accessed) url.stopAccessingSecurityScopedResource()
                }
            }
            dispatch_async(dispatch_get_main_queue()) {
                ActivePickerHolder.activeDelegate = null
                onResult(picked)
            }
        }
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        controller.dismissViewControllerAnimated(true, completion = null)
        // P2-31: User cancelled document picker — do not invoke onResult(null).
        ActivePickerHolder.activeDelegate = null
    }
}

@Composable
actual fun rememberPhotoPicker(onPicked: (PickedPhoto?) -> Unit): () -> Unit {
    val latestOnPicked by rememberUpdatedState(onPicked)
    return remember {
        {
            dispatch_async(dispatch_get_main_queue()) {
                val presenter = findTopIosViewController()
                if (presenter == null) {
                    latestOnPicked(null)
                    return@dispatch_async
                }
                val config = PHPickerConfiguration().apply {
                    selectionLimit = 1
                    filter = PHPickerFilter.imagesFilter
                    preferredAssetRepresentationMode = PHPickerConfigurationAssetRepresentationModeCurrent
                }
                val delegate = PhPickerDelegate { latestOnPicked(it) }
                ActivePickerHolder.activeDelegate = delegate
                val picker = PHPickerViewController(configuration = config).apply {
                    this.delegate = delegate
                }
                presenter.presentViewController(picker, animated = true, completion = null)
            }
        }
    }
}

@Composable
actual fun rememberCameraPicker(onPicked: (PickedPhoto?) -> Unit): () -> Unit {
    val latestOnPicked by rememberUpdatedState(onPicked)
    return remember {
        {
            dispatch_async(dispatch_get_main_queue()) {
                val presenter = findTopIosViewController()
                val cameraAvailable = UIImagePickerController.isSourceTypeAvailable(
                    UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera,
                )
                if (presenter == null || !cameraAvailable) {
                    latestOnPicked(null)
                    return@dispatch_async
                }
                val delegate = ImagePickerDelegate { latestOnPicked(it) }
                ActivePickerHolder.activeDelegate = delegate
                val picker = UIImagePickerController().apply {
                    sourceType = UIImagePickerControllerSourceType.UIImagePickerControllerSourceTypeCamera
                    allowsEditing = false
                    this.delegate = delegate
                }
                presenter.presentViewController(picker, animated = true, completion = null)
            }
        }
    }
}

@Composable
actual fun rememberFilePicker(onPicked: (PickedFile?) -> Unit): () -> Unit {
    val latestOnPicked by rememberUpdatedState(onPicked)
    return remember {
        {
            dispatch_async(dispatch_get_main_queue()) {
                val presenter = findTopIosViewController()
                if (presenter == null) {
                    latestOnPicked(null)
                    return@dispatch_async
                }
                val delegate = DocumentPickerDelegate { latestOnPicked(it) }
                ActivePickerHolder.activeDelegate = delegate
                val picker = UIDocumentPickerViewController(
                    forOpeningContentTypes = listOf(UTTypeItem),
                    asCopy = true,
                ).apply {
                    allowsMultipleSelection = false
                    this.delegate = delegate
                }
                presenter.presentViewController(picker, animated = true, completion = null)
            }
        }
    }
}

@Composable
actual fun rememberFileOpener(): (PickedFile) -> Boolean = remember {
    { picked ->
        runCatching {
            val presenter = findTopIosViewController() ?: return@runCatching false
            val safeName = picked.name
                .replace(Regex("""[\\/:*?"<>|]"""), "_")
                .ifBlank { "file_${NSUUID().UUIDString()}" }
            val tempDir = NSTemporaryDirectory().trimEnd('/') + "/sbs_shared"
            NSFileManager.defaultManager.createDirectoryAtPath(
                tempDir,
                withIntermediateDirectories = true,
                attributes = null,
                error = null,
            )
            val fileUrl = NSURL.fileURLWithPath("$tempDir/$safeName")
            val written = picked.bytes.toPickerNSData().writeToURL(fileUrl, atomically = true)
            if (!written) return@runCatching false
            fileUrl.setResourceValue(
                NSNumber(bool = true),
                forKey = NSURLIsExcludedFromBackupKey,
                error = null,
            )
            val activityVc = UIActivityViewController(
                activityItems = listOf(fileUrl),
                applicationActivities = null,
            )
            activityVc.popoverPresentationController?.apply {
                sourceView = presenter.view
                sourceRect = presenter.view.bounds
            }
            dispatch_async(dispatch_get_main_queue()) {
                presenter.presentViewController(activityVc, animated = true, completion = null)
            }
            true
        }.getOrDefault(false)
    }
}

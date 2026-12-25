@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package ru.siriusbiotech.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap as SkiaBitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image as SkiaImage
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect as SkiaRect
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface as SkiaSurface
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.kCFAllocatorDefault
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Big
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSNumber
import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSURL
import platform.Foundation.NSURLComponents
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskDelegateProtocol
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.Foundation.timeIntervalSince1970
import platform.ImageIO.CGImageSourceCreateThumbnailAtIndex
import platform.ImageIO.CGImageSourceCreateWithData
import platform.ImageIO.kCGImageSourceCreateThumbnailFromImageAlways
import platform.ImageIO.kCGImageSourceCreateThumbnailWithTransform
import platform.ImageIO.kCGImageSourceShouldCacheImmediately
import platform.ImageIO.kCGImageSourceThumbnailMaxPixelSize
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationDidReceiveMemoryWarningNotification
import platform.darwin.NSObject
import platform.darwin.NSObjectProtocol
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.posix.memcpy
import kotlin.coroutines.resume
import kotlin.math.max
import kotlin.math.roundToInt

private const val MAX_CACHED_REMOTE_BITMAPS = 120
private const val MAX_CACHE_BYTES: Long = 32L * 1024L * 1024L
private const val MAX_SINGLE_CACHED_BITMAP_BYTES: Long = 8L * 1024L * 1024L
private const val MAX_REMOTE_IMAGE_BYTES = 12 * 1024 * 1024
private const val MAX_DECODED_IMAGE_SIDE_PX = 1024

/**
 * In-memory origin-bound Bearer token cache for remote media fetches.
 * Avoids synchronous Keychain IPC (`SecItemCopyMatching`) on the Main Thread during
 * recomposition; only populated on background `Dispatchers.IO` and invalidated immediately
 * on logout / cache clear ([IosRemoteBitmapCache.clear]) or HTTP 401.
 */
private object IosImageAuthCache {
    private const val TOKEN_CACHE_TTL_SEC = 15.0

    private val lock = NSRecursiveLock()
    private var loadedAtEpochSec: Double = 0.0
    private var cachedOrigin: String = ""
    private var cachedToken: String? = null

    fun invalidate() {
        lock.lock()
        try {
            loadedAtEpochSec = 0.0
            cachedOrigin = ""
            cachedToken = null
        } finally {
            lock.unlock()
        }
    }

    fun resolveBearerTokenForMediaUrl(rawUrl: String): String? {
        val targetOrigin = IosSecureSessionStore.extractOriginForBinding(rawUrl)
        if (targetOrigin.isEmpty()) return null

        val now = NSDate().timeIntervalSince1970
        lock.lock()
        try {
            val token = cachedToken
            if (!token.isNullOrBlank() && cachedOrigin.isNotEmpty() && (now - loadedAtEpochSec) < TOKEN_CACHE_TTL_SEC) {
                return if (cachedOrigin == targetOrigin) token else null
            }
        } finally {
            lock.unlock()
        }

        // Keychain lookup happens ONLY on cache miss and strictly off the Main Thread.
        val boundOrigin = IosSecureSessionStore.extractOriginForBinding(
            IosSecureSessionStore.shared.getBoundBaseUrl(),
        )
        val freshToken = if (boundOrigin.isNotEmpty()) {
            IosSecureSessionStore.shared.getAccessToken()
        } else {
            null
        }

        // Only cache non-empty tokens so logging in immediately picks up the new session.
        if (!freshToken.isNullOrBlank() && boundOrigin.isNotEmpty()) {
            val refreshedAt = NSDate().timeIntervalSince1970
            lock.lock()
            try {
                loadedAtEpochSec = refreshedAt
                cachedOrigin = boundOrigin
                cachedToken = freshToken
            } finally {
                lock.unlock()
            }
            return if (boundOrigin == targetOrigin) freshToken else null
        }
        return null
    }
}

private data class CachedBitmapEntry(
    val bitmap: ImageBitmap,
    val byteSize: Long,
)

internal object IosRemoteBitmapCache {
    private val lock = NSRecursiveLock()
    private val entries = LinkedHashMap<String, CachedBitmapEntry>()
    private var currentBytes: Long = 0L
    private var version: Long = 0L
    private val observedVersionState = mutableStateOf(0L)

    @Suppress("unused")
    private val memoryWarningObserver: NSObjectProtocol =
        NSNotificationCenter.defaultCenter.addObserverForName(
            name = UIApplicationDidReceiveMemoryWarningNotification,
            `object` = null,
            queue = null,
        ) { _ ->
            trimToBytes(0L)
        }

    @Suppress("unused")
    private val backgroundObserver: NSObjectProtocol =
        NSNotificationCenter.defaultCenter.addObserverForName(
            name = UIApplicationDidEnterBackgroundNotification,
            `object` = null,
            queue = null,
        ) { _ ->
            trimToBytes(MAX_CACHE_BYTES / 4L)
        }

    fun version(): Long {
        lock.lock()
        return try {
            version
        } finally {
            lock.unlock()
        }
    }

    fun observedVersion(): Long = observedVersionState.value

    fun get(key: String): ImageBitmap? {
        lock.lock()
        return try {
            val entry = entries.remove(key) ?: return null
            // Re-insert at tail to maintain true LRU ordering.
            entries[key] = entry
            entry.bitmap
        } finally {
            lock.unlock()
        }
    }

    fun put(key: String, bitmap: ImageBitmap) {
        putIfVersion(key = key, bitmap = bitmap, expectedVersion = null)
    }

    /**
     * Atomically stores [bitmap] in the LRU byte-bounded cache only if [expectedVersion]
     * (when non-null) still matches the current cache generation.
     *
     * @return `true` if the cache generation still matches (even if the bitmap was too large to retain),
     *         `false` if [clear] ran concurrently (e.g. during logout) and the fetch must be discarded.
     */
    fun putIfVersion(key: String, bitmap: ImageBitmap, expectedVersion: Long?): Boolean {
        val byteSize = estimateBitmapBytes(bitmap)
        lock.lock()
        try {
            if (expectedVersion != null && version != expectedVersion) {
                return false
            }
            if (byteSize > MAX_SINGLE_CACHED_BITMAP_BYTES) {
                return true
            }
            entries.remove(key)?.let { old ->
                currentBytes = (currentBytes - old.byteSize).coerceAtLeast(0L)
            }
            entries[key] = CachedBitmapEntry(bitmap = bitmap, byteSize = byteSize)
            currentBytes += byteSize
            evictLocked(maxBytes = MAX_CACHE_BYTES, maxCount = MAX_CACHED_REMOTE_BITMAPS)
            return true
        } finally {
            lock.unlock()
        }
    }

    fun clear() {
        IosImageAuthCache.invalidate()
        val newVersion: Long
        lock.lock()
        try {
            version++
            newVersion = version
            entries.clear()
            currentBytes = 0L
        } finally {
            lock.unlock()
        }
        dispatch_async(dispatch_get_main_queue()) {
            observedVersionState.value = newVersion
        }
    }

    private fun trimToBytes(maxBytes: Long) {
        lock.lock()
        try {
            if (maxBytes <= 0L) {
                entries.clear()
                currentBytes = 0L
            } else {
                evictLocked(maxBytes = maxBytes, maxCount = MAX_CACHED_REMOTE_BITMAPS)
            }
        } finally {
            lock.unlock()
        }
    }

    private fun evictLocked(maxBytes: Long, maxCount: Int) {
        val iter = entries.entries.iterator()
        while ((entries.size > maxCount || currentBytes > maxBytes) && iter.hasNext()) {
            val oldest = iter.next()
            currentBytes = (currentBytes - oldest.value.byteSize).coerceAtLeast(0L)
            iter.remove()
        }
    }

    private fun estimateBitmapBytes(bitmap: ImageBitmap): Long =
        max(1L, bitmap.width.toLong() * bitmap.height.toLong() * 4L)
}

/**
 * Decodes [raw] encoded image bytes downsampled to at most [maxSidePx] along the longest edge.
 *
 * Uses Apple ImageIO's subsampled thumbnail decoder first so multi-megapixel photos never
 * allocate a full-resolution RGBA buffer in RAM, with a Skia raster-surface downsampling
 * fallback for formats ImageIO cannot thumbnail.
 */
private fun decodeDownsampledImageBitmap(
    raw: ByteArray,
    maxSidePx: Int = MAX_DECODED_IMAGE_SIDE_PX,
): ImageBitmap? {
    if (raw.isEmpty()) return null
    decodeViaImageIo(raw, maxSidePx)?.let { return it }
    return decodeViaSkia(raw, maxSidePx)
}

private fun decodeViaImageIo(raw: ByteArray, maxSidePx: Int): ImageBitmap? = runCatching {
    val cfData = raw.usePinned { pinned ->
        CFDataCreate(kCFAllocatorDefault, pinned.addressOf(0).reinterpret<UByteVar>(), raw.size.toLong())
    } ?: return@runCatching null
    try {
        val source = CGImageSourceCreateWithData(cfData, null) ?: return@runCatching null
        try {
            val options = CFDictionaryCreateMutable(
                kCFAllocatorDefault,
                4,
                kCFTypeDictionaryKeyCallBacks.ptr,
                kCFTypeDictionaryValueCallBacks.ptr,
            ) ?: return@runCatching null
            val maxSizeRef = CFBridgingRetain(NSNumber(int = maxSidePx))
            try {
                CFDictionaryAddValue(options, kCGImageSourceCreateThumbnailFromImageAlways, kCFBooleanTrue)
                CFDictionaryAddValue(options, kCGImageSourceCreateThumbnailWithTransform, kCFBooleanTrue)
                CFDictionaryAddValue(options, kCGImageSourceShouldCacheImmediately, kCFBooleanTrue)
                if (maxSizeRef != null) {
                    CFDictionaryAddValue(options, kCGImageSourceThumbnailMaxPixelSize, maxSizeRef)
                }

                val cgImage = CGImageSourceCreateThumbnailAtIndex(source, 0uL, options)
                    ?: return@runCatching null
                try {
                    val width = CGImageGetWidth(cgImage).toInt()
                    val height = CGImageGetHeight(cgImage).toInt()
                    if (width <= 0 || height <= 0) return@runCatching null
                    val rowBytes = width * 4
                    val byteCount = width.toLong() * height.toLong() * 4L
                    if (byteCount <= 0L || byteCount > MAX_SINGLE_CACHED_BITMAP_BYTES * 2L) {
                        return@runCatching null
                    }
                    val pixels = ByteArray(byteCount.toInt())
                    val colorSpace = CGColorSpaceCreateDeviceRGB() ?: return@runCatching null
                    try {
                        val bitmapInfo = CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value or
                            kCGBitmapByteOrder32Big
                        val drawn = pixels.usePinned { pinned ->
                            val ctx = CGBitmapContextCreate(
                                data = pinned.addressOf(0),
                                width = width.toULong(),
                                height = height.toULong(),
                                bitsPerComponent = 8uL,
                                bytesPerRow = rowBytes.toULong(),
                                space = colorSpace,
                                bitmapInfo = bitmapInfo,
                            ) ?: return@usePinned false
                            try {
                                CGContextDrawImage(
                                    ctx,
                                    CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()),
                                    cgImage,
                                )
                                true
                            } finally {
                                CGContextRelease(ctx)
                            }
                        }
                        if (!drawn) return@runCatching null
                    } finally {
                        CGColorSpaceRelease(colorSpace)
                    }

                    val skiaBitmap = SkiaBitmap()
                    val info = ImageInfo(width, height, ColorType.RGBA_8888, ColorAlphaType.PREMUL)
                    if (!skiaBitmap.installPixels(info, pixels, rowBytes)) {
                        return@runCatching null
                    }
                    skiaBitmap.asComposeImageBitmap()
                } finally {
                    CGImageRelease(cgImage)
                }
            } finally {
                CFRelease(options)
                if (maxSizeRef != null) CFRelease(maxSizeRef)
            }
        } finally {
            CFRelease(source)
        }
    } finally {
        CFRelease(cfData)
    }
}.getOrNull()

private fun decodeViaSkia(raw: ByteArray, maxSidePx: Int): ImageBitmap? = runCatching {
    val src = SkiaImage.makeFromEncoded(raw)
    try {
        val w = src.width
        val h = src.height
        if (w <= 0 || h <= 0) return@runCatching null
        val longest = max(w, h)
        if (longest <= maxSidePx) {
            return@runCatching src.toComposeImageBitmap()
        }
        val scale = maxSidePx.toDouble() / longest.toDouble()
        val targetW = max(1, (w * scale).roundToInt())
        val targetH = max(1, (h * scale).roundToInt())
        val surface = SkiaSurface.makeRasterN32Premul(targetW, targetH)
        try {
            surface.canvas.drawImageRect(
                image = src,
                src = SkiaRect.makeXYWH(0f, 0f, w.toFloat(), h.toFloat()),
                dst = SkiaRect.makeXYWH(0f, 0f, targetW.toFloat(), targetH.toFloat()),
                samplingMode = SamplingMode.LINEAR,
                paint = null,
                strict = true,
            )
            val snapshot = surface.makeImageSnapshot()
            try {
                snapshot.toComposeImageBitmap()
            } finally {
                snapshot.close()
            }
        } finally {
            surface.close()
        }
    } finally {
        src.close()
    }
}.getOrNull()

private class NoRedirectImageDelegate : NSObject(), NSURLSessionTaskDelegateProtocol {
    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        willPerformHTTPRedirection: NSHTTPURLResponse,
        newRequest: NSURLRequest,
        completionHandler: (NSURLRequest?) -> Unit,
    ) {
        // Never forward Bearer Authorization header across HTTP redirects (BT-I-006).
        completionHandler(null)
    }
}

private data class IosImageFetchResult(
    val bytes: ByteArray? = null,
    val statusCode: Int = 0,
)

private object IosImageHttpClient {
    private val noRedirectDelegate = NoRedirectImageDelegate()

    // Ephemeral session avoids persisting authenticated /media/avatars/* on disk (BT-I-002 / BT-I-007).
    private val protectedSession: NSURLSession by lazy {
        val config = NSURLSessionConfiguration.ephemeralSessionConfiguration().apply {
            timeoutIntervalForRequest = 10.0
            timeoutIntervalForResource = 20.0
            URLCache = null
            HTTPCookieStorage = null
            HTTPShouldSetCookies = false
        }
        NSURLSession.sessionWithConfiguration(config, delegate = noRedirectDelegate, delegateQueue = null)
    }

    private val publicSession: NSURLSession by lazy {
        val config = NSURLSessionConfiguration.defaultSessionConfiguration().apply {
            timeoutIntervalForRequest = 10.0
            timeoutIntervalForResource = 20.0
        }
        NSURLSession.sessionWithConfiguration(config)
    }

    fun isProtectedMediaUrl(rawUrl: String): Boolean {
        val path = NSURLComponents(string = rawUrl).path.orEmpty()
        return path.startsWith("/media/avatars/") ||
            path.startsWith("/media/") ||
            path.startsWith("/api/v1/")
    }

    suspend fun fetchBytes(rawUrl: String, bearerToken: String?): IosImageFetchResult {
        val nsUrl = NSURL(string = rawUrl) ?: return IosImageFetchResult()
        val isProtected = !bearerToken.isNullOrBlank()
        val request = NSMutableURLRequest.requestWithURL(nsUrl).apply {
            setHTTPMethod("GET")
            setTimeoutInterval(10.0)
            setValue("image/*", forHTTPHeaderField = "Accept")
            if (isProtected) {
                setCachePolicy(NSURLRequestReloadIgnoringLocalCacheData)
                setValue("Bearer $bearerToken", forHTTPHeaderField = "Authorization")
                setValue("no-store", forHTTPHeaderField = "Cache-Control")
            }
        }
        val session = if (isProtected) protectedSession else publicSession

        return suspendCancellableCoroutine { cont ->
            val task = session.dataTaskWithRequest(request) { data: NSData?, response, error: NSError? ->
                if (!cont.isActive) return@dataTaskWithRequest
                if (error != null || data == null) {
                    cont.resume(IosImageFetchResult())
                    return@dataTaskWithRequest
                }
                val http = response as? NSHTTPURLResponse
                val status = http?.statusCode?.toInt() ?: 0
                if (status !in 200..299) {
                    cont.resume(IosImageFetchResult(statusCode = status))
                    return@dataTaskWithRequest
                }
                val len = data.length.toInt()
                if (len <= 0 || len > MAX_REMOTE_IMAGE_BYTES) {
                    cont.resume(IosImageFetchResult(statusCode = status))
                    return@dataTaskWithRequest
                }
                val ptr = data.bytes
                if (ptr == null) {
                    cont.resume(IosImageFetchResult(statusCode = status))
                    return@dataTaskWithRequest
                }
                val bytes = ByteArray(len)
                bytes.usePinned { pinned ->
                    memcpy(pinned.addressOf(0), ptr, data.length)
                }
                cont.resume(IosImageFetchResult(bytes = bytes, statusCode = status))
            }
            cont.invokeOnCancellation { task.cancel() }
            task.resume()
        }
    }
}

@Composable
actual fun rememberImageBitmap(bytes: ByteArray?): ImageBitmap? = remember(bytes) {
    bytes?.takeIf { it.isNotEmpty() }?.let { data ->
        decodeDownsampledImageBitmap(data)
    }
}

@Composable
actual fun rememberRemoteBitmap(url: String): ImageBitmap? {
    val cleanUrl = url.trim()
    val isProtected = remember(cleanUrl) {
        cleanUrl.isNotEmpty() && IosImageHttpClient.isProtectedMediaUrl(cleanUrl)
    }
    val cacheKey = if (isProtected) "$cleanUrl#auth" else cleanUrl
    val cacheVersion = IosRemoteBitmapCache.observedVersion()

    val bitmap by produceState<ImageBitmap?>(
        initialValue = if (cleanUrl.isEmpty()) null else IosRemoteBitmapCache.get(cacheKey),
        key1 = cacheKey,
        key2 = cacheVersion,
    ) {
        if (cleanUrl.isEmpty()) {
            value = null
            return@produceState
        }
        IosRemoteBitmapCache.get(cacheKey)?.let {
            value = it
            return@produceState
        }
        val versionBeforeFetch = IosRemoteBitmapCache.version()
        val raw = withContext(Dispatchers.IO) {
            val initialToken = if (isProtected) {
                IosImageAuthCache.resolveBearerTokenForMediaUrl(cleanUrl)
            } else {
                null
            }
            var result = IosImageHttpClient.fetchBytes(cleanUrl, initialToken)
            if (isProtected && result.statusCode == 401 && !initialToken.isNullOrBlank()) {
                // Token may have been rotated/refreshed in Keychain; refresh in-memory cache once.
                IosImageAuthCache.invalidate()
                val refreshedToken = IosImageAuthCache.resolveBearerTokenForMediaUrl(cleanUrl)
                if (!refreshedToken.isNullOrBlank() && refreshedToken != initialToken) {
                    result = IosImageHttpClient.fetchBytes(cleanUrl, refreshedToken)
                }
            }
            result.bytes
        }
        if (IosRemoteBitmapCache.version() != versionBeforeFetch) {
            value = null
            return@produceState
        }
        val decoded = if (raw != null && raw.isNotEmpty()) {
            withContext(Dispatchers.Default) {
                decodeDownsampledImageBitmap(raw)
            }
        } else {
            null
        }
        if (decoded != null) {
            val stillCurrent = IosRemoteBitmapCache.putIfVersion(
                key = cacheKey,
                bitmap = decoded,
                expectedVersion = versionBeforeFetch,
            )
            value = if (stillCurrent) decoded else null
        } else {
            value = null
        }
    }
    return bitmap
}

@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package ru.siriusbiotech.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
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
import platform.darwin.NSObject
import platform.posix.memcpy
import kotlin.coroutines.resume

private const val MAX_CACHED_REMOTE_BITMAPS = 200
private const val MAX_REMOTE_IMAGE_BYTES = 12 * 1024 * 1024

internal object IosRemoteBitmapCache {
    private val lock = NSRecursiveLock()
    private val entries = LinkedHashMap<String, ImageBitmap>()

    fun get(key: String): ImageBitmap? {
        lock.lock()
        return try {
            entries[key]
        } finally {
            lock.unlock()
        }
    }

    fun put(key: String, bitmap: ImageBitmap) {
        lock.lock()
        try {
            if (entries.size >= MAX_CACHED_REMOTE_BITMAPS && !entries.containsKey(key)) {
                val oldestKey = entries.keys.firstOrNull()
                if (oldestKey != null) entries.remove(oldestKey)
            }
            entries[key] = bitmap
        } finally {
            lock.unlock()
        }
    }

    fun clear() {
        lock.lock()
        try {
            entries.clear()
        } finally {
            lock.unlock()
        }
    }
}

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

    suspend fun fetchBytes(rawUrl: String, bearerToken: String?): ByteArray? {
        val nsUrl = NSURL(string = rawUrl) ?: return null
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
                    cont.resume(null)
                    return@dataTaskWithRequest
                }
                val http = response as? NSHTTPURLResponse
                val status = http?.statusCode?.toInt() ?: 0
                if (status !in 200..299) {
                    cont.resume(null)
                    return@dataTaskWithRequest
                }
                val len = data.length.toInt()
                if (len <= 0 || len > MAX_REMOTE_IMAGE_BYTES) {
                    cont.resume(null)
                    return@dataTaskWithRequest
                }
                val ptr = data.bytes
                if (ptr == null) {
                    cont.resume(null)
                    return@dataTaskWithRequest
                }
                val bytes = ByteArray(len)
                bytes.usePinned { pinned ->
                    memcpy(pinned.addressOf(0), ptr, data.length)
                }
                cont.resume(bytes)
            }
            cont.invokeOnCancellation { task.cancel() }
            task.resume()
        }
    }
}

@Composable
actual fun rememberImageBitmap(bytes: ByteArray?): ImageBitmap? = remember(bytes) {
    bytes?.takeIf { it.isNotEmpty() }?.let { data ->
        runCatching { SkiaImage.makeFromEncoded(data).toComposeImageBitmap() }.getOrNull()
    }
}

@Composable
actual fun rememberRemoteBitmap(url: String): ImageBitmap? {
    val cleanUrl = url.trim()
    val bearerToken = if (cleanUrl.isNotEmpty() && IosImageHttpClient.isProtectedMediaUrl(cleanUrl)) {
        IosSecureSessionStore.shared.bearerTokenForMediaUrl(cleanUrl)
    } else {
        null
    }
    val cacheKey = if (bearerToken != null) "$cleanUrl#auth" else cleanUrl

    val bitmap by produceState<ImageBitmap?>(
        initialValue = if (cleanUrl.isEmpty()) null else IosRemoteBitmapCache.get(cacheKey),
        key1 = cacheKey,
        key2 = bearerToken,
    ) {
        if (cleanUrl.isEmpty()) {
            value = null
            return@produceState
        }
        IosRemoteBitmapCache.get(cacheKey)?.let {
            value = it
            return@produceState
        }
        val raw = IosImageHttpClient.fetchBytes(cleanUrl, bearerToken)
        val decoded = if (raw != null && raw.isNotEmpty()) {
            withContext(Dispatchers.Default) {
                runCatching { SkiaImage.makeFromEncoded(raw).toComposeImageBitmap() }.getOrNull()
            }
        } else {
            null
        }
        if (decoded != null) {
            IosRemoteBitmapCache.put(cacheKey, decoded)
        }
        value = decoded
    }
    return bitmap
}

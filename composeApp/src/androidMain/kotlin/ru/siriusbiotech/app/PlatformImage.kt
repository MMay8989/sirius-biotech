package ru.siriusbiotech.app

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

private const val MAX_CACHED_REMOTE_BITMAPS = 128
private const val MAX_REMOTE_IMAGE_BYTES = 12 * 1024 * 1024
private const val MAX_DECODED_IMAGE_DIMENSION_PX = 1024
private const val MIN_BITMAP_CACHE_BYTES = 8L * 1024L * 1024L
private const val MAX_BITMAP_CACHE_BYTES = 32L * 1024L * 1024L

/**
 * Origin-scoped authentication provider for protected remote images (such as `/media/avatars/`).
 * Attaches `Authorization: Bearer <token>` ONLY when the request URL matches the configured
 * API origin (scheme + host + effective port).
 */
object RemoteImageAuth {
    @Volatile
    private var baseUrlProvider: (() -> String)? = null

    @Volatile
    private var tokenProvider: (() -> String?)? = null

    fun configure(baseUrlProvider: () -> String, tokenProvider: () -> String?) {
        this.baseUrlProvider = baseUrlProvider
        this.tokenProvider = tokenProvider
    }

    fun bearerTokenFor(requestUrl: String): String? {
        val cleanUrl = requestUrl.trim()
        if (cleanUrl.isEmpty()) return null
        val baseUrl = runCatching { baseUrlProvider?.invoke() }.getOrNull()?.trim().orEmpty()
        if (baseUrl.isEmpty()) return null
        if (!matchesOrigin(cleanUrl, baseUrl)) return null
        return runCatching { tokenProvider?.invoke() }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun matchesOrigin(requestUrl: String, baseUrl: String): Boolean {
        val req = runCatching { URL(requestUrl) }.getOrNull() ?: return false
        val base = runCatching { URL(baseUrl) }.getOrNull() ?: return false
        if (!req.userInfo.isNullOrBlank() || !base.userInfo.isNullOrBlank()) return false
        val reqScheme = req.protocol?.lowercase().orEmpty()
        val baseScheme = base.protocol?.lowercase().orEmpty()
        if ((reqScheme != "https" && reqScheme != "http") || reqScheme != baseScheme) return false
        val reqHost = req.host?.trim()?.lowercase().orEmpty()
        val baseHost = base.host?.trim()?.lowercase().orEmpty()
        if (reqHost.isEmpty() || reqHost != baseHost) return false
        return effectivePort(reqScheme, req.port) == effectivePort(baseScheme, base.port)
    }

    private fun effectivePort(scheme: String, port: Int): Int = when {
        port > 0 -> port
        scheme == "https" -> 443
        scheme == "http" -> 80
        else -> -1
    }
}

private object RemoteBitmapCache {
    private class Entry(val image: ImageBitmap, val byteCount: Int)

    private val lock = Any()
    private val maxCacheBytes: Long = (Runtime.getRuntime().maxMemory() / 8L)
        .coerceIn(MIN_BITMAP_CACHE_BYTES, MAX_BITMAP_CACHE_BYTES)
    private val entries = LinkedHashMap<String, Entry>(64, 0.75f, true)
    private var currentBytes: Long = 0L

    private val _versionFlow = MutableStateFlow(0L)
    val versionFlow: StateFlow<Long> = _versionFlow.asStateFlow()

    private val memoryCallbacksRegistered = AtomicBoolean(false)

    fun version(): Long = _versionFlow.value

    fun get(key: String): ImageBitmap? = synchronized(lock) { entries[key]?.image }

    fun put(key: String, bitmap: ImageBitmap, byteCount: Int) {
        val size = byteCount.coerceAtLeast(1)
        if (size > maxCacheBytes / 2L) return
        synchronized(lock) {
            entries.remove(key)?.let { old ->
                currentBytes = (currentBytes - old.byteCount).coerceAtLeast(0L)
            }
            val it = entries.entries.iterator()
            while (it.hasNext() && (currentBytes + size > maxCacheBytes || entries.size >= MAX_CACHED_REMOTE_BITMAPS)) {
                val evicted = it.next().value
                it.remove()
                currentBytes = (currentBytes - evicted.byteCount).coerceAtLeast(0L)
            }
            if (currentBytes + size <= maxCacheBytes) {
                entries[key] = Entry(bitmap, size)
                currentBytes += size
            }
        }
    }

    fun trimToBytes(targetBytes: Long) {
        val limit = targetBytes.coerceAtLeast(0L)
        synchronized(lock) {
            if (limit == 0L) {
                entries.clear()
                currentBytes = 0L
                return
            }
            val it = entries.entries.iterator()
            while (currentBytes > limit && it.hasNext()) {
                val removed = it.next().value
                it.remove()
                currentBytes = (currentBytes - removed.byteCount).coerceAtLeast(0L)
            }
        }
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
            currentBytes = 0L
        }
        _versionFlow.update { it + 1L }
    }

    fun ensureMemoryCallbacksRegistered(context: Context) {
        if (!memoryCallbacksRegistered.compareAndSet(false, true)) return
        val appCtx = context.applicationContext ?: return
        appCtx.registerComponentCallbacks(
            object : ComponentCallbacks2 {
                @Suppress("DEPRECATION")
                override fun onTrimMemory(level: Int) {
                    when {
                        level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> trimToBytes(0L)
                        level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                            level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> trimToBytes(maxCacheBytes / 2L)
                    }
                }

                override fun onConfigurationChanged(newConfig: Configuration) = Unit

                @Deprecated("Deprecated in Java")
                @Suppress("DEPRECATION")
                override fun onLowMemory() {
                    trimToBytes(0L)
                }
            },
        )
    }
}

fun clearRemoteBitmapCache() {
    RemoteBitmapCache.clear()
}

private fun readBoundedImageBytes(stream: InputStream, maxBytes: Int): ByteArray? {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val read = stream.read(buffer)
        if (read < 0) break
        total += read
        if (total > maxBytes) return null
        output.write(buffer, 0, read)
    }
    return output.toByteArray().takeIf { it.isNotEmpty() }
}

private fun decodeBoundedBitmap(
    raw: ByteArray,
    maxDimensionPx: Int = MAX_DECODED_IMAGE_DIMENSION_PX,
): Pair<ImageBitmap, Int>? {
    if (raw.isEmpty()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
    val srcW = bounds.outWidth
    val srcH = bounds.outHeight
    if (srcW <= 0 || srcH <= 0) return null
    var sampleSize = 1
    while ((srcW / sampleSize) > maxDimensionPx || (srcH / sampleSize) > maxDimensionPx) {
        sampleSize *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size, decodeOpts) ?: return null
    val byteCount = decoded.allocationByteCount.coerceAtLeast(decoded.rowBytes * decoded.height)
    return decoded.asImageBitmap() to byteCount
}

@Composable
actual fun rememberImageBitmap(bytes: ByteArray?): ImageBitmap? = remember(bytes) {
    bytes?.takeIf { it.isNotEmpty() }?.let { data ->
        runCatching { decodeBoundedBitmap(data)?.first }.getOrNull()
    }
}

@Composable
actual fun rememberRemoteBitmap(url: String): ImageBitmap? {
    val cleanUrl = url.trim()
    val cacheVersion by RemoteBitmapCache.versionFlow.collectAsState()
    val context = LocalContext.current
    RemoteBitmapCache.ensureMemoryCallbacksRegistered(context)

    val bitmap by produceState<ImageBitmap?>(
        initialValue = if (cleanUrl.isEmpty()) null else RemoteBitmapCache.get(cleanUrl),
        key1 = cleanUrl,
        key2 = cacheVersion,
    ) {
        if (cleanUrl.isEmpty()) {
            value = null
            return@produceState
        }
        val cached = RemoteBitmapCache.get(cleanUrl)
        if (cached != null) {
            value = cached
            return@produceState
        }
        // Reset stale bitmap immediately on URL change or cache invalidation (login/logout/account switch).
        value = null
        val versionBeforeFetch = RemoteBitmapCache.version()
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val bearerToken = RemoteImageAuth.bearerTokenFor(cleanUrl)
                val connection = (URL(cleanUrl).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5000
                    readTimeout = 10000
                    useCaches = false
                    instanceFollowRedirects = false
                    setRequestProperty("Accept", "image/*")
                    setRequestProperty("Cache-Control", if (bearerToken != null) "no-store" else "no-cache")
                    if (bearerToken != null) {
                        setRequestProperty("Authorization", "Bearer $bearerToken")
                    }
                }
                try {
                    if (connection.responseCode !in 200..299) return@runCatching null
                    val contentLength = connection.contentLengthLong
                    if (contentLength > MAX_REMOTE_IMAGE_BYTES) return@runCatching null
                    val raw = connection.inputStream.use { stream ->
                        readBoundedImageBytes(stream, MAX_REMOTE_IMAGE_BYTES)
                    } ?: return@runCatching null
                    decodeBoundedBitmap(raw)
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()
        }
        if (loaded != null && RemoteBitmapCache.version() == versionBeforeFetch) {
            RemoteBitmapCache.put(cleanUrl, loaded.first, loaded.second)
            value = loaded.first
        } else {
            value = null
        }
    }
    return bitmap
}

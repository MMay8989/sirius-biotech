package ru.siriusbiotech.app

import android.graphics.BitmapFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicLong

private const val MAX_CACHED_REMOTE_BITMAPS = 200
private const val MAX_REMOTE_IMAGE_BYTES = 12 * 1024 * 1024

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
    private val lock = Any()
    private val entries = LinkedHashMap<String, ImageBitmap>(64, 0.75f, true)
    private val cacheVersion = AtomicLong(0L)

    fun version(): Long = cacheVersion.get()

    fun get(key: String): ImageBitmap? = synchronized(lock) { entries[key] }

    fun put(key: String, bitmap: ImageBitmap) {
        synchronized(lock) {
            if (entries.size >= MAX_CACHED_REMOTE_BITMAPS && !entries.containsKey(key)) {
                val oldestKey = entries.keys.firstOrNull()
                if (oldestKey != null) entries.remove(oldestKey)
            }
            entries[key] = bitmap
        }
    }

    fun clear() {
        synchronized(lock) {
            cacheVersion.incrementAndGet()
            entries.clear()
        }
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

@Composable
actual fun rememberImageBitmap(bytes: ByteArray?): ImageBitmap? = remember(bytes) {
    bytes?.takeIf { it.isNotEmpty() }?.let { data ->
        runCatching { BitmapFactory.decodeByteArray(data, 0, data.size)?.asImageBitmap() }.getOrNull()
    }
}

@Composable
actual fun rememberRemoteBitmap(url: String): ImageBitmap? {
    val cleanUrl = url.trim()
    val cacheVersion = RemoteBitmapCache.version()
    val bitmap by produceState<ImageBitmap?>(
        initialValue = if (cleanUrl.isEmpty()) null else RemoteBitmapCache.get(cleanUrl),
        key1 = cleanUrl,
        key2 = cacheVersion,
    ) {
        if (cleanUrl.isEmpty()) {
            value = null
            return@produceState
        }
        RemoteBitmapCache.get(cleanUrl)?.let {
            value = it
            return@produceState
        }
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
                    BitmapFactory.decodeByteArray(raw, 0, raw.size)?.asImageBitmap()
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()
        }
        if (loaded != null && RemoteBitmapCache.version() == versionBeforeFetch) {
            RemoteBitmapCache.put(cleanUrl, loaded)
            value = loaded
        } else if (RemoteBitmapCache.version() != versionBeforeFetch) {
            value = null
        } else {
            value = null
        }
    }
    return bitmap
}

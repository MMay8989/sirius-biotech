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
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

private object RemoteBitmapCache {
    val values = ConcurrentHashMap<String, ImageBitmap>()
}

@Composable
actual fun rememberImageBitmap(bytes: ByteArray?): ImageBitmap? = remember(bytes) {
    bytes?.let { data ->
        runCatching { BitmapFactory.decodeByteArray(data, 0, data.size)?.asImageBitmap() }.getOrNull()
    }
}

@Composable
actual fun rememberRemoteBitmap(url: String): ImageBitmap? {
    val bitmap by produceState<ImageBitmap?>(
        initialValue = if (url.isBlank()) null else RemoteBitmapCache.values[url],
        key1 = url,
    ) {
        if (url.isBlank()) {
            value = null
            return@produceState
        }
        RemoteBitmapCache.values[url]?.let {
            value = it
            return@produceState
        }
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 10000
                    useCaches = true
                    setRequestProperty("Accept", "image/*")
                }
                try {
                    connection.inputStream.use { stream ->
                        BitmapFactory.decodeStream(stream)?.asImageBitmap()
                    }
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()
        }
        if (loaded != null) RemoteBitmapCache.values[url] = loaded
        value = loaded
    }
    return bitmap
}

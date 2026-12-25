@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package ru.siriusbiotech.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Image as SkiaImage
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSRecursiveLock
import platform.Foundation.dataWithContentsOfFile
import platform.posix.memcpy

/**
 * Loads Sirius.Biotech Floor-2 map binary & JSON assets from `NSBundle.mainBundle`:
 * - `floor2.bin`
 * - `nav2.u16`
 * - `meta.json`
 * - `places.json`
 * - `event-map.json`
 * (plus optional `stairs.json`, `walked.json`, and `map_venue_2027` raster fallback).
 *
 * Searches both flattened bundle root and nested resource directories (`map`, `assets/map`,
 * `Resources/map`, `venue`) so Xcode groups and folder references both resolve seamlessly.
 */
object IosMapAssets {
    private val lock = NSRecursiveLock()
    private val bytesCache = HashMap<String, ByteArray>()
    private var cachedBaseBitmap: ImageBitmap? = null
    private var attemptedBaseBitmap = false

    private val mapSubdirs = listOf<String?>(
        null,
        "map",
        "assets/map",
        "Assets/map",
        "Resources/map",
        "venue",
        "assets/venue",
        "Assets/venue",
        "drawable-nodpi",
    )

    fun loadFloor2Bin(): ByteArray? = loadBytes("floor2.bin")

    fun loadNav2U16(): ByteArray? = loadBytes("nav2.u16")

    fun loadMetaJson(): String? = loadText("meta.json")

    fun loadPlacesJson(): String? = loadText("places.json")

    fun loadEventMapJson(): String? = loadText("event-map.json")

    fun loadStairsJson(): String? = loadText("stairs.json")

    fun loadWalkedJson(): String? = loadText("walked.json")

    fun loadText(relativePath: String): String? = loadBytes(relativePath)?.decodeToString()

    fun loadBytes(relativePath: String): ByteArray? {
        val clean = relativePath.trim().trimStart('/')
        if (clean.isEmpty()) return null
        lock.lock()
        try {
            bytesCache[clean]?.let { return it }
        } finally {
            lock.unlock()
        }

        val loaded = resolveBundlePath(clean)?.let(::readFileBytes)
        if (loaded != null) {
            lock.lock()
            try {
                bytesCache[clean] = loaded
            } finally {
                lock.unlock()
            }
        }
        return loaded
    }

    fun loadMapBaseBitmap(): ImageBitmap? {
        lock.lock()
        try {
            if (attemptedBaseBitmap) return cachedBaseBitmap
        } finally {
            lock.unlock()
        }

        val candidates = listOf(
            "map_venue_2027.webp",
            "map_venue_2027.png",
            "biotech-floor2-fused.png",
        )
        var decoded: ImageBitmap? = null
        for (name in candidates) {
            val raw = loadBytes(name) ?: continue
            decoded = runCatching { SkiaImage.makeFromEncoded(raw).toComposeImageBitmap() }.getOrNull()
            if (decoded != null) break
        }

        lock.lock()
        try {
            cachedBaseBitmap = decoded
            attemptedBaseBitmap = true
        } finally {
            lock.unlock()
        }
        return decoded
    }

    private fun resolveBundlePath(relativePath: String): String? {
        val bundle = NSBundle.mainBundle
        val slashIdx = relativePath.lastIndexOf('/')
        val explicitDir = if (slashIdx > 0) relativePath.substring(0, slashIdx) else null
        val fileName = if (slashIdx >= 0) relativePath.substring(slashIdx + 1) else relativePath
        val dotIdx = fileName.lastIndexOf('.')
        val baseName = if (dotIdx > 0) fileName.substring(0, dotIdx) else fileName
        val ext = if (dotIdx > 0 && dotIdx < fileName.length - 1) fileName.substring(dotIdx + 1) else null

        val dirsToTry = LinkedHashSet<String?>()
        if (explicitDir != null) {
            dirsToTry.add(explicitDir)
            dirsToTry.add("assets/$explicitDir")
            dirsToTry.add("Assets/$explicitDir")
            dirsToTry.add("Resources/$explicitDir")
        }
        dirsToTry.addAll(mapSubdirs)

        for (dir in dirsToTry) {
            val found = if (dir == null) {
                bundle.pathForResource(baseName, ofType = ext)
            } else {
                bundle.pathForResource(baseName, ofType = ext, inDirectory = dir)
            }
            if (found != null) return found
        }
        return null
    }

    private fun readFileBytes(path: String): ByteArray? {
        val data = NSData.dataWithContentsOfFile(path) ?: return null
        val len = data.length.toInt()
        if (len <= 0) return ByteArray(0)
        val ptr = data.bytes ?: return null
        val out = ByteArray(len)
        out.usePinned { pinned ->
            memcpy(pinned.addressOf(0), ptr, data.length)
        }
        return out
    }
}

@Composable
actual fun rememberMapBaseBitmap(): ImageBitmap? = remember {
    IosMapAssets.loadMapBaseBitmap()
}

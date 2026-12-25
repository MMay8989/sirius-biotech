@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package ru.siriusbiotech.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.Image as SkiaImage
import platform.Foundation.NSBundle
import platform.Foundation.NSData
import platform.Foundation.NSRecursiveLock
import platform.Foundation.dataWithContentsOfFile
import platform.posix.memcpy
import ru.siriusbiotech.app.design.SiriusColors
import ru.siriusbiotech.app.design.WireText

private object IosBrandAssetCache {
    private val lock = NSRecursiveLock()
    private val bitmaps = HashMap<String, ImageBitmap>()
    private val misses = HashSet<String>()

    private val candidateSubdirs = listOf<String?>(
        null,
        "Assets",
        "Resources",
        "Brand",
        "brand",
        "drawable-nodpi",
        "drawable",
    )

    fun loadBitmap(name: String, extensions: List<String> = listOf("png", "webp", "jpg")): ImageBitmap? {
        val key = "$name:${extensions.joinToString(",")}"
        lock.lock()
        try {
            bitmaps[key]?.let { return it }
            if (key in misses) return null
        } finally {
            lock.unlock()
        }

        val bytes = readBundleBytes(name, extensions)
        val decoded = bytes?.let { raw ->
            runCatching { SkiaImage.makeFromEncoded(raw).toComposeImageBitmap() }.getOrNull()
        }

        lock.lock()
        try {
            if (decoded != null) {
                bitmaps[key] = decoded
            } else {
                misses.add(key)
            }
        } finally {
            lock.unlock()
        }
        return decoded
    }

    private fun readBundleBytes(name: String, extensions: List<String>): ByteArray? {
        val bundle = NSBundle.mainBundle
        for (ext in extensions) {
            for (subdir in candidateSubdirs) {
                val path = if (subdir == null) {
                    bundle.pathForResource(name, ofType = ext)
                } else {
                    bundle.pathForResource(name, ofType = ext, inDirectory = subdir)
                } ?: continue
                val data = NSData.dataWithContentsOfFile(path) ?: continue
                val len = data.length.toInt()
                if (len <= 0) continue
                val ptr = data.bytes ?: continue
                val out = ByteArray(len)
                out.usePinned { pinned ->
                    memcpy(pinned.addressOf(0), ptr, data.length)
                }
                return out
            }
        }
        return null
    }
}

@Composable
actual fun FederalLogo(modifier: Modifier, width: Dp) {
    val bitmap = remember { IosBrandAssetCache.loadBitmap("federal_territory_white") }
    val sized = modifier.width(width).aspectRatio(728f / 324f)
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "Федеральная территория «Сириус»",
            modifier = sized,
            contentScale = ContentScale.Fit,
        )
    } else {
        Box(modifier = sized)
    }
}

@Composable
actual fun UniversityLogo(modifier: Modifier, width: Dp) {
    val bitmap = remember { IosBrandAssetCache.loadBitmap("university_white") }
    val sized = modifier.width(width).aspectRatio(1005f / 369f)
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "Университет «Сириус»",
            modifier = sized,
            contentScale = ContentScale.Fit,
        )
    } else {
        Box(modifier = sized)
    }
}

@Composable
actual fun MssMenuLogo(size: Dp, modifier: Modifier) {
    val bitmap = remember { IosBrandAssetCache.loadBitmap("menu_logo_2027") }
    val sized = modifier.width(size).aspectRatio(1696f / 469f)
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "Сириус.БИОТЕХ 2027",
            modifier = sized,
            contentScale = ContentScale.Fit,
        )
    } else {
        Box(modifier = sized, contentAlignment = Alignment.Center) {
            WireText(
                text = "Сириус.БИОТЕХ 2027",
                size = 17.sp,
                weight = FontWeight.Bold,
                color = if (SiriusColors.isDark) Color.White else Color(0xFF252650),
            )
        }
    }
}

@Composable
actual fun MssSplashArtwork(modifier: Modifier) {
    val bitmap = remember { IosBrandAssetCache.loadBitmap("splash_sbs_mss") }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = "Сириус.БИОТЕХ 2027",
            modifier = modifier,
            contentScale = ContentScale.Crop,
        )
    } else {
        Box(
            modifier = modifier.background(Color(0xFF65709A)),
            contentAlignment = Alignment.Center,
        ) {
            WireText(
                text = "Сириус.БИОТЕХ 2027",
                size = 22.sp,
                weight = FontWeight.Bold,
                color = Color.White,
            )
        }
    }
}

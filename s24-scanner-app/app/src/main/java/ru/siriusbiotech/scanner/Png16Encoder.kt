package ru.siriusbiotech.scanner

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.Image
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.abs

/**
 * Pure-Kotlin lossless PNG encoder (RFC 2083) for:
 *  - 16-bit single-channel grayscale PNG (colorType=0, bitDepth=16, big-endian uint16 mm) for ARCore Raw Depth
 *  - 8-bit single-channel grayscale PNG (colorType=0, bitDepth=8) for ARCore Raw Depth Confidence
 *
 * Android's Bitmap.compress(PNG) only supports 8-bit RGB/ARGB and destroys 16-bit metric millimeter precision.
 * Writing standard PNG chunks directly guarantees 100% compatibility with OpenCV (IMREAD_UNCHANGED), Open3D,
 * Nerfstudio, gsplat, and DN-Splatter.
 */
object Png16Encoder {
    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    /** Encodes [pixels] (length >= width * height, unsigned 16-bit depth in mm) into a standard 16-bit grayscale PNG. */
    fun encodeGray16(pixels: ShortArray, width: Int, height: Int): ByteArray {
        require(width > 0 && height > 0) { "Invalid PNG dimensions: ${width}x$height" }
        require(pixels.size >= width * height) { "ShortArray too small: ${pixels.size} < ${width * height}" }

        // Each scanline: 1 filter byte (0 = None) + width * 2 bytes (big-endian uint16)
        val stride = 1 + width * 2
        val raw = ByteArray(stride * height)
        var src = 0
        var dst = 0
        for (y in 0 until height) {
            raw[dst++] = 0 // Filter type: None
            for (x in 0 until width) {
                val v = pixels[src++].toInt() and 0xFFFF
                raw[dst++] = ((v ushr 8) and 0xFF).toByte()
                raw[dst++] = (v and 0xFF).toByte()
            }
        }
        return wrapPng(width, height, bitDepth = 16, colorType = 0, rawScanlines = raw)
    }

    /** Encodes [pixels] (length >= width * height, unsigned 8-bit 0..255) into a standard 8-bit grayscale PNG. */
    fun encodeGray8(pixels: ByteArray, width: Int, height: Int): ByteArray {
        require(width > 0 && height > 0) { "Invalid PNG dimensions: ${width}x$height" }
        require(pixels.size >= width * height) { "ByteArray too small: ${pixels.size} < ${width * height}" }

        val stride = 1 + width
        val raw = ByteArray(stride * height)
        var src = 0
        var dst = 0
        for (y in 0 until height) {
            raw[dst++] = 0 // Filter type: None
            System.arraycopy(pixels, src, raw, dst, width)
            src += width
            dst += width
        }
        return wrapPng(width, height, bitDepth = 8, colorType = 0, rawScanlines = raw)
    }

    private fun wrapPng(
        width: Int,
        height: Int,
        bitDepth: Int,
        colorType: Int,
        rawScanlines: ByteArray,
    ): ByteArray {
        val out = ByteArrayOutputStream(rawScanlines.size / 2 + 128)
        out.write(PNG_SIGNATURE)

        val ihdr = ByteArray(13)
        putIntBE(ihdr, 0, width)
        putIntBE(ihdr, 4, height)
        ihdr[8] = bitDepth.toByte()
        ihdr[9] = colorType.toByte()
        ihdr[10] = 0 // Deflate compression
        ihdr[11] = 0 // Adaptive filtering
        ihdr[12] = 0 // No interlace
        writeChunk(out, "IHDR", ihdr)

        val compressed = deflateZlib(rawScanlines)
        writeChunk(out, "IDAT", compressed)
        writeChunk(out, "IEND", ByteArray(0))
        return out.toByteArray()
    }

    private fun deflateZlib(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_SPEED)
        try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream(input.size / 2 + 64)
            val buf = ByteArray(16384)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n > 0) out.write(buf, 0, n)
            }
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    private fun writeChunk(out: OutputStream, type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        val lenBytes = ByteArray(4)
        putIntBE(lenBytes, 0, data.size)
        out.write(lenBytes)
        out.write(typeBytes)
        if (data.isNotEmpty()) out.write(data)
        val crc = CRC32()
        crc.update(typeBytes)
        if (data.isNotEmpty()) crc.update(data)
        val crcBytes = ByteArray(4)
        putIntBE(crcBytes, 0, crc.value.toInt())
        out.write(crcBytes)
    }

    private fun putIntBE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = ((value ushr 24) and 0xFF).toByte()
        buf[offset + 1] = ((value ushr 16) and 0xFF).toByte()
        buf[offset + 2] = ((value ushr 8) and 0xFF).toByte()
        buf[offset + 3] = (value and 0xFF).toByte()
    }
}

/**
 * Fast, stride-safe Android Image extraction & sharpness helpers for ARCore YUV_420_888 & DEPTH16 images.
 */
object ImageConversionUtils {

    /**
     * Copies a YUV_420_888 [Image] directly into tight NV21 bytes so [Image.close] can happen
     * immediately on the ARCore GL thread while JPEG encoding runs asynchronously on Dispatchers.IO.
     */
    fun yuv420888ToNv21(image: Image): ByteArray {
        val width = image.width
        val height = image.height
        val ySize = width * height
        val uvSize = width * height / 2
        val nv21 = ByteArray(ySize + uvSize)

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yBuf = yPlane.buffer
        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        if (yPixelStride == 1 && yRowStride == width) {
            yBuf.position(0)
            yBuf.get(nv21, 0, ySize)
        } else {
            val rowBuf = ByteArray(yRowStride)
            var dst = 0
            for (r in 0 until height) {
                yBuf.position(r * yRowStride)
                val toRead = minOf(yRowStride, yBuf.remaining())
                yBuf.get(rowBuf, 0, toRead)
                if (yPixelStride == 1) {
                    System.arraycopy(rowBuf, 0, nv21, dst, width)
                    dst += width
                } else {
                    for (c in 0 until width) {
                        nv21[dst++] = rowBuf[c * yPixelStride]
                    }
                }
            }
        }

        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val uvRowStride = vPlane.rowStride
        val uvPixelStride = vPlane.pixelStride
        val halfH = height / 2
        val halfW = width / 2
        var dst = ySize

        if (uvPixelStride == 2 && uPlane.pixelStride == 2 && uPlane.rowStride == uvRowStride) {
            // Fast semi-planar NV21/NV12 path (standard on Qualcomm Snapdragon 8 Gen 3 ISP)
            val vRow = ByteArray(uvRowStride)
            val uRow = ByteArray(uvRowStride)
            for (r in 0 until halfH) {
                val baseOff = r * uvRowStride
                vBuf.position(baseOff)
                val vRem = minOf(uvRowStride, vBuf.remaining())
                vBuf.get(vRow, 0, vRem)

                uBuf.position(baseOff)
                val uRem = minOf(uvRowStride, uBuf.remaining())
                uBuf.get(uRow, 0, uRem)

                for (c in 0 until halfW) {
                    val idx = c * 2
                    nv21[dst++] = if (idx < vRem) vRow[idx] else 128.toByte()
                    nv21[dst++] = if (idx < uRem) uRow[idx] else 128.toByte()
                }
            }
        } else {
            for (r in 0 until halfH) {
                for (c in 0 until halfW) {
                    val vOff = r * vPlane.rowStride + c * vPlane.pixelStride
                    val uOff = r * uPlane.rowStride + c * uPlane.pixelStride
                    nv21[dst++] = if (vOff < vBuf.limit()) vBuf.get(vOff) else 128.toByte()
                    nv21[dst++] = if (uOff < uBuf.limit()) uBuf.get(uOff) else 128.toByte()
                }
            }
        }
        return nv21
    }

    /** Encodes NV21 bytes to JPEG using Android's hardware-accelerated YuvImage encoder. */
    fun nv21ToJpeg(nv21: ByteArray, width: Int, height: Int, quality: Int = 92): ByteArray {
        val out = ByteArrayOutputStream(width * height / 6)
        val yuv = YuvImage(nv21, ImageFormat.NV21, width, height, null)
        yuv.compressToJpeg(Rect(0, 0, width, height), quality, out)
        return out.toByteArray()
    }

    /**
     * Extracts ARCore DEPTH16 (little-endian uint16 millimetres in bits 0..12 or full 16-bit mm for Raw Depth)
     * into a packed ShortArray (width * height) and returns valid pixel ratio (depth > 0).
     */
    fun extractDepth16(image: Image): Pair<ShortArray, Float> {
        val w = image.width
        val h = image.height
        val plane = image.planes[0]
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val out = ShortArray(w * h)
        var valid = 0
        val row = ByteArray(rowStride)
        var dst = 0
        for (y in 0 until h) {
            buf.position(y * rowStride)
            val rem = minOf(rowStride, buf.remaining())
            buf.get(row, 0, rem)
            for (x in 0 until w) {
                val off = x * pixelStride
                val lo = if (off < rem) (row[off].toInt() and 0xFF) else 0
                val hi = if (off + 1 < rem) (row[off + 1].toInt() and 0xFF) else 0
                val mm = (hi shl 8) or lo
                out[dst++] = mm.toShort()
                if (mm in 100..25000) valid++
            }
        }
        val ratio = if (w * h > 0) valid.toFloat() / (w * h).toFloat() else 0f
        return out to ratio
    }

    /** Extracts 8-bit single-channel confidence image (0..255) into a packed ByteArray (width * height). */
    fun extractGray8(image: Image): ByteArray {
        val w = image.width
        val h = image.height
        val plane = image.planes[0]
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val out = ByteArray(w * h)
        val row = ByteArray(rowStride)
        var dst = 0
        for (y in 0 until h) {
            buf.position(y * rowStride)
            val rem = minOf(rowStride, buf.remaining())
            buf.get(row, 0, rem)
            if (pixelStride == 1) {
                System.arraycopy(row, 0, out, dst, minOf(w, rem))
                dst += w
            } else {
                for (x in 0 until w) {
                    val off = x * pixelStride
                    out[dst++] = if (off < rem) row[off] else 0
                }
            }
        }
        return out
    }

    /**
     * Lightweight subsampled Tenengrad/Sobel sharpness estimator on the central 60% of the NV21 Y-plane.
     * Runs in <1 ms on Snapdragon 8 Gen 3; higher values indicate crisper texture detail (less motion blur).
     */
    fun computeCenterSharpness(nv21: ByteArray, width: Int, height: Int): Double {
        if (width < 32 || height < 32) return 0.0
        val x0 = width / 5
        val x1 = width - x0
        val y0 = height / 5
        val y1 = height - y0
        val step = maxOf(2, width / 160)
        var sum = 0.0
        var count = 0
        var y = y0 + step
        while (y < y1 - step) {
            val rowOff = y * width
            val prevOff = (y - step) * width
            val nextOff = (y + step) * width
            var x = x0 + step
            while (x < x1 - step) {
                val gx = (nv21[rowOff + x + step].toInt() and 0xFF) - (nv21[rowOff + x - step].toInt() and 0xFF)
                val gy = (nv21[nextOff + x].toInt() and 0xFF) - (nv21[prevOff + x].toInt() and 0xFF)
                sum += (abs(gx) + abs(gy)).toDouble()
                count++
                x += step
            }
            y += step
        }
        return if (count > 0) sum / count else 0.0
    }
}

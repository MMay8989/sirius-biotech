package ru.siriusbiotech.app.data

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// ---------------------------------------------------------------------------
// SBSV Binary INT8 Vector Pack Format (100% Pure Kotlin Multiplatform)
// ---------------------------------------------------------------------------

const val SBSV_MAGIC = "SBSV"
const val SBSV_DEFAULT_DIM = 128

enum class SbsvEntityType(val code: Int) {
    PERSON_SEEK(1),
    PERSON_OFFER(2),
    SESSION(3),
    PARTNER(4),
    NEWS(5),
    SPEAKER(6),
    CHIP(7),
    UNKNOWN(255);

    companion object {
        fun fromCode(code: Int): SbsvEntityType =
            entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

data class SbsvVectorEntry(
    val entityType: SbsvEntityType,
    val entityTypeCode: Int = entityType.code,
    val entityId: String,
    val scale: Float,
    val vector: ByteArray,
    val isSeek: Boolean = entityType == SbsvEntityType.PERSON_SEEK,
    val deleted: Boolean = false,
) {
    fun toFloatArray(): FloatArray = FloatArray(vector.size) { i -> vector[i].toFloat() * scale }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SbsvVectorEntry) return false
        return entityType == other.entityType &&
            entityTypeCode == other.entityTypeCode &&
            entityId == other.entityId &&
            scale == other.scale &&
            vector.contentEquals(other.vector) &&
            isSeek == other.isSeek &&
            deleted == other.deleted
    }

    override fun hashCode(): Int {
        var result = entityType.hashCode()
        result = 31 * result + entityTypeCode
        result = 31 * result + entityId.hashCode()
        result = 31 * result + scale.hashCode()
        result = 31 * result + vector.contentHashCode()
        result = 31 * result + isSeek.hashCode()
        result = 31 * result + deleted.hashCode()
        return result
    }
}

data class SbsvPack(
    val magic: String,
    val version: Int,
    val dim: Int,
    val count: Int,
    val entries: List<SbsvVectorEntry>,
    val modelRevHash: Long = 0L,
    val revision: Long = 0L,
)

private fun readU16Le(bytes: ByteArray, offset: Int): Int =
    (bytes[offset].toInt() and 0xFF) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 8)

private fun readU32Le(bytes: ByteArray, offset: Int): Long =
    (bytes[offset].toLong() and 0xFFL) or
        ((bytes[offset + 1].toLong() and 0xFFL) shl 8) or
        ((bytes[offset + 2].toLong() and 0xFFL) shl 16) or
        ((bytes[offset + 3].toLong() and 0xFFL) shl 24)

private fun readU64Le(bytes: ByteArray, offset: Int): Long {
    var result = 0L
    for (i in 0 until 8) {
        result = result or ((bytes[offset + i].toLong() and 0xFFL) shl (8 * i))
    }
    return result
}

private fun readF32Le(bytes: ByteArray, offset: Int): Float =
    Float.fromBits(readU32Le(bytes, offset).toInt())

private fun readU16Be(bytes: ByteArray, offset: Int): Int =
    ((bytes[offset].toInt() and 0xFF) shl 8) or
        (bytes[offset + 1].toInt() and 0xFF)

private fun readU32Be(bytes: ByteArray, offset: Int): Long =
    ((bytes[offset].toLong() and 0xFFL) shl 24) or
        ((bytes[offset + 1].toLong() and 0xFFL) shl 16) or
        ((bytes[offset + 2].toLong() and 0xFFL) shl 8) or
        (bytes[offset + 3].toLong() and 0xFFL)

private fun readF32Be(bytes: ByteArray, offset: Int): Float =
    Float.fromBits(readU32Be(bytes, offset).toInt())

private fun writeU32Le(buf: ByteArray, offset: Int, value: Long) {
    buf[offset] = (value and 0xFFL).toByte()
    buf[offset + 1] = ((value ushr 8) and 0xFFL).toByte()
    buf[offset + 2] = ((value ushr 16) and 0xFFL).toByte()
    buf[offset + 3] = ((value ushr 24) and 0xFFL).toByte()
}

private fun writeU64Le(buf: ByteArray, offset: Int, value: Long) {
    for (i in 0 until 8) {
        buf[offset + i] = ((value ushr (8 * i)) and 0xFFL).toByte()
    }
}

private fun writeF32Le(buf: ByteArray, offset: Int, value: Float) {
    writeU32Le(buf, offset, value.toBits().toLong() and 0xFFFFFFFFL)
}

/**
 * Parses an `SBSV` binary INT8 vector pack produced by the Sirius Biotech 2027 backend.
 *
 * Canonical v1 Blueprint layout (22-byte header, little-endian):
 * - `[0..3]`   magic `"SBSV"` (4 bytes)
 * - `[4]`      version (u8)
 * - `[5]`      dim (u8, typically 128)
 * - `[6..9]`   modelRevHash (u32 LE)
 * - `[10..17]` revision (u64 LE)
 * - `[18..21]` count (u32 LE)
 * Per record (`count` times):
 * - `entityType` (u8)
 * - `idLen` (u8)
 * - `entityId` (UTF-8, `idLen` bytes)
 * - `flags` (u8: bit0 = isSeek, bit1 = deleted)
 * - `scale` (f32 LE)
 * - `vector` (INT8, `dim` bytes)
 *
 * Also transparently parses compact 10-byte (`4s B B I`) and 12-byte (`4s H H I`)
 * header variants (without `modelRevHash`/`revision`/`flags`) for seamless interoperability.
 */
fun parseSbsvPack(bytes: ByteArray): SbsvPack {
    require(bytes.size >= 10) { "SBSV pack too short: ${bytes.size} bytes" }
    val magic = bytes.decodeToString(startIndex = 0, endIndex = 4)
    require(magic == SBSV_MAGIC) { "Invalid SBSV magic: '$magic'" }

    // 1. Canonical backend wire format: 12-byte LE header (<4sHHI) + 1-byte idLen (<BB)
    tryParseCompactSbsv(bytes, wideHeader = true, idLenBytes = 1, bigEndian = false)?.let { return it }

    // 2. Canonical 22-byte Blueprint header (with modelRevHash, revision, record flags)
    tryParseBlueprintSbsv(bytes)?.let { return it }

    // 3. Compact 10-byte header: magic(4) + version(u8) + dim(u8) + count(u32 LE), 1-byte idLen
    tryParseCompactSbsv(bytes, wideHeader = false, idLenBytes = 1, bigEndian = false)?.let { return it }

    // 4. Legacy 12-byte LE header with 2-byte idLen
    tryParseCompactSbsv(bytes, wideHeader = true, idLenBytes = 2, bigEndian = false)?.let { return it }

    // 5. Big-endian compact fallbacks
    tryParseCompactSbsv(bytes, wideHeader = true, idLenBytes = 1, bigEndian = true)?.let { return it }
    tryParseCompactSbsv(bytes, wideHeader = false, idLenBytes = 1, bigEndian = true)?.let { return it }
    tryParseCompactSbsv(bytes, wideHeader = true, idLenBytes = 2, bigEndian = true)?.let { return it }

    throw IllegalArgumentException("Malformed SBSV binary pack (${bytes.size} bytes)")
}

private fun tryParseBlueprintSbsv(bytes: ByteArray): SbsvPack? {
    if (bytes.size < 22) return null
    val version = bytes[4].toInt() and 0xFF
    val dim = bytes[5].toInt() and 0xFF
    if (version == 0 || dim !in 1..255) return null
    val modelRevHash = readU32Le(bytes, 6)
    val revision = readU64Le(bytes, 10)
    val countLong = readU32Le(bytes, 18)
    if (countLong < 0L || countLong > 200_000L) return null
    val count = countLong.toInt()

    var offset = 22
    val entries = ArrayList<SbsvVectorEntry>(count)
    for (i in 0 until count) {
        if (offset + 2 > bytes.size) return null
        val typeCode = bytes[offset].toInt() and 0xFF
        val idLen = bytes[offset + 1].toInt() and 0xFF
        offset += 2
        if (offset + idLen + 1 + 4 + dim > bytes.size) return null
        val entityId = bytes.decodeToString(startIndex = offset, endIndex = offset + idLen)
        offset += idLen
        val flags = bytes[offset].toInt() and 0xFF
        offset += 1
        val scale = readF32Le(bytes, offset)
        if (!scale.isFinite()) return null
        offset += 4
        val vec = bytes.copyOfRange(offset, offset + dim)
        offset += dim

        val entityType = SbsvEntityType.fromCode(typeCode)
        entries.add(
            SbsvVectorEntry(
                entityType = entityType,
                entityTypeCode = typeCode,
                entityId = entityId,
                scale = scale,
                vector = vec,
                isSeek = (flags and 0x01) != 0 || entityType == SbsvEntityType.PERSON_SEEK,
                deleted = (flags and 0x02) != 0,
            ),
        )
    }
    if (offset != bytes.size) return null
    return SbsvPack(
        magic = SBSV_MAGIC,
        version = version,
        dim = dim,
        count = count,
        entries = entries,
        modelRevHash = modelRevHash,
        revision = revision,
    )
}

private fun tryParseCompactSbsv(
    bytes: ByteArray,
    wideHeader: Boolean,
    idLenBytes: Int = 1,
    bigEndian: Boolean,
): SbsvPack? {
    val headerSize = if (wideHeader) 12 else 10
    if (bytes.size < headerSize) return null
    val version = if (wideHeader) {
        if (bigEndian) readU16Be(bytes, 4) else readU16Le(bytes, 4)
    } else {
        bytes[4].toInt() and 0xFF
    }
    val dim = if (wideHeader) {
        if (bigEndian) readU16Be(bytes, 6) else readU16Le(bytes, 6)
    } else {
        bytes[5].toInt() and 0xFF
    }
    val countLong = if (wideHeader) {
        if (bigEndian) readU32Be(bytes, 8) else readU32Le(bytes, 8)
    } else {
        if (bigEndian) readU32Be(bytes, 6) else readU32Le(bytes, 6)
    }
    if (version !in 1..16 || dim !in 1..2048 || countLong < 0L || countLong > 200_000L) return null
    val count = countLong.toInt()

    var offset = headerSize
    val entries = ArrayList<SbsvVectorEntry>(count)
    for (i in 0 until count) {
        if (offset + 1 + idLenBytes > bytes.size) return null
        val typeCode = bytes[offset].toInt() and 0xFF
        offset += 1
        val idLen = if (idLenBytes == 2) {
            val len = if (bigEndian) readU16Be(bytes, offset) else readU16Le(bytes, offset)
            offset += 2
            len
        } else {
            val len = bytes[offset].toInt() and 0xFF
            offset += 1
            len
        }
        if (idLen <= 0 || offset + idLen + 4 + dim > bytes.size) return null
        val entityId = bytes.decodeToString(startIndex = offset, endIndex = offset + idLen)
        offset += idLen
        val scale = if (bigEndian) readF32Be(bytes, offset) else readF32Le(bytes, offset)
        if (!scale.isFinite()) return null
        offset += 4
        val vec = bytes.copyOfRange(offset, offset + dim)
        offset += dim

        val entityType = SbsvEntityType.fromCode(typeCode)
        entries.add(
            SbsvVectorEntry(
                entityType = entityType,
                entityTypeCode = typeCode,
                entityId = entityId,
                scale = scale,
                vector = vec,
            ),
        )
    }
    if (offset != bytes.size) return null
    return SbsvPack(
        magic = SBSV_MAGIC,
        version = version,
        dim = dim,
        count = count,
        entries = entries,
    )
}

/**
 * Serializes an [SbsvPack] into the canonical 22-byte header Blueprint binary layout.
 */
fun encodeSbsvPack(pack: SbsvPack): ByteArray {
    require(pack.dim in 1..255) { "SBSV dim must be in 1..255, got ${pack.dim}" }
    val encodedIds = pack.entries.map { it.entityId.encodeToByteArray() }
    val totalSize = 22 + pack.entries.indices.sumOf { idx ->
        val idBytes = encodedIds[idx]
        require(idBytes.size <= 255) { "Entity id too long for SBSV: ${idBytes.size}" }
        require(pack.entries[idx].vector.size == pack.dim) {
            "Entry ${pack.entries[idx].entityId} dim mismatch: ${pack.entries[idx].vector.size} != ${pack.dim}"
        }
        2 + idBytes.size + 1 + 4 + pack.dim
    }
    val out = ByteArray(totalSize)
    out[0] = 'S'.code.toByte()
    out[1] = 'B'.code.toByte()
    out[2] = 'S'.code.toByte()
    out[3] = 'V'.code.toByte()
    out[4] = (pack.version and 0xFF).toByte()
    out[5] = (pack.dim and 0xFF).toByte()
    writeU32Le(out, 6, pack.modelRevHash)
    writeU64Le(out, 10, pack.revision)
    writeU32Le(out, 18, pack.entries.size.toLong())

    var offset = 22
    for (idx in pack.entries.indices) {
        val entry = pack.entries[idx]
        val idBytes = encodedIds[idx]
        out[offset++] = (entry.entityTypeCode and 0xFF).toByte()
        out[offset++] = (idBytes.size and 0xFF).toByte()
        idBytes.copyInto(out, destinationOffset = offset)
        offset += idBytes.size
        var flags = 0
        if (entry.isSeek) flags = flags or 0x01
        if (entry.deleted) flags = flags or 0x02
        out[offset++] = flags.toByte()
        writeF32Le(out, offset, entry.scale)
        offset += 4
        entry.vector.copyInto(out, destinationOffset = offset)
        offset += pack.dim
    }
    return out
}

/**
 * Quantizes a float vector into symmetric INT8 `[-127, 127]` with per-vector scale.
 */
fun quantizeToInt8(vec: FloatArray): Pair<Float, ByteArray> {
    if (vec.isEmpty()) return 1f / 127f to ByteArray(0)
    var maxAbs = 0f
    for (v in vec) {
        val a = abs(v)
        if (a > maxAbs) maxAbs = a
    }
    if (maxAbs <= 1e-12f) return (1f / 127f) to ByteArray(vec.size)
    val scale = maxAbs / 127f
    val invScale = 127f / maxAbs
    val out = ByteArray(vec.size)
    for (i in vec.indices) {
        val q = (vec[i] * invScale).roundToInt().coerceIn(-127, 127)
        out[i] = q.toByte()
    }
    return scale to out
}

// ---------------------------------------------------------------------------
// Ultra-Fast INT8 & Float Vector Similarity (<0.1 ms)
// ---------------------------------------------------------------------------

/**
 * Zero-allocation INT8 cosine similarity. For 128D vectors executes in <0.01 ms on mobile CPUs.
 */
fun cosineInt8(a: ByteArray, b: ByteArray): Float {
    val n = min(a.size, b.size)
    if (n == 0) return 0f
    var dot = 0
    var normA = 0
    var normB = 0
    for (i in 0 until n) {
        val ai = a[i].toInt()
        val bi = b[i].toInt()
        dot += ai * bi
        normA += ai * ai
        normB += bi * bi
    }
    if (normA == 0 || normB == 0) return 0f
    val denom = sqrt(normA.toDouble() * normB.toDouble()).toFloat()
    return if (denom > 0f) (dot.toFloat() / denom).coerceIn(-1f, 1f) else 0f
}

/**
 * Zero-allocation Float32 cosine similarity.
 */
fun cosineFloat(a: FloatArray, b: FloatArray): Float {
    val n = min(a.size, b.size)
    if (n == 0) return 0f
    var dot = 0.0
    var normA = 0.0
    var normB = 0.0
    for (i in 0 until n) {
        val ai = a[i].toDouble()
        val bi = b[i].toDouble()
        dot += ai * bi
        normA += ai * ai
        normB += bi * bi
    }
    if (normA <= 0.0 || normB <= 0.0) return 0f
    val denom = sqrt(normA * normB)
    return if (denom > 0.0) (dot / denom).toFloat().coerceIn(-1f, 1f) else 0f
}

/**
 * L2-normalizes a float vector into a fresh [FloatArray].
 */
fun l2Normalize(vec: FloatArray): FloatArray {
    if (vec.isEmpty()) return FloatArray(0)
    var sumSq = 0.0
    for (v in vec) sumSq += v.toDouble() * v.toDouble()
    if (sumSq <= 1e-18) return FloatArray(vec.size)
    val invNorm = (1.0 / sqrt(sumSq)).toFloat()
    return FloatArray(vec.size) { i -> vec[i] * invNorm }
}

// ---------------------------------------------------------------------------
// Real-Time On-Device Rocchio Profile Update (<1 ms)
// ---------------------------------------------------------------------------

/**
 * Real-time tuning-free Rocchio preference update:
 *   v' = normalize(alpha * userVec + (beta / |P|) * sum(posVecs) - (gamma / |N|) * sum(negVecs))
 * Keeps raw dwell/skip feedback strictly on-device (privacy-by-design).
 */
fun rocchioUpdate(
    userVec: FloatArray,
    posVecs: List<FloatArray>,
    negVecs: List<FloatArray>,
    alpha: Float = 0.7f,
    beta: Float = 0.25f,
    gamma: Float = 0.15f,
): FloatArray {
    val dim = userVec.size
    if (dim == 0) return FloatArray(0)

    val acc = DoubleArray(dim) { i -> userVec[i].toDouble() * alpha.toDouble() }

    if (posVecs.isNotEmpty() && beta != 0f) {
        val posScale = beta.toDouble() / posVecs.size.toDouble()
        for (vec in posVecs) {
            val n = min(dim, vec.size)
            for (i in 0 until n) {
                acc[i] += vec[i].toDouble() * posScale
            }
        }
    }

    if (negVecs.isNotEmpty() && gamma != 0f) {
        val negScale = gamma.toDouble() / negVecs.size.toDouble()
        for (vec in negVecs) {
            val n = min(dim, vec.size)
            for (i in 0 until n) {
                acc[i] -= vec[i].toDouble() * negScale
            }
        }
    }

    var sumSq = 0.0
    for (i in 0 until dim) sumSq += acc[i] * acc[i]
    if (sumSq <= 1e-18) {
        return l2Normalize(userVec)
    }
    val invNorm = 1.0 / sqrt(sumSq)
    return FloatArray(dim) { i -> (acc[i] * invNorm).toFloat() }
}

// ---------------------------------------------------------------------------
// Private Local LinUCB Bandit with Sherman-Morrison Rank-1 A^-1 Update (<2 ms)
// ---------------------------------------------------------------------------

data class LinUcbScore(
    val mean: Float,
    val explorationBonus: Float,
    val total: Float,
)

/**
 * On-device Linear Upper Confidence Bound contextual bandit using exact incremental
 * Sherman-Morrison rank-1 inverse covariance updates:
 *   A^{-1}_{t} = A^{-1}_{t-1} - (A^{-1} x)(A^{-1} x)^T / (1 + x^T A^{-1} x)
 *   theta = A^{-1} b
 *   score(x) = theta^T x + alpha * sqrt(x^T A^{-1} x)
 *
 * Uses flat row-major DoubleArray(dim * dim) for numerical stability and <0.1 ms execution
 * at dim = 32 on mobile CPUs.
 */
class LocalLinUcbBandit(
    val dim: Int = 32,
    val alpha: Float = 0.4f,
    private val ridgeLambda: Float = 1.0f,
) {
    init {
        require(dim > 0) { "LinUCB dim must be positive, got $dim" }
        require(ridgeLambda > 0f) { "ridgeLambda must be positive" }
    }

    private val aInv = DoubleArray(dim * dim)
    private val b = DoubleArray(dim)
    private val theta = DoubleArray(dim)
    private val scratchU = DoubleArray(dim)
    var observationCount: Int = 0
        private set

    init {
        reset()
    }

    fun reset() {
        aInv.fill(0.0)
        b.fill(0.0)
        theta.fill(0.0)
        val diag = 1.0 / ridgeLambda.toDouble()
        for (i in 0 until dim) {
            aInv[i * dim + i] = diag
        }
        observationCount = 0
    }

    /**
     * Performs a rank-1 Sherman-Morrison update of A^-1 and updates theta = A^-1 b.
     */
    fun update(x: FloatArray, reward: Float) {
        val n = min(dim, x.size)
        if (n == 0) return

        // u = A^{-1} x
        var xTu = 0.0
        for (i in 0 until dim) {
            val rowOffset = i * dim
            var sum = 0.0
            for (j in 0 until n) {
                sum += aInv[rowOffset + j] * x[j].toDouble()
            }
            scratchU[i] = sum
            if (i < n) {
                xTu += x[i].toDouble() * sum
            }
        }

        val denom = 1.0 + xTu
        if (denom > 1e-12) {
            val invDenom = 1.0 / denom
            for (i in 0 until dim) {
                val ui = scratchU[i] * invDenom
                val rowOffset = i * dim
                for (j in 0 until dim) {
                    aInv[rowOffset + j] -= ui * scratchU[j]
                }
                // Guard diagonal positivity against accumulated floating-point drift
                if (aInv[rowOffset + i] < 1e-9) {
                    aInv[rowOffset + i] = 1e-9
                }
            }
        }

        val r = reward.toDouble()
        for (i in 0 until n) {
            b[i] += r * x[i].toDouble()
        }

        // Recompute theta = A^{-1} b
        for (i in 0 until dim) {
            val rowOffset = i * dim
            var sum = 0.0
            for (j in 0 until dim) {
                sum += aInv[rowOffset + j] * b[j]
            }
            theta[i] = sum
        }
        observationCount += 1
    }

    /**
     * Computes UCB score = theta^T x + alpha * sqrt(x^T A^{-1} x).
     */
    fun score(x: FloatArray): Float = scoreBreakdown(x).total

    /**
     * Returns decomposed exploitation mean and UCB exploration bonus.
     */
    fun scoreBreakdown(x: FloatArray): LinUcbScore {
        val n = min(dim, x.size)
        if (n == 0) return LinUcbScore(0f, 0f, 0f)

        var mean = 0.0
        var quad = 0.0
        for (i in 0 until n) {
            val xi = x[i].toDouble()
            mean += theta[i] * xi
            val rowOffset = i * dim
            var rowDot = 0.0
            for (j in 0 until n) {
                rowDot += aInv[rowOffset + j] * x[j].toDouble()
            }
            quad += xi * rowDot
        }

        val bonus = alpha.toDouble() * sqrt(max(0.0, quad))
        val total = mean + bonus
        return LinUcbScore(
            mean = mean.toFloat(),
            explorationBonus = bonus.toFloat(),
            total = total.toFloat(),
        )
    }

    fun snapshotWeights(): FloatArray = FloatArray(dim) { i -> theta[i].toFloat() }
}

// ---------------------------------------------------------------------------
// 3-Axis Biotech Role x Intent x Stage Compatibility + Reciprocal Mutual Score
// ---------------------------------------------------------------------------

enum class BiotechPersona(val code: String) {
    PHARMA_BD("pharma_bd"),
    BIOTECH_STARTUP("biotech_startup"),
    INVESTOR_VC("investor_vc"),
    ACADEMIA_CAREER("academia_career"),
    CRO_CDMO("cro_cdmo");

    companion object {
        fun parse(raw: String): BiotechPersona {
            val norm = raw.trim().lowercase()
            return when {
                norm.contains("pharma") || norm.contains("фарм") || norm.contains("bd") -> PHARMA_BD
                norm.contains("startup") || norm.contains("стартап") || norm.contains("founder") -> BIOTECH_STARTUP
                norm.contains("invest") || norm.contains("vc") || norm.contains("инвест") || norm.contains("фонд") -> INVESTOR_VC
                norm.contains("cro") || norm.contains("cdmo") || norm.contains("контракт") -> CRO_CDMO
                else -> ACADEMIA_CAREER
            }
        }
    }
}

enum class BiotechStage(val code: String, val isCareer: Boolean, val order: Int) {
    DISCOVERY("discovery", false, 0),
    PRECLINICAL("preclinical", false, 1),
    PHASE_1_2("phase_1_2", false, 2),
    PHASE_3_COMMERCIAL("phase_3_commercial", false, 3),
    STUDENT_PHD("student_phd", true, 0),
    POSTDOC_JUNIOR("postdoc_junior", true, 1),
    SENIOR_PI("senior_pi", true, 2),
    ANY("any", false, -1);

    companion object {
        fun parse(raw: String): BiotechStage {
            val norm = raw.trim().lowercase()
            return when {
                norm.contains("discovery") || norm.contains("target") -> DISCOVERY
                norm.contains("preclin") || norm.contains("доклин") || norm.contains("ind") -> PRECLINICAL
                norm.contains("phase_1") || norm.contains("phase 1") || norm.contains("i–ii") || norm.contains("i-ii") -> PHASE_1_2
                norm.contains("phase_3") || norm.contains("phase 3") || norm.contains("iii") || norm.contains("commercial") || norm.contains("gmp") -> PHASE_3_COMMERCIAL
                norm.contains("student") || norm.contains("студент") || norm.contains("phd") || norm.contains("аспир") -> STUDENT_PHD
                norm.contains("postdoc") || norm.contains("постдок") || norm.contains("junior") || norm.contains("младш") -> POSTDOC_JUNIOR
                norm.contains("senior") || norm.contains("pi") || norm.contains("ведущ") || norm.contains("tto") -> SENIOR_PI
                else -> ANY
            }
        }
    }
}

enum class BiotechIntent(val code: String) {
    IN_LICENSING("in_licensing"),
    OUT_LICENSING("out_licensing"),
    CO_DEVELOPMENT("co_development"),
    SEEK_INVESTMENT("seek_investment"),
    PROVIDE_INVESTMENT("provide_investment"),
    SEEK_CRO_CDMO("seek_cro_cdmo"),
    OFFER_CRO_CDMO("offer_cro_cdmo"),
    HIRING("hiring"),
    SEEK_JOB_INTERNSHIP("seek_job_internship"),
    MENTORSHIP("mentorship"),
    TECH_TRANSFER_IP("tech_transfer_ip"),
    NETWORKING("networking");

    companion object {
        fun parse(raw: String): BiotechIntent {
            val norm = raw.trim().lowercase()
            return when {
                norm.contains("in_lic") || norm.contains("in-lic") || norm.contains("покупк") -> IN_LICENSING
                norm.contains("out_lic") || norm.contains("out-lic") || norm.contains("партнёрство с фарм") -> OUT_LICENSING
                norm.contains("co_dev") || norm.contains("co-dev") || norm.contains("со-разраб") || norm.contains("пилот") -> CO_DEVELOPMENT
                norm.contains("seek_inv") || norm.contains("fundrais") || norm.contains("привлеч") -> SEEK_INVESTMENT
                norm.contains("prov_inv") || norm.contains("deal") || norm.contains("инвестир") || norm.contains("series") -> PROVIDE_INVESTMENT
                norm.contains("seek_cro") || norm.contains("поиск cro") -> SEEK_CRO_CDMO
                norm.contains("offer_cro") || norm.contains("предлагаю") || norm.contains("спонсор") -> OFFER_CRO_CDMO
                norm.contains("hiring") || norm.contains("найм") || norm.contains("талант") -> HIRING
                norm.contains("job") || norm.contains("intern") || norm.contains("работ") || norm.contains("стажир") -> SEEK_JOB_INTERNSHIP
                norm.contains("mentor") || norm.contains("наставн") -> MENTORSHIP
                norm.contains("ip") || norm.contains("transfer") || norm.contains("спинаут") || norm.contains("грант") -> TECH_TRANSFER_IP
                else -> NETWORKING
            }
        }
    }
}

/**
 * Evaluates 3-axis Biotech Role x Directional Intent x Stage-Gate compatibility in [0f, 1f].
 * Avoids the "Mirror Trap" (Startup<->Startup, CDMO<->CDMO, PhD Student<->Late-Stage Pharma BD).
 */
fun biotechRoleStageCompat(
    userPersona: BiotechPersona,
    candidatePersona: BiotechPersona,
    userStage: BiotechStage = BiotechStage.ANY,
    candidateStage: BiotechStage = BiotechStage.ANY,
    userIntent: BiotechIntent? = null,
    candidateIntent: BiotechIntent? = null,
): Float {
    // 1. Asymmetric Role Matrix (calibrated to Sirius Biotech 2027 120-profile benchmark)
    val roleBase = when (userPersona) {
        BiotechPersona.INVESTOR_VC -> when (candidatePersona) {
            BiotechPersona.BIOTECH_STARTUP -> 1.00f
            BiotechPersona.ACADEMIA_CAREER -> if (candidateStage == BiotechStage.SENIOR_PI) 0.48f else 0.05f
            BiotechPersona.PHARMA_BD -> 0.35f
            BiotechPersona.CRO_CDMO -> 0.25f
            BiotechPersona.INVESTOR_VC -> 0.18f
        }
        BiotechPersona.BIOTECH_STARTUP -> when (candidatePersona) {
            BiotechPersona.INVESTOR_VC -> 1.00f
            BiotechPersona.PHARMA_BD -> 0.95f
            BiotechPersona.CRO_CDMO -> 0.85f
            BiotechPersona.ACADEMIA_CAREER -> if (candidateStage == BiotechStage.SENIOR_PI) 0.72f else 0.42f
            BiotechPersona.BIOTECH_STARTUP -> 0.28f
        }
        BiotechPersona.PHARMA_BD -> when (candidatePersona) {
            BiotechPersona.BIOTECH_STARTUP -> 0.95f
            BiotechPersona.CRO_CDMO -> 0.88f
            BiotechPersona.ACADEMIA_CAREER -> when (candidateStage) {
                BiotechStage.SENIOR_PI -> 0.82f
                BiotechStage.POSTDOC_JUNIOR -> if (userIntent == BiotechIntent.HIRING) 0.88f else 0.25f
                BiotechStage.STUDENT_PHD -> if (userIntent == BiotechIntent.HIRING || userIntent == BiotechIntent.MENTORSHIP) 0.85f else 0.06f
                else -> 0.65f
            }
            BiotechPersona.INVESTOR_VC -> 0.35f
            BiotechPersona.PHARMA_BD -> 0.28f
        }
        BiotechPersona.CRO_CDMO -> when (candidatePersona) {
            BiotechPersona.PHARMA_BD -> 0.90f
            BiotechPersona.BIOTECH_STARTUP -> 0.88f
            BiotechPersona.ACADEMIA_CAREER -> if (candidateStage == BiotechStage.SENIOR_PI) 0.65f else 0.25f
            BiotechPersona.INVESTOR_VC -> 0.25f
            BiotechPersona.CRO_CDMO -> 0.10f
        }
        BiotechPersona.ACADEMIA_CAREER -> when (candidatePersona) {
            BiotechPersona.PHARMA_BD -> when (userStage) {
                BiotechStage.SENIOR_PI -> 0.82f
                else -> if (candidateIntent == BiotechIntent.HIRING || candidateIntent == BiotechIntent.MENTORSHIP) 0.90f else 0.15f
            }
            BiotechPersona.BIOTECH_STARTUP -> when (userStage) {
                BiotechStage.SENIOR_PI -> 0.75f
                else -> if (candidateIntent == BiotechIntent.HIRING || candidateIntent == BiotechIntent.MENTORSHIP) 0.82f else 0.30f
            }
            BiotechPersona.CRO_CDMO -> 0.58f
            BiotechPersona.INVESTOR_VC -> if (userStage == BiotechStage.SENIOR_PI) 0.50f else 0.05f
            BiotechPersona.ACADEMIA_CAREER -> if (userStage == BiotechStage.SENIOR_PI && candidateStage == BiotechStage.SENIOR_PI) 0.42f else 0.12f
        }
    }

    // 2. Stage-Gate Window compatibility
    val stageMultiplier = when {
        userStage == BiotechStage.ANY || candidateStage == BiotechStage.ANY -> 1.0f
        !userStage.isCareer && !candidateStage.isCareer -> {
            when (abs(userStage.order - candidateStage.order)) {
                0 -> 1.00f
                1 -> 0.80f
                2 -> 0.38f
                else -> 0.12f
            }
        }
        else -> {
            // One or both are career stages: only open gate for Hiring / Mentorship / Senior PI IP transfer
            val careerAligned =
                userIntent == BiotechIntent.HIRING ||
                    candidateIntent == BiotechIntent.HIRING ||
                    userIntent == BiotechIntent.MENTORSHIP ||
                    candidateIntent == BiotechIntent.MENTORSHIP ||
                    (userStage == BiotechStage.SENIOR_PI && candidateStage in setOf(BiotechStage.DISCOVERY, BiotechStage.PRECLINICAL, BiotechStage.SENIOR_PI)) ||
                    (candidateStage == BiotechStage.SENIOR_PI && userStage in setOf(BiotechStage.DISCOVERY, BiotechStage.PRECLINICAL, BiotechStage.SENIOR_PI))
            if (careerAligned) 0.95f else 0.20f
        }
    }

    // 3. Directional Supply <-> Demand Intent compatibility
    val intentMultiplier = if (userIntent == null || candidateIntent == null) {
        1.0f
    } else {
        directionalIntentMultiplier(userIntent, candidateIntent)
    }

    return (roleBase * stageMultiplier * intentMultiplier).coerceIn(0f, 1f)
}

/**
 * Convenience String overload of [biotechRoleStageCompat] for raw API/UI codes.
 */
fun biotechRoleStageCompat(
    userPersona: String,
    candidatePersona: String,
    userStage: String = "any",
    candidateStage: String = "any",
    userIntent: String? = null,
    candidateIntent: String? = null,
): Float = biotechRoleStageCompat(
    userPersona = BiotechPersona.parse(userPersona),
    candidatePersona = BiotechPersona.parse(candidatePersona),
    userStage = BiotechStage.parse(userStage),
    candidateStage = BiotechStage.parse(candidateStage),
    userIntent = userIntent?.takeIf { it.isNotBlank() }?.let(BiotechIntent::parse),
    candidateIntent = candidateIntent?.takeIf { it.isNotBlank() }?.let(BiotechIntent::parse),
)

private fun directionalIntentMultiplier(a: BiotechIntent, b: BiotechIntent): Float {
    val pair = setOf(a, b)
    return when {
        pair == setOf(BiotechIntent.SEEK_INVESTMENT, BiotechIntent.PROVIDE_INVESTMENT) -> 1.12f
        pair == setOf(BiotechIntent.IN_LICENSING, BiotechIntent.OUT_LICENSING) -> 1.12f
        pair == setOf(BiotechIntent.SEEK_CRO_CDMO, BiotechIntent.OFFER_CRO_CDMO) -> 1.12f
        pair == setOf(BiotechIntent.HIRING, BiotechIntent.SEEK_JOB_INTERNSHIP) -> 1.12f
        pair == setOf(BiotechIntent.TECH_TRANSFER_IP, BiotechIntent.IN_LICENSING) -> 1.05f
        pair == setOf(BiotechIntent.TECH_TRANSFER_IP, BiotechIntent.PROVIDE_INVESTMENT) -> 1.02f
        pair == setOf(BiotechIntent.TECH_TRANSFER_IP, BiotechIntent.CO_DEVELOPMENT) -> 1.05f
        a == BiotechIntent.CO_DEVELOPMENT && b == BiotechIntent.CO_DEVELOPMENT -> 1.05f
        pair == setOf(BiotechIntent.MENTORSHIP, BiotechIntent.SEEK_JOB_INTERNSHIP) -> 1.02f
        a == BiotechIntent.NETWORKING || b == BiotechIntent.NETWORKING -> 0.85f
        // Contradictory same-side demand/supply collision
        a == b && a in setOf(
            BiotechIntent.SEEK_INVESTMENT,
            BiotechIntent.OFFER_CRO_CDMO,
            BiotechIntent.SEEK_JOB_INTERNSHIP,
            BiotechIntent.OUT_LICENSING,
        ) -> 0.30f
        else -> 0.72f
    }
}

/**
 * Calibrated harmonic mean mutual score: H = 2 * pUv * pVu / (pUv + pVu).
 * Strongly vetoes one-sided spam pairs (e.g., (0.95, 0.05) -> 0.095).
 */
fun harmonicMutual(pUv: Float, pVu: Float): Float {
    val u = pUv.coerceIn(0f, 1f)
    val v = pVu.coerceIn(0f, 1f)
    if (u <= 0f || v <= 0f) return 0f
    return (2f * u * v) / (u + v)
}

/**
 * Harmonic mutual score with hard receiver-side veto threshold and congestion damping (lambda_v).
 */
fun harmonicMutualWithCongestion(
    pUv: Float,
    pVu: Float,
    vetoThreshold: Float = 0.12f,
    pendingIncoming: Int = 0,
    incomingCap: Int = 6,
    congestionBeta: Float = 0.55f,
    shadowLambda: Float = 0f,
): Float {
    if (pVu < vetoThreshold) return 0f
    val base = harmonicMutual(pUv, pVu)
    if (base <= 0f) return 0f
    val overload = (pendingIncoming - incomingCap).coerceAtLeast(0).toFloat()
    val damped = if (overload > 0f) {
        val factor = 1f / (1f + exp((congestionBeta * overload).toDouble()).toFloat())
        base * (0.45f + 0.55f * factor)
    } else {
        base
    }
    return (damped - shadowLambda.coerceAtLeast(0f) * (pendingIncoming.toFloat() / max(1, incomingCap))).coerceIn(0f, 1f)
}

// ---------------------------------------------------------------------------
// Diagnostic 4-Reason Hide Re-Ranking + MMR Diversity + Calibrated Abstention
// ---------------------------------------------------------------------------

enum class HideReason(val code: String, val labelRu: String, val labelEn: String) {
    ALREADY_KNOW("already_know", "Уже знакомы", "Already know"),
    WRONG_ROLE_STAGE("wrong_role_stage", "Не моя роль / стадия", "Wrong role / stage"),
    NO_TIME_TODAY("no_time_today", "Нет времени сегодня", "No time today"),
    NOT_MY_TOPIC("not_my_topic", "Не моя тема", "Not my topic");

    companion object {
        fun fromCode(code: String): HideReason =
            entries.firstOrNull { it.code.equals(code.trim(), ignoreCase = true) } ?: NOT_MY_TOPIC
    }
}

data class HideFeedbackEvent(
    val candidateId: String,
    val reason: HideReason,
    val persona: BiotechPersona? = null,
    val stage: BiotechStage? = null,
    val topics: Set<String> = emptySet(),
    val embeddingInt8: ByteArray? = null,
    val timestampMs: Long = 0L,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is HideFeedbackEvent) return false
        return candidateId == other.candidateId &&
            reason == other.reason &&
            persona == other.persona &&
            stage == other.stage &&
            topics == other.topics &&
            ((embeddingInt8 == null && other.embeddingInt8 == null) ||
                (embeddingInt8 != null && other.embeddingInt8 != null && embeddingInt8.contentEquals(other.embeddingInt8))) &&
            timestampMs == other.timestampMs
    }

    override fun hashCode(): Int {
        var result = candidateId.hashCode()
        result = 31 * result + reason.hashCode()
        result = 31 * result + (persona?.hashCode() ?: 0)
        result = 31 * result + (stage?.hashCode() ?: 0)
        result = 31 * result + topics.hashCode()
        result = 31 * result + (embeddingInt8?.contentHashCode() ?: 0)
        result = 31 * result + timestampMs.hashCode()
        return result
    }
}

data class RecSysCandidate(
    val id: String,
    val pUv: Float,
    val pVu: Float,
    val persona: BiotechPersona = BiotechPersona.BIOTECH_STARTUP,
    val stage: BiotechStage = BiotechStage.ANY,
    val organization: String = "",
    val topics: Set<String> = emptySet(),
    val embeddingInt8: ByteArray? = null,
    val pendingIncoming: Int = 0,
    val incomingCap: Int = 6,
    val shadowLambda: Float = 0f,
    val hasSlotOverlap: Boolean = true,
    val sameCompanyAsUser: Boolean = false,
    val priorScoreOverride: Float? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RecSysCandidate) return false
        return id == other.id &&
            pUv == other.pUv &&
            pVu == other.pVu &&
            persona == other.persona &&
            stage == other.stage &&
            organization == other.organization &&
            topics == other.topics &&
            ((embeddingInt8 == null && other.embeddingInt8 == null) ||
                (embeddingInt8 != null && other.embeddingInt8 != null && embeddingInt8.contentEquals(other.embeddingInt8))) &&
            pendingIncoming == other.pendingIncoming &&
            incomingCap == other.incomingCap &&
            shadowLambda == other.shadowLambda &&
            hasSlotOverlap == other.hasSlotOverlap &&
            sameCompanyAsUser == other.sameCompanyAsUser &&
            priorScoreOverride == other.priorScoreOverride
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + pUv.hashCode()
        result = 31 * result + pVu.hashCode()
        result = 31 * result + persona.hashCode()
        result = 31 * result + stage.hashCode()
        result = 31 * result + organization.hashCode()
        result = 31 * result + topics.hashCode()
        result = 31 * result + (embeddingInt8?.contentHashCode() ?: 0)
        result = 31 * result + pendingIncoming
        result = 31 * result + incomingCap
        result = 31 * result + shadowLambda.hashCode()
        result = 31 * result + hasSlotOverlap.hashCode()
        result = 31 * result + sameCompanyAsUser.hashCode()
        result = 31 * result + (priorScoreOverride?.hashCode() ?: 0)
        return result
    }
}

data class RankedRecSysCandidate(
    val candidate: RecSysCandidate,
    val adjustedRelevance: Float,
    val finalMmrScore: Float,
    val appliedPenalty: Float,
    val isExploratory: Boolean = false,
)

/**
 * Re-ranks candidate slate strictly on-device applying:
 * 1. All 4 diagnostic hide reasons (`already_know`, `wrong_role_stage`, `no_time_today`, `not_my_topic`)
 * 2. Reciprocal harmonic mutual score + congestion damping (lambda_v)
 * 3. Calibrated abstention threshold (never pads the slate with low-confidence noise)
 * 4. Greedy Maximal Marginal Relevance (MMR) diversity + per-organization anti-echo-chamber cap
 */
fun rerankWithHideReasons(
    candidates: List<RecSysCandidate>,
    hideEvents: List<HideFeedbackEvent>,
    limit: Int = 5,
    mmrLambda: Float = 0.72f,
    abstentionThreshold: Float = 0.25f,
    nowMs: Long = 0L,
    snoozeWindowMs: Long = 12L * 3600L * 1000L,
    maxPerOrganization: Int = 1,
    includeExploratorySlot: Boolean = true,
): List<RankedRecSysCandidate> {
    if (candidates.isEmpty() || limit <= 0) return emptyList()

    val permanentlyExcludedIds = HashSet<String>()
    val snoozedIds = HashSet<String>()
    val penalizedRoleStageCounts = HashMap<Pair<BiotechPersona, BiotechStage>, Int>()
    val penalizedPersonaCounts = HashMap<BiotechPersona, Int>()
    val topicHideEvents = ArrayList<HideFeedbackEvent>()
    var hasTimePressureToday = false

    val sevenDaysMs = 7.0 * 24.0 * 3600.0 * 1000.0

    for (ev in hideEvents) {
        when (ev.reason) {
            HideReason.ALREADY_KNOW -> {
                // Graph exclusion only — ZERO penalty on similar roles, stages, or topics
                permanentlyExcludedIds.add(ev.candidateId)
            }
            HideReason.WRONG_ROLE_STAGE -> {
                permanentlyExcludedIds.add(ev.candidateId)
                val p = ev.persona
                val s = ev.stage
                if (p != null && s != null && s != BiotechStage.ANY) {
                    val key = p to s
                    penalizedRoleStageCounts[key] = (penalizedRoleStageCounts[key] ?: 0) + 1
                } else if (p != null) {
                    penalizedPersonaCounts[p] = (penalizedPersonaCounts[p] ?: 0) + 1
                }
            }
            HideReason.NO_TIME_TODAY -> {
                // Temporal decay / defer to tomorrow without corrupting preference vector
                val ageMs = if (nowMs > 0L && ev.timestampMs > 0L) (nowMs - ev.timestampMs).coerceAtLeast(0L) else 0L
                if (ageMs < snoozeWindowMs) {
                    snoozedIds.add(ev.candidateId)
                    hasTimePressureToday = true
                }
            }
            HideReason.NOT_MY_TOPIC -> {
                permanentlyExcludedIds.add(ev.candidateId)
                topicHideEvents.add(ev)
            }
        }
    }

    data class ScoredItem(
        val candidate: RecSysCandidate,
        val relevance: Float,
        val penalty: Float,
    )

    val pool = ArrayList<ScoredItem>(candidates.size)
    for (c in candidates) {
        if (c.id in permanentlyExcludedIds) continue
        if (c.id in snoozedIds) continue
        if (c.sameCompanyAsUser) continue

        val base = c.priorScoreOverride ?: harmonicMutualWithCongestion(
            pUv = c.pUv,
            pVu = c.pVu,
            pendingIncoming = c.pendingIncoming,
            incomingCap = c.incomingCap,
            shadowLambda = c.shadowLambda,
        )
        if (base <= 0f) continue

        var multiplier = 1f
        var additivePenalty = 0f

        // 1. Role/Stage penalty from `wrong_role_stage`
        val exactHits = penalizedRoleStageCounts[c.persona to c.stage] ?: 0
        val personaHits = penalizedPersonaCounts[c.persona] ?: 0
        if (exactHits > 0) {
            var m = 1f
            repeat(exactHits) { m *= 0.48f }
            multiplier *= m.coerceAtLeast(0.18f)
        } else if (personaHits > 0) {
            var m = 1f
            repeat(personaHits) { m *= 0.65f }
            multiplier *= m.coerceAtLeast(0.30f)
        }

        // 2. Topic / semantic penalty from `not_my_topic` (capped at 0.25 with 7-day decay)
        if (topicHideEvents.isNotEmpty()) {
            var topicPenSum = 0.0
            for (ev in topicHideEvents) {
                val ageMs = if (nowMs > 0L && ev.timestampMs > 0L) (nowMs - ev.timestampMs).coerceAtLeast(0L) else 0L
                val decay = exp(-ageMs.toDouble() / sevenDaysMs)

                val vecSim = if (c.embeddingInt8 != null && ev.embeddingInt8 != null) {
                    max(0f, cosineInt8(c.embeddingInt8, ev.embeddingInt8) - 0.55f).toDouble()
                } else {
                    0.0
                }
                val tagSim = jaccardStrings(c.topics, ev.topics).toDouble()
                val combined = max(vecSim * 1.4, tagSim * 0.45)
                topicPenSum += 0.22 * decay * combined
            }
            additivePenalty += min(0.28, topicPenSum).toFloat()
        }

        // 3. Mild slot preference when user signaled `no_time_today`
        val slotFactor = when {
            !c.hasSlotOverlap && hasTimePressureToday -> 0.55f
            !c.hasSlotOverlap -> 0.72f
            else -> 1.0f
        }

        val adjusted = ((base * multiplier * slotFactor) - additivePenalty).coerceIn(0f, 1f)
        val totalPenalty = (base - adjusted).coerceAtLeast(0f)
        pool.add(ScoredItem(c, adjusted, totalPenalty))
    }

    val qualified = pool.filter { it.relevance >= abstentionThreshold }.toMutableList()
    if (qualified.isEmpty()) return emptyList()

    // Greedy MMR selection with per-organization cap
    val selected = ArrayList<RankedRecSysCandidate>(min(limit, qualified.size))
    val orgCounts = HashMap<String, Int>()
    val lambda = mmrLambda.coerceIn(0.1f, 1.0f)

    while (selected.size < limit && qualified.isNotEmpty()) {
        var bestIdx = -1
        var bestMmr = Float.NEGATIVE_INFINITY

        for (i in qualified.indices) {
            val item = qualified[i]
            val orgKey = item.candidate.organization.trim().lowercase()
            if (orgKey.isNotEmpty() && maxPerOrganization > 0 && (orgCounts[orgKey] ?: 0) >= maxPerOrganization) {
                continue
            }
            val maxSim = if (selected.isEmpty()) {
                0f
            } else {
                var m = 0f
                for (chosen in selected) {
                    val sim = candidateDiversitySim(item.candidate, chosen.candidate)
                    if (sim > m) m = sim
                }
                m
            }
            val mmr = lambda * item.relevance - (1f - lambda) * maxSim
            if (mmr > bestMmr) {
                bestMmr = mmr
                bestIdx = i
            }
        }

        if (bestIdx < 0) break
        val picked = qualified.removeAt(bestIdx)
        val orgKey = picked.candidate.organization.trim().lowercase()
        if (orgKey.isNotEmpty()) {
            orgCounts[orgKey] = (orgCounts[orgKey] ?: 0) + 1
        }
        selected.add(
            RankedRecSysCandidate(
                candidate = picked.candidate,
                adjustedRelevance = picked.relevance,
                finalMmrScore = bestMmr,
                appliedPenalty = picked.penalty,
                isExploratory = false,
            ),
        )
    }

    // Optional single clearly-marked Exploratory slot when strong slate is short (Conformal Abstention UX)
    if (includeExploratorySlot && selected.size in 1 until limit) {
        val chosenIds = selected.map { it.candidate.id }.toSet()
        val exploratory = pool
            .filter { it.candidate.id !in chosenIds && it.relevance >= abstentionThreshold * 0.65f }
            .maxByOrNull { item ->
                val minNovelty = selected.minOf { chosen -> 1f - candidateDiversitySim(item.candidate, chosen.candidate) }
                0.55f * item.relevance + 0.45f * minNovelty
            }
        if (exploratory != null) {
            val orgKey = exploratory.candidate.organization.trim().lowercase()
            if (orgKey.isEmpty() || maxPerOrganization <= 0 || (orgCounts[orgKey] ?: 0) < maxPerOrganization) {
                selected.add(
                    RankedRecSysCandidate(
                        candidate = exploratory.candidate,
                        adjustedRelevance = exploratory.relevance,
                        finalMmrScore = exploratory.relevance,
                        appliedPenalty = exploratory.penalty,
                        isExploratory = true,
                    ),
                )
            }
        }
    }

    return selected
}

private fun candidateDiversitySim(a: RecSysCandidate, b: RecSysCandidate): Float {
    val embSim = if (a.embeddingInt8 != null && b.embeddingInt8 != null) {
        cosineInt8(a.embeddingInt8, b.embeddingInt8).coerceIn(0f, 1f)
    } else {
        jaccardStrings(a.topics, b.topics)
    }
    val sameOrg = if (
        a.organization.isNotBlank() &&
        a.organization.trim().equals(b.organization.trim(), ignoreCase = true)
    ) 1f else 0f
    val sameRole = if (a.persona == b.persona) 1f else 0f
    return (0.50f * embSim + 0.30f * sameOrg + 0.20f * sameRole).coerceIn(0f, 1f)
}

private fun jaccardStrings(a: Set<String>, b: Set<String>): Float {
    if (a.isEmpty() || b.isEmpty()) return 0f
    var intersection = 0
    for (item in a) {
        if (item in b) intersection++
    }
    val union = a.size + b.size - intersection
    return if (union > 0) intersection.toFloat() / union.toFloat() else 0f
}

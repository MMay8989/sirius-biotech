package ru.siriusbiotech.scanner

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Loads the bundled Sirius.Biotech Floor-2 vector map (`assets/map/floor2.bin`, `meta.json`, `places.json`)
 * in Floor-2 local metric coordinates `(lx, ly, lz)` where:
 *  - `plan_x = lx + centerX (200.0)`, `plan_y = ly + centerY (110.0)`
 *  - `bbox = [-147.5, -80.3, 162.4, 204.4]` (309.9 m x 284.7 m)
 *  - `elev = 5.25 m`, floor plane is `lz = 0.0 m`.
 */
class Floor2MapData(
    val title: String,
    val centerX: Double,
    val centerY: Double,
    val floorElevM: Double,
    val bbox: FloatArray,
    val wallXY: FloatArray,
    val wallIdx: IntArray,
    val roomXY: FloatArray,
    val roomIdx: IntArray,
    val roomRgb: ByteArray,
    val doorXY: FloatArray,
    val stairXY: FloatArray,
    val furnXY: FloatArray,
    val anchors: List<Floor2AnchorPoint>,
    val quickAnchors: List<Floor2AnchorPoint>,
)

object Floor2MapStore {

    private val QUICK_ANCHOR_KEYS = listOf(
        "Вход № 1",
        "Вход № 2",
        "Зал «Атом»",
        "Библиотека",
        "Зал пленарных заседаний",
        "Стенд 9",
        "Стенд 20",
        "1. Зал «Мишень»",
        "2. Зал «Зима»",
        "Партнеринг",
    )

    fun load(context: Context): Floor2MapData {
        val am = context.assets
        val metaText = am.open("map/meta.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val meta = JSONObject(metaText)

        val title = meta.optString("title", "Сириус БИОТЕХ · 2 этаж")
        val cArr = meta.getJSONArray("center")
        val centerX = cArr.getDouble(0)
        val centerY = cArr.getDouble(1)

        val floorObj = meta.getJSONArray("floors").getJSONObject(0)
        val floorElevM = floorObj.optDouble("elev", 5.25)
        val bbArr = floorObj.getJSONArray("bbox")
        val bbox = FloatArray(4) { bbArr.getDouble(it).toFloat() }

        // Parse binary arrays from floor2.bin
        val binBytes = am.open("map/floor2.bin").use { it.readBytes() }
        val arrays = parseFloor2Bin(binBytes)

        val wallXY = readFloatArray(arrays.getValue("wall_xy"))
        val wallIdx = readIntArray(arrays.getValue("wall_idx"))
        val roomXY = readFloatArray(arrays.getValue("room_xy"))
        val roomIdx = readIntArray(arrays.getValue("room_idx"))
        val roomRgb = arrays.getValue("room_rgb")
        val doorXY = arrays["door_xy"]?.let { readFloatArray(it) } ?: FloatArray(0)
        val stairXY = arrays["stair_xy"]?.let { readFloatArray(it) } ?: FloatArray(0)
        val furnXY = arrays["furn_xy"]?.let { readFloatArray(it) } ?: FloatArray(0)

        // Build Floor-2 anchor catalog from meta.json labels (already in local metric coords)
        val anchorMap = LinkedHashMap<String, Floor2AnchorPoint>()
        val labelsArr = floorObj.getJSONArray("labels")
        for (i in 0 until labelsArr.length()) {
            val l = labelsArr.getJSONArray(i)
            val lx = l.getDouble(0)
            val ly = l.getDouble(1)
            val text = l.getString(2).trim()
            val sub = l.optString(3, "").trim()
            val prio = l.optInt(4, 1)
            if (text.isNotEmpty()) {
                anchorMap[text] = Floor2AnchorPoint(
                    id = "meta_$i",
                    label = text,
                    subtitle = sub,
                    lx = lx,
                    ly = ly,
                    lz = 0.0,
                    priority = prio,
                )
            }
        }

        // Enrich with places.json rooms/escalators (converting absolute plan coords -> local coords)
        runCatching {
            val placesText = am.open("map/places.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            val places = JSONObject(placesText)
            val roomsArr = places.optJSONArray("rooms") ?: JSONArray()
            for (i in 0 until roomsArr.length()) {
                val r = roomsArr.getJSONObject(i)
                val roomId = r.optInt("id", -1)
                val nums = r.optJSONArray("nums") ?: continue
                val names = r.optJSONArray("names")
                val rLabels = r.optJSONArray("labels")
                val pole = r.optJSONArray("pole")
                for (j in 0 until nums.length()) {
                    val label = nums.optString(j, "").trim()
                    if (label.isEmpty() || anchorMap.containsKey(label)) continue
                    val pt = if (rLabels != null && j < rLabels.length()) {
                        rLabels.getJSONArray(j)
                    } else {
                        pole ?: continue
                    }
                    val lx = pt.getDouble(0) - centerX
                    val ly = pt.getDouble(1) - centerY
                    val sub = names?.optString(j, "")?.trim().orEmpty()
                    anchorMap[label] = Floor2AnchorPoint(
                        id = "place_${roomId}_$j",
                        label = label,
                        subtitle = sub,
                        lx = lx,
                        ly = ly,
                        lz = 0.0,
                        priority = 1,
                        roomId = roomId.takeIf { it > 0 },
                    )
                }
            }
        }

        // Also add escalator connectors from meta.json if not present
        val conns = meta.optJSONArray("conns") ?: JSONArray()
        for (i in 0 until conns.length()) {
            val c = conns.getJSONObject(i)
            val name = c.optString("name", "").trim()
            val pos2 = c.optJSONObject("pos")?.optJSONArray("2") ?: continue
            if (name.isNotEmpty() && !anchorMap.containsKey(name)) {
                anchorMap[name] = Floor2AnchorPoint(
                    id = "conn_$i",
                    label = name,
                    subtitle = c.optString("kind", "escalator"),
                    lx = pos2.getDouble(0),
                    ly = pos2.getDouble(1),
                    lz = 0.0,
                    priority = 2,
                )
            }
        }

        val allAnchors = anchorMap.values.sortedWith(
            compareByDescending<Floor2AnchorPoint> { it.priority }.thenBy { it.label }
        )
        val quick = QUICK_ANCHOR_KEYS.mapNotNull { key ->
            allAnchors.firstOrNull { it.label == key }
        }.ifEmpty { allAnchors.take(8) }

        return Floor2MapData(
            title = title,
            centerX = centerX,
            centerY = centerY,
            floorElevM = floorElevM,
            bbox = bbox,
            wallXY = wallXY,
            wallIdx = wallIdx,
            roomXY = roomXY,
            roomIdx = roomIdx,
            roomRgb = roomRgb,
            doorXY = doorXY,
            stairXY = stairXY,
            furnXY = furnXY,
            anchors = allAnchors,
            quickAnchors = quick,
        )
    }

    internal fun parseFloor2Bin(bytes: ByteArray): Map<String, ByteArray> {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val hl = bb.getInt(0)
        val hdr = JSONArray(String(bytes, 4, hl, Charsets.UTF_8))
        var base = 4 + hl
        base += (4 - base % 4) % 4
        val out = HashMap<String, ByteArray>()
        for (i in 0 until hdr.length()) {
            val h = hdr.getJSONObject(i)
            val k = h.getString("k")
            val off = base + h.getInt("off")
            val len = h.getInt("len")
            out[k] = if (len > 0 && off + len <= bytes.size) {
                bytes.copyOfRange(off, off + len)
            } else {
                ByteArray(0)
            }
        }
        return out
    }

    private fun readFloatArray(bytes: ByteArray): FloatArray {
        val count = bytes.size / 4
        val out = FloatArray(count)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(out)
        return out
    }

    private fun readIntArray(bytes: ByteArray): IntArray {
        val count = bytes.size / 4
        val out = IntArray(count)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(out)
        return out
    }
}

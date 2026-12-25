package com.gmcnav.navi

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import com.gmcnav.navi.core.AssetSource
import com.gmcnav.navi.core.Building
import com.gmcnav.navi.core.CellMap
import com.gmcnav.navi.core.Planner
import com.gmcnav.navi.core.PrefixAssets
import com.gmcnav.navi.core.RadioMap
import com.gmcnav.navi.core.ReplayIndex
import com.gmcnav.navi.core.Router
import com.gmcnav.navi.core.Search
import com.gmcnav.navi.core.SiteInfo
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

/** Active site models: building, routing, search and optional radio model. */
class SiteModel(val info: SiteInfo, val b: Building, val router: Router, val planner: Planner, val search: Search) {
    @Volatile var radio = RadioMap()
    @Volatile var cells = CellMap()
}

/**
 * Loads the sanitized Floor-2 Biotech site in stages off the main thread and caches it in memory:
 * MAP (floor2.bin geometry) -> MODEL (Building, Router, Planner, Search over nav2.u16 & places.json) -> RADIO (optional).
 */
class SiteLoader(val info: SiteInfo, private val app: Context) {
    @Volatile var map: MapData? = null; private set
    @Volatile var model: SiteModel? = null; private set
    @Volatile var radioDone = false; private set
    @Volatile var footprint: DoubleArray? = null; private set
    @Volatile var error: String? = null; private set
    private val main = Handler(Looper.getMainLooper())
    private class Sub(val l: Core.LoadListener) { var map = false; var model = false; var radio = false; var fp = false; var err = false }
    private val subs = ArrayList<Sub>()
    private val tids = java.util.Collections.synchronizedList(ArrayList<Int>())

    /** Adds a listener (main thread): stages already loaded are delivered immediately in order. */
    fun listen(l: Core.LoadListener) { subs.add(Sub(l)); dispatch() }
    fun unlisten(l: Core.LoadListener) { subs.removeAll { it.l === l } }

    private fun dispatch() {
        for (s in subs.toList()) {
            if (s !in subs) continue
            val e = error
            if (e != null) { if (!s.err) { s.err = true; s.l.onError(e) }; continue }
            map?.let { if (!s.map) { s.map = true; s.l.onMap(it) } }
            if (s.map && !s.fp) footprint?.let { s.fp = true; s.l.onFootprint(it) }
            if (s.map && model != null && !s.model) { s.model = true; s.l.onModel() }
            if (s.model && radioDone && !s.radio) { s.radio = true; s.l.onRadio() }
        }
    }

    private fun post() = main.post { dispatch() }

    fun boost() { synchronized(tids) { for (t in tids) runCatching { Process.setThreadPriority(t, Process.THREAD_PRIORITY_DEFAULT) } } }

    fun start(background: Boolean) {
        val t0 = SystemClock.elapsedRealtime()
        val prio = if (background) Process.THREAD_PRIORITY_BACKGROUND else Process.THREAD_PRIORITY_DEFAULT
        fun mark(w: String) {
            val n = SystemClock.elapsedRealtime()
            android.util.Log.i("GmcNavi", "load ${info.id}: $w at +${n - t0} ms")
        }
        fun fail(t: Throwable) {
            if (error == null) {
                error = t.message ?: t.toString()
                android.util.Log.e("GmcNavi", "load ${info.id} failed", t)
                post()
            }
        }
        fun th(name: String, body: () -> Unit) = thread(name = name) {
            tids.add(Process.myTid())
            Process.setThreadPriority(prio)
            try { body() } catch (t: Throwable) { fail(t) }
        }
        val buildingLatch = CountDownLatch(1)
        val modelLatch = CountDownLatch(1)
        var building: Building? = null
        th("load-map") {
            val d = MapData(app, info.prefix)
            map = d
            mark("map geometry (floor 2)")
            post()
            val io = Prefetch(
                app,
                listOf("${info.prefix}map/places.json") +
                    d.floors.map { "${info.prefix}map/nav${it.n}.u16" } +
                    listOf("${info.prefix}map/walked.json", "${info.prefix}map/stairs.json"),
                prio,
            )
            th("load-model") {
                try {
                    val b = Building(PrefixAssets(AssetSource { io.open(it) }, info.prefix))
                    building = b
                    buildingLatch.countDown()
                    mark("building")
                    val router = Router(b).apply { userLevel = 0 }
                    val planner = Planner(b, router).apply { clearClosures() }
                    mark("router + planner")
                    val search = Search(b)
                    EventPresentation.filter(search)
                    mark("search")
                    model = SiteModel(info, b, router, planner, search)
                    post()
                } finally {
                    buildingLatch.countDown()
                    modelLatch.countDown()
                }
            }
            th("load-radio") {
                val r = RadioMap()
                val c = CellMap()
                runCatching { r.loadPacked(app.assets.open("${info.prefix}radio/wifi.json").bufferedReader().readText()) }
                runCatching { c.loadPacked(app.assets.open("${info.prefix}radio/cell.json").bufferedReader().readText()) }
                Core.ensureReplayIndex(app)
                buildingLatch.await()
                val b = building ?: return@th
                Core.addImported(app, info, b, r, c)
                if (Core.savedFootprint(app, info) == null) {
                    footprint = b.footprint.also { Core.saveFootprint(app, info, it) }
                    mark("footprint")
                    post()
                }
                modelLatch.await()
                val m = model ?: return@th
                m.radio = r
                m.cells = c
                radioDone = true
                mark("ready")
                post()
            }
        }
    }
}

/** Single reader thread prefetches asset files in order without AssetManager lock contention. */
class Prefetch(private val app: Context, files: List<String>, prio: Int) {
    private val data = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    private val ready = files.associateWith { CountDownLatch(1) }

    init {
        thread(name = "load-io") {
            Process.setThreadPriority(prio)
            for (f in files) {
                runCatching { data[f] = app.assets.open(f).use { it.readBytes() } }
                ready.getValue(f).countDown()
            }
        }
    }

    fun open(path: String): java.io.InputStream {
        val l = ready[path] ?: return app.assets.open(path)
        l.await()
        return data.remove(path)?.let { java.io.ByteArrayInputStream(it) } ?: app.assets.open(path)
    }
}

/**
 * Process-scoped cache for the sanitized Floor-2 Biotech site ([SiteLoader]).
 * Once loaded, re-entering [MainActivity] delivers cached map + building + router + search immediately.
 */
object Core {
    interface LoadListener {
        fun onMap(d: MapData)
        fun onFootprint(fp: DoubleArray) {}
        fun onModel()
        fun onRadio()
        fun onError(msg: String)
    }

    private val BIOTECH_SITE = SiteInfo(
        id = "sirius_biotech",
        title = "Сириус БИОТЕХ · НТУ «Сириус», 2 этаж",
        prefix = "",
        lon = Building.GEO_LON,
        lat = Building.GEO_LAT,
        radiusM = 300.0,
    )

    @Volatile var sites: List<SiteInfo> = listOf(BIOTECH_SITE); private set
    @Volatile private var active: SiteLoader? = null
    private val loaders = LinkedHashMap<String, SiteLoader>()

    val site: SiteInfo get() = active?.info ?: BIOTECH_SITE
    val model: SiteModel? get() = active?.model
    val b: Building get() = model!!.b
    val router: Router get() = model!!.router
    val planner: Planner get() = model!!.planner
    val search: Search get() = model!!.search
    val radio: RadioMap get() = model!!.radio
    val cells: CellMap get() = model!!.cells
    val ready: Boolean get() = active?.model != null
    val radioReady: Boolean get() = active?.radioDone == true
    val error: String? get() = active?.error
    @Volatile var replayIndex: ReplayIndex = ReplayIndex("{}"); private set

    fun assets(ctx: Context) = AssetSource { ctx.assets.open(it) }

    fun load(ctx: Context, l: LoadListener): SiteLoader {
        val app = ctx.applicationContext
        val info = BIOTECH_SITE
        val ld = loaders.remove(info.id)?.takeIf { it.error == null }?.also { it.boost() }
            ?: SiteLoader(info, app).also { it.start(background = false) }
        loaders[info.id] = ld
        active = ld
        ld.listen(l)
        return ld
    }

    fun isLoaded(id: String) = loaders[id]?.model != null

    fun trim() {
        val a = active ?: return
        loaders.keys.filter { it != a.info.id }.forEach { loaders.remove(it) }
    }

    @Synchronized fun ensureReplayIndex(app: Context) {
        if (replayIndex.parts.isEmpty()) {
            runCatching {
                replayIndex = ReplayIndex(app.assets.open("replay/index.json").bufferedReader().readText())
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    private fun stamp(app: Context, info: SiteInfo) =
        runCatching { app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime }.getOrDefault(0L)

    fun saveFootprint(app: Context, info: SiteInfo, fp: DoubleArray) {
        app.getSharedPreferences("navi", Context.MODE_PRIVATE).edit()
            .putString("fp_${info.id}", "${stamp(app, info)};" + fp.joinToString(",")).apply()
    }

    fun savedFootprint(ctx: Context, info: SiteInfo): DoubleArray? {
        val s = ctx.getSharedPreferences("navi", Context.MODE_PRIVATE).getString("fp_${info.id}", null) ?: return null
        val (st, v) = s.split(";").takeIf { it.size == 2 } ?: return null
        if (st.toLongOrNull() != stamp(ctx.applicationContext, info)) return null
        return v.split(",").mapNotNull { it.toDoubleOrNull() }.takeIf { it.size == 4 }?.toDoubleArray()
    }

    fun importedDir(ctx: Context) = File(ctx.filesDir, "sessions").also { it.mkdirs() }

    fun addImported(ctx: Context, info: SiteInfo, b: Building, r: RadioMap, c: CellMap) {
        val imported = (importedDir(ctx).listFiles()?.filter { File(it, "marks.json").exists() && File(it, "fp_marks.jsonl").exists() } ?: emptyList())
            .filter { d ->
                (runCatching { (com.gmcnav.navi.core.Json.parse(File(d, "session.json").readText()) as Map<*, *>)["site"] as? String }.getOrNull() ?: info.id) == info.id
            }
        if (imported.isEmpty()) return
        val importedIds = imported.map { it.name }.toSet()
        val drop = r.sessions.withIndex().filter { it.value in importedIds }.map { it.index }.toSet()
        r.points.removeAll { it.session in drop }
        for (d in imported) {
            r.addSession(d.name, File(d, "marks.json").readText(), File(d, "fp_marks.jsonl").readText()) { f, x, y ->
                val fi = b.fi(f); fi < 0 || b.snapXY(fi, x, y, 3.0) < 0
            }
            File(d, "cell_fp.jsonl").takeIf { it.exists() }?.let { c.addJsonl(it.readText()) }
        }
    }

    fun importZip(ctx: Context, input: java.io.InputStream): String {
        val files = HashMap<String, HashMap<String, ByteArray>>()
        ZipInputStream(input).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.isDirectory) continue
                val name = e.name.replace('\\', '/')
                val base = name.substringAfterLast('/')
                if (base !in setOf("marks.json", "fp_marks.jsonl", "cell_fp.jsonl", "session.json")) continue
                val dir = name.substringBeforeLast('/', "")
                files.getOrPut(dir) { HashMap() }[base] = z.readBytes()
            }
        }
        var n = 0
        val ids = ArrayList<String>()
        for ((dir, m) in files) {
            if ("marks.json" !in m || "fp_marks.jsonl" !in m) continue
            val id = runCatching { com.gmcnav.navi.core.Json.parse(String(m.getValue("marks.json"))).let { (it as Map<*, *>)["session"] as? String } }.getOrNull()
                ?: dir.substringAfterLast('/').ifEmpty { "import_${System.currentTimeMillis()}" }
            val out = File(importedDir(ctx), id.replace(Regex("[^A-Za-z0-9_.-]"), "_")).also { it.mkdirs() }
            for ((k, v) in m) File(out, k).writeBytes(v)
            n++; ids.add(id)
        }
        if (n == 0) return "В архиве нет сессий калибровки (marks.json + fp_marks.jsonl)"
        return "Импортировано сессий: $n (${ids.joinToString()})"
    }
}

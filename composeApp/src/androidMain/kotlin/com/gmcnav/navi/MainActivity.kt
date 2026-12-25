package com.gmcnav.navi

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.gmcnav.navi.core.Building
import com.gmcnav.navi.core.Categories
import com.gmcnav.navi.core.Closure
import com.gmcnav.navi.core.ClosureSpec
import com.gmcnav.navi.core.Fix
import com.gmcnav.navi.core.GridPt
import com.gmcnav.navi.core.Guidance
import com.gmcnav.navi.core.GuidanceState
import com.gmcnav.navi.core.MType
import com.gmcnav.navi.core.Maneuver
import com.gmcnav.navi.core.Orientation
import com.gmcnav.navi.core.Phrases
import com.gmcnav.navi.core.Place
import com.gmcnav.navi.core.PlanGate
import com.gmcnav.navi.core.Route
import com.gmcnav.navi.core.Search
import com.gmcnav.navi.core.SearchItem
import com.gmcnav.navi.core.VoiceMode
import com.gmcnav.navi.core.VoicePlanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import ru.siriusbiotech.app.R
import ru.siriusbiotech.app.data.MapVenueData
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Authentic mv/navigator indoor map & turn-by-turn routing Activity for Sirius.Biotech 2026/2027
 * (Sanitized Masked Floor-2 plan of NTU Sirius).
 *
 * Edge-to-edge native View hierarchy: OpenGL ES 3 vector floor plan ([MapGLView]), interactive overlay
 * ([NaviMapView]), draggable bottom sheets ([DragSheet]), non-overlapping floating HUD ([HudLayout]),
 * and native enrolled-event/meeting route suggestions from the Sirius.Biotech MSS shell.
 */
class MainActivity : Activity() {
    private enum class Mode { BROWSE, PLAN, GUIDE }

    private data class NavSuggestion(
        val title: String,
        val time: String,
        val venue: String,
        val poiId: String,
    )

    private data class ServerClosure(
        val id: String,
        val title: String,
        val reason: String,
        val floor: Int,
        val kind: String,
        val x: Double?,
        val y: Double?,
        val radiusM: Double,
        val polygon: List<Pair<Double, Double>>,
        val active: Boolean,
    )

    private data class ServerPoiOverride(
        val id: String,
        val poiId: String,
        val name: String,
        val shortName: String,
        val category: String,
        val hallNum: Int?,
        val floor: Int,
        val x: Double,
        val y: Double,
        val description: String,
        val partnerId: String,
        val hidden: Boolean,
    )

    private data class ServerMaskedZone(
        val id: String,
        val label: String,
        val floor: Int,
        val polygon: List<Pair<Double, Double>>,
        val active: Boolean,
    )

    private data class ServerMapConfig(
        val revision: String,
        val floor: Int,
        val centerX: Double?,
        val centerY: Double?,
        val closures: List<ServerClosure>,
        val poisOverride: List<ServerPoiOverride>,
        val maskedZones: List<ServerMaskedZone>,
    )

    private data class AdminClosureInfo(
        val serverId: String,
        val title: String,
        val reason: String,
        val floor: Int,
        val kind: String,
    )

    private data class PendingRemotePoiTarget(
        val rawPoiId: String,
        val fromQuery: String? = null,
        val autoGo: Boolean = false,
        val isRoute: Boolean = true,
    )

    companion object {
        private const val TAG = "GmcNavi"
        const val EXTRA_DEST_POI = "extra_dest_poi"
        const val EXTRA_FOCUS_POI = "extra_focus_poi"
        const val EXTRA_SUGGESTIONS_JSON = "extra_suggestions_json"
        const val EXTRA_API_BASE_URL = "extra_api_base_url"
        const val DEFAULT_API_BASE_URL = "https://158.160.205.107"
        private const val FLOOR_2 = 2
        private const val MAP_BG = 0xFFECEFEA.toInt()
        private const val SYNC_TIMEOUT_MS = 6_000
        private const val RESUME_SYNC_MIN_INTERVAL_MS = 15_000L
        private const val MAX_CONFIG_BYTES = 2 * 1024 * 1024
        private const val PREF_MAP_CONFIG_JSON = "server_map_config_json"
        private const val PREF_MAP_CONFIG_URL = "server_map_config_url"
        private const val PREF_MAP_CONFIG_ETAG = "server_map_config_etag"
        private const val SESSION_PREFS = "sirius_demo_session"
        private const val KEY_BASE_URL = "base_url"
        private const val META_API_BASE_URL = "ru.siriusbiotech.app.API_BASE_URL"
        private val DEBUG_LOOPBACK_HOSTS = setOf("10.0.2.2", "127.0.0.1", "localhost", "::1")

        // Process-scoped pristine snapshots so repeated live server syncs across Activity
        // recreations never duplicate or permanently drop base searchable places / map labels.
        private var pristineSearchIdentity: Int = 0
        private var pristineSearchItems: List<SearchItem> = emptyList()
        private var pristineFloorIdentity: Int = 0
        private var pristineFloorLabels: List<Label> = emptyList()
    }

    private val main = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var prefs: SharedPreferences
    private lateinit var root: FrameLayout
    private lateinit var gl: MapGLView
    private lateinit var map: NaviMapView
    private val vp = Viewport()
    private var data: MapData? = null
    private lateinit var pos: Positioning
    private lateinit var voice: VoicePlayer
    private val vplan = VoicePlanner()

    private var apiBaseUrl: String = DEFAULT_API_BASE_URL
    private var pendingServerConfig: ServerMapConfig? = null
    private var appliedClosureSignature: String? = null
    private var lastSyncStartedAtMs: Long = 0L
    @Volatile private var syncInFlight: Boolean = false
    @Volatile private var serverConfigSyncedOnce: Boolean = false
    private val syncGen = AtomicInteger(0)
    @Volatile private var lastConfigEtag: String? = null
    @Volatile private var lastConfigBaseUrl: String? = null
    private var activeAdminClosureCount: Int = 0
    private val closureDetails = HashMap<Int, AdminClosureInfo>()
    private var activeMaskedPolygons: List<List<Pair<Double, Double>>> = emptyList()
    private var serverPoiOverrides: List<ServerPoiOverride> = emptyList()
    private val poiOverridesByCanonicalId = HashMap<String, ServerPoiOverride>()
    private var serverCenterX: Double = MapVenueData.CENTER_X
    private var serverCenterY: Double = MapVenueData.CENTER_Y
    private var pendingRemotePoiTarget: PendingRemotePoiTarget? = null
    private var phrasesRecChecker: ((String) -> Boolean)? = null

    private var mode = Mode.BROWSE
    private var floor = FLOOR_2
    private var follow = false
    private var lastFix: Fix? = null
    private var from: Place? = null
    private var to: Place? = null
    private var routes: List<Route> = emptyList()
    private var active = 0
    @Volatile private var guidance: Guidance? = null
    @Volatile private var gstate: GuidanceState? = null
    private var accessible = false
    private var rerouting = false
    private var noRouteToastT = 0L

    private val planGate = PlanGate { if (Core.ready) Core.router.bumpGen() }
    private var guideSeq = 0
    private var pendingGo = false
    private var arrivedShown = false

    private var routeSuggestions: List<NavSuggestion> = emptyList()

    // system bars / cutout / keyboard (px)
    private var insT = 0; private var insB = 0; private var insL = 0; private var insR = 0; private var imeB = 0

    // views
    private lateinit var sbsBack: TextView
    private lateinit var status: TextView
    private lateinit var hud: HudLayout
    private lateinit var floorBox: LinearLayout
    private lateinit var floorsScroll: ScrollView
    private val floorBtns = HashMap<Int, TextView>()
    private lateinit var plate: LinearLayout
    private lateinit var plateMain: LinearLayout
    private lateinit var plateIcon: ImageView
    private lateinit var plateDist: TextView
    private lateinit var plateHint: TextView
    private lateinit var plateNext: LinearLayout
    private lateinit var plateNextIcon: ImageView
    private lateinit var browseBar: LinearLayout
    private lateinit var planSheet: DragSheet
    private lateinit var etaSheet: DragSheet
    private lateinit var etaRow: LinearLayout
    private lateinit var etaDist: TextView
    private lateinit var etaTime: TextView
    private lateinit var etaMin: TextView
    private lateinit var etaProgress: ProgressBar
    private lateinit var etaSoundIcon: ImageView
    private lateinit var etaSoundLabel: TextView
    private lateinit var voiceBtn: FrameLayout
    private lateinit var locBtn: FrameLayout
    private lateinit var compassBtn: FrameLayout
    private lateinit var zoomBox: LinearLayout
    private var overlay: View? = null
    private lateinit var loadingView: FrameLayout
    private lateinit var loadingTitle: TextView
    private lateinit var loadingText: TextView
    private var loader: SiteLoader? = null
    private var mapShown = false
    private var footprintFromCache = false
    private var userMovedMap = false
    private var pendingReady: (() -> Unit)? = null

    private class SheetH(val holder: FrameLayout, val card: DragSheet, val dim: View?, val modal: Boolean, val onDismiss: (() -> Unit)?)
    private var sheetH: SheetH? = null

    private var camAnim: ValueAnimator? = null
    private var camGoal: Cam? = null
    private class Cam(val cx: Float, val cy: Float, val scale: Float, val rot: Float)

    private var arrowAnim: ValueAnimator? = null
    private var posMsg: String? = "Позиционирование недоступно. Выберите начало вручную: поиск или карта → «Отсюда»"
    @Volatile private var visible = false

    // ================================================================== lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("navi", MODE_PRIVATE)
        accessible = prefs.getBoolean("accessible", false)
        vplan.mode = runCatching { VoiceMode.valueOf(prefs.getString("voice", "ALL")!!) }.getOrDefault(VoiceMode.ALL)
        apiBaseUrl = resolveApiBaseUrl(intent)
        parseSuggestions(intent)

        root = FrameLayout(this).apply { noClip() }
        setContentView(root)
        window.setBackgroundDrawable(ColorDrawable(MAP_BG))
        edgeToEdge()
        root.setOnApplyWindowInsetsListener { _, wi -> readInsets(wi); applyInsets(); wi }

        buildLoadingView()
        root.addView(loadingView, lp(MATCH, MATCH))

        sbsBack = text("В меню SBS", 14, Ya.TEXT, true).apply {
            gravity = Gravity.CENTER
            background = ripple(Color.WHITE, 12)
            elevation = dp(80).toFloat()
            minWidth = dp(116)
            setPadding(dp(14), 0, dp(14), 0)
            contentDescription = "Вернуться в главное меню SBS"
            setOnClickListener { finish() }
        }
        root.addView(sbsBack, lp(WRAP, dp(48), Gravity.TOP or Gravity.START))

        voice = VoicePlayer(applicationContext)
        voice.muted = vplan.mode == VoiceMode.OFF
        val appAssets = applicationContext.assets
        val recCache = HashMap<String, Boolean>()
        val recChecker: (String) -> Boolean = { k ->
            recCache.getOrPut(k) { runCatching { appAssets.openFd("sounds/ru_alice/$k/0.mp3").close(); true }.getOrDefault(false) }
        }
        phrasesRecChecker = recChecker
        Phrases.hasRec = recChecker
        pos = Positioning(this) { onFix(it) }
        loader = Core.load(this, loadListener)
        loadingTitle.text = Core.site.short
        syncMapConfigFromServer(force = true)
    }

    // ------------------------------------------------------------------ staged loading
    private val loadListener = object : Core.LoadListener {
        override fun onMap(d: MapData) { if (!isDestroyed) setupMap(d) }
        override fun onFootprint(fp: DoubleArray) { if (!isDestroyed) onFootprintReady(fp) }
        override fun onModel() { if (!isDestroyed) onModelReady() }
        override fun onRadio() { if (!isDestroyed) onRadioReady() }
        override fun onError(msg: String) {
            if (!isDestroyed) {
                Fx.show(loadingView)
                loadingText.text = "Ошибка загрузки карты: $msg"
            }
        }
    }

    private fun buildLoadingView() {
        loadingView = FrameLayout(this).apply { setBackgroundColor(MAP_BG); isClickable = true; elevation = dp(70).toFloat() }
        loadingView.addView(ImageView(this).apply { setImageResource(R.mipmap.ic_launcher) }, lp(dp(84), dp(84), Gravity.CENTER))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        loadingTitle = text("Сириус БИОТЕХ", 19, Ya.TEXT, true).apply { gravity = Gravity.CENTER }
        col.addView(loadingTitle, llp(MATCH, WRAP))
        col.addView(
            ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                isIndeterminate = true
                indeterminateTintList = ColorStateList.valueOf(Ya.BLUE)
            },
            llp(dp(140), dp(6)).apply { topMargin = dp(14); gravity = Gravity.CENTER_HORIZONTAL },
        )
        loadingText = text("Загружаем план 2 этажа…", 13, Ya.TEXT2).apply { gravity = Gravity.CENTER; setPadding(dp(24), dp(10), dp(24), 0) }
        col.addView(loadingText, llp(MATCH, WRAP))
        loadingView.addView(col, lp(MATCH, WRAP, Gravity.CENTER).apply { topMargin = dp(140) })
    }

    private fun revealMap() {
        if (loadingView.parent != null) {
            loadingView.animate().alpha(0f).setDuration(220).setInterpolator(Ease.standard)
                .withEndAction { (loadingView.parent as? FrameLayout)?.removeView(loadingView) }.start()
        }
    }

    override fun onStart() { super.onStart(); visible = true }
    override fun onStop() { visible = false; super.onStop() }

    override fun onResume() {
        super.onResume(); visible = true
        if (::gl.isInitialized) gl.onResume()
        updateStatus()
        if (SystemClock.elapsedRealtime() - lastSyncStartedAtMs >= RESUME_SYNC_MIN_INTERVAL_MS) {
            syncMapConfigFromServer(force = false)
        }
    }

    override fun onPause() {
        visible = false
        if (mode != Mode.GUIDE) { pos.stop(); voice.stopAll() }
        camAnim?.cancel(); arrowAnim?.cancel()
        if (::gl.isInitialized) gl.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        ioScope.cancel()
        camAnim?.cancel(); arrowAnim?.cancel()
        loader?.unlisten(loadListener)
        main.removeCallbacksAndMessages(null)
        if (::hud.isInitialized && root.viewTreeObserver.isAlive) root.viewTreeObserver.removeOnPreDrawListener(preDraw)
        if (Phrases.hasRec === phrasesRecChecker) {
            Phrases.hasRec = { true }
        }
        phrasesRecChecker = null
        pos.quit(); voice.release()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::hud.isInitialized) root.afterLayout { applyAdaptive() }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) Core.trim()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            sheetH != null -> closeSheet()
            overlay != null -> closeOverlay()
            !::planSheet.isInitialized -> finish()
            mode == Mode.GUIDE -> if (etaSheet.state == DragSheet.State.EXPANDED) etaSheet.setState(DragSheet.State.COLLAPSED) else askFinish()
            mode == Mode.PLAN -> if (planSheet.state == DragSheet.State.EXPANDED && planSheet.hasCollapsed()) planSheet.setState(DragSheet.State.COLLAPSED) else closePlan()
            else -> finish()
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent == null || !::hud.isInitialized) return
        setIntent(intent)
        val newBase = resolveApiBaseUrl(intent)
        val baseChanged = newBase != apiBaseUrl
        apiBaseUrl = newBase
        parseSuggestions(intent)
        if (baseChanged || SystemClock.elapsedRealtime() - lastSyncStartedAtMs >= RESUME_SYNC_MIN_INTERVAL_MS) {
            syncMapConfigFromServer(force = baseChanged)
        }
        if (!Core.ready) return
        handleExtras(intent)
        updateStatus()
    }

    // ------------------------------------------------------------------ edge-to-edge & insets
    private fun edgeToEdge() {
        val w = window
        w.statusBarColor = Color.TRANSPARENT; w.navigationBarColor = Color.TRANSPARENT
        w.isStatusBarContrastEnforced = false; w.isNavigationBarContrastEnforced = false
        w.attributes = w.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false)
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            w.insetsController?.setSystemBarsAppearance(light, light)
        } else @Suppress("DEPRECATION") {
            w.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        }
    }

    private fun readInsets(wi: WindowInsets) {
        if (Build.VERSION.SDK_INT >= 30) {
            val s = wi.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            insT = s.top; insB = s.bottom; insL = s.left; insR = s.right
            imeB = wi.getInsets(WindowInsets.Type.ime()).bottom
        } else @Suppress("DEPRECATION") {
            val c = wi.displayCutout
            insT = max(wi.stableInsetTop, c?.safeInsetTop ?: 0); insB = wi.stableInsetBottom
            insL = max(wi.stableInsetLeft, c?.safeInsetLeft ?: 0); insR = max(wi.stableInsetRight, c?.safeInsetRight ?: 0)
            imeB = wi.systemWindowInsetBottom
        }
        insT += dp(56) // Reserve clean top-left toolbar row for «В меню SBS» above map controls.
    }

    private fun applyInsets() {
        if (::sbsBack.isInitialized) {
            (sbsBack.layoutParams as FrameLayout.LayoutParams).apply { topMargin = max(dp(8), insT - dp(48)); leftMargin = insL + dp(8) }
            sbsBack.requestLayout()
        }
        overlay?.setPadding(insL, max(0, insT - dp(56)), insR, max(insB, imeB))
        if (!::hud.isInitialized) return
        (status.layoutParams as FrameLayout.LayoutParams).topMargin = insT + dp(8)
        (plate.layoutParams as FrameLayout.LayoutParams).apply { topMargin = insT + dp(8); leftMargin = insL + dp(12); rightMargin = insR + dp(84) }
        hud.insT = insT; hud.insB = insB; hud.insL = insL; hud.insR = insR
        planSheet.getChildAt(0).let { it.setPadding(it.paddingLeft, it.paddingTop, it.paddingRight, dp(14) + insB) }
        etaSheet.getChildAt(0).let { it.setPadding(it.paddingLeft, it.paddingTop, it.paddingRight, dp(12) + insB) }
        for (s in listOf(planSheet, etaSheet)) s.topGap = insT + dp(8)
        sheetH?.card?.let { it.setPadding(0, dp(10), 0, dp(16) + insB); it.topGap = insT + dp(8) }
        applyAdaptive()
        hud.requestLayout(); root.requestLayout()
    }

    private fun landscape() = root.width > root.height && root.height > 0

    private fun sideWidth(): Int {
        val w = root.width; if (w == 0) return 0
        return if (w >= dp(600) || landscape()) min(dp(440), (w * 0.62f).toInt()) else 0
    }

    private fun panelGravity() = if (landscape()) Gravity.BOTTOM or Gravity.START else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL

    private var compactH = false

    private fun applyAdaptive() {
        if (!::hud.isInitialized) return
        val compact = root.height in 1 until dp(520)
        if (compact != compactH) {
            compactH = compact
            planFrom.visibility = if (compact) View.GONE else View.VISIBLE
            if (mode == Mode.PLAN) fillPlanSheet()
        }
        val sw = sideWidth(); val g = panelGravity(); val left = if (landscape()) insL else 0
        for (s in listOfNotNull(planSheet, etaSheet, sheetH?.card)) {
            s.maxWidthPx = sw
            (s.layoutParams as FrameLayout.LayoutParams).apply { gravity = g; leftMargin = left }
            s.requestLayout()
        }
        (browseBar.layoutParams as FrameLayout.LayoutParams).apply {
            width = if (sw > 0) sw else MATCH; gravity = g
            leftMargin = insL + dp(12); rightMargin = insR + dp(12); bottomMargin = insB + dp(14)
        }
        browseBar.requestLayout()
    }

    private var lastW = 0; private var lastH = 0
    private val preDraw = ViewTreeObserver.OnPreDrawListener { trackPanels(); true }

    private fun trackPanels() {
        if (!::hud.isInitialized) return
        val H = root.height; val W = root.width
        if (H == 0) return
        if (W != lastW || H != lastH) { lastW = W; lastH = H; main.post { applyAdaptive() } }
        var bR = 0; var bL = 0
        val colL = W - insR - dp(80); val colR = insL + dp(80)
        fun acc(v: View, visible: Int) {
            if (visible <= 0) return
            val cover = max(0, visible - insB)
            if (v.right > colL) bR = max(bR, cover)
            if (v.left < colR) bL = max(bL, cover)
        }
        if (browseBar.visibility == View.VISIBLE) acc(browseBar, (H - browseBar.top - browseBar.translationY).toInt() + dp(4))
        acc(planSheet, planSheet.visibleNow()); acc(etaSheet, etaSheet.visibleNow())
        sheetH?.let { if (!it.modal) acc(it.card, it.card.visibleNow()) }
        hud.setBlocks(bR, bL)
        val st = if (mode == Mode.GUIDE && plate.visibility == View.VISIBLE) max(0f, plate.bottom + dp(8f) - status.top) else 0f
        if (status.translationY != st) status.translationY = st
    }

    private fun freeRect(): RectF {
        val W = root.width.toFloat(); val H = root.height.toFloat()
        var left = insL + dp(16f); val right = W - insR - dp(76f); val top = insT + dp(52f); var bottom = H - insB - dp(12f)
        val p: View = when (mode) { Mode.PLAN -> planSheet; Mode.GUIDE -> etaSheet; else -> browseBar }
        val vis = when (p) { is DragSheet -> p.restingVisible(); else -> if (p.visibility == View.VISIBLE) (H - p.top).toInt() else 0 }
        if (vis > 0) { if (landscape() && p.width < W * 0.7f) left = max(left, p.right + dp(16f)) else bottom = H - vis - dp(12f) }
        if (bottom - top < dp(120f)) bottom = top + dp(120f)
        return RectF(left, top, max(left + dp(80f), right), bottom)
    }

    private fun dp(v: Float) = v * resources.displayMetrics.density

    // ================================================================== setup
    private fun setupMap(d: MapData) {
        if (mapShown) return
        mapShown = true
        data = d
        gl = MapGLView(this)
        map = NaviMapView(this).apply { data = d; vp = this@MainActivity.vp; floor = FLOOR_2 }
        gl.bind(d, vp)
        root.addView(gl, 0, lp(MATCH, MATCH)); root.addView(map, 1, lp(MATCH, MATCH))
        map.onViewChanged = { gl.requestRender(); updateCompass() }
        map.onUserGesture = { userMovedMap = true; if (follow) { follow = false; updateLocBtn() } }
        map.onTouchDown = { stopCam() }
        map.onTap = { f, x, y -> onMapTap(f, x, y, false) }
        map.onLongPress = { f, x, y -> onMapTap(f, x, y, true) }
        map.onClosureTap = { onClosureTap(it) }
        map.onRouteTap = { i -> if (mode == Mode.PLAN) selectRoute(i) }
        buildChrome()
        root.requestApplyInsets()
        setMode(Mode.BROWSE)
        root.afterLayout {
            vp.w = root.width; vp.h = root.height
            val fp = Core.savedFootprint(this, Core.site) ?: loader?.footprint
            footprintFromCache = fp != null
            applyCam(fitCam(fp ?: floorBox(d), northRot))
            setFloor(FLOOR_2, animate = false); map.changed()
            revealMap()
        }
    }

    private fun floorBox(d: MapData): DoubleArray {
        val bb = d.floor(FLOOR_2).bbox
        return doubleArrayOf(bb[0] + d.cx, bb[1] + d.cy, bb[2] + d.cx, bb[3] + d.cy)
    }

    private fun onFootprintReady(fp: DoubleArray) {
        if (!mapShown || footprintFromCache || userMovedMap || mode != Mode.BROWSE || lastFix != null) return
        footprintFromCache = true
        root.afterLayout { camAnimate(fitCam(fp, northRot), 520) }
    }

    private fun onModelReady() {
        if (!mapShown) return
        map.b = Core.b
        serverCenterX = data?.cx ?: Core.b.cx
        serverCenterY = data?.cy ?: Core.b.cy
        ensurePristineSnapshots()
        // Clear any stale local user closures; closures are managed strictly via admin server config.
        Core.router.bumpGen()
        Core.planner.clearClosures()
        closureDetails.clear()
        activeAdminClosureCount = 0
        appliedClosureSignature = null
        activeMaskedPolygons = emptyList()
        map.closures = emptyList()
        map.maskedZones = emptyList()
        val initialCfg = pendingServerConfig.also { pendingServerConfig = null } ?: loadCachedServerConfig()
        if (initialCfg != null) {
            applyServerMapConfig(initialCfg)
        } else {
            applyPoiOverridesToSearchAndLabels(emptyList(), serverCenterX, serverCenterY)
        }
        Core.router.userLevel = 0
        map.invalidate()
        handleExtras(intent)
        pendingReady?.let { pendingReady = null; it() }
        updateStatus()
    }

    // ================================================================== live admin map sync
    private fun normalizeApiBaseUrl(raw: String?): String? {
        val trimmed = raw?.trim()?.trimEnd('/') ?: return null
        if (trimmed.isEmpty()) return null
        val parsed = runCatching { URL(trimmed) }.getOrNull() ?: return null
        val host = parsed.host?.trim().orEmpty()
        if (host.isBlank() || !parsed.userInfo.isNullOrBlank()) return null
        if (!parsed.query.isNullOrBlank() || !parsed.ref.isNullOrBlank()) return null
        val isDebug = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val allowed = when (parsed.protocol.lowercase()) {
            "https" -> true
            "http" -> isDebug && host.lowercase().removePrefix("[").removeSuffix("]") in DEBUG_LOOPBACK_HOSTS
            else -> false
        }
        return if (allowed) trimmed else null
    }

    private fun resolveApiBaseUrl(i: Intent?): String {
        normalizeApiBaseUrl(i?.getStringExtra(EXTRA_API_BASE_URL))?.let { return it }
        val saved = runCatching {
            applicationContext.getSharedPreferences(SESSION_PREFS, MODE_PRIVATE).getString(KEY_BASE_URL, null)
        }.getOrNull()
        normalizeApiBaseUrl(saved)?.let { return it }
        val metaUrl = runCatching {
            val appInfo = if (Build.VERSION.SDK_INT >= 33) {
                packageManager.getApplicationInfo(
                    packageName,
                    PackageManager.ApplicationInfoFlags.of(PackageManager.GET_META_DATA.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(packageName, PackageManager.GET_META_DATA)
            }
            appInfo.metaData?.getString(META_API_BASE_URL)
        }.getOrNull()
        normalizeApiBaseUrl(metaUrl)?.let { return it }
        return DEFAULT_API_BASE_URL
    }

    private fun loadCachedServerConfig(): ServerMapConfig? {
        val cachedUrl = prefs.getString(PREF_MAP_CONFIG_URL, null) ?: return null
        if (cachedUrl != apiBaseUrl) return null
        val raw = prefs.getString(PREF_MAP_CONFIG_JSON, null) ?: return null
        return parseServerMapConfig(raw)
    }

    private fun formatIfNoneMatchHeader(rawTagOrRevision: String?): String? {
        val clean = rawTagOrRevision?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (clean == "*" || clean.startsWith("W/\"") || (clean.startsWith("\"") && clean.endsWith("\"") && clean.length >= 2)) {
            return clean
        }
        val unquoted = clean.trim('"')
        return if (unquoted.isNotEmpty()) "\"$unquoted\"" else null
    }

    private fun resolveIfNoneMatch(base: String): String? {
        if (lastConfigBaseUrl == base) {
            formatIfNoneMatchHeader(lastConfigEtag)?.let { return it }
        }
        val cachedUrl = prefs.getString(PREF_MAP_CONFIG_URL, null)
        if (cachedUrl == base && !prefs.getString(PREF_MAP_CONFIG_JSON, null).isNullOrBlank()) {
            formatIfNoneMatchHeader(prefs.getString(PREF_MAP_CONFIG_ETAG, null))?.let { return it }
            loadCachedServerConfig()?.revision?.let { rev ->
                formatIfNoneMatchHeader(rev)?.let { return it }
            }
        }
        return null
    }

    private fun syncMapConfigFromServer(force: Boolean = false) {
        if (isDestroyed) return
        if (syncInFlight && !force) return
        val base = apiBaseUrl
        val gen = syncGen.incrementAndGet()
        syncInFlight = true
        lastSyncStartedAtMs = SystemClock.elapsedRealtime()
        val ifNoneMatch = resolveIfNoneMatch(base)
        ioScope.launch {
            var connection: HttpURLConnection? = null
            try {
                val url = URL("$base/api/v1/map/config?floor=2")
                connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = SYNC_TIMEOUT_MS
                    readTimeout = SYNC_TIMEOUT_MS
                    useCaches = false
                    instanceFollowRedirects = false
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("Cache-Control", "no-cache")
                    if (ifNoneMatch != null) {
                        setRequestProperty("If-None-Match", ifNoneMatch)
                    }
                }
                val code = connection.responseCode
                if (syncGen.get() != gen) return@launch
                if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                    val serverEtag = formatIfNoneMatchHeader(connection.getHeaderField("ETag"))
                    if (serverEtag != null) {
                        main.post {
                            if (isDestroyed || base != apiBaseUrl || syncGen.get() != gen) return@post
                            lastConfigBaseUrl = base
                            lastConfigEtag = serverEtag
                            prefs.edit()
                                .putString(PREF_MAP_CONFIG_URL, base)
                                .putString(PREF_MAP_CONFIG_ETAG, serverEtag)
                                .apply()
                        }
                    }
                    return@launch
                }
                if (code !in 200..299) {
                    Log.w(TAG, "Map config sync HTTP $code from $base/api/v1/map/config?floor=2")
                    return@launch
                }
                val raw = connection.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_CONFIG_BYTES) {
                            Log.w(TAG, "Map config response exceeded $MAX_CONFIG_BYTES bytes; ignoring")
                            return@launch
                        }
                        out.write(buf, 0, n)
                    }
                    out.toString(Charsets.UTF_8.name())
                }
                if (syncGen.get() != gen) return@launch
                val parsed = parseServerMapConfig(raw) ?: return@launch
                val effectiveEtag = formatIfNoneMatchHeader(connection.getHeaderField("ETag"))
                    ?: formatIfNoneMatchHeader(parsed.revision)
                main.post {
                    if (isDestroyed || base != apiBaseUrl || syncGen.get() != gen) return@post
                    lastConfigBaseUrl = base
                    lastConfigEtag = effectiveEtag
                    prefs.edit()
                        .putString(PREF_MAP_CONFIG_URL, base)
                        .putString(PREF_MAP_CONFIG_JSON, raw)
                        .apply {
                            if (effectiveEtag != null) putString(PREF_MAP_CONFIG_ETAG, effectiveEtag)
                            else remove(PREF_MAP_CONFIG_ETAG)
                        }
                        .apply()
                    if (Core.ready && mapShown) applyServerMapConfig(parsed)
                    else pendingServerConfig = parsed
                }
            } catch (e: Exception) {
                Log.w(TAG, "Map config sync failed (${e.javaClass.simpleName}: ${e.message})")
            } finally {
                runCatching { connection?.disconnect() }
                if (syncGen.get() == gen) {
                    syncInFlight = false
                    serverConfigSyncedOnce = true
                    main.post { flushPendingRemotePoiTarget(syncCompleted = true) }
                }
            }
        }
    }

    private fun parsePolygonPairs(arr: JSONArray?, fallbackJson: String?): List<Pair<Double, Double>> {
        val source = arr ?: fallbackJson?.takeIf { it.isNotBlank() }?.let { runCatching { JSONArray(it) }.getOrNull() }
            ?: return emptyList()
        val pts = ArrayList<Pair<Double, Double>>(source.length())
        for (i in 0 until min(source.length(), 256)) {
            val pt = source.optJSONArray(i) ?: continue
            if (pt.length() < 2) continue
            val x = pt.optDouble(0, Double.NaN)
            val y = pt.optDouble(1, Double.NaN)
            if (x.isFinite() && y.isFinite()) pts.add(x to y)
        }
        return pts
    }

    private fun parseServerMapConfig(raw: String): ServerMapConfig? = runCatching {
        val rootObj = JSONObject(raw)
        val revision = rootObj.optString("revision", "")
        val floor = rootObj.optInt("floor", FLOOR_2)
        val centerArr = rootObj.optJSONObject("meta")?.optJSONArray("center")
        val centerX = centerArr?.takeIf { it.length() >= 2 }?.optDouble(0, Double.NaN)?.takeIf { it.isFinite() }
        val centerY = centerArr?.takeIf { it.length() >= 2 }?.optDouble(1, Double.NaN)?.takeIf { it.isFinite() }

        val closures = ArrayList<ServerClosure>()
        val clArr = rootObj.optJSONArray("closures")
        if (clArr != null) {
            for (i in 0 until clArr.length()) {
                val o = clArr.optJSONObject(i) ?: continue
                val id = o.optString("id", "").trim()
                val title = o.optString("title", "").trim()
                val reason = o.optString("reason", "").trim()
                val fl = o.optInt("floor", FLOOR_2)
                val kind = o.optString("kind", "circle").trim().lowercase()
                val x = if (o.isNull("x")) null else o.optDouble("x", Double.NaN).takeIf { it.isFinite() }
                val y = if (o.isNull("y")) null else o.optDouble("y", Double.NaN).takeIf { it.isFinite() }
                val radiusM = o.optDouble("radius_m", 4.0).takeIf { it.isFinite() && it > 0.0 }?.coerceIn(0.5, 60.0) ?: 4.0
                val poly = parsePolygonPairs(o.optJSONArray("polygon"), o.optString("polygon_json", ""))
                val active = o.optBoolean("active", true)
                closures.add(ServerClosure(id, title, reason, fl, kind, x, y, radiusM, poly, active))
            }
        }

        val poisOverride = ArrayList<ServerPoiOverride>()
        val poiArr = rootObj.optJSONArray("pois_override")
        if (poiArr != null) {
            for (i in 0 until poiArr.length()) {
                val o = poiArr.optJSONObject(i) ?: continue
                val poiId = o.optString("poi_id", "").trim()
                val name = o.optString("name", "").trim()
                val x = o.optDouble("x", Double.NaN)
                val y = o.optDouble("y", Double.NaN)
                if (poiId.isEmpty() || !x.isFinite() || !y.isFinite()) continue
                val hallNum = if (o.isNull("hall_num")) null else o.optInt("hall_num", -1).takeIf { it >= 0 }
                poisOverride.add(
                    ServerPoiOverride(
                        id = o.optString("id", poiId).trim(),
                        poiId = poiId,
                        name = name.ifBlank { poiId },
                        shortName = o.optString("short_name", "").trim(),
                        category = o.optString("category", "hall").trim().lowercase(),
                        hallNum = hallNum,
                        floor = o.optInt("floor", FLOOR_2),
                        x = x,
                        y = y,
                        description = o.optString("description", "").trim(),
                        partnerId = o.optString("partner_id", "").trim(),
                        hidden = o.optBoolean("hidden", false),
                    ),
                )
            }
        }

        val maskedZones = ArrayList<ServerMaskedZone>()
        val mzArr = rootObj.optJSONArray("masked_zones")
        if (mzArr != null) {
            for (i in 0 until mzArr.length()) {
                val o = mzArr.optJSONObject(i) ?: continue
                val poly = parsePolygonPairs(o.optJSONArray("polygon"), o.optString("polygon_json", ""))
                if (poly.size < 3) continue
                maskedZones.add(
                    ServerMaskedZone(
                        id = o.optString("id", "").trim(),
                        label = o.optString("label", "").trim(),
                        floor = o.optInt("floor", FLOOR_2),
                        polygon = poly,
                        active = o.optBoolean("active", true),
                    ),
                )
            }
        }

        ServerMapConfig(revision, floor, centerX, centerY, closures, poisOverride, maskedZones)
    }.getOrNull()

    private fun ensurePristineSnapshots() {
        if (Core.ready) {
            val sId = System.identityHashCode(Core.search)
            if (pristineSearchIdentity != sId) {
                pristineSearchIdentity = sId
                pristineSearchItems = Core.search.items.toList()
            }
        }
        val fg = data?.floor(FLOOR_2)
        if (fg != null) {
            val fId = System.identityHashCode(fg)
            if (pristineFloorIdentity != fId) {
                pristineFloorIdentity = fId
                pristineFloorLabels = fg.labels.toList()
            }
        }
    }

    private fun applyServerMapConfig(cfg: ServerMapConfig) {
        if (isDestroyed || !Core.ready || !mapShown) {
            pendingServerConfig = cfg
            return
        }
        ensurePristineSnapshots()
        val cx = cfg.centerX ?: data?.cx ?: Core.b.cx
        val cy = cfg.centerY ?: data?.cy ?: Core.b.cy
        serverCenterX = cx
        serverCenterY = cy

        val activeClosures = cfg.closures.filter { it.active && it.floor == FLOOR_2 }
        val activeMasked = cfg.maskedZones.filter { it.active && it.floor == FLOOR_2 && it.polygon.size >= 3 }
        val newClosureSig = buildString {
            for (c in activeClosures) {
                append(c.id).append('|').append(c.kind).append('|').append(c.x).append(',').append(c.y)
                    .append(',').append(c.radiusM).append('|').append(c.polygon).append(';')
            }
            append("#M:")
            for (m in activeMasked) {
                append(m.id).append('|').append(m.polygon).append(';')
            }
        }
        val prevClosureSig = appliedClosureSignature
        val closuresChanged = (prevClosureSig != null && prevClosureSig != newClosureSig) ||
            (prevClosureSig == null && (activeClosures.isNotEmpty() || activeMasked.isNotEmpty()))

        // Cancel any in-flight A* search and swap closures + exact polygons atomically (zero race with Planner.plan()).
        Core.router.bumpGen()
        closureDetails.clear()

        val specs = ArrayList<ClosureSpec>(activeClosures.size)
        val infos = ArrayList<AdminClosureInfo>(activeClosures.size)
        for (sc in activeClosures) {
            val title = sc.title.ifBlank { "Перекрытие организатора" }
            val info = AdminClosureInfo(
                serverId = sc.id,
                title = title,
                reason = sc.reason,
                floor = sc.floor,
                kind = sc.kind,
            )
            if (sc.kind == "polygon" && sc.polygon.size >= 3) {
                val absPoly = sc.polygon.map { (lx, ly) -> (lx + cx) to (ly + cy) }
                val badgePts = polygonClosureMarkers(absPoly).map { it.first to it.second }
                val anchor = badgePts.firstOrNull() ?: polygonCentroid(absPoly)
                specs.add(
                    ClosureSpec(
                        floor = sc.floor,
                        x = anchor.first,
                        y = anchor.second,
                        radius = 0.0,
                        connId = 0,
                        title = title,
                        polygon = absPoly,
                        badgePoints = badgePts,
                    ),
                )
                infos.add(info)
            } else if (sc.x != null && sc.y != null && sc.x.isFinite() && sc.y.isFinite()) {
                val ax = sc.x + cx
                val ay = sc.y + cy
                specs.add(
                    ClosureSpec(
                        floor = sc.floor,
                        x = ax,
                        y = ay,
                        radius = sc.radiusM.coerceIn(0.5, 60.0),
                        connId = 0,
                        title = title,
                    ),
                )
                infos.add(info)
            }
        }

        val maskedOverlays = ArrayList<MaskedZoneOverlay>(activeMasked.size)
        val maskedPolys = ArrayList<List<Pair<Double, Double>>>(activeMasked.size)
        val maskedForRouter = ArrayList<Pair<Int, List<Pair<Double, Double>>>>(activeMasked.size)
        for (mz in activeMasked) {
            val absPoly = mz.polygon.map { (lx, ly) -> (lx + cx) to (ly + cy) }
            maskedOverlays.add(MaskedZoneOverlay(id = mz.id, floor = mz.floor, polygon = absPoly))
            maskedPolys.add(absPoly)
            maskedForRouter.add(mz.floor to absPoly)
        }

        val appliedClosures = Core.planner.replaceClosures(specs, maskedForRouter)
        for (i in appliedClosures.indices) {
            closureDetails[appliedClosures[i].id] = infos[i]
        }

        formatIfNoneMatchHeader(cfg.revision)?.let { revTag ->
            if (lastConfigBaseUrl != apiBaseUrl || lastConfigEtag.isNullOrBlank()) {
                lastConfigBaseUrl = apiBaseUrl
                lastConfigEtag = revTag
            }
        }

        activeAdminClosureCount = activeClosures.size
        appliedClosureSignature = newClosureSig
        activeMaskedPolygons = maskedPolys
        map.closures = appliedClosures
        map.maskedZones = maskedOverlays

        // Merge POI overrides (renamed / moved / added / hidden POIs) into active search & map labels.
        applyPoiOverridesToSearchAndLabels(cfg.poisOverride, cx, cy)
        map.invalidate()
        flushPendingRemotePoiTarget(syncCompleted = !syncInFlight)

        if (closuresChanged) {
            when (mode) {
                Mode.PLAN -> if (to != null) plan() else updatePlanInfo()
                Mode.GUIDE -> {
                    val g = guidance
                    if (g != null && routeTouchesBlockedCells(g.route)) {
                        if (lastFix != null) reroute("closure")
                        else replanManualGuidance()
                    }
                }
                else -> {}
            }
        } else if (mode == Mode.PLAN && routes.isNotEmpty()) {
            updatePlanInfo()
        }
    }

    private fun routeTouchesBlockedCells(r: Route): Boolean {
        val b = Core.b
        val router = Core.router
        val n = b.n
        for (st in r.states) {
            val fi = st / n
            val cell = st % n
            if (!router.walkable(fi, cell)) return true
        }
        return false
    }

    private fun replanManualGuidance() {
        val a = from ?: return
        val z = to ?: return
        val gs = guideSeq
        val planner = Core.planner
        val acc = accessible
        thread(name = "reroute-manual") {
            val rs = runCatching { planner.plan(a, z, acc) }.getOrDefault(emptyList())
            main.post {
                if (gs != guideSeq || mode != Mode.GUIDE || isDestroyed) return@post
                val nr = rs.firstOrNull() ?: return@post
                val g = guidance ?: return@post
                g.replaceRoute(nr)
                map.routes = listOf(nr)
                map.progress = 0.0
                val firstIdx = nr.maneuvers.indexOfFirst { it.type != MType.START }
                val first = nr.maneuvers.getOrNull(firstIdx)
                val second = if (firstIdx >= 0) nr.maneuvers.getOrNull(firstIdx + 1) else null
                if (first != null) fillPlateFromManeuver(first, max(1.0, first.s), second)
                etaDist.text = fmtDist(nr.walk)
                etaTime.text = SimpleDateFormat("HH:mm", Locale("ru")).format(Date(System.currentTimeMillis() + (nr.time * 1000).toLong()))
                etaMin.text = fmtMin(nr.time)
                map.invalidate()
                toast("Маршрут перестроен в обход перекрытия")
            }
        }
    }

    private fun pointInPolygon(px: Double, py: Double, poly: List<Pair<Double, Double>>): Boolean {
        var inside = false
        var j = poly.size - 1
        for (i in poly.indices) {
            val xi = poly[i].first; val yi = poly[i].second
            val xj = poly[j].first; val yj = poly[j].second
            val denom = if (yj != yi) (yj - yi) else 1e-12
            if (((yi > py) != (yj > py)) && (px < (xj - xi) * (py - yi) / denom + xi)) {
                inside = !inside
            }
            j = i
        }
        return inside
    }

    private fun polygonCentroid(poly: List<Pair<Double, Double>>): Pair<Double, Double> {
        var area2 = 0.0
        var cx = 0.0
        var cy = 0.0
        for (i in poly.indices) {
            val (x0, y0) = poly[i]
            val (x1, y1) = poly[(i + 1) % poly.size]
            val cross = x0 * y1 - x1 * y0
            area2 += cross
            cx += (x0 + x1) * cross
            cy += (y0 + y1) * cross
        }
        return if (abs(area2) > 1e-6) {
            (cx / (3.0 * area2)) to (cy / (3.0 * area2))
        } else {
            (poly.sumOf { it.first } / poly.size) to (poly.sumOf { it.second } / poly.size)
        }
    }

    /**
     * Converts a polygon closure into 1..5 clean, well-spaced interior badge anchor points for
     * read-only "no entry" icons (never used as circular blocking discs in the router).
     */
    private fun polygonClosureMarkers(poly: List<Pair<Double, Double>>): List<Triple<Double, Double, Double>> {
        val minX = poly.minOf { it.first }; val maxX = poly.maxOf { it.first }
        val minY = poly.minOf { it.second }; val maxY = poly.maxOf { it.second }
        val w = max(0.5, maxX - minX)
        val h = max(0.5, maxY - minY)
        val minor = min(w, h)
        val major = max(w, h)
        val markerRadius = (minor * 0.45).coerceIn(1.2, 8.0)
        val slices = ceil(major / max(4.0, minor)).toInt().coerceIn(1, 5)
        val horiz = w >= h
        val markers = ArrayList<Triple<Double, Double, Double>>(slices)

        for (s in 0 until slices) {
            val s0 = (if (horiz) minX else minY) + major * (s.toDouble() / slices)
            val s1 = (if (horiz) minX else minY) + major * ((s + 1).toDouble() / slices)
            var sumX = 0.0; var sumY = 0.0
            val insidePts = ArrayList<Pair<Double, Double>>()
            val gridN = 7
            for (a in 0 until gridN) {
                val u = s0 + (s1 - s0) * ((a + 0.5) / gridN)
                for (b in 0 until gridN) {
                    val v = (if (horiz) minY else minX) + minor * ((b + 0.5) / gridN)
                    val px = if (horiz) u else v
                    val py = if (horiz) v else u
                    if (pointInPolygon(px, py, poly)) {
                        sumX += px; sumY += py
                        insidePts.add(px to py)
                    }
                }
            }
            if (insidePts.isNotEmpty()) {
                val avgX = sumX / insidePts.size
                val avgY = sumY / insidePts.size
                val chosen = if (pointInPolygon(avgX, avgY, poly)) {
                    avgX to avgY
                } else {
                    insidePts.minByOrNull { (ix, iy) -> hypot(ix - avgX, iy - avgY) } ?: insidePts.first()
                }
                markers.add(Triple(chosen.first, chosen.second, markerRadius))
            }
        }
        if (markers.isEmpty()) {
            val (centX, centY) = polygonCentroid(poly)
            markers.add(Triple(centX, centY, markerRadius))
        }
        return markers
    }

    private fun normSearchText(s: String): String = s
        .lowercase()
        .replace('ё', 'е')
        .replace(Regex("[«»\"()·,]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun searchCategoryForOverride(ov: ServerPoiOverride): String = when (ov.category) {
        "hall" -> "hall"
        "partner", "meet", "partnering" -> "meet"
        "entrance" -> "entrance"
        "food", "coffee", "cafe" -> "food"
        "wc", "toilet" -> "wc"
        "escalator" -> "escalator"
        "lift" -> "lift"
        "stair" -> "stair"
        "stand", "booth" -> "stand"
        else -> Categories.of(ov.name).ifEmpty { "home" }
    }

    private fun overrideDisplayTitle(ov: ServerPoiOverride): String {
        val canonical = MapVenueData.canonicalId(ov.poiId)
        val zone = MapVenueData.zoneById(canonical)
        val preferred = ov.name.ifBlank { ov.shortName.ifBlank { ov.poiId } }
        if (zone?.category == "stand" && zone.number != null &&
            !preferred.contains("стенд", ignoreCase = true)
        ) {
            return "Стенд ${zone.number} · $preferred"
        }
        return preferred
    }

    private fun overrideSubtitle(ov: ServerPoiOverride): String {
        val base = Building.floorName(ov.floor)
        return if (ov.description.isNotBlank()) "$base · ${ov.description}" else base
    }

    private fun applyPoiOverridesToSearchAndLabels(
        overrides: List<ServerPoiOverride>,
        cx: Double,
        cy: Double,
    ) {
        serverPoiOverrides = overrides.filter { it.floor == FLOOR_2 }
        poiOverridesByCanonicalId.clear()
        for (ov in serverPoiOverrides) {
            poiOverridesByCanonicalId[ov.poiId] = ov
            poiOverridesByCanonicalId[MapVenueData.canonicalId(ov.poiId)] = ov
        }

        // 1. Rebuild Core.search.items cleanly from pristine baseline + server POI overrides.
        if (Core.ready) {
            val b = Core.b
            val fi = b.fi(FLOOR_2).takeIf { it >= 0 } ?: 0
            val suppressedBaseMetas = serverPoiOverrides.mapNotNull { ov ->
                MapVenueData.poiMetaById(MapVenueData.canonicalId(ov.poiId))
            }
            val suppressedTitleNorms = HashSet<String>()
            for (meta in suppressedBaseMetas) {
                suppressedTitleNorms.add(normSearchText(meta.shortName))
                MapVenueData.zoneById(meta.id)?.let { z ->
                    suppressedTitleNorms.add(normSearchText(z.name))
                }
                if (meta.roomId != 0 && meta.roomId != 1108) {
                    b.rooms[meta.roomId]?.let { r ->
                        suppressedTitleNorms.add(normSearchText(b.roomTitle(r)))
                    }
                }
            }

            val suppressedIds = suppressedBaseMetas.map { it.id }.toSet()
            val otherBaseTitleNorms = HashSet<String>()
            for (meta in MapVenueData.allPoiMeta) {
                if (meta.id in suppressedIds) continue
                otherBaseTitleNorms.add(normSearchText(meta.shortName))
                MapVenueData.zoneById(meta.id)?.let { z ->
                    otherBaseTitleNorms.add(normSearchText(z.name))
                }
            }

            val rebuilt = ArrayList<SearchItem>(pristineSearchItems.size + serverPoiOverrides.size)
            for (item in pristineSearchItems) {
                val itemNorm = normSearchText(item.title)
                val isOtherKnownPoi = itemNorm in otherBaseTitleNorms
                val replaced = item.rank > 0 && (
                    itemNorm in suppressedTitleNorms ||
                        (!isOtherKnownPoi && suppressedBaseMetas.any { m -> hypot(item.x - m.absX, item.y - m.absY) < 2.2 })
                    )
                if (!replaced) rebuilt.add(item)
            }

            for (ov in serverPoiOverrides) {
                if (ov.hidden) continue
                val ax = ov.x + cx
                val ay = ov.y + cy
                val title = overrideDisplayTitle(ov)
                val sub = overrideSubtitle(ov)
                val canonical = MapVenueData.canonicalId(ov.poiId)
                val zone = MapVenueData.zoneById(canonical)
                val catHint = when (ov.category) {
                    "hall" -> "зал конференц"
                    "booth", "stand" -> "стенд выставка"
                    "partner", "meet" -> "партнеринг встречи"
                    "food", "cafe", "coffee" -> "кофе кафе питание"
                    "wc", "toilet" -> "туалет санузел"
                    "entrance" -> "вход выход"
                    else -> "сервис"
                }
                val keyParts = buildList {
                    add(ov.name)
                    if (ov.shortName.isNotBlank()) add(ov.shortName)
                    if (ov.description.isNotBlank()) add(ov.description)
                    add(ov.poiId)
                    ov.hallNum?.let { add("зал $it $it") }
                    zone?.number?.let { add("стенд $it $it") }
                    add(catHint)
                }
                val searchKey = normSearchText(keyParts.joinToString(" "))
                val ovCopy = ov
                rebuilt.add(
                    SearchItem(
                        title = title,
                        sub = sub,
                        key = searchKey,
                        rank = 1,
                        floor = ov.floor,
                        x = ax,
                        y = ay,
                        cat = searchCategoryForOverride(ov),
                        service = false,
                    ) {
                        placeFromOverride(b, fi, ovCopy)
                            ?: Place("room", title, sub, ovCopy.floor, ax, ay, emptyList())
                    },
                )
            }

            Core.search.items.clear()
            Core.search.items.addAll(rebuilt)
        }

        // 2. Refresh Floor-2 map labels safely on the main thread to reflect renamed/moved/added/hidden POIs.
        val fg = data?.floor(FLOOR_2)
        val mutableLabels = fg?.labels as? MutableList<Label>
        if (mutableLabels != null && pristineFloorLabels.isNotEmpty()) {
            val overriddenByBaseMeta = HashMap<String, Pair<ru.siriusbiotech.app.data.Floor2PoiMeta, ServerPoiOverride>>()
            val customOverrides = ArrayList<ServerPoiOverride>()
            for (ov in serverPoiOverrides) {
                val meta = MapVenueData.poiMetaById(MapVenueData.canonicalId(ov.poiId))
                if (meta != null) overriddenByBaseMeta[meta.id] = meta to ov
                else if (!ov.hidden) customOverrides.add(ov)
            }

            val updatedLabels = ArrayList<Label>(pristineFloorLabels.size + customOverrides.size)
            val matchedBaseIds = HashSet<String>()
            for (orig in pristineFloorLabels) {
                val match = overriddenByBaseMeta.values.firstOrNull { (meta, _) ->
                    hypot((orig.x - meta.localX).toDouble(), (orig.y - meta.localY).toDouble()) < 0.6
                }
                if (match == null) {
                    updatedLabels.add(orig)
                    continue
                }
                val (meta, ov) = match
                matchedBaseIds.add(meta.id)
                if (ov.hidden) continue
                val labelText = ov.shortName.ifBlank { ov.name }
                val labelName = if (ov.shortName.isNotBlank() && ov.name != ov.shortName) ov.name else ""
                updatedLabels.add(Label(ov.x.toFloat(), ov.y.toFloat(), labelText, labelName, orig.prio))
            }
            for ((metaId, pair) in overriddenByBaseMeta) {
                val (_, ov) = pair
                if (metaId in matchedBaseIds || ov.hidden) continue
                val prio = if (ov.category == "hall" || ov.category == "entrance") 2 else 1
                updatedLabels.add(Label(ov.x.toFloat(), ov.y.toFloat(), ov.shortName.ifBlank { ov.name }, "", prio))
            }
            for (ov in customOverrides) {
                val prio = if (ov.category == "hall" || ov.category == "entrance") 2 else 1
                updatedLabels.add(Label(ov.x.toFloat(), ov.y.toFloat(), ov.shortName.ifBlank { ov.name }, "", prio))
            }
            updatedLabels.sortByDescending { it.prio }
            mutableLabels.clear()
            mutableLabels.addAll(updatedLabels)
        }
    }

    private fun onRadioReady() {
        updateStatus()
    }

    private fun whenReady(action: () -> Unit) {
        if (Core.ready) { action(); return }
        pendingReady = action
        toast("Загружаем поиск и маршруты…")
    }

    // ================================================================== intent extras & enrolled route suggestions
    private fun parseSuggestions(i: Intent?) {
        val raw = i?.getStringExtra(EXTRA_SUGGESTIONS_JSON)
        if (raw.isNullOrBlank()) return
        val parsed = runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (idx in 0 until arr.length()) {
                    val o = arr.optJSONObject(idx) ?: continue
                    val title = o.optString("title", "").trim()
                    val poiId = o.optString("poiId", "").trim()
                    if (title.isBlank() || poiId.isBlank()) continue
                    add(
                        NavSuggestion(
                            title = title,
                            time = o.optString("time", "").trim(),
                            venue = o.optString("venue", "").trim(),
                            poiId = poiId,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
        routeSuggestions = parsed
    }

    private fun handleExtras(i: Intent) {
        val ex = i.extras ?: return
        if (ex.isEmpty) return
        parseSuggestions(i)
        i.getStringExtra("orient")?.let { o ->
            requestedOrientation = when (o) {
                "land" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                "port" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
        val destPoi = i.getStringExtra(EXTRA_DEST_POI)?.takeIf { it.isNotBlank() }
        val focusPoi = i.getStringExtra(EXTRA_FOCUS_POI)?.takeIf { it.isNotBlank() }
        val fq = i.getStringExtra("from")?.takeIf { it.isNotBlank() }
        val tq = i.getStringExtra("to")?.takeIf { it.isNotBlank() }
        val go = i.getBooleanExtra("go", false)
        val openSearchNow = i.getBooleanExtra("search", false)
        // Consume one-shot routing extras while preserving suggestions in memory
        i.removeExtra(EXTRA_DEST_POI)
        i.removeExtra(EXTRA_FOCUS_POI)
        i.removeExtra("from")
        i.removeExtra("to")
        i.removeExtra("go")
        i.removeExtra("search")

        if (openSearchNow) {
            main.postDelayed({ openSearch(false) }, 220)
            return
        }
        if (destPoi != null) {
            routeToPoi(destPoi, fromQuery = fq, autoGo = go)
            return
        }
        if (fq != null) from = placeForPoiId(fq)
        if (tq != null) {
            to = placeForPoiId(tq)
            if (to != null) {
                if (from == null && lastFix == null) from = defaultEntranceFor(to!!)
                plan()
                pendingGo = go
            }
            return
        }
        if (focusPoi != null) {
            val place = placeForPoiId(focusPoi)
            if (place != null) {
                root.afterLayout {
                    focusOn(FLOOR_2, place.x, place.y, 7.5f)
                    showPlaceCard(place)
                }
            } else if (syncInFlight || !serverConfigSyncedOnce) {
                pendingRemotePoiTarget = PendingRemotePoiTarget(rawPoiId = focusPoi, isRoute = false)
            }
        }
    }

    private fun snapMetaFallback(b: Building, fi: Int, canonicalId: String): Place? {
        val meta = MapVenueData.poiMetaById(canonicalId) ?: return null
        val zone = MapVenueData.zoneById(canonicalId)
        val targetRow = b.row(meta.absY)
        val targetCol = b.col(meta.absX)
        var cell = if (meta.roomId != 0 && meta.roomId != 1108) {
            b.snap(fi, targetRow, targetCol, 35, meta.roomId)
        } else {
            -1
        }
        if (cell < 0) cell = b.snap(fi, targetRow, targetCol, 45)
        if (cell < 0) cell = b.snap(fi, targetRow, targetCol, 120)
        if (cell < 0) return null
        val sx = b.xOf(cell % b.cols)
        val sy = b.yOf(cell / b.cols)
        val title = when {
            zone?.category == "stand" && zone.number != null -> "Стенд ${zone.number} · ${meta.shortName}"
            meta.shortName.isNotBlank() -> meta.shortName
            else -> zone?.name ?: canonicalId
        }
        val sub = Building.floorName(FLOOR_2) + if (meta.subtitle.isNotBlank()) " · ${meta.subtitle}" else ""
        return Place(
            kind = "room",
            title = title,
            sub = sub,
            floor = FLOOR_2,
            x = sx,
            y = sy,
            goals = listOf(GridPt(fi, cell)),
            roomId = meta.roomId,
        )
    }

    private fun ensurePlaceGoals(p: Place): Place {
        if (!Core.ready || p.goals.isNotEmpty()) return p
        val b = Core.b
        val fi = b.fi(p.floor).takeIf { it >= 0 } ?: b.fi(FLOOR_2).takeIf { it >= 0 } ?: 0
        val targetRow = b.row(p.y)
        val targetCol = b.col(p.x)
        var cell = if (p.roomId != 0 && p.roomId != 1108) {
            b.snap(fi, targetRow, targetCol, 35, p.roomId)
        } else {
            -1
        }
        if (cell < 0) cell = b.snap(fi, targetRow, targetCol, 45)
        if (cell < 0) cell = b.snap(fi, targetRow, targetCol, 120)
        if (cell < 0) return p
        val sx = b.xOf(cell % b.cols)
        val sy = b.yOf(cell / b.cols)
        return Place(
            kind = p.kind,
            title = p.title,
            sub = p.sub,
            floor = p.floor,
            x = sx,
            y = sy,
            goals = listOf(GridPt(fi, cell)),
            roomId = if (p.roomId != 0) p.roomId else b.roomIdAt(fi, sx, sy),
            connId = p.connId,
            approx = p.approx,
        )
    }

    private fun defaultEntranceFor(dest: Place): Place? {
        val ent1Meta = MapVenueData.poiMetaById(MapVenueData.ENTRANCE_1_ID)
        val nearEntrance1 = ent1Meta != null && hypot(dest.x - ent1Meta.absX, dest.y - ent1Meta.absY) < 8.5
        val isEntrance1 = dest.title.startsWith("Вход № 1", ignoreCase = true) ||
            dest.title.startsWith("Вход 1", ignoreCase = true)
        val isRegistration = dest.title.contains("Регистрация", ignoreCase = true) ||
            dest.title.contains("КПП", ignoreCase = true)
        val useEntrance2 = isEntrance1 || isRegistration || nearEntrance1
        val id = if (useEntrance2) MapVenueData.ENTRANCE_2_ID else MapVenueData.ENTRANCE_1_ID
        val fallbackId = if (useEntrance2) MapVenueData.ENTRANCE_1_ID else MapVenueData.ENTRANCE_2_ID
        placeForPoiId(id)?.let { return ensurePlaceGoals(it) }
        if (!Core.ready) return null
        val b = Core.b
        val fi = b.fi(FLOOR_2).takeIf { it >= 0 } ?: 0
        return snapMetaFallback(b, fi, id) ?: snapMetaFallback(b, fi, fallbackId)
    }

    private fun flushPendingRemotePoiTarget(syncCompleted: Boolean) {
        val pending = pendingRemotePoiTarget ?: return
        if (isDestroyed || !Core.ready || !mapShown) return
        val resolved = placeForPoiId(pending.rawPoiId)
        if (resolved != null) {
            pendingRemotePoiTarget = null
            if (pending.isRoute) {
                routeToPoi(pending.rawPoiId, fromQuery = pending.fromQuery, autoGo = pending.autoGo)
            } else {
                root.afterLayout {
                    focusOn(FLOOR_2, resolved.x, resolved.y, 7.5f)
                    showPlaceCard(resolved)
                }
            }
        } else if (syncCompleted) {
            pendingRemotePoiTarget = null
            if (pending.isRoute) {
                toast("Точка «${pending.rawPoiId}» не найдена на 2 этаже")
            }
        }
    }

    private fun routeToPoi(rawPoiId: String, fromQuery: String? = null, autoGo: Boolean = false) {
        if (!Core.ready) {
            whenReady { routeToPoi(rawPoiId, fromQuery, autoGo) }
            return
        }
        val rawDest = placeForPoiId(rawPoiId) ?: run {
            if (syncInFlight || !serverConfigSyncedOnce) {
                pendingRemotePoiTarget = PendingRemotePoiTarget(rawPoiId, fromQuery, autoGo, isRoute = true)
            } else {
                toast("Точка «$rawPoiId» не найдена на 2 этаже")
            }
            return
        }
        pendingRemotePoiTarget = null
        val dest = ensurePlaceGoals(rawDest)
        val resolvedFrom = if (!fromQuery.isNullOrBlank()) {
            placeForPoiId(fromQuery) ?: if (lastFix == null) defaultEntranceFor(dest) else null
        } else {
            from ?: if (lastFix == null) defaultEntranceFor(dest) else null
        }
        from = resolvedFrom?.let { ensurePlaceGoals(it) }
        to = dest
        pendingGo = autoGo
        closeSheet()
        closeOverlay(false)
        plan()
    }

    /** Resolves any Biotech POI ID (`hall-4`, `hall_4`, `stand-18`, `booth_18`, `partner`, custom admin POI) or query to a walkable Floor-2 [Place]. */
    private fun placeForPoiId(raw: String): Place? {
        if (!Core.ready) return null
        val clean = raw.trim()
        if (clean.isEmpty()) return null
        val b = Core.b
        val fi = b.fi(FLOOR_2).takeIf { it >= 0 } ?: 0
        val canonical = MapVenueData.canonicalId(clean)
        val directOverride = poiOverridesByCanonicalId[clean] ?: poiOverridesByCanonicalId[canonical]
        if (directOverride != null) {
            return if (directOverride.hidden) null else placeFromOverride(b, fi, directOverride)
        }
        val ciOverride = serverPoiOverrides.firstOrNull { ov ->
            ov.poiId.equals(clean, ignoreCase = true) ||
                ov.name.equals(clean, ignoreCase = true) ||
                (ov.shortName.isNotBlank() && ov.shortName.equals(clean, ignoreCase = true))
        }
        if (ciOverride != null) {
            return if (ciOverride.hidden) null else placeFromOverride(b, fi, ciOverride)
        }
        val directMeta = MapVenueData.poiMetaById(canonical)
            ?: MapVenueData.zoneById(clean)?.let { MapVenueData.poiMetaById(it.id) }
        if (directMeta != null) {
            return placeFromMeta(b, fi, directMeta.id)
        }
        // Check Core.search (which includes merged admin POI overrides) before fallback resolver
        Core.search.query(clean).firstOrNull()?.let { return it.mk() }
        // Deterministic venue resolver (never forces unknown custom server POI IDs into "plenary")
        val resolvedId = MapVenueData.resolvePoiIdOrNull(clean) ?: return null
        return placeFromMeta(b, fi, resolvedId)
    }

    private fun placeFromOverride(b: Building, fi: Int, ov: ServerPoiOverride): Place? {
        if (ov.hidden) return null
        val absX = ov.x + serverCenterX
        val absY = ov.y + serverCenterY
        val targetRow = b.row(absY)
        val targetCol = b.col(absX)
        val baseMeta = MapVenueData.poiMetaById(MapVenueData.canonicalId(ov.poiId))
        var cell = if (baseMeta != null && baseMeta.roomId != 0 && baseMeta.roomId != 1108 &&
            hypot(absX - baseMeta.absX, absY - baseMeta.absY) < 2.0
        ) {
            b.snap(fi, targetRow, targetCol, 35, baseMeta.roomId)
        } else {
            -1
        }
        if (cell < 0) cell = b.snap(fi, targetRow, targetCol, 45)
        if (cell < 0) cell = b.snap(fi, targetRow, targetCol, 120)
        if (cell < 0) return null
        val sx = b.xOf(cell % b.cols)
        val sy = b.yOf(cell / b.cols)
        val resolvedRoomId = b.roomIdAt(fi, sx, sy)
        return Place(
            kind = "room",
            title = overrideDisplayTitle(ov),
            sub = overrideSubtitle(ov),
            floor = ov.floor,
            x = sx,
            y = sy,
            goals = listOf(GridPt(fi, cell)),
            roomId = resolvedRoomId,
        )
    }

    private fun placeFromMeta(b: Building, fi: Int, canonicalId: String): Place? {
        poiOverridesByCanonicalId[canonicalId]?.let { ov ->
            return if (ov.hidden) null else placeFromOverride(b, fi, ov)
        }
        return snapMetaFallback(b, fi, canonicalId)
    }

    private fun compactTime(time: String): String {
        val clean = time.trim()
        if (clean.isEmpty()) return ""
        val afterComma = clean.substringAfter(", ", clean).trim()
        return afterComma.substringBefore("–").substringBefore("-").trim().ifBlank { afterComma }
    }

    private fun updateStatus() {
        if (!::status.isInitialized) return
        val top = routeSuggestions.firstOrNull()
        if (mode == Mode.BROWSE && top != null) {
            val timePart = compactTime(top.time)
            val titleClean = if (top.title.length > 30) top.title.take(29).trimEnd() + "…" else top.title
            val sb = SpannableStringBuilder()
            val prefix = "Вы записаны: "
            sb.append(prefix)
            sb.setSpan(ForegroundColorSpan(Ya.TEXT2), 0, prefix.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val mainStart = sb.length
            if (timePart.isNotEmpty()) sb.append(timePart).append(" ")
            sb.append(titleClean)
            sb.setSpan(ForegroundColorSpan(Ya.TEXT), mainStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(StyleSpan(Typeface.BOLD), mainStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val ctaStart = sb.length
            sb.append(" · Маршрут ›")
            sb.setSpan(ForegroundColorSpan(Ya.BLUE), ctaStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(StyleSpan(Typeface.BOLD), ctaStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            status.text = sb
            status.setOnClickListener { routeToPoi(top.poiId) }
            Fx.show(status, scale = 0.94f)
            return
        }
        status.text = posMsg ?: "Позиционирование недоступно. Выберите начало вручную: поиск или карта → «Отсюда»"
        status.setOnClickListener { openSettings() }
        Fx.set(status, mode == Mode.BROWSE, scale = 0.9f)
    }

    // ================================================================== fixes
    private fun onFix(f: Fix) {
        if (!::hud.isInitialized) return
        val prev = lastFix
        lastFix = f
        map.fix = f; map.outside = f.outside
        val g = guidance
        var tx = f.x; var ty = f.y; val th = f.heading
        if (g != null && mode == Mode.GUIDE) {
            val st = g.update(f)
            gstate = st
            tx = st.dispX; ty = st.dispY
            map.progress = st.s
            onGuidance(st)
        }
        val sx = if (map.arrowX.isNaN()) tx else map.arrowX
        val sy = if (map.arrowY.isNaN()) ty else map.arrowY
        val sh = map.arrowHeading
        arrowAnim?.cancel()
        map.arrowFloor = FLOOR_2
        arrowAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 450; interpolator = DecelerateInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                map.arrowX = sx + (tx - sx) * t; map.arrowY = sy + (ty - sy) * t
                map.arrowHeading = if (th.isNaN()) th else if (sh.isNaN()) th else sh + Orientation.wrap(th - sh) * t
                if (follow) camFollow()
                map.invalidate()
            }
            start()
        }
        if (prev == null && follow) camFollow(true)
        if (prev == null) updateStatus()
    }

    // ================================================================== camera
    private fun camAt(wx: Float, wy: Float, scale: Float, rot: Float, sx: Float, sy: Float): Cam {
        val t = Viewport().apply { w = vp.w; h = vp.h; this.scale = scale; this.rot = rot; cx = wx; cy = wy }
        t.pan(sx - vp.w / 2f, sy - vp.h / 2f)
        return Cam(t.cx, t.cy, scale, rot)
    }

    private fun applyCam(c: Cam) {
        stopCam()
        synchronized(vp) { vp.cx = c.cx; vp.cy = c.cy; vp.scale = c.scale; vp.rot = c.rot }
        map.changed()
    }

    private fun stopCam() { camAnim?.cancel(); camAnim = null; camGoal = null; if (::map.isInitialized) map.stopFling() }

    private fun camAnimate(to: Cam, dur: Long = 420) {
        stopCam()
        val f0 = synchronized(vp) { Cam(vp.cx, vp.cy, vp.scale, vp.rot) }
        val dRot = Orientation.wrap((to.rot - f0.rot).toDouble()).toFloat()
        val lk = ln(to.scale / f0.scale)
        val an = ValueAnimator.ofFloat(0f, 1f)
        an.duration = dur; an.interpolator = Ease.standard
        an.addUpdateListener {
            val t = it.animatedValue as Float
            synchronized(vp) {
                vp.cx = f0.cx + (to.cx - f0.cx) * t; vp.cy = f0.cy + (to.cy - f0.cy) * t
                vp.scale = f0.scale * exp(lk * t); vp.rot = f0.rot + dRot * t
            }
            map.changed()
        }
        an.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(a: Animator) { if (camAnim === an) { camAnim = null; camGoal = null } }
        })
        camAnim = an; camGoal = to; an.start()
    }

    private val northRot: Float get() = (-(data?.northHeading ?: 0.0)).toFloat()

    private fun fitCam(bb: DoubleArray, rot: Float): Cam {
        val d = data!!; val fr = freeRect()
        val c = abs(kotlin.math.cos(rot)); val sn = abs(kotlin.math.sin(rot))
        val bw = (bb[2] - bb[0]).toFloat(); val bh = (bb[3] - bb[1]).toFloat()
        val w = c * bw + sn * bh; val h = sn * bw + c * bh
        val scale = (min(fr.width() / w, fr.height() / h) * 0.92f).coerceIn(0.4f, 40f)
        return camAt(((bb[0] + bb[2]) / 2 - d.cx).toFloat(), ((bb[1] + bb[3]) / 2 - d.cy).toFloat(), scale, rot, fr.centerX(), fr.centerY())
    }

    private fun followCam(rot: Float? = null, scale: Float? = null): Cam? {
        val d = data ?: return null
        if (map.arrowX.isNaN()) return null
        val head = if (!map.arrowHeading.isNaN()) map.arrowHeading else gstate?.heading ?: Double.NaN
        val r = rot ?: if (mode == Mode.GUIDE && !head.isNaN()) (-head).toFloat() else vp.rot
        val s = scale ?: if (mode == Mode.GUIDE) maxOf(vp.scale, 9f).coerceAtMost(14f) else vp.scale
        val fr = freeRect()
        val sy = if (mode == Mode.GUIDE) fr.top + fr.height() * 0.72f else fr.centerY()
        return camAt((map.arrowX - d.cx).toFloat(), (map.arrowY - d.cy).toFloat(), s, r, fr.centerX(), sy)
    }

    private fun camFollow(jump: Boolean = false) {
        if (camAnim != null) return
        val t = followCam() ?: return
        if (jump) { camAnimate(t, 450); return }
        synchronized(vp) {
            val k = 0.25f
            vp.rot += Orientation.wrap((t.rot - vp.rot).toDouble()).toFloat() * k
            vp.scale += (t.scale - vp.scale) * k
        }
        val c = followCam(vp.rot, vp.scale) ?: return
        synchronized(vp) { vp.cx += (c.cx - vp.cx) * 0.35f; vp.cy += (c.cy - vp.cy) * 0.35f }
        gl.requestRender(); map.invalidate(); updateCompass()
    }

    private fun focusOn(f: Int, x: Double, y: Double, scale: Float? = null) {
        val d = data ?: return
        follow = false; updateLocBtn()
        setFloor(f)
        val fr = freeRect()
        camAnimate(camAt((x - d.cx).toFloat(), (y - d.cy).toFloat(), scale ?: maxOf(vp.scale, 6f), vp.rot, fr.centerX(), fr.centerY()))
    }

    private fun fitRoute(r: Route) {
        val pts = r.legs.filter { it.floor == FLOOR_2 }.flatMap { L -> L.xs.indices.map { L.xs[it] to L.ys[it] } }
        if (pts.isEmpty()) return
        follow = false; updateLocBtn()
        setFloor(FLOOR_2)
        val bb = doubleArrayOf(pts.minOf { it.first } - 10, pts.minOf { it.second } - 10, pts.maxOf { it.first } + 10, pts.maxOf { it.second } + 10)
        camAnimate(fitCam(bb, northRot), 520)
    }

    private fun zoomBy(k: Float) {
        val g = camGoal ?: synchronized(vp) { Cam(vp.cx, vp.cy, vp.scale, vp.rot) }
        camAnimate(Cam(g.cx, g.cy, (g.scale * k).coerceIn(0.4f, 200f), g.rot), 260)
    }

    // ================================================================== guidance
    private fun onGuidance(st: GuidanceState) {
        val g = guidance ?: return
        if (st.needReroute && !rerouting) { reroute("off:" + st.offReason); return }
        for (p in vplan.update(g.route, st)) voice.say(p)
        updatePlate(st)
        updateEta(st)
        if (st.arrived && !arrivedShown) { arrivedShown = true; arrivedUi() }
    }

    private var plateKey: String? = null
    private var plateBusy = false
    private var plateLatest: GuidanceState? = null

    private fun updatePlate(st: GuidanceState) {
        val m = st.next ?: return
        plateLatest = st
        val key = m.key + m.type
        if (!Fx.shown(plate)) { plateKey = key; fillPlate(st); Fx.show(plate, dy = -dp(20f)); return }
        if (plateBusy) return
        if (key != plateKey) {
            plateKey = key; plateBusy = true
            plateMain.animate().cancel()
            plateMain.animate().translationX(-dp(32f)).alpha(0f).setDuration(120).setInterpolator(Ease.accel).withEndAction {
                plateLatest?.let { fillPlate(it) }
                plateMain.translationX = dp(40f)
                plateMain.animate().translationX(0f).alpha(1f).setDuration(260).setInterpolator(Ease.decel).withEndAction { plateBusy = false }.start()
            }.start()
            return
        }
        fillPlate(st)
    }

    private fun resetPlate() {
        plateBusy = false; plateKey = null; plateLatest = null
        if (::plateMain.isInitialized) { plateMain.animate().cancel(); plateMain.alpha = 1f; plateMain.translationX = 0f }
    }

    private fun fillPlate(st: GuidanceState) {
        val m = st.next ?: return
        fillPlateFromManeuver(m, st.dist, st.after)
    }

    private fun fillPlateFromManeuver(m: Maneuver, dist: Double, after: Maneuver?) {
        plateIcon.setImageResource(plateIconRes(m))
        val txt = if (m.type == MType.FINISH && dist < 6) "Вы пришли" else fmtDist(dist)
        val avail = max(dp(120), root.width - insL - insR - dp(84) - dp(12) - dp(14 + 12 + 20) - dp(46))
        plateDist.text = txt
        plateDist.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, plateDist.fitSize(txt, avail, if (txt.endsWith(" м")) 38f else 26f, 16f))
        val hint = when (m.type) {
            MType.CONNECTOR -> "${m.conn?.shortName ?: ""} → ${m.toFloor} этаж"
            MType.FINISH -> to?.title ?: m.hint
            else -> m.hint.ifBlank { m.text }
        }
        plateHint.text = hint; plateHint.visibility = if (hint.isNotEmpty()) View.VISIBLE else View.GONE
        if (after != null && after.type != MType.FINISH && after.s - m.s < 40) {
            plateNextIcon.setImageResource(plateIconRes(after)); Fx.show(plateNext, scale = 0.7f)
        } else Fx.hide(plateNext, scale = 0.7f)
    }

    private fun plateIconRes(m: Maneuver): Int = if (m.type == MType.CONNECTOR) when (m.connKind) {
        "lift" -> R.drawable.ya_elevator_small
        "escalator" -> R.drawable.ya_escalator_small
        else -> R.drawable.ya_stairs_glyph
    } else iconRes(m)

    private fun iconRes(m: Maneuver): Int = resources.getIdentifier(m.icon, "drawable", packageName).takeIf { it != 0 } ?: R.drawable.ya_forward

    private fun updateEta(st: GuidanceState) {
        etaDist.text = fmtDist(st.remaining)
        etaTime.text = SimpleDateFormat("HH:mm", Locale("ru")).format(Date(System.currentTimeMillis() + (st.timeLeft * 1000).toLong()))
        etaMin.text = fmtMin(st.timeLeft)
        val r = guidance?.route ?: return
        etaProgress.setProgress(((st.s / r.length.coerceAtLeast(1.0)) * 1000).toInt().coerceIn(0, 1000), true)
    }

    private fun startGuidance() {
        val r = routes.getOrNull(active) ?: return
        val g = Guidance(Core.b, r)
        guideSeq++; rerouting = false; arrivedShown = false; pendingGo = false
        guidance = g
        resetPlate()
        etaProgress.progress = 0
        setMode(Mode.GUIDE)
        follow = true; updateLocBtn()
        map.routes = listOf(r); map.active = 0; map.progress = 0.0; map.guiding = true
        for (p in vplan.onStart(r, System.nanoTime())) voice.say(p)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        saveHistory(to)
        if (lastFix != null) {
            onFix(lastFix!!)
            camFollow(true)
        } else {
            // Seed crisp maneuver plate + ETA immediately in manual mode
            val firstIdx = r.maneuvers.indexOfFirst { it.type != MType.START }
            val first = r.maneuvers.getOrNull(firstIdx)
            val second = if (firstIdx >= 0) r.maneuvers.getOrNull(firstIdx + 1) else null
            if (first != null) {
                fillPlateFromManeuver(first, max(1.0, first.s), second)
                Fx.show(plate, dy = -dp(20f))
            }
            etaDist.text = fmtDist(r.walk)
            etaTime.text = SimpleDateFormat("HH:mm", Locale("ru")).format(Date(System.currentTimeMillis() + (r.time * 1000).toLong()))
            etaMin.text = fmtMin(r.time)
            root.afterLayout { fitRoute(r) }
        }
    }

    private fun stopGuidance() {
        guideSeq++
        guidance = null; gstate = null; rerouting = false; arrivedShown = false
        voice.stopAll()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        map.progress = -1.0; map.guiding = false
        setMode(Mode.BROWSE)
        resetPlate()
        if (::map.isInitialized) camAnimate(Cam(vp.cx, vp.cy, vp.scale, northRot), 380)
    }

    private fun reroute(why: String) {
        val f = lastFix ?: return; val z = to ?: return
        if (rerouting) return
        rerouting = true
        val gs = guideSeq; val planner = Core.planner; val acc = accessible
        thread(name = "reroute") {
            val me = planner.placeFromFix(f.floor, f.x, f.y)
            val rs = if (me != null) runCatching { planner.plan(me, z, acc) }.getOrDefault(emptyList()) else emptyList()
            main.post {
                if (gs != guideSeq || mode != Mode.GUIDE || isDestroyed) return@post
                rerouting = false
                val nr = rs.firstOrNull() ?: run {
                    if (why != "open" && System.currentTimeMillis() - noRouteToastT > 30_000) {
                        noRouteToastT = System.currentTimeMillis(); toast("Маршрут не найден")
                    }
                    return@post
                }
                val g = guidance ?: return@post
                if (why == "open" && nr.time > g.route.timeLeft(gstate?.s ?: 0.0) - 10) return@post
                val same = Core.planner.samePath(nr, g.route, gstate?.s ?: 0.0)
                g.replaceRoute(nr)
                map.routes = listOf(nr); map.progress = 0.0
                if (!same) for (p in vplan.onReroute(System.nanoTime(), faster = why == "open", closure = why == "closure")) voice.say(p)
                if (why == "closure") toast("Маршрут перестроен в обход перекрытия")
            }
        }
    }

    private fun arrivedUi() {
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }
        v.addView(text("Вы пришли", 24, Ya.TEXT, true))
        v.addView(text(to?.title ?: "", 16, Ya.TEXT2).apply { setPadding(0, dp(6), 0, dp(16)); maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
        v.addView(textButton("Завершить", Ya.BLUE, Color.WHITE) { closeSheet() }.single(), llp(MATCH, WRAP))
        openSheet(v, onDismiss = { if (mode == Mode.GUIDE) stopGuidance() })
    }

    private fun askFinish() {
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), 0) }
        v.addView(text("Завершить маршрут?", 18, Ya.TEXT2).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(16)) })
        v.addView(textButton("Да, завершить", 0xFFFFEBEE.toInt(), Ya.RED, 16, 18) { closeSheet(); stopGuidance() }.single(), llp(MATCH, WRAP))
        v.addView(textButton("Продолжить", Ya.CARD, Ya.TEXT, 16, 17) { closeSheet() }.single(), llp(MATCH, WRAP).apply { topMargin = dp(10) })
        openSheet(v)
    }

    // ================================================================== planning
    private var planMsg = ""

    private fun setTo(p: Place) {
        val resolved = ensurePlaceGoals(p)
        to = resolved
        if (from == null && lastFix == null) {
            from = defaultEntranceFor(resolved)
        }
        plan()
    }

    private fun setFrom(p: Place?) {
        from = p?.let { ensurePlaceGoals(it) }
        plan()
    }

    private fun plan() {
        val token = planGate.begin()
        val z = to?.let { ensurePlaceGoals(it) }?.also { to = it }
        var a = (from ?: lastFix?.let { Core.planner.placeFromFix(it.floor, it.x, it.y) })
            ?.let { ensurePlaceGoals(it) }
        if (a == null && z != null && lastFix == null) {
            a = defaultEntranceFor(z)?.let { ensurePlaceGoals(it) }
            if (a != null) from = a
        }
        routes = emptyList(); active = 0
        map.routes = emptyList(); map.active = 0; map.start = a; map.goal = z; map.guiding = false; map.progress = -1.0
        if (mode != Mode.PLAN) setMode(Mode.PLAN)
        when {
            z == null -> { planMsg = "Выберите, куда идти: поиск или точка на карте → «Сюда»"; fillPlanSheet(); return }
            a == null -> {
                planMsg = "Укажите, откуда идти: поиск или точка на карте → «Отсюда»"; fillPlanSheet()
                root.afterLayout { if (planGate.current(token)) focusOn(z.floor, z.x, z.y) }; return
            }
        }
        planMsg = "Строим маршрут…"; fillPlanSheet()
        val planner = Core.planner; val acc = accessible
        thread(name = "plan") {
            val rs = runCatching { planner.plan(a!!, z!!, acc) }
            main.post {
                if (!planGate.current(token) || mode != Mode.PLAN || isDestroyed) return@post
                val list = rs.getOrNull()
                if (list.isNullOrEmpty()) {
                    pendingGo = false
                    planMsg = rs.exceptionOrNull()?.let { "Ошибка построения маршрута: ${it.message}" }
                        ?: if (accessible) "Маршрут без лестниц и эскалаторов не найден" else "Маршрут не найден (проход перекрыт)"
                    fillPlanSheet(); return@post
                }
                planMsg = ""
                routes = list; active = 0
                map.routes = list; map.active = 0
                fillPlanSheet()
                if (pendingGo) { pendingGo = false; startGuidance(); return@post }
                root.afterLayout { if (planGate.current(token) && mode == Mode.PLAN) routes.getOrNull(0)?.let { fitRoute(it) } }
            }
        }
    }

    private fun closePlan() {
        if (mode != Mode.PLAN) return
        setMode(Mode.BROWSE)
    }

    private fun clearPlanState() {
        planGate.close()
        pendingGo = false
        routes = emptyList(); active = 0; planMsg = ""
        to = null; from = null
        if (::map.isInitialized) { map.routes = emptyList(); map.active = 0; map.goal = null; map.start = null; map.invalidate() }
    }

    // ================================================================== map interaction
    private fun onMapTap(f: Int, x: Double, y: Double, long: Boolean) {
        if (!Core.ready) return
        if (mode == Mode.GUIDE && !long) return
        if (activeMaskedPolygons.any { pointInPolygon(x, y, it) }) {
            closeSheet()
            return
        }
        val b = Core.b; val fi = b.fi(FLOOR_2).takeIf { it >= 0 } ?: 0
        val id = b.roomIdAt(fi, x, y)
        val q = b.rooms[id]

        // Find nearest non-hidden POI (respecting live admin POI overrides & custom POIs; strict `<` + priority tie-break)
        var nearestDist = 7.5
        var nearestPriority = Int.MIN_VALUE
        var nearestPlace: Place? = null
        for (ov in serverPoiOverrides) {
            if (ov.hidden) continue
            val d = hypot(ov.x + serverCenterX - x, ov.y + serverCenterY - y)
            if (d < nearestDist || (abs(d - nearestDist) < 1e-6 && 5 > nearestPriority)) {
                nearestDist = d
                nearestPriority = 5
                nearestPlace = placeFromOverride(b, fi, ov)
            }
        }
        for (meta in MapVenueData.allPoiMeta) {
            if (poiOverridesByCanonicalId[meta.id] != null) continue
            val d = hypot(meta.absX - x, meta.absY - y)
            if (d < nearestDist || (abs(d - nearestDist) < 1e-6 && meta.priority > nearestPriority)) {
                nearestDist = d
                nearestPriority = meta.priority
                nearestPlace = placeFromMeta(b, fi, meta.id)
            }
        }

        val roomZone = if (id != 0 && id != 1108) MapVenueData.poiByRoomId(id) else null
        val roomOverride = roomZone?.let { poiOverridesByCanonicalId[it.id] }
        val roomPlace = when {
            roomZone == null -> null
            roomOverride?.hidden == true -> null
            roomOverride != null -> placeFromOverride(b, fi, roomOverride)
            else -> placeFromMeta(b, fi, roomZone.id)
        }

        if (!long && q == null && nearestPlace == null && roomPlace == null) { closeSheet(); return }
        val conn = b.connNear(FLOOR_2, x, y, 3.0)
        val place = when {
            nearestPlace != null && nearestDist <= 4.5 -> nearestPlace
            roomPlace != null -> roomPlace
            nearestPlace != null -> nearestPlace
            conn != null -> Core.search.placeFromConn(conn)
            else -> Core.search.placeFromPoint(FLOOR_2, x, y)
        } ?: return
        if (intent.getBooleanExtra("select_meeting_place", false)) { returnMeetingPlace(place); return }
        showPlaceCard(place, tapX = x, tapY = y)
    }

    private fun showPlaceCard(place: Place, tapX: Double = place.x, tapY: Double = place.y) {
        val b = Core.b
        val q = b.rooms[place.roomId]
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(4)) }
        v.addView(text(place.title, 20, Ya.TEXT, true).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END })
        val sub = place.sub.ifBlank {
            Building.floorName(FLOOR_2) + (q?.let { " · ${it.area.toInt()} м²" + (it.func.firstOrNull()?.let { fn -> " · $fn" } ?: "") } ?: "")
        } + (lastFix?.let { " · ${fmtDist(hypot(it.x - tapX, it.y - tapY))} от вас" } ?: "")
        v.addView(text(sub, 14, Ya.TEXT2).apply { setPadding(0, dp(6), 0, dp(14)); maxLines = 3; ellipsize = TextUtils.TruncateAt.END })
        if (mode != Mode.GUIDE) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(textButton("Отсюда", Ya.CARD, Ya.TEXT) { closeSheet(); setFrom(place) }.single(), llp(0, WRAP, 1f))
            row.addView(View(this), llp(dp(10), 1))
            row.addView(textButton("Сюда", Ya.BLUE, Color.WHITE) { closeSheet(); setTo(place) }.single(), llp(0, WRAP, 1f))
            v.addView(row, llp(MATCH, WRAP))
        }
        openSheet(v, modal = false)
    }

    private fun returnMeetingPlace(place: Place) {
        val name = listOf(place.title, place.sub).filter { it.isNotBlank() }.joinToString(" · ").take(300)
        setResult(RESULT_OK, Intent().putExtra("meeting_location", name))
        finish()
    }

    /** Clean read-only info card for organizer-managed closures (attendees cannot edit or delete). */
    private fun onClosureTap(c: Closure) {
        val info = closureDetails[c.id]
        val title = info?.title?.ifBlank { c.title }?.ifBlank { "Перекрытие прохода" }
            ?: c.title.ifBlank { "Перекрытие прохода" }
        val reason = info?.reason?.trim().orEmpty()
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }
        v.addView(
            text("Перекрытие организатора", 13, Ya.RED, true).apply {
                setPadding(0, 0, 0, dp(4))
            },
        )
        v.addView(
            text(title, 20, Ya.TEXT, true).apply {
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
            },
        )
        if (reason.isNotEmpty()) {
            v.addView(
                text(reason, 15, Ya.TEXT).apply {
                    setPadding(0, dp(8), 0, 0)
                    maxLines = 6
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
        }
        v.addView(
            text(
                Building.floorName(c.floor) + " · маршруты автоматически строятся в обход",
                13,
                Ya.TEXT2,
            ).apply { setPadding(0, dp(8), 0, dp(4)) },
        )
        openSheet(v, modal = false)
    }

    // ================================================================== floors, buttons, modes
    private fun setFloor(requestedFloor: Int, animate: Boolean = true) {
        val n = FLOOR_2
        val old = floor
        floor = n; map.floor = n
        if (animate && old != n) {
            gl.setFloor(n, animate = true)
            map.animate().cancel(); map.alpha = 0.15f
            map.animate().alpha(1f).setDuration(260).setInterpolator(Ease.decel).start()
        } else gl.setFloor(n)
        map.invalidate()
        for ((k, b) in floorBtns) {
            val on = k == n
            b.setTextColor(if (on) Color.WHITE else Ya.TEXT); b.background = if (on) round(Ya.BLUE, 12) else null
        }
    }

    private fun updateLocBtn() {
        if (!::locBtn.isInitialized) return
        (locBtn.getChildAt(0) as ImageView).imageTintList = ColorStateList.valueOf(Ya.BLUE)
    }

    private fun updateCompass() {
        if (!::compassBtn.isInitialized) return
        val off = Orientation.wrap((vp.rot - northRot).toDouble())
        Fx.set(compassBtn, abs(off) > 0.05, scale = 0.6f)
        compassBtn.getChildAt(0).rotation = Math.toDegrees(off).toFloat()
    }

    private fun setMode(m: Mode) {
        val old = mode
        mode = m
        if (m == Mode.BROWSE) clearPlanState()
        Fx.set(browseBar, m == Mode.BROWSE, dy = dp(28f))
        if (m == Mode.PLAN) planSheet.show(if (old == Mode.PLAN && planSheet.state != DragSheet.State.HIDDEN) planSheet.state else DragSheet.State.COLLAPSED)
        else planSheet.hide()
        if (m == Mode.GUIDE) etaSheet.show(DragSheet.State.COLLAPSED) else etaSheet.hide()
        if (m != Mode.GUIDE) { Fx.hide(plate, dy = -dp(20f)); Fx.hide(plateNext); resetPlate() }
        Fx.set(voiceBtn, m == Mode.GUIDE, scale = 0.6f)
        if (m == Mode.PLAN) fillPlanSheet()
        updateStatus()
        map.invalidate()
    }

    // ================================================================== chrome (exact mv/navigator look!)
    private fun buildChrome() {
        // top-center soft white pill (repurposed for enrolled session/meeting route suggestion in BROWSE mode)
        status = text("", 12, Ya.TEXT2).apply {
            background = round(0xF0FFFFFF.toInt(), 14)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            elevation = dp(2).toFloat()
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
        }
        root.addView(status, lp(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { leftMargin = dp(76); rightMargin = dp(76) })
        status.setOnClickListener { openSettings() }

        // maneuver plate (top-left, visible during GUIDE)
        plate = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE; noClip() }
        plateMain = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = round(Ya.PLATE, 18); setPadding(dp(14), dp(12), dp(20), dp(12)); elevation = dp(4).toFloat()
        }
        plateIcon = icon(R.drawable.ya_turn_left, 46, Color.WHITE)
        plateDist = text("", 38, Color.WHITE, true).apply { setPadding(dp(12), 0, 0, 0); maxLines = 1 }
        plateMain.addView(plateIcon); plateMain.addView(plateDist)
        plate.addView(plateMain, llp(WRAP, WRAP))
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; noClip() }
        plateNext = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = round(Ya.PLATE_DARK, 12); setPadding(dp(8), dp(6), dp(10), dp(6)); visibility = View.GONE; elevation = dp(3).toFloat()
        }
        plateNext.addView(text("затем", 13, Color.WHITE).apply { setPadding(0, 0, dp(6), 0) })
        plateNextIcon = icon(R.drawable.ya_turn_right, 22, Color.WHITE); plateNext.addView(plateNextIcon)
        plateHint = text("", 15, Ya.TEXT, true).apply {
            background = round(0xF2FFFFFF.toInt(), 12); setPadding(dp(10), dp(6), dp(10), dp(6)); elevation = dp(3).toFloat()
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }
        row2.addView(plateNext); row2.addView(View(this), llp(dp(6), 1)); row2.addView(plateHint, llp(WRAP, WRAP).apply { weight = 1f })
        plate.addView(row2, llp(WRAP, WRAP).apply { topMargin = dp(6) })
        root.addView(plate, lp(WRAP, WRAP, Gravity.TOP or Gravity.START))

        // floating buttons (HudLayout)
        hud = HudLayout(this)
        voiceBtn = mapButton(R.drawable.ya_pedestrian) { cycleVoice() }.apply { contentDescription = "Голосовые подсказки"; visibility = View.GONE }
        refreshVoiceBtn()

        // Top-right clean blue rounded Floor-2 pill
        floorBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(4), dp(4), dp(4), dp(4)) }
        for (fl in listOf(FLOOR_2)) {
            val t = text("$fl", 18, Color.WHITE, true).apply {
                gravity = Gravity.CENTER; contentDescription = Building.floorName(fl); background = round(Ya.BLUE, 12)
                setOnClickListener { setFloor(fl) }
            }
            floorBtns[fl] = t; floorBox.addView(t, llp(dp(48), dp(44)))
        }
        floorsScroll = ScrollView(this).apply {
            background = round(Color.WHITE, 16); elevation = dp(4).toFloat(); clipToOutline = true
            isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
            addView(floorBox)
        }

        // Right-side clean rounded + / - zoom buttons
        zoomBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; noClip() }
        zoomBox.addView(mapButton(R.drawable.ya_plus) { zoomBy(1.6f) }.apply { contentDescription = "Приблизить" }, llp(dp(56), dp(56)).apply { bottomMargin = dp(8) })
        zoomBox.addView(mapButton(R.drawable.ya_minus) { zoomBy(1 / 1.6f) }.apply { contentDescription = "Отдалить" }, llp(dp(56), dp(56)))

        // Compass button (appears when rotated)
        compassBtn = mapButton(R.drawable.ya_compass, Color.WHITE, true) { camAnimate(Cam(vp.cx, vp.cy, vp.scale, northRot), 380) }.apply { contentDescription = "На север" }
        (compassBtn.getChildAt(0) as ImageView).imageTintList = null
        (compassBtn.getChildAt(0).layoutParams as FrameLayout.LayoutParams).apply { width = dp(44); height = dp(44) }
        compassBtn.visibility = View.GONE

        // Bottom-right circular blue navigation arrow button
        locBtn = mapButton(R.drawable.ya_nav_arrow, Ya.BLUE, true) {
            if (lastFix != null) {
                follow = true; updateLocBtn()
                followCam()?.let { camAnimate(it, 450) }
            } else {
                val d = data
                if (d != null) {
                    val fp = Core.savedFootprint(this, Core.site) ?: loader?.footprint ?: floorBox(d)
                    camAnimate(fitCam(fp, northRot), 420)
                }
            }
        }.apply { contentDescription = "Центрировать карту" }

        // Invisible 0x0 slot for HudLayout.closure (attendee closure creation UI is intentionally removed).
        val closureSlot = View(this).apply {
            visibility = View.GONE
            isClickable = false
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        hud.addView(voiceBtn, lp(dp(56), dp(56))); hud.addView(floorsScroll, lp(dp(56), WRAP)); hud.addView(zoomBox, lp(dp(56), dp(120)))
        hud.addView(compassBtn, lp(dp(56), dp(56))); hud.addView(locBtn, lp(dp(56), dp(56))); hud.addView(closureSlot, lp(0, 0))
        hud.voice = voiceBtn; hud.floors = floorsScroll; hud.zoom = zoomBox; hud.compass = compassBtn; hud.loc = locBtn; hud.closure = closureSlot
        root.addView(hud, lp(MATCH, MATCH))

        buildBrowseBar(); buildPlanSheet(); buildEta()
        root.viewTreeObserver.addOnPreDrawListener(preDraw)
        applyInsets()
    }

    private fun cycleVoice() {
        val next = when (vplan.mode) { VoiceMode.ALL -> VoiceMode.IMPORTANT; VoiceMode.IMPORTANT -> VoiceMode.OFF; VoiceMode.OFF -> VoiceMode.ALL }
        setVoiceMode(next)
        toast(when (next) { VoiceMode.ALL -> "Все подсказки"; VoiceMode.IMPORTANT -> "Только важные подсказки"; VoiceMode.OFF -> "Звук выключен" })
    }

    private fun setVoiceMode(m: VoiceMode) {
        vplan.mode = m; voice.muted = m == VoiceMode.OFF; if (voice.muted) voice.stopAll()
        prefs.edit().putString("voice", m.name).apply(); refreshVoiceBtn()
    }

    private fun voiceIcon() = when (vplan.mode) {
        VoiceMode.OFF -> R.drawable.ya_sound_off
        VoiceMode.IMPORTANT -> R.drawable.ya_sound_important
        VoiceMode.ALL -> R.drawable.ya_sound_on
    }

    private fun refreshVoiceBtn() {
        if (::voiceBtn.isInitialized) (voiceBtn.getChildAt(0) as ImageView).setImageResource(voiceIcon())
        if (::etaSoundIcon.isInitialized) {
            etaSoundIcon.setImageResource(voiceIcon())
            etaSoundLabel.text = when (vplan.mode) { VoiceMode.OFF -> "Звук выкл"; VoiceMode.IMPORTANT -> "Важные"; VoiceMode.ALL -> "Все подсказки" }
        }
    }

    private fun handle(onClick: () -> Unit): FrameLayout = FrameLayout(this).apply {
        setOnClickListener { onClick() }
        addView(View(context).apply { background = round(0xFFDDDDDD.toInt(), 3) }, lp(dp(40), dp(5), Gravity.CENTER))
    }

    private fun buildBrowseBar() {
        browseBar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; noClip() }
        val where = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = ripple(0xFFEFF1F0.toInt(), 22); setPadding(dp(18), dp(14), dp(24), dp(14)); elevation = dp(3).toFloat()
            setOnClickListener { openSearch(false) }
        }
        where.addView(icon(R.drawable.ya_route, 26, Ya.ICON))
        where.addView(text("Куда?", 20, Ya.TEXT).apply { setPadding(dp(12), 0, 0, 0); maxLines = 1 })
        browseBar.addView(where, llp(WRAP, WRAP).apply { bottomMargin = dp(10) })

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = round(Color.WHITE, 22); elevation = dp(6).toFloat(); setPadding(dp(8), dp(10), dp(8), dp(10))
        }
        fun item(res: Int, label: String, on: () -> Unit) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = ripple(Color.WHITE, 16); setOnClickListener { on() }; setPadding(0, dp(4), 0, dp(4))
            addView(icon(res, 28, Ya.ICON), llp(dp(28), dp(28)).apply { gravity = Gravity.CENTER_HORIZONTAL })
            addView(text(label, 12, Ya.TEXT2).apply { gravity = Gravity.CENTER; shrinkToFit(9f) }, llp(MATCH, WRAP).apply { topMargin = dp(4) })
        }
        bar.addView(item(R.drawable.ya_search, "Поиск") { openSearch(false) }, llp(0, WRAP, 1f))
        bar.addView(item(R.drawable.ya_bookmark, "История") { openSearch(false) }, llp(0, WRAP, 1f))
        bar.addView(item(R.drawable.ya_gear, "Настройки") { openSettings() }, llp(0, WRAP, 1f))
        browseBar.addView(bar, llp(MATCH, WRAP))
        root.addView(browseBar, lp(MATCH, WRAP, Gravity.BOTTOM))
    }

    // ---------------------------------------------------------------- route choice sheet
    private lateinit var planHead: TextView
    private lateinit var planFrom: TextView
    private lateinit var planCardsScroll: HorizontalScrollView
    private lateinit var planCards: LinearLayout
    private lateinit var planInfo: TextView
    private lateinit var planRow: LinearLayout
    private lateinit var planStepsScroll: ScrollView
    private lateinit var planSteps: LinearLayout
    private lateinit var accBtn: FrameLayout
    private lateinit var goBtn: TextView

    private class CardV(val v: LinearLayout, val label: TextView, val time: TextView, val dist: TextView, val via: TextView) { var color = 0 }
    private val cards = ArrayList<CardV>()

    private fun buildPlanSheet() {
        planSheet = DragSheet(this).apply {
            background = topRound(Color.WHITE, 26); elevation = dp(8).toFloat()
            collapsible = true; dismissible = true; maxHeightFrac = 0.92f; onDismiss = { closePlan() }
        }
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, dp(16), dp(14)) }
        c.addView(handle { planSheet.toggle() }, llp(MATCH, dp(22)))
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val close = FrameLayout(this).apply { background = ripple(Ya.CARD, 22); contentDescription = "Отменить маршрут"; setOnClickListener { closePlan() } }
        close.addView(ImageView(this).apply { setImageResource(R.drawable.ya_close); imageTintList = ColorStateList.valueOf(Ya.ICON) }, lp(dp(22), dp(22), Gravity.CENTER))
        head.addView(close, llp(dp(44), dp(44)))
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; background = ripple(Color.WHITE, 12)
            setPadding(0, dp(2), 0, dp(2)); setOnClickListener { openSearch(false) }
        }
        planFrom = text("", 14, Ya.TEXT2).apply {
            gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { openSearch(true) }
        }
        planHead = text("", 17, Ya.TEXT, true).apply { gravity = Gravity.CENTER; maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        titles.addView(planFrom, llp(MATCH, WRAP)); titles.addView(planHead, llp(MATCH, WRAP))
        head.addView(titles, llp(0, WRAP, 1f).apply { leftMargin = dp(8); rightMargin = dp(8) })
        head.addView(View(this), llp(dp(44), dp(1)))
        c.addView(head, llp(MATCH, WRAP))

        planCardsScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; clipToPadding = false; overScrollMode = View.OVER_SCROLL_NEVER }
        planCards = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        planCardsScroll.addView(planCards)
        c.addView(planCardsScroll, llp(MATCH, WRAP).apply { topMargin = dp(12) })

        planInfo = text("", 13, Ya.TEXT2).apply { setPadding(dp(4), dp(8), dp(4), 0); maxLines = 2; ellipsize = TextUtils.TruncateAt.END }
        c.addView(planInfo, llp(MATCH, WRAP))

        planRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        accBtn = mapButton(R.drawable.ya_accessible) {
            accessible = !accessible; prefs.edit().putBoolean("accessible", accessible).apply(); refreshAcc(); if (to != null) plan()
        }
        accBtn.elevation = 0f; accBtn.contentDescription = "Без лестниц и эскалаторов"
        planRow.addView(accBtn, llp(dp(52), dp(52)))
        goBtn = textButton("Поехали", Ya.BLUE, Color.WHITE, 18, 18) { if (routes.isNotEmpty() && mode == Mode.PLAN) startGuidance() }.single()
        planRow.addView(goBtn, llp(0, dp(56), 1f).apply { leftMargin = dp(12); rightMargin = dp(12) })
        planRow.addView(mapButton(R.drawable.ya_gear) { openSettings() }.apply { elevation = 0f; contentDescription = "Настройки" }, llp(dp(52), dp(52)))
        c.addView(planRow, llp(MATCH, WRAP).apply { topMargin = dp(12) })

        planSteps = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        planStepsScroll = ScrollView(this).apply { addView(planSteps); isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; visibility = View.GONE }
        c.addView(planStepsScroll, llp(MATCH, WRAP, 1f))
        planSheet.addView(c, lp(MATCH, WRAP))
        planSheet.peek = { if (planRow.height > 0) planRow.bottomIn(planSheet) + dp(14) + insB else 0 }
        planSheet.scrollTarget = planStepsScroll
        root.addView(planSheet, lp(MATCH, WRAP, Gravity.BOTTOM))
        refreshAcc()
    }

    private fun refreshAcc() {
        if (!::accBtn.isInitialized) return
        (accBtn.getChildAt(0) as ImageView).imageTintList = ColorStateList.valueOf(if (accessible) Ya.BLUE else Ya.ICON)
        accBtn.background = ripple(if (accessible) 0xFFE3EDFF.toInt() else Ya.CARD, 16)
    }

    private fun fillPlanSheet() {
        planFrom.text = "Откуда: " + (from?.title ?: if (lastFix != null) "Моё местоположение" else "не выбрано") + " ▾"
        planHead.text = "Куда: " + (to?.title ?: "не выбрано") + " ▾"
        planCards.removeAllViews(); cards.clear()
        val has = routes.isNotEmpty()
        goBtn.isEnabled = has; goBtn.animate().alpha(if (has) 1f else 0.4f).setDuration(150).start()
        planStepsScroll.visibility = if (has) View.VISIBLE else View.GONE
        if (!has) {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = round(Ya.CARD, 20); setPadding(dp(16), dp(14), dp(16), dp(14)) }
            val avail = (sideWidth().takeIf { it > 0 } ?: root.width) - dp(64)
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            val busy = planMsg == "Строим маршрут…"
            if (busy) line.addView(ProgressBar(this).apply { isIndeterminate = true; indeterminateTintList = ColorStateList.valueOf(Ya.BLUE) }, llp(dp(22), dp(22)).apply { rightMargin = dp(10) })
            line.addView(text(planMsg.ifEmpty { "Строим маршрут…" }, 16, Ya.TEXT).apply { maxWidth = max(dp(140), avail - if (busy) dp(32) else 0) })
            box.addView(line)
            if (to == null || (from == null && lastFix == null)) {
                val pickFrom = to != null
                box.addView(
                    textButton(if (pickFrom) "Выбрать, откуда" else "Выбрать, куда", Ya.BLUE, Color.WHITE, 14, 15) { openSearch(pickFrom) }.single(),
                    llp(WRAP, WRAP).apply { topMargin = dp(10) },
                )
            }
            planCards.addView(box, llp(WRAP, WRAP))
            planInfo.text = ""; planInfo.visibility = View.GONE
            planSteps.removeAllViews()
            return
        }
        planInfo.visibility = if (compactH) View.GONE else View.VISIBLE
        for ((i, r) in routes.withIndex()) {
            val cv = makeCard(r, i)
            planCards.addView(cv.v, llp(WRAP, WRAP).apply { rightMargin = dp(10) })
            cards.add(cv)
            cv.v.alpha = 0f; cv.v.translationY = dp(14f)
            cv.v.animate().alpha(1f).translationY(0f).setStartDelay(45L * i).setDuration(240).setInterpolator(Ease.decel).start()
        }
        planCardsScroll.scrollTo(0, 0)
        styleCards(false); updatePlanInfo(); fillSteps()
    }

    private fun makeCard(r: Route, i: Int): CardV {
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = round(Ya.CARD, 20); minimumWidth = dp(128)
            setPadding(dp(16), dp(12), dp(18), dp(14)); setOnClickListener { selectRoute(i) }
        }
        val label = text(r.label, 15, Ya.TEXT2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(200) }
        val time = text(fmtMin(r.time), 22, Ya.TEXT, true).apply { setPadding(0, dp(8), 0, dp(4)); maxLines = 1 }
        val dist = text(fmtDist(r.walk), 18, Ya.TEXT2).apply { maxLines = 1 }
        val viaS = if (r.connSteps.isEmpty()) "2 этаж · без лестниц" else r.connSteps.joinToString(" → ") { it.conn?.shortName ?: it.kind }
        val via = text(viaS, 12, Ya.TEXT2).apply { setPadding(0, dp(6), 0, 0); maxLines = 1; ellipsize = TextUtils.TruncateAt.END; maxWidth = dp(200) }
        v.addView(label); v.addView(time); v.addView(dist); v.addView(via)
        if (compactH) via.visibility = View.GONE
        return CardV(v, label, time, dist, via).also { it.color = Ya.CARD }
    }

    private fun styleCards(animate: Boolean) {
        for ((i, c) in cards.withIndex()) {
            val on = i == active
            val want = if (on) Ya.BLUE else Ya.CARD
            val bg = c.v.background as GradientDrawable
            if (animate && c.color != want) {
                ValueAnimator.ofArgb(c.color, want).apply { duration = 180; addUpdateListener { bg.setColor(it.animatedValue as Int) }; start() }
            } else bg.setColor(want)
            c.color = want
            c.label.setTextColor(if (on) 0xCCFFFFFF.toInt() else Ya.TEXT2)
            c.time.setTextColor(if (on) Color.WHITE else Ya.TEXT)
            c.dist.setTextColor(if (on) 0xCCFFFFFF.toInt() else Ya.TEXT2)
            c.via.setTextColor(if (on) 0xCCFFFFFF.toInt() else Ya.TEXT2)
        }
    }

    private fun selectRoute(i: Int) {
        if (i == active || i !in routes.indices) return
        active = i; map.active = i; map.invalidate()
        styleCards(true); updatePlanInfo(); fillSteps()
        cards.getOrNull(i)?.v?.let { v ->
            planCardsScroll.post {
                val x0 = planCardsScroll.scrollX; val w = planCardsScroll.width
                if (v.left < x0 || v.right > x0 + w) planCardsScroll.smoothScrollTo((v.left - dp(16)).coerceAtLeast(0), 0)
            }
        }
    }

    private fun updatePlanInfo() {
        val r = routes.getOrNull(active) ?: return
        if (r.unreachable) {
            planInfo.text = "Прямого прохода нет — маршрут ведёт как можно ближе"
            planInfo.setTextColor(0xFFE65100.toInt())
            return
        }
        planInfo.setTextColor(Ya.TEXT2)
        val nm = r.maneuvers.count { it.type != MType.START && it.type != MType.FINISH }
        val closureCount = if (activeAdminClosureCount > 0) activeAdminClosureCount else Core.planner.closures.size
        planInfo.text = (if (accessible) "Без лестниц · " else "") +
            (if (nm == 0) "без поворотов" else "$nm " + Search.plural(nm, "манёвр", "манёвра", "манёвров")) +
            (if (closureCount > 0) " · учтены перекрытия: $closureCount" else "") + " · ↑ по шагам"
    }

    private fun fillSteps() {
        planSteps.removeAllViews()
        val r = routes.getOrNull(active) ?: return
        planSteps.addView(View(this).apply { setBackgroundColor(0xFFEDEDED.toInt()) }, llp(MATCH, dp(1)).apply { topMargin = dp(14) })
        planSteps.addView(text("Маршрут по шагам", 15, Ya.TEXT2, true).apply { setPadding(dp(4), dp(12), 0, dp(4)) })
        var prevS = 0.0
        for (m in r.maneuvers.filter { it.type != MType.START }) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = ripple(Color.WHITE, 12)
                setPadding(dp(4), dp(10), dp(4), dp(10))
                setOnClickListener { planSheet.setState(DragSheet.State.COLLAPSED); root.afterLayout { focusOn(FLOOR_2, m.x, m.y, maxOf(vp.scale, 10f)) } }
            }
            row.addView(icon(plateIconRes(m), 26, Ya.ICON), llp(dp(26), dp(26)))
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(8), 0) }
            val title = if (m.type == MType.FINISH) "Прибытие" + (to?.title?.let { " · $it" } ?: "") else m.text
            col.addView(text(title, 16, Ya.TEXT).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
            val hint = if (m.type == MType.CONNECTOR) m.conn?.shortName ?: "" else if (m.type == MType.FINISH) "" else m.hint
            if (hint.isNotEmpty()) col.addView(text(hint, 13, Ya.TEXT2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(2), 0, 0) })
            row.addView(col, llp(0, WRAP, 1f))
            row.addView(text(fmtDist(max(1.0, m.s - prevS)), 14, Ya.TEXT2).apply { maxLines = 1 })
            planSteps.addView(row, llp(MATCH, WRAP))
            prevS = m.s
        }
    }

    // ---------------------------------------------------------------- guidance panel
    private fun buildEta() {
        etaSheet = DragSheet(this).apply {
            background = topRound(Color.WHITE, 22); elevation = dp(8).toFloat()
            collapsible = true; dismissible = false; maxHeightFrac = 0.8f
        }
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(12), dp(12)) }
        c.addView(handle { etaSheet.toggle() }, llp(MATCH, dp(18)))
        etaRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val ov = FrameLayout(this).apply {
            background = ripple(Ya.CARD, 16); contentDescription = "Обзор маршрута"
            setOnClickListener { guidance?.route?.let { fitRoute(it) } }
        }
        ov.addView(ImageView(this).apply { setImageResource(R.drawable.ya_route); imageTintList = ColorStateList.valueOf(Ya.ICON) }, lp(dp(28), dp(28), Gravity.CENTER))
        etaRow.addView(ov, llp(dp(52), dp(52)))
        val mid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(12), 0) }
        val nums = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        fun num(g: Int) = text("", 24, Ya.TEXT, true).apply {
            gravity = g or Gravity.CENTER_VERTICAL; maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(12, 24, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        etaDist = num(Gravity.START); etaTime = num(Gravity.CENTER_HORIZONTAL); etaMin = num(Gravity.END)
        nums.addView(etaDist, llp(0, dp(34), 1f)); nums.addView(etaTime, llp(0, dp(34), 1f)); nums.addView(etaMin, llp(0, dp(34), 1f))
        mid.addView(nums)
        etaProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; progressTintList = ColorStateList.valueOf(Ya.GREEN); progressBackgroundTintList = ColorStateList.valueOf(0xFFB5B4AF.toInt())
        }
        mid.addView(etaProgress, llp(MATCH, dp(8)).apply { topMargin = dp(6) })
        etaRow.addView(mid, llp(0, WRAP, 1f))
        val x = FrameLayout(this).apply { background = ripple(Ya.CARD, 16); contentDescription = "Завершить маршрут"; setOnClickListener { askFinish() } }
        x.addView(ImageView(this).apply { setImageResource(R.drawable.ya_close); imageTintList = ColorStateList.valueOf(Ya.ICON) }, lp(dp(26), dp(26), Gravity.CENTER))
        etaRow.addView(x, llp(dp(52), dp(52)))
        c.addView(etaRow, llp(MATCH, WRAP))

        val tiles = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun tile(res: Int, label: String, on: () -> Unit): Pair<ImageView, TextView> {
            val t = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; background = ripple(Ya.CARD, 16)
                setPadding(dp(4), dp(12), dp(4), dp(10)); setOnClickListener { on() }
            }
            val ic = icon(res, 26, Ya.ICON); t.addView(ic, llp(dp(26), dp(26)))
            val tx = text(label, 13, Ya.TEXT).apply { gravity = Gravity.CENTER; shrinkToFit(10f) }
            t.addView(tx, llp(MATCH, WRAP).apply { topMargin = dp(6) })
            tiles.addView(t, llp(0, WRAP, 1f).apply { leftMargin = dp(4); rightMargin = dp(4) })
            return ic to tx
        }
        tile(R.drawable.ya_route, "Обзор") { guidance?.route?.let { etaSheet.setState(DragSheet.State.COLLAPSED); root.afterLayout { fitRoute(it) } } }
        val snd = tile(voiceIcon(), "") { cycleVoice() }
        etaSoundIcon = snd.first; etaSoundLabel = snd.second
        c.addView(tiles, llp(MATCH, WRAP).apply { topMargin = dp(16) })
        c.addView(textButton("Завершить маршрут", 0xFFFFEBEE.toInt(), Ya.RED, 16, 17) { askFinish() }.single(), llp(MATCH, WRAP).apply { topMargin = dp(12) })
        etaSheet.addView(c, lp(MATCH, WRAP))
        etaSheet.peek = { if (etaRow.height > 0) etaRow.bottomIn(etaSheet) + dp(12) + insB else 0 }
        root.addView(etaSheet, lp(MATCH, WRAP, Gravity.BOTTOM))
        refreshVoiceBtn()
    }

    // ================================================================== search / directions screen
    private var editFrom = false

    private fun searchBiotech(query: String): List<SearchItem> {
        val base = Core.search.query(query)
        val seen = HashSet<String>(base.map { it.title.lowercase() })
        val extra = ArrayList<SearchItem>()
        val q = query.trim()
        if (q.isNotEmpty()) {
            val b = Core.b
            val fi = b.fi(FLOOR_2).takeIf { it >= 0 } ?: 0
            for (z in MapVenueData.allZones) {
                val ov = poiOverridesByCanonicalId[z.id]
                if (ov?.hidden == true) continue
                if (ov != null) {
                    val matchesOv = ov.name.contains(q, ignoreCase = true) ||
                        ov.shortName.contains(q, ignoreCase = true) ||
                        ov.description.contains(q, ignoreCase = true) ||
                        ov.hallNum?.toString() == q ||
                        z.aliases.any { it.contains(q, ignoreCase = true) } ||
                        z.number?.toString() == q
                    if (!matchesOv) continue
                    val title = overrideDisplayTitle(ov)
                    if (title.lowercase() in seen) continue
                    seen.add(title.lowercase())
                    val sub = overrideSubtitle(ov)
                    val ax = ov.x + serverCenterX
                    val ay = ov.y + serverCenterY
                    extra.add(
                        SearchItem(title, sub, normSearchText(title), 1, ov.floor, ax, ay, searchCategoryForOverride(ov), false) {
                            placeFromOverride(b, fi, ov) ?: Place("room", title, sub, ov.floor, ax, ay, emptyList())
                        },
                    )
                    continue
                }
                val matches = z.name.contains(q, ignoreCase = true) ||
                    z.aliases.any { it.contains(q, ignoreCase = true) } ||
                    z.number?.toString() == q
                if (!matches) continue
                val meta = MapVenueData.poiMetaById(z.id) ?: continue
                val title = if (z.category == "stand" && z.number != null) "Стенд ${z.number} · ${meta.shortName}" else meta.shortName
                val dupInBase = base.any { bItem ->
                    bItem.floor == FLOOR_2 &&
                        hypot(bItem.x - meta.absX, bItem.y - meta.absY) < 1.5 &&
                        (bItem.title.contains(z.name, ignoreCase = true) || bItem.title.contains(meta.shortName, ignoreCase = true))
                }
                if (title.lowercase() in seen || dupInBase) continue
                seen.add(title.lowercase())
                val sub = Building.floorName(FLOOR_2) + if (meta.subtitle.isNotBlank()) " · ${meta.subtitle}" else ""
                extra.add(
                    SearchItem(title, sub, title.lowercase(), 1, FLOOR_2, meta.absX, meta.absY, z.category, false) {
                        placeFromMeta(b, fi, z.id) ?: Place("room", title, sub, FLOOR_2, meta.absX, meta.absY, emptyList())
                    },
                )
            }
            for (ov in serverPoiOverrides) {
                if (ov.hidden) continue
                if (MapVenueData.zoneById(MapVenueData.canonicalId(ov.poiId)) != null) continue
                val matches = ov.name.contains(q, ignoreCase = true) ||
                    ov.shortName.contains(q, ignoreCase = true) ||
                    ov.description.contains(q, ignoreCase = true) ||
                    ov.poiId.contains(q, ignoreCase = true) ||
                    ov.hallNum?.toString() == q
                if (!matches) continue
                val title = overrideDisplayTitle(ov)
                if (title.lowercase() in seen) continue
                seen.add(title.lowercase())
                val sub = overrideSubtitle(ov)
                val ax = ov.x + serverCenterX
                val ay = ov.y + serverCenterY
                extra.add(
                    SearchItem(title, sub, normSearchText(title), 1, ov.floor, ax, ay, searchCategoryForOverride(ov), false) {
                        placeFromOverride(b, fi, ov) ?: Place("room", title, sub, ov.floor, ax, ay, emptyList())
                    },
                )
            }
        }
        return (base + extra).take(40)
    }

    private fun openSearch(fromField: Boolean) {
        if (!Core.ready) { whenReady { openSearch(fromField) }; return }
        closeSheet()
        editFrom = fromField
        val scr = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.WHITE); isClickable = true }

        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(8)) }
        val back = FrameLayout(this).apply { background = ripple(Ya.CARD, 22); contentDescription = "Назад"; setOnClickListener { closeOverlay() } }
        back.addView(ImageView(this).apply { setImageResource(R.drawable.ya_back); imageTintList = ColorStateList.valueOf(Ya.ICON) }, lp(dp(22), dp(22), Gravity.CENTER))
        head.addView(back, llp(dp(44), dp(44)))
        head.addView(text("Маршрут", 24, Ya.TEXT, true).apply { gravity = Gravity.CENTER; maxLines = 1 }, llp(0, WRAP, 1f))
        head.addView(View(this), llp(dp(44), dp(44)))
        scr.addView(head)

        fun fieldRow(dot: Int, label: String, active: Boolean, onClick: () -> Unit): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), dp(12), dp(18), dp(12)); setOnClickListener { onClick() }
            addView(ImageView(context).apply { setImageResource(dot) }, llp(dp(26), dp(26)))
            addView(
                text(label, 18, if (active) Ya.TEXT else Ya.TEXT2, active).apply {
                    setPadding(dp(16), 0, 0, 0); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                },
                llp(0, WRAP, 1f),
            )
        }
        val fromLabel = from?.title ?: if (lastFix != null) "Моё местоположение" else "Откуда (по умолчанию Вход № 1)"
        scr.addView(fieldRow(R.drawable.ya_dot_from, fromLabel, editFrom) { openSearch(true) })
        scr.addView(View(this).apply { setBackgroundColor(0xFFE6E6E6.toInt()) }, llp(MATCH, dp(1)).apply { leftMargin = dp(60); rightMargin = dp(16) })
        scr.addView(fieldRow(R.drawable.ya_dot_to, to?.title ?: "Куда", !editFrom) { openSearch(false) })

        val q = EditText(this).apply {
            hint = if (editFrom) "Откуда: зал, стенд 9–31, вход…" else "Куда: зал, стенд 9–31, сервис…"
            textSize = 18f; setSingleLine(); background = round(0xFFF0F0F0.toInt(), 14); setPadding(dp(16), dp(12), dp(16), dp(12))
            imeOptions = EditorInfo.IME_ACTION_SEARCH
        }
        scr.addView(q, llp(MATCH, WRAP).apply { leftMargin = dp(16); rightMargin = dp(16); topMargin = dp(10) })

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val sv = ScrollView(this).apply { addView(body) }
        scr.addView(sv, llp(MATCH, 0, 1f).apply { topMargin = dp(8) })

        fun pick(it: SearchItem) {
            val p = it.mk()
            hideKeyboard(q)
            closeOverlay()
            if (intent.getBooleanExtra("select_meeting_place", false)) { returnMeetingPlace(p); return }
            if (editFrom) setFrom(p) else setTo(p)
        }

        fun showResults(items: List<SearchItem>, empty: String) {
            body.removeAllViews()
            if (items.isEmpty()) {
                body.addView(text(empty, 15, Ya.TEXT2).apply { setPadding(dp(22), dp(16), dp(16), dp(16)) })
                return
            }
            val f = lastFix
            for (it in items) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(22), dp(12), dp(18), dp(12)); background = ripple(Color.WHITE, 0)
                    setOnClickListener { _ -> pick(it) }
                }
                val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                col.addView(text(it.title, 17, Ya.TEXT).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
                col.addView(text(it.sub, 13, Ya.TEXT2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(3), 0, 0) })
                row.addView(col, llp(0, WRAP, 1f))
                if (f != null) row.addView(text(fmtDist(Core.search.dist(it, f.floor, f.x, f.y)), 14, Ya.TEXT2).apply { setPadding(dp(10), 0, 0, 0); maxLines = 1 })
                body.addView(row)
            }
        }

        fun showHome() {
            body.removeAllViews()
            val icons = mapOf(
                "wc" to R.drawable.ya_cat_wc,
                "lift" to R.drawable.ya_elevator_small,
                "stair" to R.drawable.ya_stairs_glyph,
                "escalator" to R.drawable.ya_escalator_small,
                "entrance" to R.drawable.ya_cat_door,
                "food" to R.drawable.ya_cat_food,
                "hall" to R.drawable.ya_cat_hall,
                "meet" to R.drawable.ya_cat_meet,
                "home" to R.drawable.ya_cat_home,
            )
            val cats = Categories.CHIPS.filter { (id, _) -> Core.search.category(id, limit = 1).isNotEmpty() }
                .map { (id, t) -> Triple(t, icons.getValue(id), id) }
            val perRow = if (root.width >= dp(640)) 8 else 4
            var row: LinearLayout? = null
            for ((i, c) in cats.withIndex()) {
                if (i % perRow == 0) {
                    row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(8), dp(10), dp(8), 0) }
                    body.addView(row)
                }
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
                    setOnClickListener { showResults(Core.search.category(c.third), "Ничего не найдено") }
                }
                val circ = FrameLayout(this).apply { background = ripple(0xFFF2F2F2.toInt(), 32) }
                circ.addView(ImageView(this).apply { setImageResource(c.second); imageTintList = ColorStateList.valueOf(Ya.ICON) }, lp(dp(30), dp(30), Gravity.CENTER))
                cell.addView(circ, llp(dp(64), dp(64)))
                cell.addView(text(c.first, 13, Ya.TEXT).apply { gravity = Gravity.CENTER; setPadding(dp(2), dp(6), dp(2), dp(6)); shrinkToFit(9f) }, llp(MATCH, WRAP))
                row!!.addView(cell, llp(0, WRAP, 1f))
            }

            if (routeSuggestions.isNotEmpty() && !editFrom) {
                body.addView(text("Вы записаны", 15, Ya.BLUE, true).apply { setPadding(dp(22), dp(18), dp(16), dp(4)) })
                for (s in routeSuggestions.take(5)) {
                    body.addView(
                        LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(10), dp(18), dp(10)); background = ripple(Color.WHITE, 0)
                            setOnClickListener { hideKeyboard(q); closeOverlay(); routeToPoi(s.poiId) }
                            addView(text(s.title, 16, Ya.TEXT, true).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                            val meta = listOf(s.time, s.venue).filter { it.isNotBlank() }.joinToString(" · ")
                            if (meta.isNotBlank()) addView(text(meta, 13, Ya.TEXT2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(2), 0, 0) })
                        },
                    )
                }
            }

            val hist = history()
            if (hist.isNotEmpty()) {
                body.addView(text("История", 15, Ya.TEXT2).apply { setPadding(dp(22), dp(18), dp(16), dp(4)) })
                val items = hist.mapNotNull { h -> searchBiotech(h).firstOrNull { it.title == h } ?: searchBiotech(h).firstOrNull() }
                for (it in items) {
                    body.addView(
                        LinearLayout(this).apply {
                            orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(10), dp(18), dp(10)); background = ripple(Color.WHITE, 0)
                            setOnClickListener { _ -> pick(it) }
                            addView(text(it.title, 17, Ya.TEXT).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
                            addView(text(it.sub, 13, Ya.TEXT2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                        },
                    )
                }
            }
        }

        showHome()
        q.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) {
                val t = s.toString()
                if (t.isBlank()) showHome() else showResults(searchBiotech(t), "Ничего не найдено")
            }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        q.setOnEditorActionListener { _, a, ev ->
            if (a == EditorInfo.IME_ACTION_SEARCH || ev?.keyCode == KeyEvent.KEYCODE_ENTER) { hideKeyboard(q); true } else false
        }
        openOverlay(scr)
        q.requestFocus()
        q.postDelayed({ getSystemService(InputMethodManager::class.java)?.showSoftInput(q, 0) }, 200)
    }

    private fun hideKeyboard(v: View) { getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0) }

    private fun histKey() = "history_biotech_f2"
    private fun history(): List<String> = prefs.getString(histKey(), "")!!.split('\n').filter { it.isNotBlank() }
    private fun saveHistory(p: Place?) {
        if (p == null || p.kind == "point" || p.isMe) return
        val l = (listOf(p.title) + history().filter { it != p.title }).take(10)
        prefs.edit().putString(histKey(), l.joinToString("\n")).apply()
    }

    // ================================================================== settings (clean, zero debug/demo clutter)
    private fun openSettings() {
        if (!Core.ready) { whenReady { openSettings() }; return }
        val v = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }
        v.addView(text("Настройки", 22, Ya.TEXT, true))
        v.addView(text("Голосовые подсказки", 17, Ya.TEXT, true).apply { setPadding(0, dp(18), 0, 0) })
        v.addView(
            segmented(
                listOf("Выкл", "Важные", "Все"),
                when (vplan.mode) { VoiceMode.OFF -> 0; VoiceMode.IMPORTANT -> 1; VoiceMode.ALL -> 2 },
            ) { i -> setVoiceMode(listOf(VoiceMode.OFF, VoiceMode.IMPORTANT, VoiceMode.ALL)[i]) },
        )
        v.addView(
            switchRow("Без лестниц и эскалаторов (маломобильным)", accessible) {
                accessible = it; prefs.edit().putBoolean("accessible", it).apply(); refreshAcc(); if (mode == Mode.PLAN && to != null) plan()
            },
        )
        openSheet(ScrollView(this).apply { addView(v); isVerticalScrollBarEnabled = false })
    }

    private fun segmented(items: List<String>, sel: Int, on: (Int) -> Unit): LinearLayout {
        val box = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; background = round(0xFFF2F2F2.toInt(), 16); setPadding(dp(4), dp(4), dp(4), dp(4)) }
        for ((i, s) in items.withIndex()) {
            val t = text(s, 15, Ya.TEXT, i == sel).apply {
                gravity = Gravity.CENTER; setPadding(dp(4), dp(12), dp(4), dp(12)); shrinkToFit(10f)
                if (i == sel) { background = round(Color.WHITE, 13); elevation = dp(2).toFloat() }
                setOnClickListener {
                    for (k in 0 until box.childCount) {
                        val c = box.getChildAt(k) as TextView
                        c.background = if (k == i) round(Color.WHITE, 13) else null
                        c.elevation = if (k == i) dp(2).toFloat() else 0f
                    }
                    on(i)
                }
            }
            box.addView(t, llp(0, WRAP, 1f))
        }
        box.layoutParams = llp(MATCH, WRAP).apply { topMargin = dp(10) }
        return box
    }

    private fun switchRow(label: String, on: Boolean, cb: (Boolean) -> Unit): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(14), 0, dp(4))
        val sw = Switch(context).apply { isChecked = on; setOnCheckedChangeListener { _, c -> cb(c) } }
        addView(text(label, 16, Ya.TEXT).apply { setPadding(0, 0, dp(8), 0) }, llp(0, WRAP, 1f))
        addView(sw)
        setOnClickListener { sw.toggle() }
    }

    // ================================================================== sheets & overlays
    private fun openSheet(content: View, modal: Boolean = true, onDismiss: (() -> Unit)? = null) {
        closeSheet()
        val holder = FrameLayout(this).apply { elevation = dp(60).toFloat() }
        var dim: View? = null
        if (modal) {
            dim = View(this).apply { setBackgroundColor(0x55000000); alpha = 0f; setOnClickListener { closeSheet() } }
            holder.addView(dim, lp(MATCH, MATCH)); dim.animate().alpha(1f).setDuration(200).start()
        }
        val card = DragSheet(this).apply {
            background = topRound(Color.WHITE, 26); elevation = dp(12).toFloat(); dismissible = true; maxHeightFrac = 0.88f; topGap = insT + dp(8)
            setPadding(0, dp(10), 0, dp(16) + insB); maxWidthPx = sideWidth()
            scrollTarget = content as? ScrollView
        }
        card.addView(handle { }, lp(MATCH, dp(14), Gravity.TOP))
        card.addView(content, lp(MATCH, WRAP).apply { topMargin = dp(14) })
        holder.addView(card, lp(MATCH, WRAP, panelGravity()).apply { if (landscape()) leftMargin = insL })
        root.addView(holder, lp(MATCH, MATCH))
        val h = SheetH(holder, card, dim, modal, onDismiss)
        sheetH = h
        card.onDismiss = { if (sheetH === h) closeSheet() }
        card.show(DragSheet.State.EXPANDED)
    }

    private fun closeSheet() {
        val h = sheetH ?: return
        sheetH = null
        h.dim?.let { it.isClickable = false; it.animate().alpha(0f).setDuration(180).start() }
        h.card.hide { root.removeView(h.holder) }
        h.onDismiss?.invoke()
    }

    private fun openOverlay(v: View) {
        closeOverlay(false)
        v.elevation = dp(90).toFloat(); root.addView(v, lp(MATCH, MATCH)); overlay = v
        v.setPadding(insL, max(0, insT - dp(56)), insR, max(insB, imeB))
        v.alpha = 0f; v.translationY = dp(28f)
        v.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(Ease.decel).start()
    }

    private fun closeOverlay(animated: Boolean = true) {
        val v = overlay ?: return
        overlay = null; hideKeyboard(v)
        if (!animated) { v.animate().cancel(); root.removeView(v); return }
        v.animate().alpha(0f).translationY(dp(20f)).setDuration(160).setInterpolator(Ease.accel).withEndAction { root.removeView(v) }.start()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}

/** Bottom edge of this view in the coordinates of [ancestor]. */
fun View.bottomIn(ancestor: View): Int {
    var y = bottom; var p: View? = parent as? View
    while (p != null && p !== ancestor) { y += p.top; p = p.parent as? View }
    return y
}

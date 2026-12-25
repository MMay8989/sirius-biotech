package ru.siriusbiotech.app

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import com.gmcnav.navi.EventPresentation
import com.gmcnav.navi.MapData
import com.gmcnav.navi.core.AssetSource
import com.gmcnav.navi.core.Building
import com.gmcnav.navi.core.GridPt
import com.gmcnav.navi.core.Place
import com.gmcnav.navi.core.Planner
import com.gmcnav.navi.core.Route
import com.gmcnav.navi.core.Router
import com.gmcnav.navi.core.Search
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.siriusbiotech.app.data.MapVenueData

@Composable
actual fun rememberMapBaseBitmap(): ImageBitmap? =
    runCatching { ImageBitmap.imageResource(R.drawable.map_venue_2027) }.getOrNull()

internal class BiotechRoutingModel(
    val building: Building,
    val router: Router,
    val planner: Planner,
    val search: Search,
)

internal data class ComputedFloor2Route(
    val route: Route,
    val startPlace: Place,
    val goalPlace: Place,
    val distanceMeters: Int,
    val etaMinutes: Int,
)

/**
 * Process-scoped cache for the sanitized Floor-2 vector map geometry ([MapData]) and A* routing model
 * ([Building] + [Router] + [Planner] + [Search]) so switching tabs back to MapScreen is instantaneous.
 */
internal object BiotechNavigatorStore {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()

    @Volatile private var cachedMapData: MapData? = null
    @Volatile private var cachedModel: BiotechRoutingModel? = null
    @Volatile private var modelDeferred: CompletableDeferred<BiotechRoutingModel?>? = null

    fun mapData(ctx: Context): MapData? {
        cachedMapData?.let { return it }
        return synchronized(lock) {
            cachedMapData ?: runCatching { MapData(ctx.applicationContext) }.getOrNull()?.also {
                cachedMapData = it
            }
        }
    }

    fun routingModelDeferred(ctx: Context): CompletableDeferred<BiotechRoutingModel?> {
        modelDeferred?.let { return it }
        return synchronized(lock) {
            modelDeferred ?: CompletableDeferred<BiotechRoutingModel?>().also { deferred ->
                modelDeferred = deferred
                val appCtx = ctx.applicationContext
                scope.launch {
                    val built = runCatching {
                        val b = Building(AssetSource { path -> appCtx.assets.open(path) })
                        val router = Router(b).apply { userLevel = 0 }
                        val planner = Planner(b, router).apply { clearClosures() }
                        val search = Search(b)
                        EventPresentation.filter(search)
                        BiotechRoutingModel(b, router, planner, search)
                    }.getOrNull()
                    cachedModel = built
                    deferred.complete(built)
                }
            }
        }
    }

    fun currentModelOrNull(): BiotechRoutingModel? = cachedModel

    /** Builds a [Place] snapped to the walkable nav2.u16 grid for any of the 51 Biotech Floor-2 POIs. */
    private fun placeForPoi(model: BiotechRoutingModel, poiId: String): Place? {
        val zone = MapVenueData.zoneById(poiId) ?: return null
        val meta = MapVenueData.poiMetaById(zone.id) ?: return null
        val b = model.building
        val fi = b.fi(MapVenueData.FLOOR_NUMBER).takeIf { it >= 0 } ?: 0
        val targetRow = b.row(meta.absY)
        val targetCol = b.col(meta.absX)
        // Prefer exact room cell when roomId is a distinct hall/space; otherwise snap anywhere passable nearby
        var cell = if (meta.roomId != 0 && meta.roomId != 1108) {
            b.snap(fi, targetRow, targetCol, 35, meta.roomId)
        } else {
            -1
        }
        if (cell < 0) cell = b.snap(fi, targetRow, targetCol, 45)
        if (cell < 0) return null
        val snappedX = b.xOf(cell % b.cols)
        val snappedY = b.yOf(cell / b.cols)
        return Place(
            kind = "poi",
            title = zone.name,
            sub = meta.subtitle.ifBlank { "2 этаж · НТУ «Сириус»" },
            floor = b.floorOf(fi),
            x = snappedX,
            y = snappedY,
            goals = listOf(GridPt(fi, cell)),
            roomId = meta.roomId,
        )
    }

    /** Computes an exact A* shortest path on Floor 2 (`nav2.u16`) between two Biotech POIs. */
    fun computeRoute(model: BiotechRoutingModel, fromId: String, toId: String): ComputedFloor2Route? {
        val fromCanonical = MapVenueData.canonicalId(fromId)
        val toCanonical = MapVenueData.canonicalId(toId)
        if (fromCanonical == toCanonical) return null
        val start = placeForPoi(model, fromCanonical) ?: return null
        val goal = placeForPoi(model, toCanonical) ?: return null
        val routes = model.planner.plan(start, goal, accessible = false)
        val best = routes.firstOrNull() ?: return null
        val distM = kotlin.math.round(best.walk).toInt().coerceAtLeast(1)
        val etaMin = kotlin.math.ceil(best.time / 60.0).toInt().coerceAtLeast(1)
        return ComputedFloor2Route(
            route = best,
            startPlace = start,
            goalPlace = goal,
            distanceMeters = distM,
            etaMinutes = etaMin,
        )
    }
}

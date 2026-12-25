package com.gmcnav.navi.core

import kotlin.math.abs
import kotlin.math.max

/**
 * Moving between floors by real elevation (meta.json floors[].elev).
 * Stairs: ~0.17 m risers, 0.29 m treads (~30 deg); vertical speed up ~0.3 m/s, down ~0.45 m/s.
 * Escalator: 0.5 m/s along 30 deg slope (0.25 m/s vertical) + boarding.
 * Lift: average wait 25 s, doors 8 s, ride at 1 m/s + 3 s accel/stop.
 */
object Vertical {
    const val RISER = 0.17
    const val LANDING = 2.0
    const val STAIR_UP = 0.30
    const val STAIR_DOWN = 0.45
    const val ESC_V = 0.25
    const val LIFT_WAIT = 25.0
    const val LIFT_DOORS = 8.0
    const val LIFT_V = 1.0
    const val LIFT_ACC = 3.0
    const val TRANSFER = 8.0

    private fun flights(h: Double) = max(1.0, Math.round(h / 3.0).toDouble())

    /** Time (s) from a floor at elevation ea to one at ez. */
    fun cost(kind: String, ea: Double, ez: Double): Double {
        val h = abs(ez - ea)
        return when (kind) {
            "lift" -> LIFT_WAIT + LIFT_DOORS + h / LIFT_V + LIFT_ACC
            "escalator" -> h / ESC_V + 3.0 + TRANSFER
            else -> h / (if (ez > ea) STAIR_UP else STAIR_DOWN) + LANDING * flights(h) / Router.WALK + TRANSFER
        }
    }

    /** Length walked (m): stairs and escalators along the slope plus landings; a lift ride is not walked. */
    fun length(kind: String, ea: Double, ez: Double): Double {
        val h = abs(ez - ea)
        return when (kind) {
            "lift" -> 0.0
            "escalator" -> 2.0 * h
            else -> 2.0 * h + LANDING * flights(h)
        }
    }

    /** Steps on a stair between floors this far apart. */
    fun steps(h: Double): Double = abs(h) / RISER
}

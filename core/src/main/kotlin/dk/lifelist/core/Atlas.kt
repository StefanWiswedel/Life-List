package dk.lifelist.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.atan
import kotlin.math.sqrt
import kotlin.math.tan

data class Spot(val latitude: Double, val longitude: Double)

/** What a map is looking at. Zoom as web maps count it: the world is 512 dp wide at 0. */
data class Camera(val latitude: Double, val longitude: Double, val zoom: Double) {
    val spot: Spot get() = Spot(latitude, longitude)
}

/** The sums a map needs, kept away from the thing that draws it so they can be tested. */
object Atlas {

    val DENMARK = Camera(56.05, 11.2, 5.7)

    /** Close enough to know a park by, for a place that is only roughly known. */
    const val NEAR = 13.0

    private const val TILE = 512.0
    private const val EARTH_M = 6_371_000.0

    /** Across the world map, 0 to 1. */
    fun x(longitude: Double): Double = (longitude + 180) / 360

    fun y(latitude: Double): Double {
        val r = latitude.coerceIn(-85.0, 85.0) * PI / 180
        return (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2
    }

    private fun latitudeAt(y: Double): Double = atan(sinh(PI * (1 - 2 * y))) * 180 / PI

    fun metres(a: Spot, b: Spot): Double {
        val p = PI / 180
        val h = sin((b.latitude - a.latitude) * p / 2).pow(2) +
            cos(a.latitude * p) * cos(b.latitude * p) * sin((b.longitude - a.longitude) * p / 2).pow(2)
        return 2 * EARTH_M * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** All of them in view, with room round the edge, and never closer than [NEAR]. */
    fun fit(spots: List<Spot>, widthDp: Double, heightDp: Double, margin: Double = 48.0): Camera {
        if (spots.isEmpty()) return DENMARK
        val left = spots.minOf { x(it.longitude) }
        val right = spots.maxOf { x(it.longitude) }
        val top = spots.minOf { y(it.latitude) }
        val bottom = spots.maxOf { y(it.latitude) }
        fun zoom(room: Double, span: Double) =
            if (span < 1e-9) NEAR else ln(maxOf(room - 2 * margin, 60.0) / (TILE * span)) / ln(2.0)
        return Camera(
            latitudeAt((top + bottom) / 2), (left + right) / 2 * 360 - 180,
            minOf(zoom(widthDp, right - left), zoom(heightDp, bottom - top)).coerceIn(0.0, NEAR),
        )
    }

    /**
     * Whether pressing a bunch of pins should list them rather than go closer.
     *
     * Sightings the phone placed are only good to a kilometre or two, and many share a spot to
     * the metre. Zooming in on those never pulls them apart.
     */
    fun together(spots: List<Spot>, now: Double): Boolean {
        val first = spots.firstOrNull() ?: return true
        return now >= 14.5 || spots.all { metres(first, it) < 60 }
    }

    fun moved(a: Camera, b: Camera): Boolean =
        abs(a.latitude - b.latitude) > 1e-5 || abs(a.longitude - b.longitude) > 1e-5
}

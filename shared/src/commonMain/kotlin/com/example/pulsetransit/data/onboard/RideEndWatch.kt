package com.example.pulsetransit.data.onboard

import com.example.pulsetransit.data.distanceMeters
import com.example.pulsetransit.data.pace.PaceFix
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Notices that the user has left the vehicle, from fixes (the ride also ends once the trip has
 * passed its last stop; see [Ride.hasEnded]). Without fixes, as underground, it never fires: the
 * ride then follows the timetable.
 *
 * - Off the line: every good fix for [OFF_LINE_MILLIS] is over [OFF_LINE_METERS] from the trip's
 *   way (straight lines between its stops, from where the ride is shown).
 * - Off at a stop: walking (a bout under way, see [RideDetector.isWalking]) within [NEAR_STOP_METERS]
 *   of one of its stops.
 */
class RideEndWatch {
    companion object {
        const val OFF_LINE_METERS = 400.0
        const val OFF_LINE_MILLIS = 120_000L
        const val NEAR_STOP_METERS = 150.0
        const val MAX_ACCURACY_METERS = 50.0
    }

    private var offSince: Long? = null

    fun reset() {
        offSince = null
    }

    /**
     * Whether the last good fix put the user off the line [OFF_LINE_MILLIS] before [nowMillis]. Asked
     * on the clock too: standing still after getting off, the platform sends no further fixes.
     */
    fun hasLeftBy(nowMillis: Long): Boolean = offSince?.let { nowMillis - it >= OFF_LINE_MILLIS } ?: false

    /** Takes the next fix on [ride]; true once the user has left it. */
    fun onFix(
        ride: Ride,
        fix: PaceFix,
        walking: Boolean,
    ): Boolean {
        val accuracy = fix.accuracyMeters
        val stops = ride.stops.drop(ride.fromIndex).mapNotNull { stop -> stop.latitude?.let { lat -> stop.longitude?.let { lat to it } } }
        if (accuracy == null || accuracy !in 0.0..MAX_ACCURACY_METERS || stops.isEmpty()) return false
        val nearStop = walking && stops.any { (lat, lon) -> distanceMeters(lat, lon, fix.latitude, fix.longitude) <= NEAR_STOP_METERS }
        val off = distanceToWay(stops, fix.latitude, fix.longitude) > OFF_LINE_METERS
        offSince = if (off) offSince ?: fix.atMillis else null
        return nearStop || hasLeftBy(fix.atMillis)
    }
}

private const val EARTH_RADIUS_METERS = 6_371_000.0
private const val DEGREES_TO_RADIANS = PI / 180

/** Metres from a point to the nearest of the straight lines joining [points] in order. */
internal fun distanceToWay(
    points: List<Pair<Double, Double>>,
    lat: Double,
    lon: Double,
): Double {
    if (points.size == 1) return distanceMeters(points[0].first, points[0].second, lat, lon)
    // Flat enough over a few kilometres: metres east and north of the point.
    val metersPerDegreeLat = EARTH_RADIUS_METERS * DEGREES_TO_RADIANS
    val metersPerDegreeLon = metersPerDegreeLat * cos(lat * DEGREES_TO_RADIANS)

    fun xy(p: Pair<Double, Double>) = ((p.second - lon) * metersPerDegreeLon) to ((p.first - lat) * metersPerDegreeLat)
    return points.zipWithNext().minOf { (a, b) ->
        val (ax, ay) = xy(a)
        val (bx, by) = xy(b)
        val dx = bx - ax
        val dy = by - ay
        val lengthSquared = dx * dx + dy * dy
        val t = if (lengthSquared == 0.0) 0.0 else (-(ax * dx + ay * dy) / lengthSquared).coerceIn(0.0, 1.0)
        val px = ax + t * dx
        val py = ay + t * dy
        sqrt(px * px + py * py)
    }
}

package com.example.pulsetransit.data.onboard

import com.example.pulsetransit.data.JourneyStop
import com.example.pulsetransit.data.distanceMeters
import com.example.pulsetransit.data.pace.PaceFix
import com.example.pulsetransit.data.parseIsoToMillis

/**
 * Ranks the trips that may be carrying the user. Each trip's position at a fix's time is
 * interpolated between its stops by their live times (in a straight line, so curves cost a little);
 * a trip that stays within [MAX_MEAN_DISTANCE_METERS] of the last fixes on average fits, and one
 * that just left the stop the user was at fits better by [LEFT_STOP_BONUS_METERS]. Trips that left
 * that stop fit even without fixes, as underground where the metro gives none.
 */
object RideMatcher {
    const val UNMATCHED = Double.MAX_VALUE
    const val MAX_MEAN_DISTANCE_METERS = 400.0
    const val LEFT_STOP_BONUS_METERS = 250.0

    /** The score of a trip known only to have left the user's stop. */
    const val LEFT_STOP_ONLY_SCORE = 300.0

    /** The best fits by this much less than the next: asked as "Are you on …?". */
    const val CLEAR_FIT_MARGIN_METERS = 300.0
    const val MAX_CANDIDATES = 4

    fun rank(
        candidates: List<RideCandidate>,
        fixes: List<PaceFix>,
        leftStopPlaceId: String?,
    ): List<RideCandidate> =
        candidates
            .mapNotNull { candidate ->
                val left = leftStopPlaceId != null && candidate.stopPlaceId == leftStopPlaceId
                val distances = fixes.mapNotNull { fix -> distanceAt(candidate.stops, fix) }
                val score =
                    when {
                        distances.isEmpty() -> if (left) LEFT_STOP_ONLY_SCORE else return@mapNotNull null
                        else -> {
                            val mean = distances.average()
                            if (mean > MAX_MEAN_DISTANCE_METERS) return@mapNotNull null
                            if (left) mean - LEFT_STOP_BONUS_METERS else mean
                        }
                    }
                candidate.copy(score = score)
            }.sortedBy { it.score }
            .distinctBy { it.departure.serviceJourneyId }
            .take(MAX_CANDIDATES)

    /** Whether [ranked]'s first fits clearly better than the rest, so it is asked about alone. */
    fun isClearFit(ranked: List<RideCandidate>): Boolean = ranked.size == 1 || (ranked.size > 1 && ranked[1].score - ranked[0].score >= CLEAR_FIT_MARGIN_METERS)

    /** How far [fix] is from where the trip along [stops] was at the fix's time; null outside its run. */
    internal fun distanceAt(
        stops: List<JourneyStop>,
        fix: PaceFix,
    ): Double? {
        val (lat, lon) = positionAt(stops, fix.atMillis) ?: return null
        return distanceMeters(lat, lon, fix.latitude, fix.longitude)
    }

    /** Where the trip along [stops] was at [atMillis], between its stops by time; null outside its run. */
    internal fun positionAt(
        stops: List<JourneyStop>,
        atMillis: Long,
    ): Pair<Double, Double>? {
        val timed = stops.mapNotNull { it.timed() }
        val atStop = timed.firstOrNull { atMillis in it.arrives..it.leaves }
        if (atStop != null) return atStop.lat to atStop.lon
        val (from, to) = timed.zipWithNext().firstOrNull { (a, b) -> atMillis > a.leaves && atMillis < b.arrives } ?: return null
        val share = (atMillis - from.leaves).toDouble() / (to.arrives - from.leaves)
        return (from.lat + (to.lat - from.lat) * share) to (from.lon + (to.lon - from.lon) * share)
    }

    /** A stop with where it is and when the trip is there; stops missing either are skipped. */
    private class TimedStop(
        val lat: Double,
        val lon: Double,
        val arrives: Long,
        val leaves: Long,
    )

    private fun JourneyStop.timed(): TimedStop? {
        val arrives = parseIsoToMillis(expectedTime) ?: return null
        return TimedStop(latitude ?: return null, longitude ?: return null, arrives, leavesAtMillis() ?: arrives)
    }
}

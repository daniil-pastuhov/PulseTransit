package com.example.pulsetransit.data.onboard

import com.example.pulsetransit.data.Departure
import com.example.pulsetransit.data.JourneyStop
import com.example.pulsetransit.data.StopPlace
import com.example.pulsetransit.data.TripInfo
import com.example.pulsetransit.data.TripLeg
import com.example.pulsetransit.data.isArrivedFrom
import com.example.pulsetransit.data.isTransit
import com.example.pulsetransit.data.parseIsoToMillis
import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * The trip the user said they are on (on-spot mode only): the board plans routes from it and shows
 * its stops in place of the nearest stop. See docs/design/on-board.md.
 */
@Serializable
data class Ride(
    val serviceJourneyId: String,
    /** The operating day of [serviceJourneyId], yyyy-MM-dd. */
    val serviceDate: String,
    val line: String,
    val transportMode: String? = null,
    /** What the vehicle shows on its front. */
    val destination: String,
    /** Every stop of the trip, in order, with live times; refreshed while riding. */
    val stops: List<JourneyStop>,
    /** The first stop shown: where the user got on, or the last one passed when that is unknown. */
    val fromIndex: Int = 0,
) {
    /**
     * The stop the vehicle has not yet left at [nowMillis], counted from [fromIndex]: the next
     * stop, or the one it stands at. Cancelled stops are skipped, since nobody gets off there. Null
     * once it has left the last one, or when no stop has a time.
     */
    fun nextStopIndex(nowMillis: Long): Int? =
        stops.indices
            .drop(fromIndex.coerceIn(0, stops.size))
            .firstOrNull { index ->
                val stop = stops[index]
                !stop.isCancelled && (stop.leavesAtMillis() ?: return@firstOrNull false) > nowMillis
            }

    /** Whether the trip has gone past its last stop at [nowMillis]. */
    fun hasEnded(nowMillis: Long): Boolean = stops.isNotEmpty() && nextStopIndex(nowMillis) == null

    /**
     * When to plan routes from the next stop at [nowMillis]: a minute before the vehicle reaches it,
     * so a route staying on board can still board it there. Null when the ride has ended.
     */
    fun planningMillis(nowMillis: Long): Long? {
        val next = nextStopIndex(nowMillis) ?: return null
        val arrives = parseIsoToMillis(stops[next].expectedTime) ?: return null
        return arrives - PLAN_AHEAD_MILLIS
    }

    /**
     * The rest of the ride as a route to [destination] when the next stop is it: Entur finds no
     * route from a stop to itself, and all that is left is to get off. Null otherwise.
     */
    @Suppress("ReturnCount") // each return is one way there is no such route
    fun tripToNextStop(
        destination: StopPlace,
        nowMillis: Long,
    ): TripInfo? {
        val index = nextStopIndex(nowMillis) ?: return null
        val next = stops[index]
        val lat = next.latitude
        val lon = next.longitude
        val isThere =
            next.stopPlaceId == destination.id ||
                (next.name == destination.name && lat != null && lon != null && destination.isArrivedFrom(lat, lon))
        if (!isThere) return null
        val from = stops.take(index).lastOrNull { !it.isCancelled } ?: next
        val leaves = if (from === next) next.expectedTime else from.leavesTime
        val minutes = ((parseIsoToMillis(next.expectedTime) ?: return null) - (parseIsoToMillis(leaves) ?: return null)) / MILLIS_PER_MINUTE
        val leg =
            TripLeg(
                mode = transportMode,
                lineName = line,
                fromName = from.name,
                toName = next.name,
                durationMinutes = minutes.toInt(),
                expectedStartTime = leaves,
                expectedEndTime = next.expectedTime,
                destination = this.destination,
                serviceJourneyId = serviceJourneyId,
                serviceDate = serviceDate,
                fromQuayId = from.quayId,
                toQuayId = next.quayId,
                fromLatitude = from.latitude,
                fromLongitude = from.longitude,
                toLatitude = lat,
                toLongitude = lon,
            )
        return TripInfo(
            destinationName = destination.name,
            expectedStartTime = leaves,
            expectedEndTime = next.expectedTime,
            lineName = line,
            durationMinutes = minutes.toInt(),
            originName = from.name,
            legs = listOf(leg),
        )
    }

    /** This ride with its stops replaced by a fresher list, keeping where it is shown from. */
    fun withStops(fresh: List<JourneyStop>): Ride {
        if (fresh.isEmpty()) return this
        val from = stops.getOrNull(fromIndex)
        val index = from?.let { stop -> fresh.indexOfFirst { it.quayId == stop.quayId && it.name == stop.name } } ?: -1
        return copy(stops = fresh, fromIndex = if (index >= 0) index else fromIndex.coerceAtMost(fresh.lastIndex))
    }

    /**
     * Which destinations' routes get off at each of this ride's stops from [nextIndex] on: stop
     * index to destination names, in the order of [routes] (each a destination's name and its best
     * route from on board, if any).
     */
    fun getOffStops(
        nextIndex: Int?,
        routes: List<Pair<String, OnBoardRoute?>>,
    ): Map<Int, List<String>> {
        val from = nextIndex ?: return emptyMap()
        return routes
            .mapNotNull { (name, route) ->
                val index = route?.let { (from until stops.size).firstOrNull { stops[it].name == route.getOffName } }
                index?.let { it to name }
            }.groupBy({ it.first }, { it.second })
    }

    companion object {
        const val PLAN_AHEAD_MILLIS = 60_000L
        private const val MILLIS_PER_MINUTE = 60_000L

        /** How far either side of now a departure can be for "I'm on this one". */
        const val BOARD_BY_HAND_WINDOW_MILLIS = 5 * 60_000L

        /**
         * Whether the user can say they are on [departure] at [nowMillis] ("I'm on this one"): it
         * runs, can be followed, and leaves around now, since nobody is on a bus that left an hour
         * ago or leaves in one.
         */
        fun canBoardByHand(
            departure: Departure,
            nowMillis: Long,
        ): Boolean {
            val leavesAt = parseIsoToMillis(departure.expectedTime) ?: return false
            return !departure.isCancelled &&
                departure.serviceJourneyId != null &&
                departure.serviceDate != null &&
                abs(leavesAt - nowMillis) <= BOARD_BY_HAND_WINDOW_MILLIS
        }

        /**
         * A ride on [departure]'s trip. [boardedStopPlaceId] is where the user got on when known; else
         * the ride is shown from the last stop the trip left before [nowMillis].
         */
        fun of(
            departure: Departure,
            stops: List<JourneyStop>,
            nowMillis: Long,
            boardedStopPlaceId: String? = null,
        ): Ride? {
            val id = departure.serviceJourneyId ?: return null
            val date = departure.serviceDate ?: return null
            if (stops.isEmpty()) return null
            val boarded =
                boardedStopPlaceId
                    ?.let { stopId -> stops.indexOfFirst { it.stopPlaceId == stopId || it.quayId == departure.quayId } }
                    ?.takeIf { it >= 0 }
            val lastLeft = stops.indexOfLast { (it.leavesAtMillis() ?: Long.MAX_VALUE) <= nowMillis }
            return Ride(
                serviceJourneyId = id,
                serviceDate = date,
                line = departure.line,
                transportMode = departure.transportMode,
                destination = departure.destination,
                stops = stops,
                fromIndex = boarded ?: lastLeft.coerceAtLeast(0),
            )
        }
    }
}

/** When the trip leaves [this] stop (reaches it, at the last), epoch millis. */
internal fun JourneyStop.leavesAtMillis(): Long? = parseIsoToMillis(leavesTime)

/** A trip that called at a stop near the user, or at the stop they were at, recently. */
data class PassingCall(
    val departure: Departure,
    val stopPlaceId: String?,
    val stopName: String,
    /** Metres from where it was asked for; null when asked for one stop. */
    val distanceMeters: Double? = null,
)

/** A line the user may be on, offered by "Which line are you on?". */
data class RideCandidate(
    val departure: Departure,
    /** The stop the trip left recently, which the row names: "Left Jernbanetorget 19:41". */
    val stopName: String,
    val stopPlaceId: String? = null,
    /** Its stops when they were fetched to match it; fetched on confirming otherwise. */
    val stops: List<JourneyStop> = emptyList(),
    /** How well it fits, lower is better; [RideMatcher.UNMATCHED] for one the user picks by hand. */
    val score: Double = RideMatcher.UNMATCHED,
)

/** What "Which line are you on?" shows. */
sealed interface RideQuestion {
    /** Moving like a vehicle; candidates not back from Entur yet. */
    data object Searching : RideQuestion

    /** The lines that fit, best first; [single] when one fits clearly better than the rest. */
    data class Candidates(
        val candidates: List<RideCandidate>,
        val single: Boolean,
    ) : RideQuestion

    /** Nothing fits; "Other line…" still offers what passed. */
    data object NoneFits : RideQuestion

    /**
     * "Other line…", or the line picker that "On board?" opens ([byHand]): every trip that left the
     * stops passed lately, newest first. [atStopId] and [atStopName] are the stop the user was last
     * at, whose trips come first ("Left Oslo S, last 10 min").
     */
    data class OtherLines(
        val calls: List<RideCandidate>,
        val isLoading: Boolean,
        val atStopId: String? = null,
        val atStopName: String? = null,
        val byHand: Boolean = false,
    ) : RideQuestion {
        /** The trips that left the stop the user was at, of the lines matching [query]. */
        fun leftAtStop(query: String): List<RideCandidate> = if (atStopId == null) emptyList() else calls.filter { it.stopPlaceId == atStopId && matchesLine(it, query) }

        /** The other trips that passed near the user, of the lines matching [query]. */
        fun nearby(query: String): List<RideCandidate> = calls.filter { (atStopId == null || it.stopPlaceId != atStopId) && matchesLine(it, query) }

        private fun matchesLine(
            candidate: RideCandidate,
            query: String,
        ): Boolean {
            val wanted = query.trim()
            return wanted.isEmpty() || candidate.departure.line.startsWith(wanted, ignoreCase = true)
        }
    }

    /**
     * Before the line picker, once: may the app read the platform's motion activity, to notice a
     * ride sooner (see [com.example.pulsetransit.ui.sensors.VehicleMotionSensor])?
     */
    data object AskMotionAccess : RideQuestion
}

/**
 * A route planned from on board, read for the board: where to get off, whether that is past the
 * next stop ([staysOn]), and what follows.
 */
data class OnBoardRoute(
    val getOffName: String,
    /** When the user gets off, ISO-8601. */
    val getOffTime: String,
    /** The ride goes on past its next stop before the user gets off. */
    val staysOn: Boolean,
    /** The legs after getting off; empty when the ride itself reaches the destination. */
    val after: List<TripLeg>,
) {
    companion object {
        /**
         * Reads [trip], planned from [ride]'s stop at [nextIndex]. A first ride on [ride]'s own trip
         * means staying on to where that leg ends; anything else means getting off at that stop.
         */
        fun of(
            trip: TripInfo,
            ride: Ride,
            nextIndex: Int,
        ): OnBoardRoute? {
            val next = ride.stops.getOrNull(nextIndex) ?: return null
            // Entur may start with a walk of nothing from the quay to itself.
            val legs = trip.legs.dropWhile { !it.isTransit && it.distanceMeters < EMPTY_WALK_METERS }
            val first = legs.firstOrNull()
            if (first != null && first.isTransit && first.serviceJourneyId == ride.serviceJourneyId) {
                return OnBoardRoute(
                    getOffName = first.toName ?: next.name,
                    getOffTime = first.expectedEndTime ?: next.expectedTime,
                    staysOn = first.toQuayId != next.quayId,
                    after = legs.drop(1),
                )
            }
            return OnBoardRoute(getOffName = next.name, getOffTime = next.expectedTime, staysOn = false, after = legs)
        }

        private const val EMPTY_WALK_METERS = 30
    }
}

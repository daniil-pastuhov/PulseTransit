package com.example.pulsetransit.data

import com.example.pulsetransit.data.onboard.PassingCall

@Suppress("TooManyFunctions") // one per Entur question the app asks
interface EnturRepository {
    /** Stops by name; null when the request failed, which is not the same as nothing found. */
    suspend fun searchStopPlaces(query: String): List<StopPlace>?

    /**
     * Stops, addresses, streets, points of interest and named places, for picking a trip
     * destination. Results near the focus point, when given, rank higher. Null when the request failed.
     */
    suspend fun searchPlaces(
        query: String,
        focusLat: Double? = null,
        focusLon: Double? = null,
    ): List<StopPlace>?

    /** The stops around a position; null when the request failed, which is not the same as there being none. */
    suspend fun getNearbyStopPlaces(
        lat: Double,
        lon: Double,
        radiusKm: Double,
    ): List<StopPlace>?

    /**
     * Departures for a stop. If the request fails, the last good response is served from the
     * cache with its original fetch time attached; departures already due are dropped, since a
     * bus that has left is worse than no answer.
     *
     * [timeRangeSeconds] is how far ahead Entur looks. [limit] still caps the count, so a wider
     * window only changes the answer for stops with fewer than [limit] departures inside it.
     * With [quayIds], the limit applies to the selected quays' departures, not the whole stop's.
     */
    suspend fun getDepartures(
        stopId: String,
        limit: Int = 10,
        quayIds: Set<String>? = null,
        timeRangeSeconds: Int = DEFAULT_DEPARTURE_WINDOW_SECONDS,
    ): Sourced<List<Departure>>

    suspend fun getStopPlaceWithQuays(stopId: String): StopPlace?

    /**
     * Every stop of one trip, in order, for a departure's details. Not cached: the details ask
     * only while open, and an empty answer just leaves the route out.
     */
    suspend fun getJourneyStops(
        serviceJourneyId: String,
        serviceDate: String,
    ): List<JourneyStop>

    /**
     * As [getDepartures], but for the best route to a destination from a set of stop places, by
     * [options]. Routes are cached per option set, so changing them never serves an old route.
     */
    suspend fun getFastestTrip(
        fromIds: List<String>,
        to: StopPlace,
        options: RouteOptions = RouteOptions(),
    ): Sourced<TripInfo?>

    /**
     * As [getFastestTrip], but the best [count] routes, best first: each origin is asked for its
     * best [count] in the same one request per origin, and the answers are merged and ranked by
     * [options]; the same departure reached from two origins is listed once. Cached as one list,
     * so offline the routes still to leave are served from it. At least
     * [BoardRouteAlternatives.ROUTES_PER_DESTINATION] are fetched and cached whatever [count] is
     * (in the same requests), so a caller asking for fewer, like a widget, never cuts the
     * board's cached alternatives; only [count] are returned.
     */
    suspend fun getTripOptionsFromStops(
        fromIds: List<String>,
        to: StopPlace,
        count: Int,
        options: RouteOptions = RouteOptions(),
    ): Sourced<List<TripInfo>>

    /**
     * As [getDepartures], but for the next [count] route alternatives to a destination from a
     * coordinate, best first by [options] (the first is the one to take). Empty when there are none.
     * Fetched and cached as [getTripOptionsFromStops] is: never fewer than the board's routes.
     */
    suspend fun getTripOptions(
        lat: Double,
        lon: Double,
        to: StopPlace,
        count: Int,
        options: RouteOptions = RouteOptions(),
    ): Sourced<List<TripInfo>>

    /**
     * Trips that called, or are about to call, at quays within [radiusMeters] of a point, from
     * [startMillis] for [rangeSeconds]: the trips that may be carrying a user moving there (on-spot
     * mode's "Which line are you on?"). Not cached; empty on any failure.
     */
    suspend fun getPassingCalls(
        lat: Double,
        lon: Double,
        radiusMeters: Int,
        startMillis: Long,
        rangeSeconds: Int,
    ): List<PassingCall> = emptyList()

    /** As [getPassingCalls], for one stop place: what left the stop the user was at. */
    suspend fun getStopCalls(
        stopId: String,
        startMillis: Long,
        rangeSeconds: Int,
    ): List<PassingCall> = emptyList()

    /**
     * Routes to [to] from on board a vehicle: planned from [fromQuayId], the ride's next stop, at
     * [atMillis], just before the vehicle gets there, so staying on is one of them. Best first by
     * arrival (then [options]' preference). Cached per quay and destination like [getTripOptions].
     */
    suspend fun getTripOptionsOnBoard(
        fromQuayId: String,
        atMillis: Long,
        to: StopPlace,
        count: Int,
        options: RouteOptions = RouteOptions(),
    ): Sourced<List<TripInfo>> = Sourced(emptyList())

    companion object {
        /** Entur's own default for `estimatedCalls`. */
        const val DEFAULT_DEPARTURE_WINDOW_SECONDS = 24 * 60 * 60

        /**
         * Used on request for stops with nothing inside the default window. Kept short because the
         * board tells the user there is nothing in this span, and timetable data further out is
         * not reliable enough to claim that; three days still reaches past a weekend.
         */
        const val EXTENDED_DEPARTURE_WINDOW_DAYS = 3
        const val EXTENDED_DEPARTURE_WINDOW_SECONDS = EXTENDED_DEPARTURE_WINDOW_DAYS * 24 * 60 * 60
    }
}

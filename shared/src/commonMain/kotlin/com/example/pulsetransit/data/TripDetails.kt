package com.example.pulsetransit.data

import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

/** Whether [this] is ridden on a line rather than walked. */
val TripLeg.isTransit: Boolean get() = lineName != null

/**
 * Whether the details list [this] at all: every ridden leg, and walks that take time. Zero-minute
 * foot legs are transfers between quays of one stop, as the board leaves them out too.
 */
val TripLeg.isShown: Boolean get() = isTransit || durationMinutes > 0

/** How many times [trip] changes vehicle: 0 for a direct ride. */
fun transferCount(trip: TripInfo): Int = (trip.legs.count { it.isTransit } - 1).coerceAtLeast(0)

/** How far [trip] walks in all, in metres. */
fun walkDistanceMeters(trip: TripInfo): Int = trip.legs.filterNot { it.isTransit }.sumOf { it.distanceMeters }

/**
 * The last moment to set out on [trip], in epoch milliseconds: its start, or later when the walk to
 * its first ride still leaves time, since Entur may start a walk at the moment it was asked. Null
 * when there is nothing to miss, as on a route walked all the way.
 */
fun leaveByMillis(trip: TripInfo): Long? {
    val start = Instant.parseOrNull(trip.expectedStartTime)?.toEpochMilliseconds() ?: return null
    if (trip.legs.isEmpty()) return start
    val firstRide = trip.legs.indexOfFirst { it.isTransit }
    if (firstRide < 0) return null
    val boards =
        trip.legs[firstRide]
            .expectedStartTime
            ?.let(Instant::parseOrNull)
            ?.toEpochMilliseconds() ?: return start
    val walkMinutes = trip.legs.take(firstRide).sumOf { it.durationMinutes }
    return maxOf(start, boards - walkMinutes.minutes.inWholeMilliseconds)
}

/** Whole minutes [leg] leaves after its timetable, never negative; 0 when either time is missing. */
fun legDelayMinutes(leg: TripLeg): Int {
    val expected = leg.expectedStartTime?.let(Instant::parseOrNull) ?: return 0
    val aimed = leg.aimedStartTime?.let(Instant::parseOrNull) ?: return 0
    return (expected - aimed).inWholeMinutes.toInt().coerceAtLeast(0)
}

/**
 * Minutes spent waiting before [trip]'s leg at [index]: from when the leg before it arrives until
 * this one leaves. Null for the first leg, when a time is missing, or when there is no wait.
 */
fun waitMinutesBefore(
    trip: TripInfo,
    index: Int,
): Int? {
    val previous = trip.legs.getOrNull(index - 1)?.expectedEndTime ?: return null
    val start = trip.legs.getOrNull(index)?.expectedStartTime ?: return null
    return minutesBetween(previous, start)?.toInt()?.takeIf { it > 0 }
}

/**
 * Where [trip]'s leg at [index] ends. The last one ends at the destination, which Entur calls just
 * "Destination" when it is a coordinate, so the destination's own name is used there.
 */
fun legEndName(
    trip: TripInfo,
    index: Int,
): String? {
    val leg = trip.legs.getOrNull(index) ?: return null
    return if (index == trip.legs.lastIndex && trip.destinationName.isNotBlank()) trip.destinationName else leg.toName
}

/**
 * The stops [leg] rides through, from where it boards to where it gets off, both included. Matched
 * by quay; from the start or to the end of the trip when a quay is not on it, rather than nothing.
 */
fun List<JourneyStop>.legStops(leg: TripLeg): List<JourneyStop> {
    val start = indexOfFirst { leg.fromQuayId != null && it.quayId == leg.fromQuayId }.coerceAtLeast(0)
    val end =
        (start until size)
            .firstOrNull { leg.toQuayId != null && this[it].quayId == leg.toQuayId }
            ?: lastIndex
    return subList(start, end + 1).toList()
}

/**
 * What identifies [trip] across refreshes: the journeys it rides, which stay the same while its
 * times move with live data. Trips cached before journeys were kept fall back to their start.
 */
fun tripKey(trip: TripInfo): String =
    trip.legs
        .mapNotNull { it.serviceJourneyId }
        .ifEmpty { listOf(trip.expectedStartTime) }
        .joinToString("|")

/**
 * The current version of [selected] among [trips], so open details follow live updates. Falls back
 * to [selected] once a refresh no longer has it, so details opened on a trip that just left still
 * show something.
 */
fun currentTrip(
    trips: List<TripInfo>?,
    selected: TripInfo,
): TripInfo {
    val key = tripKey(selected)
    return trips?.firstOrNull { tripKey(it) == key } ?: selected
}

/** Where a walk leads, for its map button ([MapLinks]); [name] labels the pin, when known. */
data class WalkDestination(
    val latitude: Double,
    val longitude: Double,
    val name: String?,
)

/**
 * Where [trip]'s walk at [index] leads: the stop the next ride boards at, or where the walk ends
 * when no ride follows it (the destination, or another walk's start). Zero-minute transfers after
 * it are passed over, as the details do, the last of them arriving where the walk really ends.
 * Null for a ride, for a walk the details leave out, and without coordinates. Named after the
 * place its coordinates come from.
 */
fun walkDestination(
    trip: TripInfo,
    index: Int,
): WalkDestination? {
    trip.legs.getOrNull(index)?.takeIf { !it.isTransit && it.isShown } ?: return null
    val next = (index + 1 until trip.legs.size).firstOrNull { trip.legs[it].isShown }
    val ride = next?.let { trip.legs[it] }?.takeIf { it.isTransit }
    val arrivalIndex = (next ?: trip.legs.size) - 1
    val arrival = trip.legs[arrivalIndex]
    val latitude = ride?.fromLatitude ?: arrival.toLatitude ?: return null
    val longitude = ride?.fromLongitude ?: arrival.toLongitude ?: return null
    // Named as its coordinates were chosen: the boarding stop, else where the arriving leg ends.
    val name = if (ride?.fromLatitude != null && ride.fromLongitude != null) ride.fromName else legEndName(trip, arrivalIndex)
    return WalkDestination(latitude, longitude, name?.takeIf { it.isNotBlank() })
}

/**
 * What the map of [trip]'s walk at [index] shows: the way it goes, as Entur draws it, and where it
 * leads ([walkDestination]). The way runs on through the zero-minute transfers the details pass
 * over, as the destination does. Null for a ride, for a walk the details leave out, and for a walk
 * with neither a way nor a destination, whose map would show nothing.
 */
fun walkMap(
    trip: TripInfo,
    index: Int,
): WalkMap? {
    trip.legs.getOrNull(index)?.takeIf { !it.isTransit && it.isShown } ?: return null
    val next = (index + 1 until trip.legs.size).firstOrNull { trip.legs[it].isShown } ?: trip.legs.size
    val path =
        (index until next)
            .mapNotNull { trip.legs[it].walkPath }
            .flatMap(EncodedPolyline::decode)
    val destination = walkDestination(trip, index)
    if (path.isEmpty() && destination == null) return null
    return WalkMap(path, destination)
}

/** A walk's map: its [path] (empty when Entur gave none) and its [destination] pin, when known. */
data class WalkMap(
    val path: List<GeoPoint>,
    val destination: WalkDestination?,
)

/** The trip of [trips] that arrives first; null when none says when it arrives. */
fun earliestArriving(trips: List<TripInfo>): TripInfo? =
    trips
        .mapNotNull { trip -> trip.expectedEndTime?.let(Instant::parseOrNull)?.let { trip to it } }
        .minByOrNull { (_, arrival) -> arrival }
        ?.first

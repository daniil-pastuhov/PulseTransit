package com.example.pulsetransit.data

import kotlin.time.Instant

private const val MILLIS_PER_MINUTE = 60_000L

/** A typical gap needs at least this many gaps between departures to mean anything. */
private const val MIN_GAPS_FOR_HEADWAY = 2

/**
 * The stops a trip still has ahead of it from where [departure] boards: its own quay first, then
 * the rest. Matched by quay, else by [stopPlaceId] (a quay can move between a stop's children);
 * the whole trip when neither is on it, rather than nothing.
 */
fun List<JourneyStop>.stopsAhead(
    departure: Departure,
    stopPlaceId: String,
): List<JourneyStop> {
    val start =
        indexOfFirst { departure.quayId != null && it.quayId == departure.quayId }
            .takeIf { it >= 0 }
            ?: indexOfFirst { it.stopPlaceId == stopPlaceId }.takeIf { it >= 0 }
            ?: 0
    return drop(start)
}

/**
 * Minutes from [fromTime] to [toTime], both ISO-8601, as their clocks show them, seconds dropped:
 * 16:30:10 to 16:39:05 is 9 min beside "16:30" and "16:39". Null if either cannot be read.
 */
fun minutesBetween(
    fromTime: String,
    toTime: String,
): Long? {
    val from = Instant.parseOrNull(fromTime) ?: return null
    val to = Instant.parseOrNull(toTime) ?: return null
    return to.toEpochMilliseconds().floorDiv(MILLIS_PER_MINUTE) - from.toEpochMilliseconds().floorDiv(MILLIS_PER_MINUTE)
}

/**
 * Whole minutes from [nowMillis] until an ISO-8601 [time], never negative; null if it cannot be
 * read. The last minute counts as 1, as in [departureCountdown]: "in 0 min" says nothing.
 */
fun minutesUntil(
    time: String,
    nowMillis: Long,
): Long? {
    val at = Instant.parseOrNull(time) ?: return null
    val left = at.toEpochMilliseconds() - nowMillis
    return if (left <= 0) 0 else (left / MILLIS_PER_MINUTE).coerceAtLeast(1)
}

/**
 * How often [departures] leave, as the median gap in minutes between consecutive ones that run:
 * "every ~15 min". Null with too few to tell, or when they leave at one time.
 */
fun typicalHeadwayMinutes(departures: List<Departure>): Int? {
    val times =
        departures
            .filterNot { it.isCancelled }
            .mapNotNull { Instant.parseOrNull(it.expectedTime)?.toEpochMilliseconds() }
            .sorted()
    val gaps = times.zipWithNext { a, b -> (b - a) / MILLIS_PER_MINUTE }.sorted()
    if (gaps.size < MIN_GAPS_FOR_HEADWAY) return null
    return gaps[gaps.size / 2].toInt().takeIf { it > 0 }
}

/**
 * The first of [departures] after [cancelled] that runs: what a cancelled departure's details
 * offer instead. Null when every later one is cancelled too.
 */
fun nextRunningDeparture(
    departures: List<Departure>,
    cancelled: Departure,
): Departure? {
    val after = Instant.parseOrNull(cancelled.expectedTime) ?: return null
    return departures.firstOrNull { departure ->
        !departure.isCancelled && Instant.parseOrNull(departure.expectedTime)?.let { it > after } == true
    }
}

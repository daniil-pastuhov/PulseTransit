package com.example.pulsetransit.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DepartureDetailsTest {
    private fun at(
        hour: Int,
        minute: Int,
    ) = "2026-07-15T${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}:00+02:00"

    private fun departure(
        time: String,
        quayId: String? = "NSR:Quay:2",
        isCancelled: Boolean = false,
    ) = Departure(
        line = "73",
        destination = "Holmlia stasjon",
        expectedTime = time,
        aimedTime = time,
        isRealtime = true,
        isCancelled = isCancelled,
        quayId = quayId,
    )

    private val trip =
        listOf(
            JourneyStop("NSR:Quay:1", "NSR:StopPlace:1", "Mortensrud T", at(20, 29)),
            JourneyStop("NSR:Quay:2", "NSR:StopPlace:2", "Kantarellen legesenter", at(20, 32)),
            JourneyStop("NSR:Quay:3", "NSR:StopPlace:3", "Holmlia stasjon", at(20, 42)),
        )

    @Test
    fun `the stops ahead start at the departure's own quay`() {
        assertEquals(trip.drop(1), trip.stopsAhead(departure(at(20, 32)), "NSR:StopPlace:2"))
    }

    @Test
    fun `without a matching quay the stops ahead start at the stop place`() {
        assertEquals(trip.drop(1), trip.stopsAhead(departure(at(20, 32), quayId = "NSR:Quay:99"), "NSR:StopPlace:2"))
    }

    @Test
    fun `a trip that never calls here is shown whole rather than not at all`() {
        assertEquals(trip, trip.stopsAhead(departure(at(20, 32), quayId = null), "NSR:StopPlace:99"))
    }

    @Test
    fun `minutes between two stops`() {
        assertEquals(10L, minutesBetween(at(20, 32), at(20, 42)))
        assertNull(minutesBetween("soon", at(20, 42)))
        assertEquals(9L, minutesBetween("2026-07-15T16:30:10+02:00", "2026-07-15T16:39:05+02:00"), "as the clocks beside it read")
    }

    @Test
    fun `minutes until a departure never go below zero`() {
        val now = 1_784_102_400_000L // 2026-07-15T10:00:00+02:00
        assertEquals(75L, minutesUntil(at(11, 15), now))
        assertEquals(0L, minutesUntil(at(9, 50), now))
        assertEquals(1L, minutesUntil(at(10, 0), now - 40_000), "the last minute counts as one, as on the board")
    }

    @Test
    fun `the headway is the median gap between departures that run`() {
        val departures =
            listOf(
                departure(at(20, 2)),
                departure(at(20, 17)),
                departure(at(20, 25), isCancelled = true),
                departure(at(20, 32)),
                departure(at(21, 2)),
            )
        assertEquals(15, typicalHeadwayMinutes(departures))
    }

    @Test
    fun `too few departures have no headway`() {
        assertNull(typicalHeadwayMinutes(listOf(departure(at(20, 2)), departure(at(20, 17)))))
    }

    @Test
    fun `a cancelled departure points to the next one that runs`() {
        val cancelled = departure(at(19, 43), isCancelled = true)
        val alsoCancelled = departure(at(19, 53), isCancelled = true)
        val runs = departure(at(20, 3))
        val earlier = departure(at(19, 33))
        assertEquals(runs, nextRunningDeparture(listOf(earlier, cancelled, alsoCancelled, runs), cancelled))
    }

    @Test
    fun `with every later departure cancelled there is none to point to`() {
        val cancelled = departure(at(19, 43), isCancelled = true)
        assertNull(nextRunningDeparture(listOf(departure(at(19, 33)), cancelled, departure(at(19, 53), isCancelled = true)), cancelled))
    }

    @Test
    fun `a later time with another offset still counts as later`() {
        val cancelled = departure("2026-07-15T19:43:00+02:00", isCancelled = true)
        val inUtc = departure("2026-07-15T17:50:00Z")
        assertEquals(inUtc, nextRunningDeparture(listOf(cancelled, inUtc), cancelled))
    }
}

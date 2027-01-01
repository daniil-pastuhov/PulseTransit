package com.example.pulsetransit.data.onboard

import com.example.pulsetransit.data.Departure
import com.example.pulsetransit.data.JourneyStop
import com.example.pulsetransit.data.StopPlace
import com.example.pulsetransit.data.TripInfo
import com.example.pulsetransit.data.TripLeg
import com.example.pulsetransit.data.isoUtc
import com.example.pulsetransit.data.pace.PaceFix
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val T0 = 1_800_000_000_000L
private const val LAT = 59.91
private const val LON = 10.75

/** Degrees of latitude per metre, near enough. */
private const val LAT_PER_METER = 1 / 111_195.0

private fun stop(
    name: String,
    northMeters: Double,
    atMillis: Long,
    leavesMillis: Long? = atMillis,
    cancelled: Boolean = false,
) = JourneyStop(
    quayId = "Q:$name",
    stopPlaceId = "S:$name",
    name = name,
    expectedTime = isoUtc(atMillis),
    expectedDepartureTime = leavesMillis?.let { isoUtc(it) },
    isCancelled = cancelled,
    latitude = LAT + northMeters * LAT_PER_METER,
    longitude = LON,
)

/** A trip heading north: a stop every 1 km, two minutes apart, from [T0]. */
private fun northStops(count: Int = 5) = (0 until count).map { stop("S$it", it * 1000.0, T0 + it * 120_000L) }

private fun departure(
    id: String = "SJ:1",
    line: String = "5",
) = Departure(
    line = line,
    destination = "Vestli",
    expectedTime = isoUtc(T0),
    aimedTime = isoUtc(T0),
    isRealtime = true,
    transportMode = "metro",
    quayId = "Q:S0",
    serviceJourneyId = id,
    serviceDate = "2027-01-15",
)

private fun fix(
    atMillis: Long,
    northMeters: Double,
    eastMeters: Double = 0.0,
    accuracy: Double? = 10.0,
) = PaceFix(
    atMillis = atMillis,
    latitude = LAT + northMeters * LAT_PER_METER,
    longitude = LON + eastMeters * LAT_PER_METER / kotlin.math.cos(LAT * kotlin.math.PI / 180),
    accuracyMeters = accuracy,
)

class RideDetectorTest {
    /** Fixes at [mps] northwards every [stepMillis], from [start] and [fromMeters]; returns where it ends. */
    @Suppress("LongParameterList")
    private fun RideDetector.move(
        start: Long,
        fromMeters: Double,
        count: Int,
        mps: Double,
        stepMillis: Long = 10_000L,
        accuracy: Double = 10.0,
    ): Pair<Long, Double> {
        var at = start
        var meters = fromMeters
        repeat(count) {
            onFix(fix(at, meters, accuracy = accuracy))
            at += stepMillis
            meters += mps * stepMillis / 1000.0
        }
        return (at - stepMillis) to (meters - mps * stepMillis / 1000.0)
    }

    @Test
    fun `moving fast for ten seconds asks`() {
        val detector = RideDetector()
        detector.move(T0, 0.0, count = 2, mps = 10.0)
        assertFalse(detector.shouldAsk(T0 + 10_000))
        detector.move(T0 + 20_000, 200.0, count = 1, mps = 10.0)
        assertTrue(detector.isMovingLikeVehicle)
        assertTrue(detector.shouldAsk(T0 + 20_000))
    }

    @Test
    fun `a platform speed of zero does not hide a vehicle`() {
        val detector = RideDetector()
        (0..4).forEach { detector.onFix(fix(T0 + it * 10_000L, it * 100.0).copy(speedMetersPerSecond = 0.0)) }
        assertTrue(detector.isMovingLikeVehicle)
    }

    @Test
    fun `jitter standing still is not a vehicle`() {
        val detector = RideDetector()
        (0..12).forEach { detector.onFix(fix(T0 + it * 5_000L, if (it % 2 == 0) 0.0 else 45.0, accuracy = 40.0)) }
        assertFalse(detector.isMovingLikeVehicle)
    }

    @Test
    fun `walking speed never asks`() {
        val detector = RideDetector()
        detector.move(T0, 0.0, count = 12, mps = 1.4)
        assertFalse(detector.shouldAsk(T0 + 120_000))
    }

    @Test
    fun `inaccurate fixes are not trusted for speed`() {
        val detector = RideDetector()
        detector.move(T0, 0.0, count = 8, mps = 10.0, accuracy = 80.0)
        assertFalse(detector.isMovingLikeVehicle)
    }

    @Test
    fun `asks once per ride until the user walks`() {
        val detector = RideDetector()
        val (end, at) = detector.move(T0, 0.0, count = 5, mps = 10.0)
        assertTrue(detector.shouldAsk(end))
        detector.asked()
        val (end2, at2) = detector.move(end + 10_000, at + 100, count = 5, mps = 10.0)
        assertFalse(detector.shouldAsk(end2))
        // Off, then a walk of 90 s once the vehicle's cooldown is over.
        val (walkEnd, walkAt) = detector.move(end2 + 130_000, at2 + 50, count = 7, mps = 1.3, stepMillis = 15_000)
        assertTrue(detector.isWalking)
        val (end3, _) = detector.move(walkEnd + 10_000, walkAt + 20, count = 5, mps = 10.0)
        assertTrue(detector.shouldAsk(end3))
    }

    @Test
    fun `after a decline asks again only after a walk and fifteen minutes`() {
        val detector = RideDetector()
        val (end, at) = detector.move(T0, 0.0, count = 5, mps = 10.0)
        detector.declined(end)
        val (end2, at2) = detector.move(end + 10_000, at + 100, count = 5, mps = 10.0)
        assertFalse(detector.shouldAsk(end2))
        val (walkEnd, walkAt) = detector.move(end2 + 130_000, at2 + 50, count = 7, mps = 1.3, stepMillis = 15_000)
        val (end3, at3) = detector.move(walkEnd + 10_000, walkAt + 20, count = 5, mps = 10.0)
        assertTrue(end3 - end < RideDetector.ASK_AGAIN_AFTER_DECLINE_MILLIS)
        assertFalse(detector.shouldAsk(end3))
        val later = end + RideDetector.ASK_AGAIN_AFTER_DECLINE_MILLIS
        detector.move(later, at3 + 5000, count = 5, mps = 10.0)
        assertTrue(detector.shouldAsk(later + 40_000))
    }
}

class RideMatcherTest {
    private fun candidate(
        id: String,
        stops: List<JourneyStop>,
        stopPlaceId: String? = null,
    ) = RideCandidate(departure = departure(id), stopName = "S0", stopPlaceId = stopPlaceId, stops = stops)

    @Test
    fun `position is interpolated between stops by time`() {
        val position = assertNotNull(RideMatcher.positionAt(northStops(), T0 + 60_000))
        assertEquals(LAT + 500 * LAT_PER_METER, position.first, 1e-6)
        assertNull(RideMatcher.positionAt(northStops(), T0 - 60_000))
    }

    @Test
    fun `the trip along the fixes ranks first and far ones are dropped`() {
        val along = candidate("SJ:along", northStops())
        val behind = candidate("SJ:behind", northStops().map { it.copy(latitude = it.latitude!! - 300 * LAT_PER_METER) })
        val far = candidate("SJ:far", northStops().map { it.copy(longitude = it.longitude!! + 0.1) })
        val fixes = listOf(fix(T0 + 60_000, 500.0), fix(T0 + 90_000, 750.0))
        val ranked = RideMatcher.rank(listOf(far, behind, along), fixes, leftStopPlaceId = null)
        assertEquals(listOf("SJ:along", "SJ:behind"), ranked.map { it.departure.serviceJourneyId })
        assertFalse(RideMatcher.isClearFit(ranked))
        assertTrue(RideMatcher.isClearFit(ranked.take(1)))
    }

    @Test
    fun `a trip that left the user's stop fits without fixes`() {
        val left = candidate("SJ:left", northStops(), stopPlaceId = "S:S0")
        val other = candidate("SJ:other", northStops(), stopPlaceId = "S:Elsewhere")
        val ranked = RideMatcher.rank(listOf(other, left), fixes = emptyList(), leftStopPlaceId = "S:S0")
        assertEquals(listOf("SJ:left"), ranked.map { it.departure.serviceJourneyId })
        assertEquals(RideMatcher.LEFT_STOP_ONLY_SCORE, ranked.single().score)
    }
}

class RideEndWatchTest {
    private val ride = Ride("SJ:1", "2027-01-15", "5", "metro", "Vestli", northStops())

    @Test
    fun `off the line for two minutes ends the ride`() {
        val watch = RideEndWatch()
        assertFalse(watch.onFix(ride, fix(T0, 500.0, eastMeters = 1000.0), walking = false))
        assertFalse(watch.onFix(ride, fix(T0 + 119_000, 500.0, eastMeters = 1000.0), walking = false))
        assertTrue(watch.onFix(ride, fix(T0 + 120_000, 500.0, eastMeters = 1000.0), walking = false))
    }

    @Test
    fun `off the line with no further fixes ends the ride on the clock`() {
        val watch = RideEndWatch()
        watch.onFix(ride, fix(T0, 500.0, eastMeters = 1000.0), walking = false)
        assertFalse(watch.hasLeftBy(T0 + 60_000))
        assertTrue(watch.hasLeftBy(T0 + 120_000))
        watch.reset()
        assertFalse(watch.hasLeftBy(T0 + 600_000))
    }

    @Test
    fun `coming back to the line starts the count again`() {
        val watch = RideEndWatch()
        watch.onFix(ride, fix(T0, 500.0, eastMeters = 1000.0), walking = false)
        assertFalse(watch.onFix(ride, fix(T0 + 60_000, 600.0, eastMeters = 50.0), walking = false))
        assertFalse(watch.onFix(ride, fix(T0 + 130_000, 700.0, eastMeters = 1000.0), walking = false))
    }

    @Test
    fun `walking near a stop ends the ride at once`() {
        val watch = RideEndWatch()
        assertFalse(watch.onFix(ride, fix(T0, 1500.0), walking = true))
        assertTrue(watch.onFix(ride, fix(T0 + 10_000, 2050.0), walking = true))
    }

    @Test
    fun `inaccurate fixes are ignored`() {
        val watch = RideEndWatch()
        watch.onFix(ride, fix(T0, 500.0, eastMeters = 1000.0, accuracy = 200.0), walking = false)
        assertFalse(watch.onFix(ride, fix(T0 + 200_000, 500.0, eastMeters = 1000.0, accuracy = 200.0), walking = false))
    }

    @Test
    fun `distance to the way is to the nearest segment`() {
        val way = listOf(LAT to LON, LAT + 1000 * LAT_PER_METER to LON)
        val east = fix(0, 500.0, eastMeters = 100.0)
        assertEquals(100.0, distanceToWay(way, east.latitude, east.longitude), 1.0)
        val beyond = fix(0, 1300.0)
        assertEquals(300.0, distanceToWay(way, beyond.latitude, beyond.longitude), 1.0)
    }
}

class RideTest {
    @Test
    fun `the next stop skips passed and cancelled stops`() {
        val stops = northStops().toMutableList()
        stops[2] = stops[2].copy(isCancelled = true)
        val ride = Ride("SJ:1", "2027-01-15", "5", "metro", "Vestli", stops)
        assertEquals(0, ride.nextStopIndex(T0 - 1))
        assertEquals(1, ride.nextStopIndex(T0 + 1))
        assertEquals(3, ride.nextStopIndex(T0 + 120_001))
        assertTrue(ride.hasEnded(T0 + 480_001))
        assertEquals(T0 + 120_000 - Ride.PLAN_AHEAD_MILLIS, ride.planningMillis(T0 + 1))
    }

    @Test
    fun `a ride starts where the user got on or at the last stop left`() {
        val boarded = assertNotNull(Ride.of(departure(), northStops(), T0 + 300_000, boardedStopPlaceId = "S:S0"))
        assertEquals(0, boarded.fromIndex)
        val unknown = assertNotNull(Ride.of(departure(), northStops(), T0 + 300_000))
        assertEquals(2, unknown.fromIndex)
        assertNull(Ride.of(departure().copy(serviceJourneyId = null), northStops(), T0))
    }

    @Test
    fun `fresh stops keep where the ride is shown from`() {
        val ride = Ride("SJ:1", "2027-01-15", "5", "metro", "Vestli", northStops(), fromIndex = 2)
        val fresh = northStops().drop(1)
        assertEquals(1, ride.withStops(fresh).fromIndex)
        assertEquals(ride, ride.withStops(emptyList()))
    }
}

class RideDetectorMotionTest {
    @Test
    fun `the platform's word that the device is in a vehicle asks without fixes`() {
        val detector = RideDetector()
        assertFalse(detector.shouldAsk(T0))
        detector.onVehicleMotion(true)
        assertTrue(detector.isMovingLikeVehicle)
        assertTrue(detector.shouldAsk(T0))
        detector.asked()
        assertFalse(detector.shouldAsk(T0), "once per ride")
        detector.onVehicleMotion(false)
        assertFalse(detector.isMovingLikeVehicle)
    }

    @Test
    fun `one fast fix is a first sign but not enough to ask`() {
        val detector = RideDetector()
        detector.onFix(fix(T0, 0.0).copy(speedMetersPerSecond = 12.0))
        assertTrue(detector.mayBeInVehicle)
        assertFalse(detector.shouldAsk(T0))
    }

    @Test
    fun `a decline holds with the platform saying vehicle too`() {
        val detector = RideDetector()
        detector.onVehicleMotion(true)
        detector.declined(T0)
        assertTrue(detector.hasAsked)
        assertFalse(detector.shouldAsk(T0 + 30 * 60_000L), "not without a walk in between")
    }
}

class LinePickerTest {
    private fun candidate(
        line: String,
        stopId: String,
    ) = RideCandidate(departure(id = "SJ:$line:$stopId", line = line), stopName = stopId, stopPlaceId = stopId)

    private val picker =
        RideQuestion.OtherLines(
            calls = listOf(candidate("5", "OsloS"), candidate("L1", "OsloS"), candidate("5", "Toyen"), candidate("54", "Toyen"), candidate("31", "Toyen")),
            isLoading = false,
            atStopId = "OsloS",
            atStopName = "Oslo S",
            byHand = true,
        )

    @Test
    fun `the stop the user was at comes first and the rest is near`() {
        assertEquals(listOf("5", "L1"), picker.leftAtStop("").map { it.departure.line })
        assertEquals(listOf("5", "54", "31"), picker.nearby("").map { it.departure.line })
    }

    @Test
    fun `a typed line number keeps the lines it starts`() {
        assertEquals(listOf("5"), picker.leftAtStop("5").map { it.departure.line })
        assertEquals(listOf("5", "54"), picker.nearby(" 5 ").map { it.departure.line })
        assertEquals(listOf("L1"), picker.leftAtStop("l").map { it.departure.line })
        assertEquals(emptyList(), picker.nearby("17"))
    }

    @Test
    fun `without a stop everything is near`() {
        val noStop = picker.copy(atStopId = null, atStopName = null)
        assertEquals(emptyList(), noStop.leftAtStop(""))
        assertEquals(5, noStop.nearby("").size)
    }
}

class RideByHandTest {
    @Test
    fun `a departure around now can be boarded by hand`() {
        assertTrue(Ride.canBoardByHand(departure(), T0 + 4 * 60_000))
        assertFalse(Ride.canBoardByHand(departure(), T0 + 6 * 60_000))
        assertFalse(Ride.canBoardByHand(departure().copy(isCancelled = true), T0))
        assertFalse(Ride.canBoardByHand(departure().copy(serviceJourneyId = null), T0))
    }

    @Test
    fun `get-off stops are tagged from the next stop on`() {
        val ride = Ride("SJ:1", "2027-01-15", "5", "metro", "Vestli", northStops())
        val off = { name: String -> OnBoardRoute(name, isoUtc(T0), staysOn = false, after = emptyList()) }
        val tags = ride.getOffStops(1, listOf("Home" to off("S3"), "Work" to off("S3"), "Gym" to off("S0"), "None" to null))
        assertEquals(mapOf(3 to listOf("Home", "Work")), tags)
        assertEquals(emptyMap(), ride.getOffStops(null, listOf("Home" to off("S3"))))
    }
}

class OnBoardRouteTest {
    private val ride = Ride("SJ:1", "2027-01-15", "5", "metro", "Vestli", northStops())

    private fun trip(vararg legs: TripLeg) =
        TripInfo(
            destinationName = "Home",
            expectedStartTime = isoUtc(T0 + 60_000),
            expectedEndTime = isoUtc(T0 + 900_000),
            lineName = "5",
            durationMinutes = 14,
            originName = "S1",
            legs = legs.toList(),
        )

    private val walk = TripLeg(mode = "foot", durationMinutes = 4, distanceMeters = 300, toName = "Home")

    @Test
    fun `staying on the ride gets off where its leg ends`() {
        val ride5 =
            TripLeg(
                mode = "metro",
                lineName = "5",
                serviceJourneyId = "SJ:1",
                toName = "S3",
                toQuayId = "Q:S3",
                expectedEndTime = isoUtc(T0 + 360_000),
            )
        val route = assertNotNull(OnBoardRoute.of(trip(TripLeg(mode = "foot", distanceMeters = 0), ride5, walk), ride, nextIndex = 1))
        assertEquals("S3", route.getOffName)
        assertTrue(route.staysOn)
        assertEquals(listOf(walk), route.after)
    }

    @Test
    fun `a ride whose next stop is the destination is itself the route there`() {
        val now = T0 + 30_000
        val trip = assertNotNull(ride.tripToNextStop(StopPlace("S:S1", "S1"), now))
        assertEquals(isoUtc(T0 + 120_000), trip.expectedEndTime)
        val route = assertNotNull(OnBoardRoute.of(trip, ride, nextIndex = 1))
        assertEquals("S1", route.getOffName)
        assertFalse(route.staysOn)
        assertEquals(emptyList(), route.after)

        assertNull(ride.tripToNextStop(StopPlace("S:S2", "S2"), now), "further on is for Entur to plan")
        // The same station under another id, as a multimodal stop place has.
        val parent = StopPlace("S:parent", "S1", latitude = LAT + 1000 * LAT_PER_METER, longitude = LON)
        assertNotNull(ride.tripToNextStop(parent, now))
    }

    @Test
    fun `another first leg means getting off at the next stop`() {
        val bus = TripLeg(mode = "bus", lineName = "31", serviceJourneyId = "SJ:bus")
        val route = assertNotNull(OnBoardRoute.of(trip(walk.copy(distanceMeters = 80), bus), ride, nextIndex = 1))
        assertEquals("S1", route.getOffName)
        assertFalse(route.staysOn)
        assertEquals(2, route.after.size)
    }

    @Test
    fun `getting off at the next stop on the ride is not staying on`() {
        val ride5 = TripLeg(mode = "metro", lineName = "5", serviceJourneyId = "SJ:1", toName = "S1", toQuayId = "Q:S1")
        val route = assertNotNull(OnBoardRoute.of(trip(ride5, walk), ride, nextIndex = 1))
        assertFalse(route.staysOn)
    }
}

package com.example.pulsetransit.ui.sensors

import com.example.pulsetransit.data.bearingDegrees
import com.example.pulsetransit.platform.LocationResult
import com.example.pulsetransit.ui.sensors.StopDirectionTracker.Companion.ARROW_SETTLE_MILLIS
import com.example.pulsetransit.ui.sensors.StopDirectionTracker.Companion.COMPASS_STALE_MILLIS
import com.example.pulsetransit.ui.sensors.StopDirectionTracker.Companion.COURSE_STALE_MILLIS
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StopDirectionTrackerTest {
    // Oslo S, and stops about 300 m from it in each direction (1 degree of latitude is ~111 km).
    private val lat = 59.9111
    private val lon = 10.7528
    private val dLat = 0.0027
    private val dLon = 0.0054
    private val north = lat + dLat to lon
    private val northEast = lat + dLat to lon + dLon
    private val east = lat to lon + dLon
    private val south = lat - dLat to lon
    private val west = lat to lon - dLon

    private val start = 1_000_000L

    private fun fix(
        accuracy: Double? = 10.0,
        speed: Double? = null,
        course: Double? = null,
        courseAccuracy: Double? = null,
        time: Long? = null,
    ) = LocationResult.Fix(
        latitude = lat,
        longitude = lon,
        timeMillis = time,
        accuracyMeters = accuracy,
        speedMetersPerSecond = speed,
        courseDegrees = course,
        courseAccuracyDegrees = courseAccuracy,
    )

    private fun StopDirectionTracker.direction(
        stop: Pair<Double, Double>,
        now: Long,
    ) = direction(stop.first, stop.second, now)

    /** Calibrated compass readings at [heading] every 100 ms from [from] to [to] inclusive. */
    private fun StopDirectionTracker.compass(
        heading: Double,
        from: Long,
        to: Long,
        accuracy: Double? = 10.0,
    ) {
        var t = from
        while (t <= to) {
            onCompass(CompassReading(heading, accuracy, t))
            t += 100
        }
    }

    /** A walk: fixes every second at 1.4 m/s along [course] from [from] to [to] inclusive. */
    private fun StopDirectionTracker.walk(
        course: Double,
        from: Long,
        to: Long,
        courseAccuracy: Double? = 10.0,
        speed: Double = 1.4,
    ) {
        var t = from
        while (t <= to) {
            onFix(fix(speed = speed, course = course, courseAccuracy = courseAccuracy), t)
            t += 1_000
        }
    }

    private fun located() = StopDirectionTracker().apply { onFix(fix(), start) }

    @Test
    fun `nothing without a fix`() {
        assertNull(StopDirectionTracker().direction(north, start))
    }

    @Test
    fun `nothing from a fix without an accuracy`() {
        val tracker = StopDirectionTracker().apply { onFix(fix(accuracy = null), start) }
        assertNull(tracker.direction(north, start))
    }

    @Test
    fun `nothing for a stop nearer than the fix's accuracy radius`() {
        val tracker = StopDirectionTracker().apply { onFix(fix(accuracy = 400.0), start) }
        assertNull(tracker.direction(north, start))
        tracker.onFix(fix(accuracy = 200.0), start + 1)
        assertEquals(StopDirection.Toward(CompassPoint.NORTH), tracker.direction(north, start + 1))
    }

    @Test
    fun `without a heading a stop gets its compass point`() {
        val tracker = located()
        assertEquals(StopDirection.Toward(CompassPoint.NORTH), tracker.direction(north, start))
        assertEquals(StopDirection.Toward(CompassPoint.NORTH_EAST), tracker.direction(northEast, start))
        assertEquals(StopDirection.Toward(CompassPoint.EAST), tracker.direction(east, start))
        assertEquals(StopDirection.Toward(CompassPoint.SOUTH), tracker.direction(south, start))
        assertEquals(StopDirection.Toward(CompassPoint.WEST), tracker.direction(west, start))
    }

    @Test
    fun `compass points split the circle into eighths centred on each point`() {
        assertEquals(CompassPoint.NORTH, CompassPoint.of(0.0))
        assertEquals(CompassPoint.NORTH, CompassPoint.of(22.4))
        assertEquals(CompassPoint.NORTH_EAST, CompassPoint.of(22.6))
        assertEquals(CompassPoint.NORTH, CompassPoint.of(337.6))
        assertEquals(CompassPoint.NORTH_WEST, CompassPoint.of(337.4))
        assertEquals(CompassPoint.SOUTH, CompassPoint.of(180.0))
        assertEquals(CompassPoint.NORTH, CompassPoint.of(-10.0))
        assertEquals(CompassPoint.EAST, CompassPoint.of(450.0))
    }

    @Test
    fun `relative directions are said in eighths from the top of the screen`() {
        assertEquals(RelativeDirection.AHEAD, RelativeDirection.of(10.0))
        assertEquals(RelativeDirection.AHEAD_RIGHT, RelativeDirection.of(40.0))
        assertEquals(RelativeDirection.RIGHT, RelativeDirection.of(90.0))
        assertEquals(RelativeDirection.BEHIND, RelativeDirection.of(180.0))
        assertEquals(RelativeDirection.BEHIND, RelativeDirection.of(-170.0))
        assertEquals(RelativeDirection.LEFT, RelativeDirection.of(-90.0))
        assertEquals(RelativeDirection.AHEAD_LEFT, RelativeDirection.of(-40.0))
    }

    @Test
    fun `the bearing is measured clockwise from true north`() {
        assertTrue(abs(bearingDegrees(lat, lon, north.first, north.second)) < 0.1)
        assertTrue(abs(bearingDegrees(lat, lon, east.first, east.second) - 90) < 0.1)
        assertTrue(abs(bearingDegrees(lat, lon, south.first, south.second) - 180) < 0.1)
        assertTrue(abs(bearingDegrees(lat, lon, west.first, west.second) - 270) < 0.1)
    }

    @Test
    fun `a calibrated compass shows an arrow once it has settled`() {
        val tracker = located()
        tracker.compass(heading = 90.0, from = start, to = start + ARROW_SETTLE_MILLIS - 100)
        assertEquals(StopDirection.Toward(CompassPoint.NORTH), tracker.direction(north, start + ARROW_SETTLE_MILLIS - 100))
        tracker.compass(heading = 90.0, from = start + ARROW_SETTLE_MILLIS, to = start + ARROW_SETTLE_MILLIS)
        val arrow = assertIs<StopDirection.Arrow>(tracker.direction(north, start + ARROW_SETTLE_MILLIS))
        // Facing east, a stop to the north is to the left.
        assertEquals(-90, arrow.relativeDegrees)
        assertEquals(RelativeDirection.LEFT, arrow.relative)
        assertEquals(CompassPoint.NORTH, arrow.point)
        assertEquals(HeadingKind.COMPASS, arrow.heading)
    }

    @Test
    fun `an uncalibrated compass shows no arrow`() {
        for (accuracy in listOf(null, -1.0, 30.0)) {
            val tracker = located()
            tracker.compass(heading = 0.0, from = start, to = start + 3_000, accuracy = accuracy)
            assertEquals(StopDirection.Toward(CompassPoint.NORTH), tracker.direction(north, start + 3_000), "accuracy $accuracy")
        }
    }

    @Test
    fun `one uncalibrated reading takes the arrow away at once and it settles again before returning`() {
        val tracker = located()
        tracker.compass(heading = 0.0, from = start, to = start + 2_000)
        assertIs<StopDirection.Arrow>(tracker.direction(north, start + 2_000))
        tracker.onCompass(CompassReading(0.0, 45.0, start + 2_100))
        assertIs<StopDirection.Toward>(tracker.direction(north, start + 2_100))
        tracker.compass(heading = 0.0, from = start + 2_200, to = start + 3_000)
        assertIs<StopDirection.Toward>(tracker.direction(north, start + 3_000))
        tracker.compass(heading = 0.0, from = start + 3_100, to = start + 3_700)
        assertIs<StopDirection.Arrow>(tracker.direction(north, start + 3_700))
    }

    @Test
    fun `a compass that stops reading goes stale`() {
        val tracker = located()
        tracker.compass(heading = 0.0, from = start, to = start + 2_000)
        assertIs<StopDirection.Arrow>(tracker.direction(north, start + 2_000 + COMPASS_STALE_MILLIS))
        assertIs<StopDirection.Toward>(tracker.direction(north, start + 2_001 + COMPASS_STALE_MILLIS))
        assertTrue(!tracker.hasHeading(start + 2_001 + COMPASS_STALE_MILLIS))
    }

    @Test
    fun `a gap in the readings longer than they stay fresh means settling again`() {
        val tracker = located()
        tracker.compass(heading = 0.0, from = start, to = start + 2_000)
        // Nobody asked in between, so the lapse is only seen from the gap.
        tracker.compass(heading = 0.0, from = start + 6_000, to = start + 6_000)
        assertIs<StopDirection.Toward>(tracker.direction(north, start + 6_000))
    }

    @Test
    fun `compass readings are smoothed across north`() {
        val tracker = located()
        var t = start
        while (t <= start + 3_000) {
            tracker.onCompass(CompassReading(if ((t / 100) % 2 == 0L) 350.0 else 10.0, 10.0, t))
            t += 100
        }
        val arrow = assertIs<StopDirection.Arrow>(tracker.direction(north, start + 3_000))
        assertTrue(abs(arrow.relativeDegrees) <= 6, "relative ${arrow.relativeDegrees}")
    }

    @Test
    fun `a compass swinging wildly is not trusted`() {
        val tracker = located()
        var t = start
        while (t <= start + 3_000) {
            tracker.onCompass(CompassReading(if ((t / 100) % 2 == 0L) 0.0 else 180.0, 10.0, t))
            t += 100
        }
        assertIs<StopDirection.Toward>(tracker.direction(north, start + 3_000))
    }

    @Test
    fun `the arrow angle is relative to the heading and rounded`() {
        val tracker = located()
        tracker.compass(heading = 350.0, from = start, to = start + 2_000)
        assertEquals(10, assertIs<StopDirection.Arrow>(tracker.direction(north, start + 2_000)).relativeDegrees)
        tracker.compass(heading = 180.0, from = start + 2_100, to = start + 6_000)
        assertEquals(180, assertIs<StopDirection.Arrow>(tracker.direction(north, start + 6_000)).relativeDegrees)
        assertEquals(0, StopDirectionTracker.ARROW_STEP_DEGREES.let { assertIs<StopDirection.Arrow>(tracker.direction(east, start + 6_000)).relativeDegrees % it })
    }

    @Test
    fun `the course of a walk shows an arrow`() {
        val tracker = StopDirectionTracker()
        tracker.walk(course = 0.0, from = start, to = start + 2_000)
        val arrow = assertIs<StopDirection.Arrow>(tracker.direction(east, start + 2_000))
        assertEquals(90, arrow.relativeDegrees)
        assertEquals(HeadingKind.COURSE, arrow.heading)
    }

    @Test
    fun `a course without a good accuracy is not trusted`() {
        for (accuracy in listOf(null, -1.0, 40.0)) {
            val tracker = StopDirectionTracker()
            tracker.walk(course = 0.0, from = start, to = start + 3_000, courseAccuracy = accuracy)
            assertIs<StopDirection.Toward>(tracker.direction(east, start + 3_000), "accuracy $accuracy")
        }
    }

    @Test
    fun `a course below walking speed is not trusted`() {
        val tracker = StopDirectionTracker()
        tracker.walk(course = 0.0, from = start, to = start + 3_000, speed = 0.9)
        assertIs<StopDirection.Toward>(tracker.direction(east, start + 3_000))
    }

    @Test
    fun `once walking the course is kept through a slower step`() {
        val tracker = StopDirectionTracker()
        tracker.walk(course = 0.0, from = start, to = start + 2_000)
        tracker.walk(course = 0.0, from = start + 3_000, to = start + 3_000, speed = 0.9)
        assertIs<StopDirection.Arrow>(tracker.direction(east, start + 3_000))
        tracker.walk(course = 0.0, from = start + 4_000, to = start + 4_000, speed = 0.5)
        assertIs<StopDirection.Toward>(tracker.direction(east, start + 4_000))
    }

    @Test
    fun `the course goes stale without new fixes`() {
        val tracker = StopDirectionTracker()
        tracker.walk(course = 0.0, from = start, to = start + 2_000)
        assertIs<StopDirection.Arrow>(tracker.direction(east, start + 2_000 + COURSE_STALE_MILLIS))
        assertIs<StopDirection.Toward>(tracker.direction(east, start + 2_001 + COURSE_STALE_MILLIS))
    }

    @Test
    fun `a fix taken long before it arrived has no fresh course`() {
        val tracker = StopDirectionTracker()
        var t = start
        while (t <= start + 3_000) {
            tracker.onFix(fix(speed = 1.4, course = 0.0, courseAccuracy = 10.0, time = t - COURSE_STALE_MILLIS - 1), t)
            t += 1_000
        }
        assertIs<StopDirection.Toward>(tracker.direction(east, start + 3_000))
    }

    @Test
    fun `the course is preferred to the compass while walking`() {
        val tracker = StopDirectionTracker()
        tracker.walk(course = 0.0, from = start, to = start + 2_000)
        tracker.compass(heading = 20.0, from = start, to = start + 2_000)
        val arrow = assertIs<StopDirection.Arrow>(tracker.direction(east, start + 2_000))
        assertEquals(HeadingKind.COURSE, arrow.heading)
        assertEquals(90, arrow.relativeDegrees)
    }

    @Test
    fun `a compass that disagreed with the course is not trusted once standing until they agree`() {
        val tracker = StopDirectionTracker()
        // Walking north with the compass saying east: the compass is caught out.
        tracker.walk(course = 0.0, from = start, to = start + 2_000)
        tracker.compass(heading = 90.0, from = start, to = start + 2_000)
        // Standing still now: the compass alone is not believed.
        tracker.onFix(fix(speed = 0.0), start + 3_000)
        tracker.compass(heading = 90.0, from = start + 3_000, to = start + 8_000)
        assertIs<StopDirection.Toward>(tracker.direction(north, start + 8_000))
        // Walking again, the two agree, and the compass is trusted when standing once more.
        tracker.walk(course = 0.0, from = start + 9_000, to = start + 10_000)
        tracker.compass(heading = 10.0, from = start + 9_000, to = start + 10_000)
        tracker.onFix(fix(speed = 0.0), start + 11_000)
        tracker.compass(heading = 10.0, from = start + 11_000, to = start + 11_000)
        val arrow = assertIs<StopDirection.Arrow>(tracker.direction(north, start + 11_000))
        assertEquals(HeadingKind.COMPASS, arrow.heading)
    }

    @Test
    fun `a small disagreement leaves the compass trusted`() {
        val tracker = StopDirectionTracker()
        tracker.walk(course = 0.0, from = start, to = start + 2_000)
        tracker.compass(heading = 40.0, from = start, to = start + 2_000)
        tracker.onFix(fix(speed = 0.0), start + 2_100)
        tracker.compass(heading = 40.0, from = start + 2_100, to = start + 2_200)
        assertEquals(HeadingKind.COMPASS, assertIs<StopDirection.Arrow>(tracker.direction(north, start + 2_200)).heading)
    }

    @Test
    fun `switching from course to compass keeps the arrow`() {
        val tracker = StopDirectionTracker()
        tracker.walk(course = 0.0, from = start, to = start + 2_000)
        tracker.compass(heading = 0.0, from = start, to = start + 2_000)
        tracker.onFix(fix(speed = 0.0), start + 2_100)
        tracker.compass(heading = 0.0, from = start + 2_100, to = start + 2_100)
        assertEquals(HeadingKind.COMPASS, assertIs<StopDirection.Arrow>(tracker.direction(north, start + 2_100)).heading)
    }

    @Test
    fun `forgetting the compass drops its arrow`() {
        val tracker = located()
        tracker.compass(heading = 0.0, from = start, to = start + 2_000)
        tracker.forgetCompass()
        assertIs<StopDirection.Toward>(tracker.direction(north, start + 2_000))
    }

    @Test
    fun `reset forgets the fix`() {
        val tracker = located()
        tracker.reset()
        assertNull(tracker.direction(north, start))
        assertNull(tracker.latestFix)
    }
}

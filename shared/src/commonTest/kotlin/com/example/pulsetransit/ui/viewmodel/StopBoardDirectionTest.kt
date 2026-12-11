package com.example.pulsetransit.ui.viewmodel

import com.example.pulsetransit.data.AppMode
import com.example.pulsetransit.data.SamplePlace
import com.example.pulsetransit.data.StopPlace
import com.example.pulsetransit.platform.LocationAccuracy
import com.example.pulsetransit.platform.LocationResult
import com.example.pulsetransit.ui.sensors.CompassReading
import com.example.pulsetransit.ui.sensors.StopDirectionTracker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds

/** On-spot mode's direction to each nearby stop (see [StopDirectionTracker]); see [BoardTestBase]. */
@OptIn(ExperimentalCoroutinesApi::class)
class StopBoardDirectionTest : BoardTestBase() {
    private val here = LocationResult.Fix(59.9139, 10.7522, accuracyMeters = 10.0)

    // About 330 m north and 300 m east of [here].
    private val north = StopPlace("NSR:StopPlace:north", "North", latitude = here.latitude + 0.003, longitude = here.longitude)
    private val east = StopPlace("NSR:StopPlace:east", "East", latitude = here.latitude, longitude = here.longitude + 0.0054)

    private fun onSpot() {
        settings.mode = AppMode.ON_SPOT
        entur.nearby = listOf(north, east)
    }

    private fun emit(fix: LocationResult) = check(location.updates.getValue(LocationAccuracy.PRECISE).tryEmit(fix))

    private fun TestScope.locatedBoard(
        clock: Clock,
        fix: LocationResult.Fix = here,
    ): StopBoardViewModel {
        val vm = viewModel(clock)
        vm.startLocationTracking()
        runCurrent()
        emit(fix)
        runCurrent()
        return vm
    }

    /** Calibrated readings facing [heading] every 100 ms for [millis]. */
    private fun TestScope.face(
        heading: Double,
        clock: Clock,
        millis: Long,
    ) {
        var left = millis
        while (left >= 0) {
            check(compass.readings.tryEmit(CompassReading(heading, 5.0, clock.now().toEpochMilliseconds())))
            runCurrent()
            advanceTimeBy(100.milliseconds)
            left -= 100
        }
        runCurrent()
    }

    @Test
    fun `without a trusted heading no nearby stop gets a direction`() =
        boardTest {
            onSpot()
            val vm = locatedBoard(virtualClock())
            assertEquals(emptyMap(), vm.stopDirections.value, "no compass")
            vm.startCompass()
            runCurrent()
            assertEquals(emptyMap(), vm.stopDirections.value, "a compass not yet settled")
        }

    @Test
    fun `a fix without an accuracy gives no direction`() =
        boardTest {
            onSpot()
            val vm = locatedBoard(virtualClock(), here.copy(accuracyMeters = null))
            assertEquals(emptyMap(), vm.stopDirections.value)
        }

    @Test
    fun `the compass runs only while asked for and while the device is followed`() =
        boardTest {
            onSpot()
            val vm = viewModel(virtualClock())
            vm.startCompass()
            vm.startLocationTracking()
            runCurrent()
            assertEquals(0, compass.activeCollectors, "not before a fix")
            emit(here)
            runCurrent()
            assertEquals(1, compass.activeCollectors)
            vm.stopCompass()
            runCurrent()
            assertEquals(0, compass.activeCollectors)
            vm.startCompass()
            runCurrent()
            assertEquals(1, compass.activeCollectors)
            vm.stopLocationTracking()
            runCurrent()
            assertEquals(0, compass.activeCollectors, "nor in the background")
            assertEquals(emptyMap(), vm.stopDirections.value, "an old fix says nothing once back")
        }

    @Test
    fun `close fixes are asked for only while the direction is shown`() =
        boardTest {
            onSpot()
            val vm = locatedBoard(virtualClock())
            assertEquals(listOf(DeviceFollower.MIN_MOVE_METERS.toFloat()), location.updateDistances)
            vm.startCompass()
            runCurrent()
            assertEquals(DeviceFollower.FIX_FILTER_METERS, location.updateDistances.last())
            assertEquals(1, location.activeCollectors, "the request is replaced, not added to")
            vm.stopCompass()
            runCurrent()
            assertEquals(DeviceFollower.MIN_MOVE_METERS.toFloat(), location.updateDistances.last())
            assertEquals(1, location.activeCollectors)

            // Shown while the board is away: close fixes again once it follows the device again.
            vm.stopLocationTracking()
            vm.startCompass()
            runCurrent()
            assertEquals(0, location.activeCollectors)
            vm.startLocationTracking()
            runCurrent()
            assertEquals(DeviceFollower.FIX_FILTER_METERS, location.updateDistances.last())
        }

    @Test
    fun `no compass in board mode`() =
        boardTest {
            val vm = viewModel(virtualClock())
            vm.startCompass()
            vm.startLocationTracking()
            runCurrent()
            emit(here)
            runCurrent()
            assertEquals(0, compass.activeCollectors)
        }

    @Test
    fun `no compass or direction at a sample place`() =
        boardTest {
            onSpot()
            val vm = viewModel(virtualClock())
            vm.useSamplePlace(SamplePlace.entries.first())
            vm.startCompass()
            vm.startLocationTracking()
            runCurrent()
            assertEquals(0, compass.activeCollectors)
            assertEquals(emptyMap(), vm.stopDirections.value)
        }

    @Test
    fun `a calibrated compass shows an arrow and a silent one takes it away`() =
        boardTest {
            onSpot()
            val clock = virtualClock()
            val vm = locatedBoard(clock)
            vm.startCompass()
            runCurrent()
            face(heading = 90.0, clock = clock, millis = StopDirectionTracker.ARROW_SETTLE_MILLIS + 200)
            val arrow = assertNotNull(vm.stopDirections.value[north.id])
            assertEquals(-90, arrow.relativeDegrees)

            // No more readings: the arrow goes once they are stale, with nothing else happening.
            advanceTimeBy((StopDirectionTracker.COMPASS_STALE_MILLIS + 600).milliseconds)
            runCurrent()
            assertEquals(emptyMap(), vm.stopDirections.value)
        }

    @Test
    fun `fixes too close together for a move still move the direction`() =
        boardTest {
            onSpot()
            // About 30 m north of [here].
            val close = StopPlace("NSR:StopPlace:close", "Close", latitude = here.latitude + 0.00027, longitude = here.longitude)
            entur.nearby = listOf(close)
            val clock = virtualClock()
            val vm = locatedBoard(clock)
            vm.startCompass()
            runCurrent()
            face(heading = 0.0, clock = clock, millis = StopDirectionTracker.ARROW_SETTLE_MILLIS + 200)
            assertEquals(0, assertNotNull(vm.stopDirections.value[close.id]).relativeDegrees)
            // 19 m east: not a move (no new nearby search), but the direction follows.
            emit(here.copy(longitude = here.longitude + 0.00034))
            runCurrent()
            assertEquals(1, entur.nearbyCalls, "no new nearby search")
            // Now about 32 degrees to the left of straight ahead.
            val relative = assertNotNull(vm.stopDirections.value[close.id]).relativeDegrees
            assertTrue(relative in -36..-28, "relative $relative")
        }
}

package com.example.pulsetransit.ui.viewmodel

import com.example.pulsetransit.data.AppMode
import com.example.pulsetransit.data.SamplePlace
import com.example.pulsetransit.data.onboard.RideQuestion
import com.example.pulsetransit.platform.LocationAccuracy
import com.example.pulsetransit.platform.LocationResult
import com.example.pulsetransit.ui.sensors.MotionAccess
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "On board?", the motion activity and the question it raises (on-spot mode). See [BoardTestBase]. */
@OptIn(ExperimentalCoroutinesApi::class)
class StopBoardOnBoardTest : BoardTestBase() {
    private val here = LocationResult.Fix(59.9111, 10.7528, accuracyMeters = 10.0)

    private fun TestScope.locatedBoard(): StopBoardViewModel {
        settings.mode = AppMode.ON_SPOT
        val vm = viewModel(virtualClock())
        vm.startLocationTracking()
        runCurrent()
        check(location.updates.getValue(LocationAccuracy.PRECISE).tryEmit(here))
        runCurrent()
        return vm
    }

    @Test
    fun `an old cached first fix places the board like any other`() =
        boardTest {
            settings.mode = AppMode.ON_SPOT
            val clock = virtualClock()
            val vm = viewModel(clock)
            vm.startLocationTracking()
            runCurrent()

            // CoreLocation starts with the last fix it has, which may be from well before the app opened.
            val old = here.copy(timeMillis = clock.now().toEpochMilliseconds() - 10 * 60_000L)
            check(location.updates.getValue(LocationAccuracy.PRECISE).tryEmit(old))
            runCurrent()
            assertIs<OnSpotLocation.Located>(vm.uiState.value.location)
        }

    @Test
    fun `on board explains the motion activity once where the platform could still grant it`() =
        boardTest {
            motion.access = MotionAccess.NOT_ASKED
            val vm = locatedBoard()

            vm.openLinePicker()
            assertEquals(RideQuestion.AskMotionAccess, vm.uiState.value.rideQuestion)
            vm.skipMotionAccess()
            runCurrent()
            val picker = assertIs<RideQuestion.OtherLines>(vm.uiState.value.rideQuestion)
            assertTrue(picker.byHand)
            assertTrue(settings.motionAsked)

            vm.declineRide()
            vm.openLinePicker()
            runCurrent()
            assertIs<RideQuestion.OtherLines>(vm.uiState.value.rideQuestion, "not explained again")
        }

    @Test
    fun `on board opens the picker at once where motion is allowed or unavailable`() =
        boardTest {
            motion.access = MotionAccess.UNAVAILABLE
            val vm = locatedBoard()

            vm.openLinePicker()
            runCurrent()
            assertIs<RideQuestion.OtherLines>(vm.uiState.value.rideQuestion)
        }

    @Test
    fun `answering the system prompt starts reading the motion activity`() =
        boardTest {
            motion.access = MotionAccess.NOT_ASKED
            val vm = locatedBoard()
            assertEquals(0, motion.listening)

            vm.openLinePicker()
            motion.access = MotionAccess.GRANTED
            vm.onMotionAccessAnswered()
            runCurrent()
            assertEquals(1, motion.listening)
            assertIs<RideQuestion.OtherLines>(vm.uiState.value.rideQuestion)
        }

    @Test
    fun `the platform saying vehicle asks which line without fast fixes`() =
        boardTest {
            motion.access = MotionAccess.GRANTED
            val vm = locatedBoard()
            assertNull(vm.uiState.value.rideQuestion)

            check(motion.updates.tryEmit(true))
            runCurrent()
            assertNotNull(vm.uiState.value.rideQuestion)
        }

    @Test
    fun `a followed journey knows the line so nothing is asked until it ends`() =
        boardTest {
            motion.access = MotionAccess.GRANTED
            isFollowingJourney = true
            val vm = locatedBoard()

            check(motion.updates.tryEmit(true))
            runCurrent()
            assertNull(vm.uiState.value.rideQuestion)

            isFollowingJourney = false
            check(motion.updates.tryEmit(true))
            runCurrent()
            assertNotNull(vm.uiState.value.rideQuestion)
        }

    @Test
    fun `closing the picker opened by hand declines nothing`() =
        boardTest {
            motion.access = MotionAccess.GRANTED
            val vm = locatedBoard()
            vm.openLinePicker()
            runCurrent()
            vm.declineRide()
            assertNull(vm.uiState.value.rideQuestion)

            check(motion.updates.tryEmit(true))
            runCurrent()
            assertNotNull(vm.uiState.value.rideQuestion, "still asked when a ride is noticed")
        }

    @Test
    fun `the motion activity is read only while following the device with access`() =
        boardTest {
            motion.access = MotionAccess.GRANTED
            val vm = locatedBoard()
            assertEquals(1, motion.listening)

            vm.useSamplePlace(SamplePlace.OSLO_S)
            runCurrent()
            assertEquals(0, motion.listening, "a sample place is not where the device is")
            vm.useDeviceLocation()
            runCurrent()
            assertEquals(1, motion.listening)

            vm.stopLocationTracking()
            runCurrent()
            assertEquals(0, motion.listening)
        }

    @Test
    fun `a wall board never reads it`() =
        boardTest {
            motion.access = MotionAccess.GRANTED
            val vm = viewModel()
            vm.startLocationTracking()
            runCurrent()
            assertEquals(0, motion.listening)
        }
}

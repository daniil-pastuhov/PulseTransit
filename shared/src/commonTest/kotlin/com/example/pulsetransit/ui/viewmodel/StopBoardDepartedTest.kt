package com.example.pulsetransit.ui.viewmodel

import com.example.pulsetransit.data.Sourced
import com.example.pulsetransit.data.TripLeg
import com.example.pulsetransit.data.isoOslo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** What has left goes off the board without a refresh, which can be minutes apart. See [BoardTestBase]. */
@OptIn(ExperimentalCoroutinesApi::class)
class StopBoardDepartedTest : BoardTestBase() {
    private fun StopBoardViewModel.lines() =
        uiState.value.departures
            .single()
            .groups
            .flatMap { it.departures }
            .map { it.line }

    private fun StopBoardViewModel.routes() =
        uiState.value.fastestTrips
            .getValue(oslo.id)
            .map { it.lineName }

    @Test
    fun `departures and routes that have left go off between refreshes`() =
        boardTest {
            val clock = virtualClock()
            val now = clock.now().toEpochMilliseconds()
            settings.refreshInterval = 0
            settings.favoriteStops = listOf(oslo)
            settings.destinations = listOf(oslo.copy(latitude = null, longitude = null))
            entur.departures = { Sourced(listOf(departure("1", "Vestli", now + 60_000), departure("2", "Ljabru", now + 10 * 60_000))) }
            entur.tripOptionsTo = { _, _ ->
                Sourced(listOf(trip("Oslo S").copy(lineName = "1", expectedStartTime = isoOslo(now + 60_000)), trip("Oslo S").copy(lineName = "2", expectedStartTime = isoOslo(now + 10 * 60_000))))
            }
            val vm = viewModel(clock)
            assertEquals(listOf("1", "2"), vm.lines())
            assertEquals(listOf("1", "2"), vm.routes())

            advanceTimeBy(70.seconds)
            runCurrent()
            assertEquals(listOf("1", "2"), vm.lines(), "just leaving")

            advanceTimeBy(40.seconds)
            runCurrent()
            assertEquals(listOf("2"), vm.lines())
            assertEquals(listOf("2"), vm.routes())

            advanceTimeBy(15.minutes)
            runCurrent()
            assertEquals(listOf("2"), vm.lines(), "the last ones stay rather than say nothing is coming")
        }

    @Test
    fun `a route on foot and one whose walk can still wait stay between refreshes`() =
        boardTest {
            val clock = virtualClock()
            val now = clock.now().toEpochMilliseconds()
            settings.refreshInterval = 0
            settings.destinations = listOf(oslo.copy(latitude = null, longitude = null))
            val walk = TripLeg(mode = "foot", durationMinutes = 2, expectedStartTime = isoOslo(now))
            val metro = TripLeg(mode = "metro", lineName = "2", durationMinutes = 4, expectedStartTime = isoOslo(now + 6 * 60_000))
            // Entur starts both at the moment it was asked, though the metro leaves in six minutes.
            val onFoot = trip("Oslo S").copy(lineName = "walk", expectedStartTime = isoOslo(now), legs = listOf(walk))
            val byMetro = trip("Oslo S").copy(lineName = "2", expectedStartTime = isoOslo(now), legs = listOf(walk, metro))
            val later = trip("Oslo S").copy(lineName = "3", expectedStartTime = isoOslo(now + 20 * 60_000))
            entur.tripOptionsTo = { _, _ -> Sourced(listOf(onFoot, byMetro, later)) }
            val vm = viewModel(clock)

            advanceTimeBy(3.minutes)
            runCurrent()
            assertEquals(listOf("walk", "2", "3"), vm.routes())

            advanceTimeBy(2.minutes)
            runCurrent()
            assertEquals(listOf("walk", "3"), vm.routes(), "too late to walk to the metro")
        }
}

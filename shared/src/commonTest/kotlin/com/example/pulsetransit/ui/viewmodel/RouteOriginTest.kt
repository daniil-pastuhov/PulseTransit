package com.example.pulsetransit.ui.viewmodel

import com.example.pulsetransit.data.AppMode
import com.example.pulsetransit.data.StopPlace
import com.example.pulsetransit.platform.LocationAccuracy
import com.example.pulsetransit.ui.viewmodel.StopBoardViewModel.UiState
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** When route search says there is nowhere to route from, instead of waiting for routes. */
class RouteOriginTest {
    @Test
    fun `on the spot routes need a location`() {
        val state = UiState(mode = AppMode.ON_SPOT)

        assertTrue(state.copy(location = OnSpotLocation.PermissionDenied).lacksRouteOrigin)
        assertTrue(state.copy(location = OnSpotLocation.Unavailable).lacksRouteOrigin)
        assertFalse(state.copy(location = OnSpotLocation.Locating(LocationAccuracy.PRECISE)).lacksRouteOrigin, "still on its way")
        assertFalse(state.copy(location = OnSpotLocation.Located(59.91, 10.75, LocationAccuracy.PRECISE)).lacksRouteOrigin)
    }

    @Test
    fun `the wall board routes from a stop or a saved location`() {
        val state = UiState(mode = AppMode.BOARD)

        assertTrue(state.lacksRouteOrigin)
        assertFalse(state.copy(hasSavedLocation = true).lacksRouteOrigin)
        assertFalse(state.copy(favorites = listOf(StopPlace("NSR:StopPlace:59872", "Oslo S"))).lacksRouteOrigin)
    }
}

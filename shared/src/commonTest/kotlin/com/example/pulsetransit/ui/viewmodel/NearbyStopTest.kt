package com.example.pulsetransit.ui.viewmodel

import com.example.pulsetransit.data.StopPlace
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NearbyStopTest {
    private val lat = 59.9111
    private val lon = 10.7528

    // About 1 m of latitude, in degrees.
    private val metre = 1 / 111_195.0

    private fun stopAt(metresNorth: Double) = StopPlace("NSR:StopPlace:1", "Oslo S", latitude = lat + metresNorth * metre, longitude = lon)

    @Test
    fun `a stop that shows as 0 m is here whatever the fix`() {
        val nearby = NearbyStop.near(stopAt(0.4), lat, lon, accuracyMeters = null)
        assertTrue(nearby.isHere)
        assertEquals(0, nearby.distanceMeters)
        assertNull(nearby.shownDistanceMeters)
    }

    @Test
    fun `a stop within the fix's accuracy is here`() {
        assertTrue(NearbyStop.near(stopAt(12.0), lat, lon, accuracyMeters = 15.0).isHere)
        val outside = NearbyStop.near(stopAt(20.0), lat, lon, accuracyMeters = 15.0)
        assertFalse(outside.isHere)
        assertEquals(outside.distanceMeters, outside.shownDistanceMeters)
    }

    @Test
    fun `a rough fix does not put every stop here`() {
        assertTrue(NearbyStop.near(stopAt(40.0), lat, lon, accuracyMeters = 2_000.0).isHere)
        val far = NearbyStop.near(stopAt(300.0), lat, lon, accuracyMeters = 2_000.0)
        assertFalse(far.isHere)
        assertEquals(far.distanceMeters, far.shownDistanceMeters)
    }

    @Test
    fun `a fix without an accuracy puts only a 0 m stop here`() {
        assertFalse(NearbyStop.near(stopAt(5.0), lat, lon, accuracyMeters = null).isHere)
        assertFalse(NearbyStop.near(stopAt(5.0), lat, lon, accuracyMeters = -1.0).isHere)
    }

    @Test
    fun `a stop without coordinates has no distance and is not here`() {
        val nearby = NearbyStop.near(StopPlace("NSR:StopPlace:2", "Nowhere"), lat, lon, accuracyMeters = 10.0)
        assertNull(nearby.distanceMeters)
        assertFalse(nearby.isHere)
    }
}

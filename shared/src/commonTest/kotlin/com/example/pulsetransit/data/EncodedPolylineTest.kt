package com.example.pulsetransit.data

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EncodedPolylineTest {
    private fun assertNear(
        expected: List<Pair<Double, Double>>,
        actual: List<GeoPoint>,
    ) {
        assertEquals(expected.size, actual.size, "$actual")
        expected.zip(actual).forEach { (want, got) ->
            assertTrue(abs(want.first - got.latitude) < 1e-9 && abs(want.second - got.longitude) < 1e-9, "$want != $got")
        }
    }

    @Test
    fun `Google's documented example decodes to its three points`() {
        assertNear(
            listOf(38.5 to -120.2, 40.7 to -120.95, 43.252 to -126.453),
            EncodedPolyline.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@"),
        )
    }

    @Test
    fun `a walk from Entur stays near Majorstuen where it was asked for`() {
        // The last walk of a route to Majorstuen, as Entur's Journey Planner returned it.
        val points = EncodedPolyline.decode("ecxlJouk`A??bA_Cn@iAHM?ADGFKFTH\\DRL|@Ef@[n@")

        assertEquals(14, points.size)
        assertNear(listOf(59.93027 to 10.71464, 59.92955 to 10.71472), listOf(points.first(), points.last()))
        assertTrue(points.all { abs(it.latitude - 59.93) < 0.01 && abs(it.longitude - 10.715) < 0.01 }, "$points")
    }

    @Test
    fun `an empty string has no points`() {
        assertEquals(emptyList(), EncodedPolyline.decode(""))
    }

    @Test
    fun `a cut-off or malformed string keeps the points before the fault`() {
        assertNear(listOf(38.5 to -120.2), EncodedPolyline.decode("_p~iF~ps|U_ulL"))
        assertNear(listOf(38.5 to -120.2), EncodedPolyline.decode("_p~iF~ps|U `ulLnnqC"))
        assertEquals(emptyList(), EncodedPolyline.decode("~~~~~~~~~~~~"))
    }
}

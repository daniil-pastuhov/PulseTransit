package com.example.pulsetransit.data.journey

import com.example.pulsetransit.data.journey.JourneyFixtures.journey
import com.example.pulsetransit.data.journey.JourneyFixtures.liveStops
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JourneyHandoffTest {
    @Test
    fun `the payload carries the journey and what was already shown but not the live stops`() {
        val followed = journey(JourneyTrackingMode.LOCATION, legStops = liveStops(), fired = setOf("walk-0", "depart-1"))

        val received = JourneyHandoff.decode(JourneyHandoff.encode(followed))

        assertEquals(followed.copy(legStops = emptyMap()), received)
    }

    @Test
    fun `the payload leaves out the walks' ways which only their maps draw`() {
        val followed = journey()
        val withWays = followed.copy(trip = followed.trip.copy(legs = followed.trip.legs.map { it.copy(walkPath = "_p~iF~ps|U_ulLnnqC") }))

        val received = JourneyHandoff.decode(JourneyHandoff.encode(withWays))

        assertEquals(followed, received)
    }

    @Test
    fun `the payload stays within what the systems carry`() {
        val payload = JourneyHandoff.encode(journey(legStops = liveStops()))

        assertTrue(payload.encodeToByteArray().size < 8_000, "${payload.length} bytes")
    }

    @Test
    fun `a received journey waits until the board takes it`() {
        val handoff = JourneyHandoff()

        assertTrue(handoff.receive(JourneyHandoff.encode(journey())))
        assertEquals(journey().id, handoff.incoming.value?.id)

        handoff.consume()
        assertNull(handoff.incoming.value)
    }

    @Test
    fun `what is not a followed journey is refused`() {
        val handoff = JourneyHandoff()

        assertFalse(handoff.receive("not a journey"))
        assertFalse(handoff.receive(JourneyHandoff.encode(journey().copy(endedAtMillis = 42))))
        assertNull(handoff.incoming.value)
    }
}

package com.example.pulsetransit.data.journey

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/**
 * A followed journey passed between the user's devices by the system's own handoff (Continue On
 * from Android 17, Handoff on iOS). The device following it offers [encode]'s payload; the device
 * the user continues on gives what it received to [receive], where it waits for the board
 * (`JourneyAlertsViewModel`), which may need to ask for this device's permissions before following.
 *
 * Nothing tells the first device that another took over, so it follows on until the journey ends
 * or is stopped there.
 */
class JourneyHandoff {
    private val _incoming = MutableStateFlow<TrackedJourney?>(null)

    /** A journey handed to this device, until the board has taken it. */
    val incoming: StateFlow<TrackedJourney?> = _incoming.asStateFlow()

    /** Takes a payload from another device; false when it is not a journey still being followed. */
    fun receive(payload: String): Boolean {
        val journey = decode(payload) ?: return false
        _incoming.value = journey
        return true
    }

    fun consume() {
        _incoming.value = null
    }

    companion object {
        /** The payload's name among an Android intent's extras and in an iOS activity's user info. */
        const val KEY = "handoff_journey"

        private val json = Json { ignoreUnknownKeys = true }

        /**
         * [journey] as sent to another device: without the live stops, which the tracker there
         * fetches at once, the faster route on offer and the walks' ways, which only their maps
         * draw, so it stays within what the systems carry (a few kB). The alerts already shown go
         * along, so the other device does not repeat them.
         */
        fun encode(journey: TrackedJourney): String =
            json.encodeToString(
                journey.copy(
                    trip = journey.trip.copy(legs = journey.trip.legs.map { it.copy(walkPath = null) }),
                    legStops = emptyMap(),
                    fasterRoute = null,
                ),
            )

        /** The journey in [payload]; null when it is not one, or one that has ended. */
        fun decode(payload: String): TrackedJourney? =
            runCatching { json.decodeFromString<TrackedJourney>(payload) }
                .getOrNull()
                ?.takeIf { it.endedAtMillis == null }
    }
}

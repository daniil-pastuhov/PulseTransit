package com.example.pulsetransit.di

import com.example.pulsetransit.data.journey.JourneyHandoff
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

/** The iOS app's way to the shared [JourneyHandoff], which lives in Koin. */
object JourneyHandoffIos : KoinComponent {
    /**
     * The user continued another device's journey here (Handoff, with [JourneyHandoff.encode]'s
     * payload); false when [payload] holds none to follow.
     */
    fun continueJourney(payload: String): Boolean = get<JourneyHandoff>().receive(payload)
}

package com.example.pulsetransit.ui.sensors

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** Whether the platform's motion activity may be read. */
enum class MotionAccess {
    /** The device or platform has none (no motion coprocessor, no Play services, the desktop). */
    UNAVAILABLE,

    /** Not granted, and the platform may still ask. On Android also a refusal, which it cannot tell apart. */
    NOT_ASKED,
    GRANTED,
    DENIED,
}

/**
 * Whether the device is in a vehicle, as the platform's motion activity judges it from the
 * accelerometer: Core Motion's "automotive" on iOS, Activity Recognition's "in vehicle" on Android.
 * It needs no location, so it also works underground, and it knows within seconds of the app
 * coming to the front. On-spot mode uses it to ask "Which line are you on?" sooner (see
 * docs/design/on-board.md). An interface so the board's ViewModel runs on the JVM in tests.
 */
interface VehicleMotionSensor {
    /** Read again whenever it matters: the user can change it in the system settings at any time. */
    fun access(): MotionAccess

    /**
     * Emits whether the device is in a vehicle now, while collected (cold), starting with what the
     * platform last judged when it knows. Emits nothing without [MotionAccess.GRANTED].
     */
    fun inVehicle(): Flow<Boolean>
}

/** No motion activity (the desktop, and the iOS UI tests). */
object NoVehicleMotionSensor : VehicleMotionSensor {
    override fun access(): MotionAccess = MotionAccess.UNAVAILABLE

    override fun inVehicle(): Flow<Boolean> = emptyFlow()
}

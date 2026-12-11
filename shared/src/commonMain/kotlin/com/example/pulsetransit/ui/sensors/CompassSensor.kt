package com.example.pulsetransit.ui.sensors

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * One compass reading: where the top of the screen points, as the platform reports it.
 *
 * [headingDegrees] is clockwise from true north (the platform corrects for magnetic declination);
 * [accuracyDegrees] is how far off it may be, null or negative when the platform reports the compass
 * uncalibrated or does not know. Whether to trust it is [StopDirectionTracker]'s decision.
 */
data class CompassReading(
    val headingDegrees: Double,
    val accuracyDegrees: Double?,
    /** When it was read, epoch millis, by the same clock the fixes are timed against. */
    val timeMillis: Long,
)

/**
 * The device's compass, for the direction to a nearby stop in on-spot mode.
 *
 * An interface, like [CameraMotionDetector], so the board's ViewModel runs on the JVM in tests.
 */
interface CompassSensor {
    /**
     * Emits readings while collected. Cold: the sensor runs exactly while the flow is collected.
     * [latitude] and [longitude] are where the device roughly is, for the declination that turns a
     * magnetic heading into a true one.
     */
    fun headings(
        latitude: Double,
        longitude: Double,
    ): Flow<CompassReading>
}

/** No compass (the desktop): no arrow but from a walk's course, and IP fixes have none. */
object NoCompassSensor : CompassSensor {
    override fun headings(
        latitude: Double,
        longitude: Double,
    ): Flow<CompassReading> = emptyFlow()
}

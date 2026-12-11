package com.example.pulsetransit.platform

import kotlinx.coroutines.flow.Flow

/** Device location: one-shot for Settings' "Detect location", and continuous for on-spot mode. */
interface LocationProvider {
    suspend fun currentLocation(accuracy: LocationAccuracy): LocationResult

    /**
     * Follows the device while collected, and stops the platform's location updates when the
     * collection ends (the flow is cold, like `motionEvents()`).
     *
     * Emits a [LocationResult.Fix] for the first location and then each time the device has moved
     * at least [minDistanceMeters], at most about once per [intervalMillis] where the platform
     * takes an interval (Android; CoreLocation delivers as it sees fit). Emits [LocationResult.Unavailable] when the platform reports it
     * cannot locate the device at this accuracy (fixes may still follow), and
     * [LocationResult.PermissionDenied] when access is not granted, after which nothing more comes.
     */
    fun locationUpdates(
        accuracy: LocationAccuracy,
        minDistanceMeters: Float,
        intervalMillis: Long = DEFAULT_UPDATE_INTERVAL_MILLIS,
    ): Flow<LocationResult>

    companion object {
        /** How often updates may come unless a caller asks for more. */
        const val DEFAULT_UPDATE_INTERVAL_MILLIS = 10_000L
    }
}

enum class LocationAccuracy {
    /** Satellite fix: slower, and may fail indoors. */
    PRECISE,

    /** Network or cell based: faster and coarser, the fallback when [PRECISE] fails. */
    APPROXIMATE,
}

sealed interface LocationResult {
    data class Fix(
        val latitude: Double,
        val longitude: Double,
        /** When the platform took the fix, epoch millis; null when it did not say. */
        val timeMillis: Long? = null,
        /** Horizontal accuracy (radius) in metres; null when unknown. */
        val accuracyMeters: Double? = null,
        /** The platform's own ground speed in m/s; null when it has none. */
        val speedMetersPerSecond: Double? = null,
        /** The direction of travel, degrees clockwise from true north; null when the platform has none. */
        val courseDegrees: Double? = null,
        /**
         * How far off [courseDegrees] may be, in degrees; null when the platform does not say (then
         * the course is not trusted, see [com.example.pulsetransit.ui.sensors.StopDirectionTracker]).
         */
        val courseAccuracyDegrees: Double? = null,
    ) : LocationResult

    /** The platform answered, but had no location at this accuracy. */
    data object Unavailable : LocationResult

    /** The user has not granted location access. */
    data object PermissionDenied : LocationResult
}

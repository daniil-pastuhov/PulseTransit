package com.example.pulsetransit.ui.viewmodel

import com.example.pulsetransit.data.StopPlace
import com.example.pulsetransit.data.distanceMeters
import com.example.pulsetransit.platform.LocationAccuracy

/** Where on-spot mode stands in finding the device. */
sealed interface OnSpotLocation {
    /** Not following the device: board mode, or the screen is not showing. */
    data object Idle : OnSpotLocation

    /** Waiting for a first fix at [accuracy]. */
    data class Locating(
        val accuracy: LocationAccuracy,
    ) : OnSpotLocation

    data class Located(
        val latitude: Double,
        val longitude: Double,
        val accuracy: LocationAccuracy,
    ) : OnSpotLocation

    /** Neither a precise nor an approximate fix came; the screen offers a retry. */
    data object Unavailable : OnSpotLocation

    /** Location access is not granted; the screen offers a retry once it is. */
    data object PermissionDenied : OnSpotLocation
}

/**
 * A stop near the device, with its straight-line distance; null when the geocoder gave no
 * coordinates. [isHere] when the device is at the stop (see [near]): the board then shows neither
 * its distance nor a direction, through [shownDistanceMeters].
 */
data class NearbyStop(
    val stop: StopPlace,
    val distanceMeters: Int?,
    val isHere: Boolean = false,
) {
    /** The distance to show beside the stop: none while at it, where "0 m" or "12 m" would only look odd. */
    val shownDistanceMeters: Int? get() = distanceMeters.takeUnless { isHere }

    companion object {
        /**
         * However rough the fix, a stop further than this is not "here": with a rough fix a few
         * hundred metres means little, but saying nothing about every stop would be worse.
         */
        const val HERE_MAX_METERS = 50.0

        /**
         * [stop] seen from [latitude], [longitude] with a fix [accuracyMeters] sure (null: not
         * known). Here when the distance shows as 0 m, or lies within the fix's accuracy and
         * [HERE_MAX_METERS], where the direction to it would be a guess.
         */
        fun near(
            stop: StopPlace,
            latitude: Double,
            longitude: Double,
            accuracyMeters: Double?,
        ): NearbyStop {
            val stopLat = stop.latitude
            val stopLon = stop.longitude
            if (stopLat == null || stopLon == null) return NearbyStop(stop, null)
            val meters = distanceMeters(latitude, longitude, stopLat, stopLon)
            val withinFix = accuracyMeters != null && accuracyMeters >= 0 && meters <= minOf(accuracyMeters, HERE_MAX_METERS)
            return NearbyStop(stop, meters.toInt(), isHere = meters.toInt() == 0 || withinFix)
        }
    }
}

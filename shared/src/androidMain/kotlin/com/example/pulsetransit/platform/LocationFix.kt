package com.example.pulsetransit.platform

import android.location.Location
import android.os.Build

/**
 * A platform [Location] as a [LocationResult.Fix], with its time, accuracy, speed and course when it
 * has them. The course's accuracy exists only from API 26; before that the course is passed on
 * without one, which [com.example.pulsetransit.ui.sensors.StopDirectionTracker] does not trust.
 */
internal fun Location.toFix() =
    LocationResult.Fix(
        latitude = latitude,
        longitude = longitude,
        timeMillis = time.takeIf { it > 0 },
        accuracyMeters = if (hasAccuracy()) accuracy.toDouble() else null,
        speedMetersPerSecond = if (hasSpeed()) speed.toDouble() else null,
        courseDegrees = if (hasBearing()) bearing.toDouble() else null,
        courseAccuracyDegrees =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && hasBearingAccuracy()) bearingAccuracyDegrees.toDouble() else null,
    )

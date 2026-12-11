package com.example.pulsetransit.ui.sensors

import com.example.pulsetransit.data.bearingDegrees
import com.example.pulsetransit.data.distanceMeters
import com.example.pulsetransit.platform.LocationResult
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private const val FULL_TURN = 360.0
private const val HALF_TURN = 180.0
private const val POINTS = 8
private const val SECTOR = FULL_TURN / POINTS

/** [degrees] in [0, 360). */
internal fun normalizedDegrees(degrees: Double): Double = ((degrees % FULL_TURN) + FULL_TURN) % FULL_TURN

/** [degrees] in (-180, 180]: a turn to the right is positive. */
internal fun signedDegrees(degrees: Double): Double {
    val d = normalizedDegrees(degrees)
    return if (d > HALF_TURN) d - FULL_TURN else d
}

/** The smaller angle between two directions, in [0, 180]. */
internal fun degreesApart(
    a: Double,
    b: Double,
): Double = abs(signedDegrees(a - b))

private fun eighth(degrees: Double): Int = ((normalizedDegrees(degrees) + SECTOR / 2) / SECTOR).toInt() % POINTS

/** The eight compass points, for a direction that holds however the phone is held: "north-east". */
enum class CompassPoint {
    NORTH,
    NORTH_EAST,
    EAST,
    SOUTH_EAST,
    SOUTH,
    SOUTH_WEST,
    WEST,
    NORTH_WEST,
    ;

    companion object {
        /** The point nearest [bearingDegrees] (clockwise from true north). */
        fun of(bearingDegrees: Double): CompassPoint = entries[eighth(bearingDegrees)]
    }
}

/** Where an arrow points, in words, for a screen reader: "ahead to the right". */
enum class RelativeDirection {
    AHEAD,
    AHEAD_RIGHT,
    RIGHT,
    BEHIND_RIGHT,
    BEHIND,
    BEHIND_LEFT,
    LEFT,
    AHEAD_LEFT,
    ;

    companion object {
        /** The nearest of the eight to [relativeDegrees], clockwise from the top of the screen. */
        fun of(relativeDegrees: Double): RelativeDirection = entries[eighth(relativeDegrees)]
    }
}

/** What the arrow's heading came from. */
enum class HeadingKind {
    /** The GPS course: the device is moving, and the top of the phone is taken to point along it. */
    COURSE,

    /** The calibrated compass. */
    COMPASS,
}

/** The direction to a nearby stop, as the on-spot board shows it beside the stop's distance. */
sealed interface StopDirection {
    /** The stop's compass point from the device, which is true however the phone is held. */
    val point: CompassPoint

    /** No trustworthy heading: "350 m north-east". */
    data class Toward(
        override val point: CompassPoint,
    ) : StopDirection

    /**
     * A trusted heading: an arrow [relativeDegrees] clockwise from the top of the screen, in
     * (-180, 180], rounded to [StopDirectionTracker.ARROW_STEP_DEGREES].
     */
    data class Arrow(
        val relativeDegrees: Int,
        override val point: CompassPoint,
        val heading: HeadingKind,
    ) : StopDirection {
        val relative: RelativeDirection get() = RelativeDirection.of(relativeDegrees.toDouble())
    }
}

/**
 * Decides what the on-spot board may say about the direction to a stop, so that it never misleads:
 * an arrow only from a heading it can trust, else the compass point, else nothing. Platforms only
 * feed it readings ([onFix], [onCompass]); every rule is here, so both apps behave alike (as
 * [MotionFrameDiff] is for the camera). Not thread-safe: feed and ask it from one thread.
 *
 * The heading, in order of preference:
 * - the GPS course, while the device moves at [MIN_COURSE_SPEED_MPS] or more (it stays in use down
 *   to [KEEP_COURSE_SPEED_MPS]), the platform reports the course within
 *   [MAX_COURSE_ACCURACY_DEGREES] (no accuracy: not trusted), and the fix is under
 *   [COURSE_STALE_MILLIS] old;
 * - the compass, when the platform reports it within [MAX_COMPASS_ACCURACY_DEGREES], its last
 *   reading is under [COMPASS_STALE_MILLIS] old, and it has not been caught disagreeing with a
 *   trusted course by more than [CROSS_CHECK_DISAGREE_DEGREES] (it is trusted again once the two
 *   are within [CROSS_CHECK_AGREE_DEGREES]).
 *
 * An arrow appears only after a heading has been trusted without a break for [ARROW_SETTLE_MILLIS],
 * and goes as soon as it is not, so the board cannot flicker between arrow and word faster than
 * that. Compass readings are smoothed over [COMPASS_SMOOTHING_MILLIS]. A stop nearer than the fix's
 * accuracy radius, or any stop while the fix has no accuracy, gets no direction at all.
 */
class StopDirectionTracker {
    companion object {
        /** Walking pace: from here the course says which way the device is going. */
        const val MIN_COURSE_SPEED_MPS = 1.0

        /** Once in use, the course is kept down to this speed, so a pause in stride does not flip it. */
        const val KEEP_COURSE_SPEED_MPS = 0.8

        /** A course reported less sure than this is not used. */
        const val MAX_COURSE_ACCURACY_DEGREES = 25.0

        /** A course older than this no longer says where the device is going. */
        const val COURSE_STALE_MILLIS = 4_000L

        /** A compass reported less sure than this (or not at all) is uncalibrated. */
        const val MAX_COMPASS_ACCURACY_DEGREES = 20.0

        /** A compass that has said nothing for this long is not used. */
        const val COMPASS_STALE_MILLIS = 2_000L

        /** The time constant the compass readings are smoothed over. */
        const val COMPASS_SMOOTHING_MILLIS = 400.0

        /**
         * Smoothed readings that cancel out this much (a compass swinging wildly) say nothing: the
         * length of the mean unit vector, 1 when every reading agrees.
         */
        const val MIN_COMPASS_AGREEMENT = 0.8

        /** Course and compass further apart than this: the compass is wrong (or the phone is not held along the walk). */
        const val CROSS_CHECK_DISAGREE_DEGREES = 45.0

        /** ...and trusted again once they are this close. */
        const val CROSS_CHECK_AGREE_DEGREES = 30.0

        /** How long a heading must have been trusted before an arrow replaces the word. */
        const val ARROW_SETTLE_MILLIS = 1_500L

        /** The arrow's angle is rounded to this, so tiny changes do not redraw it. */
        const val ARROW_STEP_DEGREES = 2

        private const val RADIANS_PER_DEGREE = PI / HALF_TURN
    }

    private var fix: LocationResult.Fix? = null
    private var fixReceivedAtMillis = 0L
    private var moving = false

    // The smoothed compass, as the mean of unit vectors; null while there is no calibrated reading.
    private var compassSin = 0.0
    private var compassCos = 0.0
    private var compassAtMillis: Long? = null
    private var compassDistrusted = false

    private var trustedSinceMillis: Long? = null

    // When the heading last seen trusted would go stale if nothing new came.
    private var trustedUntilMillis: Long? = null

    /** The newest fix, or null before one (or after [reset]). */
    val latestFix: LocationResult.Fix? get() = fix

    /** A new fix, received at [nowMillis]. */
    fun onFix(
        fix: LocationResult.Fix,
        nowMillis: Long,
    ) {
        this.fix = fix
        fixReceivedAtMillis = nowMillis
        val speed = fix.speedMetersPerSecond
        moving = speed != null && speed >= if (moving) KEEP_COURSE_SPEED_MPS else MIN_COURSE_SPEED_MPS
        crossCheck(nowMillis)
        refresh(nowMillis)
    }

    /** A compass reading, timed by [CompassReading.timeMillis]. */
    fun onCompass(reading: CompassReading) {
        val now = reading.timeMillis
        val accuracy = reading.accuracyDegrees
        if (accuracy == null || accuracy < 0 || accuracy > MAX_COMPASS_ACCURACY_DEGREES) {
            compassAtMillis = null
            refresh(now)
            return
        }
        val radians = normalizedDegrees(reading.headingDegrees) * RADIANS_PER_DEGREE
        val last = compassAtMillis
        if (last == null || now - last > COMPASS_STALE_MILLIS) {
            compassSin = sin(radians)
            compassCos = cos(radians)
        } else {
            val weight = 1 - exp(-(now - last).coerceAtLeast(0) / COMPASS_SMOOTHING_MILLIS)
            compassSin += weight * (sin(radians) - compassSin)
            compassCos += weight * (cos(radians) - compassCos)
        }
        compassAtMillis = now
        crossCheck(now)
        refresh(now)
    }

    /** The compass stopped (the screen showing it went away): its last readings are dropped. */
    fun forgetCompass() {
        compassAtMillis = null
    }

    /** Forgets everything: following stopped, the mode changed, or a sample place is shown. */
    fun reset() {
        fix = null
        moving = false
        compassAtMillis = null
        compassDistrusted = false
        trustedSinceMillis = null
        trustedUntilMillis = null
    }

    /**
     * Whether a heading is trusted at [nowMillis], shown as an arrow or about to be: while it is,
     * the caller should ask again every second or so, since it may go stale without any reading.
     */
    fun hasHeading(nowMillis: Long): Boolean {
        refresh(nowMillis)
        return heading(nowMillis) != null
    }

    /** What to show for a stop at [latitude], [longitude]; null for nothing beyond the distance. */
    @Suppress("ReturnCount") // each return is one way there is less to say
    fun direction(
        latitude: Double,
        longitude: Double,
        nowMillis: Long,
    ): StopDirection? {
        refresh(nowMillis)
        val fix = fix ?: return null
        val accuracy = fix.accuracyMeters?.takeIf { it >= 0 } ?: return null
        if (distanceMeters(fix.latitude, fix.longitude, latitude, longitude) <= accuracy) return null
        val bearing = bearingDegrees(fix.latitude, fix.longitude, latitude, longitude)
        val point = CompassPoint.of(bearing)
        val heading = shownHeading(nowMillis) ?: return StopDirection.Toward(point)
        val relative = (signedDegrees(bearing - heading.first) / ARROW_STEP_DEGREES).roundToInt() * ARROW_STEP_DEGREES
        return StopDirection.Arrow(if (relative == -HALF_TURN.toInt()) HALF_TURN.toInt() else relative, point, heading.second)
    }

    private fun course(now: Long): Double? {
        val fix = fix ?: return null
        val course = fix.courseDegrees ?: return null
        val accuracy = fix.courseAccuracyDegrees ?: return null
        val fresh =
            now - fixReceivedAtMillis <= COURSE_STALE_MILLIS &&
                (fix.timeMillis == null || now - fix.timeMillis <= COURSE_STALE_MILLIS)
        return normalizedDegrees(course).takeIf { moving && fresh && accuracy >= 0 && accuracy <= MAX_COURSE_ACCURACY_DEGREES }
    }

    private fun compass(now: Long): Double? {
        val at = compassAtMillis ?: return null
        if (now - at > COMPASS_STALE_MILLIS || hypot(compassSin, compassCos) < MIN_COMPASS_AGREEMENT) return null
        return normalizedDegrees(atan2(compassSin, compassCos) / RADIANS_PER_DEGREE)
    }

    private fun crossCheck(now: Long) {
        val course = course(now) ?: return
        val compass = compass(now) ?: return
        val apart = degreesApart(course, compass)
        if (apart > CROSS_CHECK_DISAGREE_DEGREES) {
            compassDistrusted = true
        } else if (apart <= CROSS_CHECK_AGREE_DEGREES) {
            compassDistrusted = false
        }
    }

    private fun heading(now: Long): Pair<Double, HeadingKind>? =
        course(now)?.let { it to HeadingKind.COURSE }
            ?: compass(now)?.takeIf { !compassDistrusted }?.let { it to HeadingKind.COMPASS }

    /** The heading once it has settled; null while there is none or it is too new to show. */
    private fun shownHeading(now: Long): Pair<Double, HeadingKind>? {
        val since = trustedSinceMillis ?: return null
        return heading(now)?.takeIf { now - since >= ARROW_SETTLE_MILLIS }
    }

    /** Keeps [trustedSinceMillis]: when the heading became trusted without a break since. */
    private fun refresh(now: Long) {
        val heading = heading(now)
        if (heading == null) {
            trustedSinceMillis = null
            trustedUntilMillis = null
            return
        }
        // Past the time the heading seen last would have gone stale: it lapsed meanwhile, unseen.
        val until = trustedUntilMillis
        if (trustedSinceMillis == null || until == null || now > until) trustedSinceMillis = now
        trustedUntilMillis =
            when (heading.second) {
                HeadingKind.COURSE -> {
                    val taken = fix?.timeMillis ?: fixReceivedAtMillis
                    minOf(fixReceivedAtMillis, taken) + COURSE_STALE_MILLIS
                }
                HeadingKind.COMPASS -> (compassAtMillis ?: now) + COMPASS_STALE_MILLIS
            }
    }
}

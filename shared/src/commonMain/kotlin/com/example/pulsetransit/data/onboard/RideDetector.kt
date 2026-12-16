package com.example.pulsetransit.data.onboard

import com.example.pulsetransit.data.distanceMeters
import com.example.pulsetransit.data.pace.PaceFix
import com.example.pulsetransit.data.pace.WalkingBoutDetector

/**
 * Decides when to ask "Which line are you on?" (on-spot mode). Feed it every fix, oldest first.
 *
 * The device moves like a vehicle once two fixes at least [MIN_FAST_SPAN_MILLIS] apart are both
 * faster than [MIN_VEHICLE_MPS], with nothing slower for [MAX_FAST_GAP_MILLIS] between. The app is
 * not meant for running or cycling, so those are not told apart; "Not on transport" covers them.
 *
 * The platform's motion activity, where the user allowed it ([onVehicleMotion]), says so sooner and
 * also underground, where there are no fixes.
 *
 * It asks once per ride. A ride, for asking, lasts until the user has walked (a bout by
 * [WalkingBoutDetector], which a vehicle crawling in traffic right after moving fast never is).
 * After a decline it asks again only once the user has walked and [ASK_AGAIN_AFTER_DECLINE_MILLIS]
 * have passed, so a car ride asks at most once.
 */
class RideDetector {
    companion object {
        const val MIN_VEHICLE_MPS = 4.0
        const val MIN_FAST_SPAN_MILLIS = 10_000L
        const val MAX_FAST_GAP_MILLIS = 60_000L

        /** A fix less sure than this can fake a vehicle's speed between two fixes. */
        const val MAX_ACCURACY_METERS = 50.0
        const val ASK_AGAIN_AFTER_DECLINE_MILLIS = 15 * 60_000L

        /** Fixes closer in time than this say little about speed; the next one is measured from further back. */
        const val MIN_SPEED_GAP_MILLIS = 5_000L
        private const val MILLIS_PER_SECOND = 1000.0
    }

    private var previous: PaceFix? = null
    private var fastSince: Long? = null
    private var lastFastAt: Long? = null
    private val walking = WalkingBoutDetector()
    private var askedThisRide = false
    private var declinedAt: Long? = null
    private var walkedSinceDecline = false
    private var inVehicle = false

    /** Whether a walk is under way that already counts as one ([WalkingBoutDetector.ongoing]). */
    var isWalking: Boolean = false
        private set

    /** Whether the last fixes move like a vehicle, or the platform says the device is in one. */
    val isMovingLikeVehicle: Boolean
        get() {
            if (inVehicle) return true
            val since = fastSince ?: return false
            val last = lastFastAt ?: return false
            return last - since >= MIN_FAST_SPAN_MILLIS
        }

    /**
     * A first sign of a vehicle: one fast fix, or the platform's word. Enough to look up the lines
     * that fit before asking, so the question opens with them; not enough to ask.
     */
    val mayBeInVehicle: Boolean
        get() = inVehicle || fastSince != null

    /** Whether the question was shown on this ride, or declined. */
    val hasAsked: Boolean
        get() = askedThisRide

    /** The platform's motion activity: whether the device is in a vehicle now. */
    fun onVehicleMotion(inVehicle: Boolean) {
        this.inVehicle = inVehicle
    }

    fun onFix(fix: PaceFix) {
        val accuracy = fix.accuracyMeters
        if (accuracy != null && accuracy in 0.0..MAX_ACCURACY_METERS) trackSpeed(fix)
        walking.add(fix)
        isWalking = walking.ongoing() != null
        if (isWalking) onWalked()
    }

    private fun trackSpeed(fix: PaceFix) {
        // A platform can report 0 for a fix it did not measure the speed of (fused, Wi-Fi), so the
        // speed between fixes counts too.
        val speed = listOfNotNull(fix.speedMetersPerSecond, speedSince(previous, fix)).maxOrNull() ?: 0.0
        val lastFast = lastFastAt
        val gapEnded = lastFast == null || fix.atMillis - lastFast > MAX_FAST_GAP_MILLIS
        if (speed >= MIN_VEHICLE_MPS) {
            if (fastSince == null || gapEnded) fastSince = fix.atMillis
            lastFastAt = fix.atMillis
        } else if (gapEnded) {
            fastSince = null
            lastFastAt = null
        }
        // Measured from a fix far enough back for its speed to mean something.
        val last = previous
        if (last == null || fix.atMillis - last.atMillis !in 0 until MIN_SPEED_GAP_MILLIS) previous = fix
    }

    /** Whether to ask now: moving like a vehicle, not asked on this ride, and not declined lately. */
    fun shouldAsk(nowMillis: Long): Boolean {
        if (!isMovingLikeVehicle || askedThisRide) return false
        val declined = declinedAt ?: return true
        return walkedSinceDecline && nowMillis - declined >= ASK_AGAIN_AFTER_DECLINE_MILLIS
    }

    /** The question was shown (or a ride was started by hand): not again on this ride. */
    fun asked() {
        askedThisRide = true
    }

    /** "Not on transport", or the sheet dismissed. */
    fun declined(nowMillis: Long) {
        askedThisRide = true
        declinedAt = nowMillis
        walkedSinceDecline = false
    }

    /** Forgets the fixes, as when following stops; what was asked or declined is kept. */
    fun resetFixes() {
        previous = null
        fastSince = null
        lastFastAt = null
        isWalking = false
        walking.reset()
    }

    private fun onWalked() {
        askedThisRide = false
        walkedSinceDecline = true
        fastSince = null
        lastFastAt = null
    }

    private fun speedSince(
        from: PaceFix?,
        to: PaceFix,
    ): Double? {
        from ?: return null
        val gap = to.atMillis - from.atMillis
        if (gap < MIN_SPEED_GAP_MILLIS || gap > MAX_FAST_GAP_MILLIS) return null
        // Less the fixes' own uncertainty, so jitter standing still cannot look like a vehicle.
        val uncertainty = ((from.accuracyMeters ?: 0.0) + (to.accuracyMeters ?: 0.0)) / 2
        val meters = distanceMeters(from.latitude, from.longitude, to.latitude, to.longitude) - uncertainty
        return (meters / (gap / MILLIS_PER_SECOND)).coerceAtLeast(0.0)
    }
}

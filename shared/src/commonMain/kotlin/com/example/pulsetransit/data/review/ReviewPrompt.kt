package com.example.pulsetransit.data.review

import com.example.pulsetransit.data.AppMode
import com.example.pulsetransit.data.SettingsRepository
import kotlinx.serialization.Serializable
import kotlin.time.Clock

/** What the app remembers to decide when to ask for a store rating: days, never what was looked at. */
@Serializable
data class ReviewPromptRecord(
    /** The first and the latest day (days since 1970, UTC) the board showed live departures. */
    val firstDay: Long? = null,
    val lastDay: Long? = null,
    /** On how many days it did. */
    val days: Int = 0,
    /** The day the store's rating prompt was last asked for. */
    val askedDay: Long? = null,
)

/**
 * When to ask for a rating: once the app has proved useful, and right after it was useful again.
 * The stores decide whether their prompt really shows and limit it further.
 */
object ReviewPromptRule {
    const val MIN_DAYS_USED = 5
    const val MIN_DAYS_SINCE_FIRST = 7
    const val DAYS_BETWEEN_ASKS = 120

    /** [record] after the board showed live departures on [day]. */
    fun used(
        record: ReviewPromptRecord,
        day: Long,
    ): ReviewPromptRecord = if (record.lastDay == day) record else record.copy(firstDay = record.firstDay ?: day, lastDay = day, days = record.days + 1)

    fun isDue(
        record: ReviewPromptRecord,
        day: Long,
    ): Boolean {
        val first = record.firstDay ?: return false
        // Only on a day the board has already worked: the question follows a success.
        if (record.lastDay != day) return false
        if (record.days < MIN_DAYS_USED || day - first < MIN_DAYS_SINCE_FIRST) return false
        return record.askedDay?.let { day - it >= DAYS_BETWEEN_ASKS } ?: true
    }
}

/**
 * Counts the days the board was of use and says when to ask for a rating ([ReviewPromptRule]). The
 * board's ViewModel reports live departures; each app asks [isDue] a little after it comes to the
 * front, shows the store's prompt and calls [markAsked].
 */
class ReviewPrompter(
    private val settings: SettingsRepository,
    private val clock: Clock = Clock.System,
) {
    /** The day already counted, to leave the settings alone on every refresh after the first. */
    private var countedDay: Long? = null

    fun onLiveDepartures() {
        val day = today()
        if (countedDay == day) return
        countedDay = day
        val record = settings.getReviewPrompt()
        val next = ReviewPromptRule.used(record, day)
        if (next != record) settings.setReviewPrompt(next)
    }

    /** Never on a wall display, where nobody is there to answer. */
    fun isDue(): Boolean {
        val wallDisplay = settings.getAppMode() == AppMode.BOARD && settings.isAlwaysOnEnabled()
        return !wallDisplay && ReviewPromptRule.isDue(settings.getReviewPrompt(), today())
    }

    fun markAsked() = settings.setReviewPrompt(settings.getReviewPrompt().copy(askedDay = today()))

    private fun today(): Long = clock.now().toEpochMilliseconds() / MILLIS_PER_DAY

    private companion object {
        const val MILLIS_PER_DAY = 86_400_000L
    }
}

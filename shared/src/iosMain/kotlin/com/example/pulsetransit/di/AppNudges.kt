package com.example.pulsetransit.di

import com.example.pulsetransit.data.HolidayIcon
import com.example.pulsetransit.data.review.ReviewPrompter
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import kotlin.time.Clock

/** What the Swift app asks the shared rules before it changes its icon or asks for a rating. */
object AppNudges : KoinComponent {
    /** Whether the app icon should be the flag one now: a public holiday, with the setting on. */
    fun holidayIconDue(): Boolean = HolidayIcon.isDue(get(), Clock.System.now().toEpochMilliseconds())

    /** Whether to ask for the App Store's rating prompt now ([ReviewPrompter]). */
    fun reviewPromptDue(): Boolean = get<ReviewPrompter>().isDue()

    /** The rating prompt was asked for; iOS does not say whether it showed. */
    fun reviewPromptAsked() = get<ReviewPrompter>().markAsked()
}

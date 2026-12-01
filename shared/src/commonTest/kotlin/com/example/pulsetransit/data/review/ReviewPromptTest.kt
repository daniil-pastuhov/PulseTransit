package com.example.pulsetransit.data.review

import com.example.pulsetransit.data.AppMode
import com.example.pulsetransit.data.Feedback
import com.example.pulsetransit.ui.viewmodel.FakeSettingsRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

class ReviewPromptTest {
    private class DayClock(
        var day: Long,
    ) : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(day * 86_400_000L + 3_600_000L)
    }

    private val settings = FakeSettingsRepository().apply { mode = AppMode.ON_SPOT }
    private val clock = DayClock(day = 20_000)
    private val prompter = ReviewPrompter(settings, clock)

    private fun useOn(vararg days: Long) =
        days.forEach {
            clock.day = it
            prompter.onLiveDepartures()
        }

    @Test
    fun `a day counts once however often the board refreshes`() {
        useOn(20_000, 20_000, 20_000)
        assertEquals(ReviewPromptRecord(firstDay = 20_000, lastDay = 20_000, days = 1), settings.reviewRecord)
    }

    @Test
    fun `not due before five days of use over a week`() {
        useOn(20_000, 20_001, 20_002, 20_003)
        assertFalse(prompter.isDue())
        // The fifth day of use but only the fifth day since the first.
        useOn(20_004)
        assertFalse(prompter.isDue())
        useOn(20_007)
        assertTrue(prompter.isDue())
    }

    @Test
    fun `not due on a day the board has not shown live departures`() {
        useOn(20_000, 20_001, 20_002, 20_003, 20_007)
        clock.day = 20_008
        assertFalse(prompter.isDue())
    }

    @Test
    fun `asked once and then not again for four months`() {
        useOn(20_000, 20_001, 20_002, 20_003, 20_007)
        prompter.markAsked()
        assertFalse(prompter.isDue())
        useOn(20_100)
        assertFalse(prompter.isDue())
        useOn(20_127)
        assertTrue(prompter.isDue())
    }

    @Test
    fun `never due on an always-on wall display`() {
        useOn(20_000, 20_001, 20_002, 20_003, 20_007)
        settings.mode = AppMode.BOARD
        assertTrue(prompter.isDue())
        settings.setAlwaysOnEnabled(true)
        assertFalse(prompter.isDue())
    }

    @Test
    fun `the feedback link carries the version and device`() {
        // The address is not spelled out here either; see Feedback.email.
        assertEquals(1, Feedback.email.count { it == '@' })
        assertTrue(Feedback.email.endsWith(".com"))
        assertEquals(
            "mailto:${Feedback.email}?subject=PulseTransit%20feedback&body=%0A%0A%0APulseTransit%203.3.6%2C%20Android%2016%2C%20Pixel",
            Feedback.mailto(appVersion = "3.3.6", device = "Android 16, Pixel"),
        )
    }
}

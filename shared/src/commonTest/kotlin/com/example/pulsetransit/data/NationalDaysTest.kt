package com.example.pulsetransit.data

import com.example.pulsetransit.ui.viewmodel.FakeSettingsRepository
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant

class NationalDaysTest {
    private fun millis(iso: String) = Instant.parse(iso).toEpochMilliseconds()

    @Test
    fun `Constitution Day is the only national day of a year`() {
        val found =
            (0 until 365)
                .map { LocalDate.fromEpochDays(LocalDate(2026, 1, 1).toEpochDays() + it) }
                .filter(NorwegianNationalDays::isNationalDay)
        assertEquals(listOf(LocalDate(2026, 5, 17)), found)
    }

    @Test
    fun `the day is Norway's and not UTC's`() {
        // 00:30 on 17 May in Oslo is still 16 May in UTC.
        assertTrue(NorwegianNationalDays.isNationalDay(millis("2026-05-16T22:30:00Z")))
        // 00:30 on 18 May in Oslo is still 17 May in UTC.
        assertFalse(NorwegianNationalDays.isNationalDay(millis("2026-05-17T22:30:00Z")))
    }

    @Test
    fun `the holiday icon is due only on a national day with the setting on`() {
        val settings = FakeSettingsRepository()
        val constitutionDay = millis("2026-05-17T10:00:00Z")
        settings.setHolidayIcon(true)
        assertTrue(HolidayIcon.isDue(settings, constitutionDay))
        assertFalse(HolidayIcon.isDue(settings, millis("2026-12-25T10:00:00Z")))
        settings.setHolidayIcon(false)
        assertFalse(HolidayIcon.isDue(settings, constitutionDay))
    }
}

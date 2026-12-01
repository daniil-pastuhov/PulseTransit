package com.example.pulsetransit.data

import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * The days that are Norway's own, as opposed to the holidays it shares with other countries:
 * Constitution Day. Days are Norway's ([NorwayTimeZone]), wherever the device is.
 */
object NorwegianNationalDays {
    /** Month to day: 17 May, Constitution Day. */
    private val DAYS = listOf(5 to 17)

    fun isNationalDay(date: LocalDate): Boolean = DAYS.any { (month, day) -> date == LocalDate(date.year, month, day) }

    fun isNationalDay(atMillis: Long): Boolean = isNationalDay(Instant.fromEpochMilliseconds(atMillis).toLocalDateTime(NorwayTimeZone).date)
}

/**
 * The app icon with the Norwegian flag, shown on [NorwegianNationalDays] when the setting is on.
 * Each platform swaps its icon by its own means, when the app is used, and asks here whether today
 * calls for it.
 */
object HolidayIcon {
    fun isDue(
        settings: SettingsRepository,
        atMillis: Long,
    ): Boolean = settings.isHolidayIcon() && NorwegianNationalDays.isNationalDay(atMillis)
}

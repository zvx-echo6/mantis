/*
 * Copyright (c) 2026 Meshtastic LLC
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
@file:Suppress("MatchingDeclarationName")

package org.meshtastic.core.common.util

import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSDateFormatterStyle
import platform.Foundation.NSLocale
import platform.Foundation.NSRelativeDateTimeFormatter
import platform.Foundation.countryCode
import platform.Foundation.currentLocale
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.languageCode
import platform.Foundation.localeIdentifier
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days

actual object DateFormatter {
    private fun date(timestampMillis: Long) = NSDate.dateWithTimeIntervalSince1970(timestampMillis / 1000.0)

    private fun format(timestamp: Long, day: NSDateFormatterStyle, time: NSDateFormatterStyle): String =
        NSDateFormatter.localizedStringFromDate(date(timestamp), day, time)

    private fun recent(timestamp: Long): Boolean =
        Clock.System.now().toEpochMilliseconds() - timestamp in 0..1.days.inWholeMilliseconds

    actual fun formatRelativeTime(timestampMillis: Long): String =
        NSRelativeDateTimeFormatter().localizedStringForDate(date(timestampMillis), NSDate())

    actual fun formatDateTime(timestampMillis: Long): String =
        format(timestampMillis, NSDateFormatterMediumStyle, NSDateFormatterShortStyle)

    actual fun formatShortDate(timestampMillis: Long): String =
        if (recent(timestampMillis)) formatTime(timestampMillis) else formatDate(timestampMillis)

    actual fun formatTime(timestampMillis: Long): String =
        format(timestampMillis, NSDateFormatterNoStyle, NSDateFormatterShortStyle)

    actual fun formatTimeWithSeconds(timestampMillis: Long): String =
        format(timestampMillis, NSDateFormatterNoStyle, NSDateFormatterMediumStyle)

    actual fun formatDate(timestampMillis: Long): String =
        format(timestampMillis, NSDateFormatterShortStyle, NSDateFormatterNoStyle)

    actual fun formatDateTimeShort(timestampMillis: Long): String =
        format(timestampMillis, NSDateFormatterShortStyle, NSDateFormatterShortStyle)

    actual fun formatShortTimeOrDateTime(timestampMillis: Long): String =
        if (recent(timestampMillis)) formatTime(timestampMillis) else formatDateTimeShort(timestampMillis)
}

actual fun getSystemMeasurementSystem(): MeasurementSystem = measurementSystemForRegion(currentRegionCode())

actual fun getSystemTemperatureUnit(): TemperatureUnit = temperatureUnitForRegion(currentRegionCode())

actual fun currentLocaleCode(): String = NSLocale.currentLocale.languageCode

actual fun currentRegionCode(): String = NSLocale.currentLocale.countryCode.orEmpty()

actual fun currentLocaleTag(): String = NSLocale.currentLocale.localeIdentifier.substringBefore('@').replace('_', '-')

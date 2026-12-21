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
package org.meshtastic.feature.settings.radio.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readBytes
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSSystemTimeZoneDidChangeNotification
import platform.Foundation.NSTimeZone
import platform.Foundation.abbreviation
import platform.Foundation.secondsFromGMT
import platform.Foundation.systemTimeZone
import kotlin.math.abs

@Composable
actual fun rememberSystemTimeZonePosixString(): String {
    var rule by remember { mutableStateOf(systemTimeZoneRule()) }
    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        val observer = center.addObserverForName(
            NSSystemTimeZoneDidChangeNotification,
            null,
            NSOperationQueue.mainQueue,
        ) { rule = systemTimeZoneRule() }
        onDispose { center.removeObserver(observer) }
    }
    return rule
}

@OptIn(ExperimentalForeignApi::class)
private fun systemTimeZoneRule(): String {
    val zone = NSTimeZone.systemTimeZone
    val data = zone.data
    val bytes = data.bytes?.readBytes(data.length.toInt()) ?: byteArrayOf()
    return timeZoneRule(bytes, zone.abbreviation, zone.secondsFromGMT.toInt())
}

// TZif v2 and later end with an ASCII POSIX rule between newlines (RFC 9636 §3.3.1).
// The radio's tzdef field accepts 64 bytes plus a terminator. Never send a truncated transition rule.
internal fun timeZoneRule(data: ByteArray, abbreviation: String?, secondsEast: Int): String {
    if (data.size >= 44 && data.decodeToString(0, 4) == "TZif" && data[4].toInt().toChar() in '2'..'4' &&
        data.last() == 10.toByte()
    ) {
        val end = data.lastIndex
        val newline = (end - 1 downTo maxOf(5, end - 65)).firstOrNull { data[it] == 10.toByte() }
        if (newline != null && newline + 1 < end && (newline + 1 until end).all { data[it].toInt() in 33..126 }) {
            return data.decodeToString(newline + 1, end)
        }
    }
    // A fixed offset is also valid for a synthetic zone with no transition database.
    val label = abbreviation?.takeIf { it.matches(Regex("[a-zA-Z]{3,6}")) } ?: "UTC"
    val minutes = abs(secondsEast) / 60
    return buildString {
        append(label)
        if (secondsEast > 0) append('-')
        append(minutes / 60)
        if (minutes % 60 != 0) append(":").append((minutes % 60).toString().padStart(2, '0'))
    }
}

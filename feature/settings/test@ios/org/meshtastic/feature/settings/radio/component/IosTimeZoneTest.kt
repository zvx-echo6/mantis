// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.feature.settings.radio.component

import kotlin.test.Test
import kotlin.test.assertEquals

class IosTimeZoneTest {
    private fun tzif(rule: String) = "TZif2".encodeToByteArray() + ByteArray(39) + "\n$rule\n".encodeToByteArray()

    @Test
    fun daylightSavingRulesAreRetained() {
        val mountain = "MST7MDT,M3.2.0,M11.1.0"
        assertEquals(mountain, timeZoneRule(tzif(mountain), "MST", -25200))
    }

    @Test
    fun fixedOffsetsUsePosixSignAndNeverTruncateRules() {
        assertEquals("UTC-5:45", timeZoneRule(byteArrayOf(), "+0545", 20700))
        assertEquals("NST3:30", timeZoneRule(tzif(""), "NST", -12600))
        assertEquals("MST7", timeZoneRule(tzif("X".repeat(65)), "MST", -25200))
        assertEquals("UTC0", timeZoneRule(byteArrayOf(), null, 0))
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.ios.di

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IosBuildConfigProviderTest {
    private fun releaseBundle(build: String = "1") =
        mapOf("CFBundleVersion" to build, "CFBundleShortVersionString" to "0.1.0", "MantisConfiguration" to "Release")

    private fun release(client: String, build: String = "1") = IosBuildConfigProvider(client, releaseBundle(build)::get)

    @Test
    fun firstTestFlightBuildMeetsTheRadioMinimumForClient220() {
        val app = release("2.8.6")
        assertFalse(app.isDebug)
        assertEquals("0.1.0", app.versionName)
        assertEquals(30_806, app.versionCode)
        assertFalse(30_200 > app.versionCode)
    }

    @Test
    fun defaultClientVersionMeetsTheMinimumEvenWithTheFirstAppleBuildNumber() {
        val app = IosBuildConfigProvider(bundleValue = releaseBundle()::get)
        assertFalse(app.isDebug)
        assertEquals("0.1.0", app.versionName)
        assertTrue(app.versionCode >= 30_200)
    }

    @Test
    fun aNewUploadDoesNotChangeWhichRadioVersionsAreSupported() {
        assertEquals(release("2.8.6").versionCode, release("2.8.6", build = "9999").versionCode)
    }

    @Test
    fun radioMinimumAcceptsEqualityAndStillRejectsOlderClients() {
        assertEquals(30_200, release("2.2.0").versionCode)
        assertTrue(30_200 > release("2.1.99").versionCode)
        assertTrue(30_807 > release("2.8.6").versionCode)
    }

    @Test
    fun clientVersionFallbackKeepsDebugAndUnknownVersionsDistinct() {
        val debug = IosBuildConfigProvider("2.8.6-dev") { key -> if (key == "MantisConfiguration") "Debug" else null }
        assertTrue(debug.isDebug)
        assertEquals("2.8.6-dev", debug.versionName)
        assertEquals(30_806, debug.versionCode)
        assertEquals(0, release("unknown").versionCode)
    }
}

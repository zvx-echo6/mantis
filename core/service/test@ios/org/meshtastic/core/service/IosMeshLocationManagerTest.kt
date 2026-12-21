// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.core.service

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.meshtastic.core.repository.Location
import org.meshtastic.core.testing.location.FakeLocationRepository
import org.meshtastic.proto.Position
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class IosMeshLocationManagerTest {
    @Test
    fun acceptedFixesThrottleUpdatesAndStoppingSharingDisablesRestart() = runTest {
        val repository = FakeLocationRepository()
        val manager = IosMeshLocationManager(repository)
        val sent = mutableListOf<Position>()
        manager.start(backgroundScope) {
            sent.add(it)
            sent.size > 1 // Simulate a radio rejecting the first write while it synchronizes.
        }

        suspend fun sendFix(seconds: Long) {
            repository.emitLocation(
                Location(
                    latitude = 43.6,
                    longitude = -116.2,
                    mslAltitudeMeters = 810.0,
                    altitudeMeters = 795.0,
                    bearingDegrees = 90f,
                    speedMetersPerSecond = 10f,
                    timeMillis = seconds * 1_000,
                ),
            )
            runCurrent()
        }

        runCurrent()
        sendFix(100)
        sendFix(101)
        manager.restart()
        runCurrent()
        sendFix(97)
        sendFix(101)
        sendFix(130)
        sendFix(131)
        manager.stop()
        manager.restart()
        runCurrent()
        sendFix(200)

        assertEquals(listOf(100, 101, 131), sent.map { it.time })
        assertEquals(810, sent.last().altitude)
        assertEquals(795, sent.last().altitude_hae)
        assertEquals(36, sent.last().ground_speed)
        assertEquals(9_000_000, sent.last().ground_track)
    }
}

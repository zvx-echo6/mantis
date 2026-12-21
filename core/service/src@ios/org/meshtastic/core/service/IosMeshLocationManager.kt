// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.core.service

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.meshtastic.core.repository.LocationRepository
import org.meshtastic.core.repository.MeshLocationManager
import org.meshtastic.proto.Position

/** Invoked by MeshConnectionManagerImpl only while the user has enabled phone position reporting. */
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class IosMeshLocationManager(private val repository: LocationRepository) : MeshLocationManager {
    private var updates: Job? = null
    private var resume: (() -> Unit)? = null

    override fun start(scope: CoroutineScope, sendPositionFn: suspend (Position) -> Boolean) {
        stop()
        resume = {
            updates = scope.launch {
                var lastAccepted: Long? = null
                repository.getLocations().collect { fix ->
                    val previous = lastAccepted
                    // A cached or out-of-order fix must not replace a newer location on the radio.
                    if (previous != null && fix.timeMillis - previous < MIN_INTERVAL_MS) return@collect
                    val position = phonePosition(
                        latitude = fix.latitude,
                        longitude = fix.longitude,
                        timeMillis = fix.timeMillis,
                        mslAltitudeMeters = fix.mslAltitudeMeters,
                        haeAltitudeMeters = fix.altitudeMeters,
                        speedMetersPerSecond = fix.speedMetersPerSecond,
                        bearingDegrees = fix.bearingDegrees,
                    )
                    if (sendPositionFn(position)) lastAccepted = fix.timeMillis
                }
            }
        }
        restart()
    }

    override fun restart() {
        if (updates?.isActive != true) resume?.invoke()
    }

    override fun stop() {
        resume = null
        updates?.cancel()
        updates = null
    }

    private companion object {
        const val MIN_INTERVAL_MS = 30_000L
    }
}

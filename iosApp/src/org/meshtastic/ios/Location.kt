// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.ios

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.withTimeoutOrNull
import org.meshtastic.core.repository.Location
import org.meshtastic.core.repository.LocationRepository
import org.meshtastic.core.repository.LocationService
import org.meshtastic.core.repository.PhoneLocation
import org.meshtastic.core.repository.PhoneLocationProvider
import org.meshtastic.core.repository.PhoneLocationState
import org.meshtastic.feature.node.compass.CompassHeadingProvider
import org.meshtastic.feature.node.compass.HeadingState
import platform.CoreLocation.CLAccuracyAuthorization
import platform.CoreLocation.CLHeading
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.Foundation.NSDate
import platform.Foundation.timeIntervalSince1970
import platform.darwin.NSObject

private fun CLLocationManager.authorized() = authorizationStatus == kCLAuthorizationStatusAuthorizedWhenInUse ||
    authorizationStatus == kCLAuthorizationStatusAuthorizedAlways

private data class Reading(val granted: Boolean, val precise: Boolean, val fix: Location? = null)

/** Never prompts on subscription. Only the permission UI requests access. */
private fun readings(): Flow<Reading> = callbackFlow {
    val manager = CLLocationManager()
    val observer =
        object : NSObject(), CLLocationManagerDelegateProtocol {
            override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
                val granted = manager.authorized()
                trySend(Reading(granted, false))
                if (granted) manager.startUpdatingLocation() else manager.stopUpdatingLocation()
            }

            override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
                val last = didUpdateLocations.lastOrNull() as? CLLocation ?: return
                if (!manager.authorized() || last.horizontalAccuracy < 0) return
                // Core Location may first deliver a cached position from a previous session.
                val age = NSDate().timeIntervalSince1970 - last.timestamp.timeIntervalSince1970
                if (age !in -5.0..60.0) return
                val precise =
                    manager.accuracyAuthorization == CLAccuracyAuthorization.CLAccuracyAuthorizationFullAccuracy
                val position =
                    last.coordinate.useContents {
                        Location(
                            latitude = latitude,
                            longitude = longitude,
                            altitudeMeters = last.ellipsoidalAltitude.takeIf { last.verticalAccuracy >= 0 },
                            mslAltitudeMeters = last.altitude.takeIf { last.verticalAccuracy >= 0 },
                            accuracyMeters = last.horizontalAccuracy.toFloat(),
                            speedMetersPerSecond = last.speed.takeIf { it >= 0 }?.toFloat(),
                            bearingDegrees = last.course.takeIf { it >= 0 }?.toFloat(),
                            timeMillis = (last.timestamp.timeIntervalSince1970 * 1_000).toLong(),
                        )
                    }
                trySend(Reading(true, precise, position))
            }
        }
    manager.delegate = observer
    observer.locationManagerDidChangeAuthorization(manager)
    awaitClose {
        manager.stopUpdatingLocation()
        if (manager.delegate === observer) manager.delegate = null
    }
}
    .flowOn(Dispatchers.Main.immediate)

@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
class IosLocationRepository : LocationRepository {
    override val receivingLocationUpdates = MutableStateFlow(false)

    // A reduced-accuracy fix must never be rebroadcast with a radio's finer channel precision.
    override fun getLocations(): Flow<Location> = readings()
        .mapNotNull { if (it.precise) it.fix else null }
        .onStart { receivingLocationUpdates.value = true }
        .onCompletion { receivingLocationUpdates.value = false }
}

@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
class IosLocationService : LocationService {
    override suspend fun getCurrentLocation(): Location? = withTimeoutOrNull(10_000) {
        readings().map { it.fix }.filterNotNull().firstOrNull()
    }
}

@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
class IosPhoneLocation : PhoneLocationProvider {
    override fun locationUpdates(): Flow<PhoneLocationState> = readings().map { reading ->
        PhoneLocationState(
            permissionGranted = reading.granted,
            providerEnabled = reading.granted,
            location =
            reading.fix?.let {
                PhoneLocation(
                    latitude = it.latitude,
                    longitude = it.longitude,
                    altitude = it.altitudeMeters,
                    timeMillis = it.timeMillis,
                    mslAltitude = it.mslAltitudeMeters,
                    accuracyM = it.accuracyMeters,
                    speedMps = it.speedMetersPerSecond,
                )
            },
        )
    }
}

@ContributesBinding(AppScope::class)
@SingleIn(AppScope::class)
class IosCompass : CompassHeadingProvider {
    override fun headingUpdates(): Flow<HeadingState> = callbackFlow {
        if (!CLLocationManager.headingAvailable()) {
            trySend(HeadingState(hasSensor = false))
            close()
            return@callbackFlow
        }
        val manager = CLLocationManager()
        val observer =
            object : NSObject(), CLLocationManagerDelegateProtocol {
                override fun locationManager(manager: CLLocationManager, didUpdateHeading: CLHeading) {
                    if (didUpdateHeading.headingAccuracy < 0) return
                    trySend(HeadingState(heading = didUpdateHeading.magneticHeading.toFloat()))
                }
            }
        manager.delegate = observer
        manager.startUpdatingHeading()
        awaitClose {
            manager.stopUpdatingHeading()
            if (manager.delegate === observer) manager.delegate = null
        }
    }
        .flowOn(Dispatchers.Main.immediate)
}

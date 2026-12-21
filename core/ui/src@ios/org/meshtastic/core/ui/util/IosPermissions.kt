// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.core.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import org.meshtastic.core.ble.IosBluetooth
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVAuthorizationStatusNotDetermined
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.requestAccessForMediaType
import platform.CoreBluetooth.CBManagerAuthorizationAllowedAlways
import platform.CoreBluetooth.CBManagerAuthorizationNotDetermined
import platform.CoreLocation.CLAccuracyAuthorization
import platform.CoreLocation.CLLocationManager
import platform.CoreLocation.CLLocationManagerDelegateProtocol
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedAlways
import platform.CoreLocation.kCLAuthorizationStatusAuthorizedWhenInUse
import platform.CoreLocation.kCLAuthorizationStatusNotDetermined
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusNotDetermined
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

@Composable
private fun refreshWhenActive(refresh: () -> Unit) {
    val latest by rememberUpdatedState(refresh)
    DisposableEffect(Unit) {
        val center = NSNotificationCenter.defaultCenter
        val observer = center.addObserverForName(
            UIApplicationDidBecomeActiveNotification,
            null,
            NSOperationQueue.mainQueue,
        ) { latest() }
        latest()
        onDispose { center.removeObserver(observer) }
    }
}

actual val bleScanRequiresLocationServices: Boolean = false

@Composable actual fun isBluetoothDisabled(): Boolean {
    val state by IosBluetooth.state.collectAsState()
    return state.hasPermissions && !state.enabled
}

@Composable actual fun isBluetoothSupported(): Boolean = IosBluetooth.supported.collectAsState().value

@Composable
actual fun rememberBluetoothPermissionState(): PermissionUiState {
    val authorization by IosBluetooth.authorization.collectAsState()
    val supported = isBluetoothSupported()
    refreshWhenActive { IosBluetooth.refresh() }
    val status = when {
        !supported -> PermissionStatus.PERMANENTLY_DENIED
        authorization == CBManagerAuthorizationAllowedAlways -> PermissionStatus.GRANTED
        authorization == CBManagerAuthorizationNotDetermined -> PermissionStatus.NOT_REQUESTED
        else -> PermissionStatus.PERMANENTLY_DENIED
    }
    return PermissionUiState(
        status,
        request = { IosBluetooth.refresh(requestAccess = true) },
        openAppSettings = rememberOpenAppSettings(),
        isAvailable = supported,
    )
}

@Composable actual fun rememberLocationPermissionState(): PermissionUiState = locationPermission(precise = false)

@Composable actual fun rememberPreciseLocationPermissionState(): PermissionUiState = locationPermission(precise = true)

@Composable
private fun locationPermission(precise: Boolean): PermissionUiState {
    val manager = remember { CLLocationManager() }
    var status by remember { mutableStateOf(PermissionStatus.NOT_REQUESTED) }
    fun refresh() {
        status = when (manager.authorizationStatus) {
            kCLAuthorizationStatusNotDetermined -> PermissionStatus.NOT_REQUESTED
            kCLAuthorizationStatusAuthorizedWhenInUse, kCLAuthorizationStatusAuthorizedAlways -> {
                if (precise && manager.accuracyAuthorization != CLAccuracyAuthorization.CLAccuracyAuthorizationFullAccuracy) {
                    PermissionStatus.PERMANENTLY_DENIED
                } else {
                    PermissionStatus.GRANTED
                }
            }
            else -> PermissionStatus.PERMANENTLY_DENIED
        }
    }
    DisposableEffect(manager) {
        val observer = object : NSObject(), CLLocationManagerDelegateProtocol {
            override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) = refresh()
        }
        manager.delegate = observer
        onDispose { if (manager.delegate === observer) manager.delegate = null }
    }
    refreshWhenActive { refresh() }
    return PermissionUiState(status, manager::requestWhenInUseAuthorization, rememberOpenAppSettings())
}

@Composable
actual fun rememberNotificationPermissionState(): PermissionUiState {
    val center = remember { UNUserNotificationCenter.currentNotificationCenter() }
    var status by remember { mutableStateOf(PermissionStatus.NOT_REQUESTED) }
    fun refresh() = center.getNotificationSettingsWithCompletionHandler { settings ->
        val actual = when (settings?.authorizationStatus) {
            UNAuthorizationStatusAuthorized, UNAuthorizationStatusProvisional -> PermissionStatus.GRANTED
            UNAuthorizationStatusNotDetermined -> PermissionStatus.NOT_REQUESTED
            else -> PermissionStatus.PERMANENTLY_DENIED
        }
        dispatch_async(dispatch_get_main_queue()) { status = actual }
    }
    refreshWhenActive { refresh() }
    val options = UNAuthorizationOptionBadge or UNAuthorizationOptionSound or UNAuthorizationOptionAlert
    return PermissionUiState(
        status,
        request = { center.requestAuthorizationWithOptions(options) { _, _ -> refresh() } },
        openAppSettings = rememberOpenAppSettings(),
    )
}

// iOS presents its local network prompt at the first Bonjour browse or local socket connection.
// It exposes no general permission query. Allow the operation and surface the transport result.
@Composable actual fun rememberLocalNetworkPermissionState(): PermissionUiState = grantedPermissionUiState()

@Composable
actual fun rememberCameraPermissionState(): PermissionUiState {
    var status by remember { mutableStateOf(PermissionStatus.NOT_REQUESTED) }
    fun refresh() {
        status = when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
            AVAuthorizationStatusAuthorized -> PermissionStatus.GRANTED
            AVAuthorizationStatusNotDetermined -> PermissionStatus.NOT_REQUESTED
            else -> PermissionStatus.PERMANENTLY_DENIED
        }
    }
    refreshWhenActive { refresh() }
    return PermissionUiState(
        status,
        request = {
            AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) {
                dispatch_async(dispatch_get_main_queue()) { refresh() }
            }
        },
        openAppSettings = rememberOpenAppSettings(),
    )
}

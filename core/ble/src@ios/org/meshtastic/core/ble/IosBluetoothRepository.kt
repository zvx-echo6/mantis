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
package org.meshtastic.core.ble

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.CoreBluetooth.CBCentralManager
import platform.CoreBluetooth.CBCentralManagerDelegateProtocol
import platform.CoreBluetooth.CBCentralManagerOptionShowPowerAlertKey
import platform.CoreBluetooth.CBManager
import platform.CoreBluetooth.CBManagerAuthorizationAllowedAlways
import platform.CoreBluetooth.CBManagerAuthorizationNotDetermined
import platform.CoreBluetooth.CBManagerStatePoweredOn
import platform.CoreBluetooth.CBManagerStateUnsupported
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.uuid.Uuid

/**
 * Kable owns discovery and connections. This delegate only monitors power and authorization.
 * Creating a central can present the system prompt, so wait for an explicit request on first use.
 */
object IosBluetooth {
    private val observed = MutableStateFlow(BluetoothState())
    val state = observed.asStateFlow()
    private val isSupported = MutableStateFlow(true)
    val supported = isSupported.asStateFlow()
    private val authorizationStatus = MutableStateFlow(CBManager.authorization)
    val authorization = authorizationStatus.asStateFlow()
    private val delegate = object : NSObject(), CBCentralManagerDelegateProtocol {
        override fun centralManagerDidUpdateState(central: CBCentralManager) {
            isSupported.value = central.state != CBManagerStateUnsupported
            authorizationStatus.value = CBManager.authorization
            observed.value = BluetoothState(
                hasPermissions = CBManager.authorization == CBManagerAuthorizationAllowedAlways,
                enabled = central.state == CBManagerStatePoweredOn,
            )
        }
    }
    private var monitor: CBCentralManager? = null

    fun refresh(requestAccess: Boolean = false) {
        dispatch_async(dispatch_get_main_queue()) {
            authorizationStatus.value = CBManager.authorization
            if (requestAccess || CBManager.authorization != CBManagerAuthorizationNotDetermined) {
                val existing = monitor
                if (existing != null) {
                    delegate.centralManagerDidUpdateState(existing)
                } else {
                    monitor = CBCentralManager(delegate, null, mapOf(CBCentralManagerOptionShowPowerAlertKey to false))
                }
            }
        }
    }
}

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class IosBluetoothRepository : BluetoothRepository {
    init {
        IosBluetooth.refresh()
    }

    override val isSupported: Boolean get() = IosBluetooth.supported.value
    override val state: StateFlow<BluetoothState> = IosBluetooth.state

    override fun refreshState() = IosBluetooth.refresh()

    override fun isValid(bleAddress: String): Boolean = Uuid.parseOrNull(bleAddress) != null

    // CoreBluetooth has no list of bonded radios and requests the PIN on encrypted GATT access.
    override fun isBonded(address: String): Boolean = false

    override suspend fun bond(device: BleDevice, pin: String?) = Unit
}

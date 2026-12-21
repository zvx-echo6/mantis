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
package org.meshtastic.core.data.radio

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.meshtastic.core.ble.BluetoothRepository
import org.meshtastic.core.ble.iosRadioPeripheral
import org.meshtastic.core.common.BuildConfigProvider
import org.meshtastic.core.common.state.HiddenFeaturesUnlock
import org.meshtastic.core.model.DeviceAddress
import org.meshtastic.core.model.DeviceType
import org.meshtastic.core.model.InterfaceId
import org.meshtastic.core.network.repository.NetworkRepository
import org.meshtastic.core.repository.RadioLink
import org.meshtastic.core.repository.RadioLinks
import org.meshtastic.sdk.TransportIdentity
import org.meshtastic.sdk.TransportSpec
import org.meshtastic.sdk.transport.ble.BleTransport

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class, binding = binding<RadioLinks>())
class IosRadioLinks(
    buildConfigProvider: BuildConfigProvider,
    hiddenFeaturesUnlock: HiddenFeaturesUnlock,
    private val networkRepository: NetworkRepository,
    private val bluetoothRepository: BluetoothRepository,
    pipeline: RadioSessionPipeline,
) : BaseRadioLinks(bluetoothRepository, pipeline) {
    override val supportedDeviceTypes: List<DeviceType> = listOf(DeviceType.BLE, DeviceType.TCP)
    override val mockTransportEnabled: StateFlow<Boolean> =
        if (buildConfigProvider.isDebug) MutableStateFlow(true) else hiddenFeaturesUnlock.unlocked
    override val isReplayTransportAvailable: Boolean = false

    override val isSerialSupported: Boolean = false

    override fun isAddressValid(address: String?): Boolean {
        if (!super.isAddressValid(address)) return false
        val device = DeviceAddress.parse(address) ?: return false
        // Restoring Android preferences can bring a MAC address. CoreBluetooth can only resolve its own UUIDs.
        return device.interfaceId != InterfaceId.BLUETOOTH || bluetoothRepository.isValid(device.identity)
    }

    override fun openBle(address: String, scope: CoroutineScope): RadioLink {
        // Resolve the CoreBluetooth identifier only once Bluetooth is powered on. If the
        // peripheral is temporarily unknown, a subsequent SDK reconnect can try again.
        val transport = lazy {
            BleTransport(
                peripheral = iosRadioPeripheral(address),
                address = address,
                parentContext = scope.coroutineContext,
            )
        }
        return pipeline.link(
            identity = TransportIdentity.of(TransportSpec.Ble(address)),
            ble = true,
            scope = scope,
            provider = { _, _ ->
                awaitBluetooth()
                transport.value
            },
            close = { if (transport.isInitialized()) transport.value.shutdown() },
        )
    }

    override fun openTcp(rest: String, scope: CoroutineScope): RadioLink =
        pipeline.tcpLink(rest, scope, networkRepository)
}

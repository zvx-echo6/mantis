// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.feature.connections

import androidx.lifecycle.ViewModel
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import org.meshtastic.core.ble.BleScanner
import org.meshtastic.core.ble.BluetoothRepository
import org.meshtastic.core.common.state.LaunchOptions
import org.meshtastic.core.di.CoroutineDispatchers
import org.meshtastic.core.network.repository.NetworkRepository
import org.meshtastic.core.repository.RadioController
import org.meshtastic.core.repository.RadioInterfaceService
import org.meshtastic.core.repository.RadioPrefs
import org.meshtastic.core.repository.ServiceRepository
import org.meshtastic.core.repository.UiPrefs
import org.meshtastic.feature.connections.data.PendingFirmwareRecoverySource
import org.meshtastic.feature.connections.data.RecentAddressesSource
import org.meshtastic.feature.connections.model.GetDiscoveredDevicesUseCase

/** CoreBluetooth prompts for pairing when the radio requires it during the shared GATT connection. */
@ViewModelKey(ScannerViewModel::class)
@ContributesIntoMap(AppScope::class, binding<ViewModel>())
@Suppress("LongParameterList")
class IosScannerViewModel(
    serviceRepository: ServiceRepository,
    radioController: RadioController,
    radioInterfaceService: RadioInterfaceService,
    radioPrefs: RadioPrefs,
    recentAddressesDataSource: RecentAddressesSource,
    getDiscoveredDevicesUseCase: GetDiscoveredDevicesUseCase,
    networkRepository: NetworkRepository,
    dispatchers: CoroutineDispatchers,
    uiPrefs: UiPrefs,
    firmwareRecoveryDataSource: PendingFirmwareRecoverySource,
    launchOptions: LaunchOptions,
    bleScanner: BleScanner,
    bluetoothRepository: BluetoothRepository,
) : ScannerViewModel(
    serviceRepository,
    radioController,
    radioInterfaceService,
    radioPrefs,
    recentAddressesDataSource,
    getDiscoveredDevicesUseCase,
    networkRepository,
    dispatchers,
    uiPrefs,
    firmwareRecoveryDataSource,
    launchOptions,
    bleScanner = bleScanner,
    bluetoothSupportedProvider = { bluetoothRepository.isSupported },
    usbSupportedProvider = { false },
)

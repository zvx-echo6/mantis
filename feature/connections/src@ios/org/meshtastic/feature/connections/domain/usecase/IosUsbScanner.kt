// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.feature.connections.domain.usecase

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.meshtastic.feature.connections.model.DeviceListEntry

/** iOS has no serial transport. Emit an empty list so combined discovery can still publish BLE, TCP and demo rows. */
@ContributesBinding(AppScope::class)
class IosUsbScanner : UsbScanner {
    override fun scanUsbDevices(): Flow<List<DeviceListEntry.Usb>> = flowOf(emptyList())
}

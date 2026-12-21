// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.core.ble

import com.juul.kable.toIdentifier
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class IosBleConnectionTest {
    @Test
    fun coreBluetoothIdentifierAndPayloadLimitBelongToThisConnection() = runTest {
        val identifier = "5B1D3C9E-0000-4A11-9F00-112233445566"
        val device = MeshtasticBleDevice(identifier.toIdentifier().toString(), name = "Test radio")
        val peripheral = ConnectedPeripheral()
        val connection =
            KableBleConnection(backgroundScope, BleLoggingConfig.Release, tracksActiveConnection = false) { _, _ ->
                peripheral
            }

        assertEquals(identifier.lowercase(), device.address.lowercase())
        assertNull(connection.maximumWriteValueLength(BleWriteType.WITHOUT_RESPONSE))
        try {
            connection.connect(device)
            assertEquals(244, connection.maximumWriteValueLength(BleWriteType.WITHOUT_RESPONSE))
            assertNull(peripheral.negotiatedMaxWriteLength(0))
        } finally {
            connection.disconnect()
        }
        assertNull(connection.maximumWriteValueLength(BleWriteType.WITHOUT_RESPONSE))
    }
}

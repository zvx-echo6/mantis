// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.core.ble

import com.juul.kable.toIdentifier
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.single
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.seconds

class IosBleConnectionTest {
    @Test
    fun whenTwoRadiosAdvertiseTheSameServiceOnlyTheSelectedCoreBluetoothUuidIsReturned() = runTest {
        val saved = "5B1D3C9E-0000-4A11-9F00-112233445566"
        val service = MeshtasticBleConstants.SERVICE_UUID
        val identifier = saved.toIdentifier()
        val other = "5B1D3C9E-0000-4A11-9F00-112233445567".toIdentifier()
        val scanner =
            KableBleScanner(
                withScanQuota = { scan -> scan() },
                advertisements = { filter ->
                    // Apple's discovery filter takes a service, never a hardware address.
                    assertEquals(KableScanFilter.ServiceUuid(service), filter)
                    flowOf(
                        KableScanResult(other.toString(), "Other radio", null),
                        KableScanResult(identifier.toString(), "Saved radio", null),
                    )
                },
            )

        assertFalse(scanner.addressIsHardware)
        val match = scanner.scan(timeout = 1.seconds, serviceUuid = service, address = saved.lowercase()).single()
        assertEquals(identifier, match.address.toIdentifier())
        assertEquals("Saved radio", match.name)
    }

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

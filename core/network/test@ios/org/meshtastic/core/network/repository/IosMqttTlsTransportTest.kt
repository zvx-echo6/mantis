// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.core.network.repository

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okio.IOException
import org.meshtastic.mqtt.MqttEndpoint

class IosMqttTlsTransportTest {
    @Test
    fun dispatchDataOwnsItsBytesWhenKotlinReleasesTheSourceBuffer() {
        val bytes = byteArrayOf(0x20, 2, 0, 0)
        val copy = bytes.copyMqttData()
        bytes.fill(1)
        assertContentEquals(byteArrayOf(0x20, 2, 0, 0), copy.copyMqttBytes())
    }

    @Test
    fun onlySecureTcpUsesTheAppleTransport() {
        val factory = mqttTransportFactory(null)
        val tls = resolveEndpoint("broker.example", tlsEnabled = true)
        assertIs<IosMqttTlsTransport>(factory.create(tls))
        val tcp = resolveEndpoint("broker.example", tlsEnabled = false)
        assertTrue(factory.supports(tcp))
        assertFalse(factory.create(tcp) is IosMqttTlsTransport)
        val wss = MqttEndpoint.WebSocket("wss://broker.example/mqtt")
        assertTrue(factory.supports(wss))
        assertFalse(factory.create(wss) is IosMqttTlsTransport)
    }

    @Test
    fun plaintextAndInvalidHostsCannotStartAConnection() = runTest {
        val transport = IosMqttTlsTransport()
        assertFailsWith<IllegalArgumentException> { transport.connect(MqttEndpoint.Tcp("broker.example")) }
        assertFailsWith<IllegalArgumentException> {
            transport.connect(MqttEndpoint.Tcp("broker.example\u0000ignored", port = 8883, tls = true))
        }
        assertFalse(transport.isConnected)
        assertFailsWith<IOException> { transport.send(byteArrayOf(1)) }
        assertFailsWith<IOException> { transport.receive() }
        transport.close()
        transport.close()
        assertFalse(transport.isConnected)
    }
}

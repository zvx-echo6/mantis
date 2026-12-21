// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.core.network.repository

import io.ktor.network.tls.TLSConfigBuilder
import org.meshtastic.mqtt.MqttEndpoint
import org.meshtastic.mqtt.MqttTransport
import org.meshtastic.mqtt.MqttTransportFactory
import org.meshtastic.mqtt.plus
import org.meshtastic.mqtt.transport.tcp.TcpTransportFactory
import org.meshtastic.mqtt.transport.ws.WebSocketTransportFactory

// Ktor 3.6.2 openTLSSession on Native throws. Use the MQTT client's transport SPI for this one
// endpoint kind. Keep plain TCP and WebSocket on the original library implementations.
actual fun mqttTransportFactory(tls: (TLSConfigBuilder.() -> Unit)?): MqttTransportFactory =
    AppleMqttTlsFactory + TcpTransportFactory(tls) + WebSocketTransportFactory(tls)

private object AppleMqttTlsFactory : MqttTransportFactory {
    override fun supports(endpoint: MqttEndpoint) = endpoint is MqttEndpoint.Tcp && endpoint.tls

    override fun create(endpoint: MqttEndpoint): MqttTransport {
        require(supports(endpoint))
        return IosMqttTlsTransport()
    }
}

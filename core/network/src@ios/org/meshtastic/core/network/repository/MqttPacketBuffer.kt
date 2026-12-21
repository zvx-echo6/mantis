// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.core.network.repository

import okio.Buffer
import okio.IOException
import org.meshtastic.mqtt.packet.VariableByteInt

// Match MQTTastic's TCP allocation limit. A TLS read can contain part of a packet or several packets.
private const val MAX_BODY_BYTES = 16 * 1024 * 1024

internal fun Buffer.takeMqttPacket(): ByteArray? {
    if (size < 2L) return null
    val lengthBytes = ByteArray(4)
    for (index in lengthBytes.indices) {
        val offset = index + 1L
        if (size <= offset) return null
        lengthBytes[index] = this[offset]
        if (lengthBytes[index].toInt() and 0x80 != 0) continue
        val remaining = VariableByteInt.decode(lengthBytes, 0).value
        if (remaining > MAX_BODY_BYTES) throw IOException("MQTT packet exceeds transport limit")
        val packetSize = offset + 1L + remaining
        return if (size < packetSize) null else readByteArray(packetSize)
    }
    throw IOException("Malformed MQTT remaining length")
}

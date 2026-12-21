// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.core.network.repository

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import okio.Buffer
import okio.IOException

class MqttPacketBufferTest {
    @Test
    fun splitHeaderLengthAndBodyLeaveNoDataBehind() {
        val input = Buffer()
        val packet = byteArrayOf(0x30, 0x80.toByte(), 1) + ByteArray(128) { it.toByte() }
        for ((index, byte) in packet.withIndex()) {
            assertNull(input.takeMqttPacket())
            assertEquals(index.toLong(), input.size)
            input.writeByte(byte.toInt())
        }
        assertContentEquals(packet, input.takeMqttPacket())
        assertEquals(0L, input.size)
    }

    @Test
    fun severalPacketsCanArriveInOneRead() {
        val first = byteArrayOf(0x20, 2, 0, 0)
        val second = byteArrayOf(0xd0.toByte(), 0)
        val input = Buffer().write(first + second)
        assertContentEquals(first, input.takeMqttPacket())
        assertContentEquals(second, input.takeMqttPacket())
        assertNull(input.takeMqttPacket())
    }

    @Test
    fun malformedContinuationIsRejectedAtByteFour() {
        val input = Buffer().writeByte(0x30).write(ByteArray(4) { 0x80.toByte() })
        assertFailsWith<IOException> { input.takeMqttPacket() }
    }

    @Test
    fun excessiveLengthIsRejectedBeforeWaitingForTheBody() {
        // 16 MiB + 1 in the MQTT variable-byte representation.
        val input = Buffer().write(byteArrayOf(0x30, 0x81.toByte(), 0x80.toByte(), 0x80.toByte(), 8))
        assertFailsWith<IOException> { input.takeMqttPacket() }
    }
}

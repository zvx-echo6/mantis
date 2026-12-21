// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.core.database

import kotlinx.coroutines.test.runTest
import okio.FileSystem
import org.meshtastic.core.common.util.nowMillis
import org.meshtastic.core.database.entity.MyNodeEntity
import org.meshtastic.core.database.entity.Packet
import org.meshtastic.core.model.DataPacket
import org.meshtastic.core.model.NodeAddress
import org.meshtastic.proto.PortNum
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class IosOfflineMessageTest {
    @Test
    fun packetAndFullTextIndexSurviveReopeningTheRadioDatabase() = runTest {
        val name = "test-radio-${Uuid.random()}"
        val path = getDatabaseFile(name)
        val contact = "0!aaaa1111"
        val text = "Trailhead at sunrise"
        val node = 42424242

        try {
            // Use the same file builder, migrations and SQLite driver as a connected radio.
            val first = getDatabaseBuilder(name).build()
            try {
                first.nodeInfoDao().setMyNodeInfo(
                    MyNodeEntity(
                        myNodeNum = node,
                        model = null,
                        firmwareVersion = null,
                        minAppVersion = 1,
                        hasWifi = false,
                    ),
                )
                first.packetDao().insert(
                    Packet(
                        uuid = 0L,
                        myNodeNum = node,
                        port_num = PortNum.TEXT_MESSAGE_APP.value,
                        contact_key = contact,
                        received_time = nowMillis,
                        read = false,
                        data = DataPacket(to = NodeAddress.ID_BROADCAST, channel = 0, text = text),
                        messageText = text,
                    ),
                )
            } finally {
                first.close()
            }

            assertTrue(FileSystem.SYSTEM.exists(path))
            val reopened = getDatabaseBuilder(name).build()
            try {
                val dao = reopened.packetDao()
                val match = dao.searchMessagesInConversation("sunrise", contact).single()
                assertEquals(text, match.data.text)
                assertEquals(1, dao.getUnreadCount(contact))
                assertTrue(dao.searchMessages("sunset").isEmpty())
            } finally {
                reopened.close()
            }
        } finally {
            deleteDatabase(name)
        }
        assertFalse(FileSystem.SYSTEM.exists(path))
    }
}

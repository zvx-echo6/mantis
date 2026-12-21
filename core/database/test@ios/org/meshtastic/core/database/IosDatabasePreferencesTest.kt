// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.core.database

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import org.meshtastic.core.common.util.ioDispatcher
import org.meshtastic.core.common.util.iosDataStorePath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.uuid.Uuid

class IosDatabasePreferencesTest {
    @Test
    fun radioAssociationSurvivesReopeningStore() = runTest {
        val name = "test-${Uuid.random()}"
        val key = stringPreferencesKey("radio")
        val path = iosDataStorePath("$name.preferences_pb")
        val first = SupervisorJob()
        val second = SupervisorJob()
        try {
            val store = createDatabaseDataStore(name, CoroutineScope(ioDispatcher + first))
            store.edit { it[key] = "demo" }
            first.cancelAndJoin()
            val reopened = createDatabaseDataStore(name, CoroutineScope(ioDispatcher + second))
            assertEquals("demo", reopened.data.first()[key])
        } finally {
            first.cancelAndJoin()
            second.cancelAndJoin()
            FileSystem.SYSTEM.delete(path)
        }
    }
}

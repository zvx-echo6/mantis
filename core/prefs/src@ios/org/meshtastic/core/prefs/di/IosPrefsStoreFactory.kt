/*
 * Copyright (c) 2026 Meshtastic LLC
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package org.meshtastic.core.prefs.di

import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import org.meshtastic.core.common.util.ioDispatcher
import org.meshtastic.core.common.util.iosDataStorePath
import org.meshtastic.core.prefs.store.PrefsStore
import org.meshtastic.core.prefs.store.asPrefsStore

/** Each filename has a single active DataStore for the lifetime of the graph. */
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class IosPrefsStoreFactory : PrefsStoreFactory {
    private val lock = SynchronizedObject()
    private val stores = mutableMapOf<String, PrefsStore>()
    private val scope = CoroutineScope(ioDispatcher + SupervisorJob())

    override fun create(names: PrefsNames): PrefsStore = synchronized(lock) {
        stores.getOrPut(names.desktop) {
            PreferenceDataStoreFactory.createWithPath(
                corruptionHandler = ReplaceFileCorruptionHandler(produceNewData = { emptyPreferences() }),
                scope = scope,
                produceFile = { iosDataStorePath("${names.desktop}.preferences_pb") },
            ).asPrefsStore()
        }
    }
}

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
package org.meshtastic.feature.map.layers

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.FileSystem
import okio.IOException
import okio.Path.Companion.toPath
import okio.use
import org.meshtastic.core.common.util.ioDispatcher
import org.meshtastic.core.ui.util.rememberOpenFileLauncher

@Composable
actual fun rememberMapLayerPicker(onPick: (PickedMapFile) -> Unit): MapLayerPickerLauncher {
    val callback = rememberUpdatedState(onPick)
    // The Files launcher requests a sandbox copy. Never retain an external security-scoped URL.
    val open = rememberOpenFileLauncher { uri ->
        if (uri?.scheme != "file") return@rememberOpenFileLauncher
        val path = uri.path?.toPath() ?: return@rememberOpenFileLauncher
        callback.value(
            PickedMapFile(
                displayName = path.name,
                extensionOrMime = path.name.substringAfterLast('.', "").ifBlank { null },
                read = { limit ->
                    withContext(ioDispatcher) {
                        try {
                            FileSystem.SYSTEM.source(path).use { source ->
                                val result = Buffer()
                                while (result.size < limit && source.read(result, limit - result.size) > 0) {
                                    // The store requests one extra byte so it can distinguish an oversize import.
                                }
                                result.readByteArray()
                            }
                        } catch (_: IOException) {
                            null
                        }
                    }
                },
            ),
        )
    }
    return MapLayerPickerLauncher { open("*/*") }
}

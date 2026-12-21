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
package org.meshtastic.feature.map.kml

import okio.Buffer
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.openZip
import okio.use
import org.meshtastic.feature.map.layers.MAX_KMZ_INFLATED_BYTES
import org.meshtastic.feature.map.layers.isKmzArchive
import platform.Foundation.NSTemporaryDirectory
import kotlin.uuid.Uuid

private const val MAX_ENTRIES = 4096

actual fun readKmlDocument(bytes: ByteArray): String? {
    if (!bytes.isKmzArchive()) return bytes.decodeToString()
    val entries = readKmz(bytes, MAX_KMZ_INFLATED_BYTES, firstOnly = true) { it.endsWith(".kml", ignoreCase = true) }
    return entries.values.firstOrNull()?.decodeToString()
}

actual fun readKmlArchiveImages(bytes: ByteArray, hrefs: Set<String>, budgetBytes: Long): Map<String, ByteArray> =
    if (hrefs.isEmpty() || !bytes.isKmzArchive()) emptyMap() else readKmz(bytes, budgetBytes, firstOnly = false, hrefs::contains)

/**
 * Okio indexes the central directory and seeks directly to requested entries. Skipped files are never inflated,
 * and an entry name is only used inside the ZIP filesystem. Count the actual bytes read even for a misleading header.
 */
@Suppress("TooGenericExceptionCaught")
private fun readKmz(
    bytes: ByteArray,
    budgetBytes: Long,
    firstOnly: Boolean,
    wanted: (String) -> Boolean,
): Map<String, ByteArray> {
    val fs = FileSystem.SYSTEM
    val input = NSTemporaryDirectory().toPath() / "mantis-${Uuid.random()}.kmz"
    val result = mutableMapOf<String, ByteArray>()
    var remaining = minOf(budgetBytes, MAX_KMZ_INFLATED_BYTES)
    try {
        fs.write(input, mustCreate = true) { write(bytes) }
        fs.openZip(input).use { zip ->
            for (path in zip.listRecursively("/".toPath()).take(MAX_ENTRIES)) {
                val name = path.toString().removePrefix("/")
                if (!wanted(name) || !zip.metadata(path).isRegularFile) continue
                if (remaining <= 0) break
                val data = Buffer()
                zip.source(path).use { source ->
                    while (data.size <= remaining && source.read(data, remaining + 1 - data.size) > 0) {
                        // Read at most one byte past the budget.
                    }
                }
                if (data.size > remaining) break
                remaining -= data.size
                result[name] = data.readByteArray()
                if (firstOnly) break
            }
        }
    } catch (_: Exception) {
        // An incomplete or malformed ZIP must not leave partially parsed overlays on the map.
        return emptyMap()
    } finally {
        fs.delete(input, mustExist = false)
    }
    return result
}

// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.core.common.util

import kotlinx.cinterop.ExperimentalForeignApi
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDomainMask

/** One stable, sandbox-relative location for the iOS preference and radio configuration stores. */
@OptIn(ExperimentalForeignApi::class)
fun iosDataStorePath(fileName: String): Path {
    require(fileName.isNotBlank() && '/' !in fileName && fileName != "." && fileName != "..")
    val support = NSFileManager.defaultManager.URLForDirectory(
        NSApplicationSupportDirectory,
        NSUserDomainMask,
        null,
        true,
        null,
    )
    val directory = requireNotNull(support?.path).toPath() / "datastore"
    FileSystem.SYSTEM.createDirectories(directory)
    return directory / fileName
}

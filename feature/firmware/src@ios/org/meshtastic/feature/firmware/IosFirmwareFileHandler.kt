// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.feature.firmware

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import io.ktor.client.HttpClient
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.contentLength
import io.ktor.http.isSuccess
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.CancellationException
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.openZip
import okio.use
import org.meshtastic.core.common.util.CommonUri
import org.meshtastic.core.model.DeviceHardware
import org.meshtastic.core.repository.FileService
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import kotlin.uuid.Uuid

/** Keep firmware in the sandbox. Only a Files picker selection crosses that boundary. */
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class IosFirmwareFileHandler(private val client: HttpClient, private val files: FileService) : FirmwareFileHandler {
    private val fs = FileSystem.SYSTEM
    private val root = NSTemporaryDirectory().toPath(normalize = true) / "MantisFirmware"

    private fun path(uri: CommonUri): Path? =
        NSURL.URLWithString(uri.toString())?.takeIf { it.isFileURL() }?.path?.toPath(normalize = true)
            ?.takeIf { it.parent == root }

    private suspend fun stage(name: String, write: suspend (BufferedSink) -> Boolean): FirmwareArtifact? {
        fs.createDirectories(root)
        val target = root / Uuid.random().toString()
        var complete = false
        return try {
            if (!fs.sink(target, mustCreate = true).buffer().use { write(it) }) return null
            val url = checkNotNull(NSURL.fileURLWithPath(target.toString()).absoluteString)
            FirmwareArtifact(CommonUri.parse(url), name.substringAfterLast('/'), isTemporary = true).also {
                complete = true
            }
        } finally {
            if (!complete) fs.delete(target)
        }
    }

    override fun cleanupAllTemporaryFiles() {
        fs.deleteRecursively(root)
    }

    override suspend fun deleteFile(file: FirmwareArtifact) {
        if (file.isTemporary) path(file.uri)?.let { fs.delete(it) }
    }

    override suspend fun checkUrlExists(url: String) = client.urlExists(url)

    override suspend fun fetchText(url: String) = client.fetchTextOrNull(url)

    override suspend fun downloadFile(url: String, fileName: String, onProgress: (Float) -> Unit) = attempt {
        stage(fileName) { sink ->
            client.prepareGet(url).execute { response ->
                val total = response.contentLength()
                if (!response.status.isSuccess() || (total != null && total > MAX_FIRMWARE_ZIP_BYTES)) return@execute false
                val channel = response.bodyAsChannel()
                val bytes = ByteArray(DEFAULT_BUFFER_SIZE)
                var received = 0L
                while (true) {
                    val count = channel.readAvailable(bytes, 0, bytes.size)
                    if (count < 0) break
                    received += count
                    require(received <= MAX_FIRMWARE_ZIP_BYTES)
                    sink.write(bytes, 0, count)
                    if (total != null && total > 0L) onProgress(received.toFloat() / total)
                }
                received > 0 && response.incompleteDownloadMessage(received) == null
            }
        }
    }

    override suspend fun getFileSize(file: FirmwareArtifact): Long =
        path(file.uri)?.let { fs.metadataOrNull(it)?.size } ?: 0L

    override suspend fun readBytes(artifact: FirmwareArtifact): ByteArray {
        require(getFileSize(artifact) in 1..MAX_FIRMWARE_ZIP_BYTES)
        return fs.read(requireNotNull(path(artifact.uri))) { readByteArray() }
    }

    override suspend fun importFromUri(uri: CommonUri) = attempt {
        stage(getDisplayName(uri) ?: "firmware.bin") { sink ->
            files.read(uri) { source -> source.copyBounded(sink, MAX_FIRMWARE_ZIP_BYTES) }
        }
    }

    override suspend fun getDisplayName(uri: CommonUri) = uri.pathSegments.lastOrNull()?.takeIf { it.isNotBlank() }

    override suspend fun copyToUri(source: FirmwareArtifact, destinationUri: CommonUri): Long {
        val input = requireNotNull(path(source.uri))
        check(files.write(destinationUri) { output ->
            fs.source(input).buffer().use { it.copyBounded(output, MAX_FIRMWARE_ZIP_BYTES) }
        })
        return getFileSize(source)
    }

    // A Files provider does not prove which removable bootloader volume would receive a maintenance pass.
    override suspend fun isRemovableDestination(destinationUri: CommonUri) = false
    override suspend fun readSiblingText(treeUri: CommonUri, fileName: String): String? = null
    override suspend fun createDocumentInTree(treeUri: CommonUri, fileName: String, mimeType: String): CommonUri? = null
    override suspend fun isDestinationReadable(destinationUri: CommonUri) = false

    override suspend fun extractFirmware(
        uri: CommonUri,
        hardware: DeviceHardware,
        fileExtension: String,
        preferredFilename: String?,
    ): FirmwareArtifact? {
        val zip = importFromUri(uri) ?: return null
        return try {
            extractFirmwareFromZip(zip, hardware, fileExtension, preferredFilename)
        } finally {
            deleteFile(zip)
        }
    }

    override suspend fun extractFirmwareFromZip(
        zipFile: FirmwareArtifact,
        hardware: DeviceHardware,
        fileExtension: String,
        preferredFilename: String?,
    ) = attempt {
        archive(zipFile).use { zip ->
            val candidates = zip.entries().filter {
                isFirmwareEntryMatch(it.toString(), false, hardware.effectiveTarget, fileExtension, preferredFilename)
            }
            val entry = if (preferredFilename != null) candidates.firstOrNull() else candidates.minByOrNull { it.toString().length }
            if (entry == null) return@use null
            stage(entry.name) { sink ->
                zip.source(entry).buffer().use { it.copyBounded(sink, MAX_FIRMWARE_UNCOMPRESSED_BYTES) }
                true
            }
        }
    }

    override suspend fun extractZipEntries(artifact: FirmwareArtifact) = archive(artifact).use { zip ->
        var remaining = MAX_FIRMWARE_UNCOMPRESSED_BYTES
        zip.entries().associate { entry ->
            val output = Buffer()
            zip.source(entry).buffer().use { it.copyBounded(output, remaining) }
            remaining -= output.size
            entry.toString().removePrefix("/") to output.readByteArray()
        }
    }

    private suspend fun archive(file: FirmwareArtifact): FileSystem {
        require(getFileSize(file) in 1..MAX_FIRMWARE_ZIP_BYTES)
        return fs.openZip(requireNotNull(path(file.uri)))
    }

    private fun FileSystem.entries(): List<Path> {
        val paths = listRecursively("/".toPath()).take(MAX_FIRMWARE_ZIP_ENTRIES + 1).toList()
        require(paths.size <= MAX_FIRMWARE_ZIP_ENTRIES)
        return paths.filter { metadata(it).isRegularFile }
    }

    private fun BufferedSource.copyBounded(sink: BufferedSink, maxBytes: Long) {
        val bytes = ByteArray(DEFAULT_BUFFER_SIZE)
        var size = 0L
        while (true) {
            val count = read(bytes)
            if (count < 0) break
            size += count
            require(size <= maxBytes)
            sink.write(bytes, 0, count)
        }
    }

    private suspend fun attempt(block: suspend () -> FirmwareArtifact?): FirmwareArtifact? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
        null
    }

    private companion object {
        const val DEFAULT_BUFFER_SIZE = 8192
    }
}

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
package org.meshtastic.ios.files

import co.touchlab.kermit.Logger
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okio.BufferedSink
import okio.BufferedSource
import okio.FileSystem
import okio.Path.Companion.toPath
import okio.buffer
import okio.use
import org.meshtastic.core.common.util.CommonUri
import org.meshtastic.core.repository.FileService
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowScene
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.coroutines.resume

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class IosFileService : FileService {
    override suspend fun write(uri: CommonUri, block: suspend (BufferedSink) -> Unit): Boolean {
        val filePath = NSURL.URLWithString(uri.toString())?.takeIf { it.isFileURL() }?.path ?: return false
        if (
            filePath.toPath(normalize = true).parent !=
            (NSTemporaryDirectory() + "MantisExports").toPath(normalize = true)
        ) {
            return access(uri) { path ->
                FileSystem.SYSTEM.sink(path.toPath()).buffer().use { sink -> block(sink) }
            }
        }
        return try {
            FileSystem.SYSTEM.sink(filePath.toPath()).buffer().use { sink -> block(sink) }
            exportFile(filePath)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Logger.e { "iOS export staging failed" }
            false
        } finally {
            NSFileManager.defaultManager.removeItemAtPath(filePath, error = null)
        }
    }

    override suspend fun read(uri: CommonUri, block: suspend (BufferedSource) -> Unit): Boolean = access(uri) { path ->
        FileSystem.SYSTEM.source(path.toPath()).buffer().use { source -> block(source) }
    }

    private suspend fun access(uri: CommonUri, block: suspend (String) -> Unit): Boolean {
        val url = NSURL.URLWithString(uri.toString())
        val path = url?.takeIf { it.isFileURL() }?.path ?: return false
        val needsSecurityScope = url.startAccessingSecurityScopedResource()
        return try {
            block(path)
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Logger.e { "iOS file access failed" }
            false
        } finally {
            if (needsSecurityScope) url.stopAccessingSecurityScopedResource()
        }
    }
}

private var activeExportDelegate: ExportPickerDelegate? = null

private class ExportPickerDelegate(private val done: (Boolean) -> Unit) :
    NSObject(),
    UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        activeExportDelegate = null
        done(true)
    }

    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        activeExportDelegate = null
        done(false)
    }
}

private suspend fun exportFile(path: String): Boolean = withContext(Dispatchers.Main) {
    suspendCancellableCoroutine { continuation ->
        val url = NSURL.fileURLWithPath(path)
        val picker = UIDocumentPickerViewController(forExportingURLs = listOf(url), asCopy = true)
        val window = activeWindow()
        val root = window?.rootViewController
        if (root == null || activeExportDelegate != null) {
            continuation.resume(false)
            return@suspendCancellableCoroutine
        }
        var presenter: platform.UIKit.UIViewController = root
        while (presenter.presentedViewController != null) presenter = presenter.presentedViewController!!
        val delegate = ExportPickerDelegate { success -> if (continuation.isActive) continuation.resume(success) }
        activeExportDelegate = delegate
        picker.delegate = delegate
        continuation.invokeOnCancellation {
            dispatch_async(dispatch_get_main_queue()) {
                if (activeExportDelegate === delegate) {
                    activeExportDelegate = null
                    picker.dismissViewControllerAnimated(false, completion = null)
                }
            }
        }
        presenter.presentViewController(picker, animated = true, completion = null)
    }
}

private fun activeWindow(): UIWindow? =
    UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>().firstNotNullOfOrNull {
        it.keyWindow
    }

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
@file:Suppress("TooManyFunctions")
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package org.meshtastic.core.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import com.eygraber.uri.Uri
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.meshtastic.core.common.util.CommonUri
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.create
import platform.Foundation.NSURL
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIWindowScene
import platform.UIKit.UIWindow
import platform.darwin.NSObject
import platform.UIKit.UIActivityViewController
import platform.UIKit.popoverPresentationController
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.UIKit.UIImage
import platform.UIKit.UIPasteboard
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString

@OptIn(ExperimentalComposeUiApi::class)
actual fun createClipEntry(text: String, label: String, sensitive: Boolean): ClipEntry = ClipEntry.withPlainText(text)

actual suspend fun Clipboard.readPlainText(): String? = UIPasteboard.generalPasteboard.string

@Composable actual fun rememberOpenNfcSettings(): () -> Unit = rememberOpenAppSettings()

@Composable actual fun rememberShowToast(): suspend (String) -> Unit = rememberSnackbarToast()

@Composable actual fun rememberShowToastResource(): suspend (StringResource) -> Unit = rememberSnackbarToastResource()

@Composable actual fun rememberOpenMap(): (latitude: Double, longitude: Double, label: String) -> Unit = { lat, lon, label ->
    if (lat in -90.0..90.0 && lon in -180.0..180.0) {
        openUrl("https://maps.apple.com/?ll=$lat,$lon&q=${CommonUri.encode(label)}")
    }
}

@Composable actual fun rememberOpenUrl(): (url: String) -> Unit = { url ->
    if (url.substringBefore(':').lowercase() in setOf("http", "https", "mailto")) openUrl(url)
}

private fun openUrl(value: String) {
    val url = NSURL.URLWithString(value) ?: return
    UIApplication.sharedApplication.openURL(url, emptyMap<Any?, Any?>(), null)
}

@Composable actual fun rememberOpenAppSettings(): () -> Unit = { openUrl(UIApplicationOpenSettingsURLString) }
@Composable actual fun rememberOpenLocationSettings(): () -> Unit = rememberOpenAppSettings()
@Composable actual fun rememberOpenBluetoothSettings(): () -> Unit = rememberOpenAppSettings()
@Composable actual fun rememberOpenWifiSettings(): () -> Unit = rememberOpenAppSettings()

@Composable
actual fun rememberShareText(): (text: String, subject: String) -> Unit = remember {
    { text, subject -> presentShare(listOf(text), subject) }
}

@Composable
actual fun rememberShareTextWithImage(): (text: String, subject: String, image: ImageBitmap) -> Unit = remember {
    { text, subject, image ->
        val skiaImage = Image.makeFromBitmap(image.asSkiaBitmap())
        try {
            val encoded = checkNotNull(skiaImage.encodeToData(EncodedImageFormat.PNG))
            try {
                val bytes = encoded.bytes
                val data = bytes.usePinned { pinned -> NSData.create(bytes = pinned.addressOf(0), length = bytes.size.toULong()) }
                val nativeImage = UIImage(data = data)
                presentShare(listOf(text, nativeImage), subject)
            } finally {
                encoded.close()
            }
        } finally {
            skiaImage.close()
        }
    }
}

actual fun shareSavesImage(): Boolean = false

private fun presentShare(items: List<Any>, subject: String) {
    val window = activeKeyWindow()
    var presenter = window?.rootViewController ?: return
    while (presenter.presentedViewController != null) presenter = presenter.presentedViewController!!
    val controller = UIActivityViewController(items, applicationActivities = null)
    controller.popoverPresentationController?.apply {
        sourceView = presenter.view
        sourceRect = presenter.view.bounds
    }
    presenter.presentViewController(controller, animated = true, completion = null)
}

private const val EXPORT_STAGING_DIRECTORY = "MantisExports"
@Composable
actual fun rememberSaveFileLauncher(onUriReceived: (CommonUri) -> Unit): (defaultFilename: String, mimeType: String) -> Unit = remember(onUriReceived) {
    { defaultFilename, _ ->
        val directory = NSTemporaryDirectory() + EXPORT_STAGING_DIRECTORY + "/"
        NSFileManager.defaultManager.createDirectoryAtPath(directory, withIntermediateDirectories = true, attributes = null, error = null)
        val safeFilename = defaultFilename.substringAfterLast("/").ifBlank { "export.bin" }
        val filePath = directory + NSUUID.UUID().UUIDString + "-" + safeFilename
        NSFileManager.defaultManager.createFileAtPath(filePath, contents = NSData(), attributes = null)
        onUriReceived(Uri.parse(requireNotNull(NSURL.fileURLWithPath(filePath).absoluteString)))
    }
}
@Composable
actual fun rememberOpenFileLauncher(onUriReceived: (CommonUri?) -> Unit): (mimeType: String) -> Unit = remember(onUriReceived) {
    { _ -> presentDocumentPicker(UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeItem), asCopy = true)) { url ->
        onUriReceived(url?.absoluteString?.let(Uri::parse))
    } }
}
@Composable actual fun rememberOpenDocumentTreeLauncher(onTreeUriSelect: (CommonUri?) -> Unit): () -> Unit = { onTreeUriSelect(null) }

private var activeDocumentPickerDelegate: PickerDelegate? = null
private class PickerDelegate(private val completed: (platform.Foundation.NSURL?) -> Unit) : NSObject(), UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
        activeDocumentPickerDelegate = null
        completed(didPickDocumentsAtURLs.firstOrNull() as? platform.Foundation.NSURL)
    }
    override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
        activeDocumentPickerDelegate = null
        completed(null)
    }
}
private fun presentDocumentPicker(picker: UIDocumentPickerViewController, completed: (platform.Foundation.NSURL?) -> Unit) {
    if (activeDocumentPickerDelegate != null) return completed(null)
    val window = activeKeyWindow() ?: run { completed(null); return }
    var presenter = window.rootViewController ?: run { completed(null); return }
    while (presenter.presentedViewController != null) presenter = presenter.presentedViewController!!
    val delegate = PickerDelegate(completed)
    activeDocumentPickerDelegate = delegate
    picker.delegate = delegate
    presenter.presentViewController(picker, animated = true, completion = null)
}
private fun activeKeyWindow(): UIWindow? = UIApplication.sharedApplication.connectedScenes
    .filterIsInstance<UIWindowScene>().firstNotNullOfOrNull { it.keyWindow }

// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import org.meshtastic.core.resources.Res

@Composable
internal actual fun rememberDeviceIllustration(fileName: String): ImageRequest? {
    val context = LocalPlatformContext.current
    return remember(context, fileName) {
        ImageRequest.Builder(context).data(Res.getUri("files/$fileName")).build()
    }
}

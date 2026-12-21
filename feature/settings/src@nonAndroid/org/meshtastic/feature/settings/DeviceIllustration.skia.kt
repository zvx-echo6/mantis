// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import org.meshtastic.core.common.util.safeCatching
import org.meshtastic.core.resources.Res

@Composable
internal actual fun rememberDeviceIllustration(fileName: String): ImageRequest? {
    val context = LocalPlatformContext.current
    return produceState<ImageRequest?>(null, context, fileName) {
        val path = "files/$fileName"
        val data = safeCatching {
            resolveDeviceStyles(Res.readBytes(path).decodeToString()).encodeToByteArray()
        }.getOrElse { Res.getUri(path) }
        value = ImageRequest.Builder(context).data(data).memoryCacheKey(path).build()
    }.value
}

// Skia ignores the stylesheets in the bundled radio diagrams. Resolve their simple class selectors
// in document order. Presentation attributes preserve any inline style overrides on the shapes.
private val classRule = Regex("""(\.cls-\d+(?:,\.cls-\d+)*)\{([^}]+)\}""")
private val shapeClass = Regex("class=\"(cls-[0-9]+)\"")

internal fun resolveDeviceStyles(svg: String): String {
    val styles = mutableMapOf<String, MutableMap<String, String>>()
    for (rule in classRule.findAll(svg.substringBefore("</style>"))) {
        val (selectors, declarations) = rule.destructured
        for (selector in selectors.split(',')) {
            val attributes = styles.getOrPut(selector.removePrefix(".")) { mutableMapOf() }
            for (declaration in declarations.split(';').filter { ':' in it }) {
                attributes[declaration.substringBefore(':')] = declaration.substringAfter(':')
            }
        }
    }
    return shapeClass.replace(svg) { match ->
        val attributes = styles[match.groupValues[1]] ?: return@replace match.value
        attributes.entries.joinToString(" ") { (key, value) -> "$key=\"$value\"" }
    }
}

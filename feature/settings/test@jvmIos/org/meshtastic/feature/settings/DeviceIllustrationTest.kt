// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.feature.settings

import kotlinx.coroutines.test.runTest
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Data
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Surface
import org.jetbrains.skia.svg.SVGDOM
import org.meshtastic.core.resources.Res
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DeviceIllustrationTest {
    @Test
    fun bundledRadioRendersWithDetailsInsteadOfASolidSilhouette() = runTest {
        val xml = Res.readBytes("files/tracker-t1000-e.svg").decodeToString()
        val resolved = resolveDeviceStyles(xml)
        assertFalse(resolved.contains("class=\"cls-"))
        val data = Data.makeFromBytes(resolved.encodeToByteArray())
        val dom = SVGDOM(data)
        val surface = Surface.makeRasterN32Premul(110, 130)
        val bitmap = Bitmap()
        try {
            dom.setContainerSize(110f, 130f)
            surface.canvas.clear(0)
            dom.render(surface.canvas)
            bitmap.allocPixels(ImageInfo.makeN32Premul(110, 130))
            assertTrue(surface.readPixels(bitmap, 0, 0))
            val opaqueColors = mutableSetOf<Int>()
            for (y in 0 until 130) {
                for (x in 0 until 110) {
                    val color = bitmap.getColor(x, y)
                    if (color ushr 24 == 255) opaqueColors += color
                }
            }
            assertTrue(opaqueColors.size >= 3, "The tracker should have a case, buttons and markings")
        } finally {
            bitmap.close()
            surface.close()
            dom.close()
            data.close()
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.feature.map.kml

import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IosKmlDocumentTest {
    // Small deflated ZIP containing doc.kml and two image payloads of three and one bytes.
    private val archive =
        Base64.decode(
            "UEsDBBQAAAAIAAAAlF11GGR3CAAAAAYAAAAHAAAAZG9jLmttbLPJzs3RtwMAUEsDBBQAAAAIAAAAlF0dgLxVBQAAAA" +
            "MAAAAMAAAAaW1hZ2VzLzEucG5nY2RiBgBQSwMEFAAAAAgAAACUXZQrb9UDAAAAAQAAAAwAAABpbWFnZXMvMi5wbmdj" +
            "AQBQSwECFAMUAAAACAAAAJRddRhkdwgAAAAGAAAABwAAAAAAAAAAAAAAgAEAAAAAZG9jLmttbFBLAQIUAxQAAAAIAA" +
            "AAlF0dgLxVBQAAAAMAAAAMAAAAAAAAAAAAAACAAS0AAABpbWFnZXMvMS5wbmdQSwECFAMUAAAACAAAAJRdlCtv1QMA" +
            "AAABAAAADAAAAAAAAAAAAAAAgAFcAAAAaW1hZ2VzLzIucG5nUEsFBgAAAAADAAMAqQAAAIkAAAAAAA==",
        )

    @Test
    fun readsBareAndCompressedKml() {
        assertEquals("<kml/>", readKmlDocument("<kml/>".encodeToByteArray()))
        assertEquals("<kml/>", readKmlDocument(archive))
        assertNull(readKmlDocument(archive.copyOf(20)))
    }

    @Test
    fun onlyLoadsReferencedOverlaysWithinTheInflateBudget() {
        val names = setOf("images/1.png", "images/2.png")
        val limited = readKmlArchiveImages(archive, names, budgetBytes = 3)
        assertEquals(setOf("images/1.png"), limited.keys)
        assertContentEquals(byteArrayOf(1, 2, 3), limited["images/1.png"])
        assertTrue(readKmlArchiveImages(archive, names, budgetBytes = 2).isEmpty())
        assertTrue(readKmlArchiveImages(archive, emptySet(), budgetBytes = 10).isEmpty())
        assertEquals(setOf("images/2.png"), readKmlArchiveImages(archive, setOf("images/2.png"), 1).keys)
    }
}

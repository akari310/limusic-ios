package com.simohypers.limusic.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class DownloadFolderTest {
    @Test
    fun laterIndexLinesWinABareIdForgetsACutLineIsSkipped() {
        val files =
            DownloadFolder.parse(
                "a\tA - x.opus\tcontent://t/tree/1/document/1%2Fa\t100\n" +
                    "b\tB - y.m4a\tcontent://t/tree/1/document/1%2Fb\t200\n" +
                    "a\tA - x.opus\tcontent://t/tree/2/document/2%2Fa\t100\n" +
                    "b\n" +
                    // Cut by a crash: no newline, though every field is there.
                    "c\tC - z.opus\tcontent://t/tree/2/document/2%2Fc\t30",
            )
        assertEquals(listOf("a"), files.keys.toList())
        assertEquals("content://t/tree/2/document/2%2Fa", files.getValue("a").uri)
        assertEquals(100L, files.getValue("a").bytes)
    }

    @Test
    fun flacPictureBlockLayout() {
        val block = java.util.Base64.getDecoder().decode(DownloadFolder.opusCoverTag(byteArrayOf(1, 2, 3), 640, 480))
        val buffer = java.nio.ByteBuffer.wrap(block)
        assertEquals(3, buffer.int)
        val mime = ByteArray(buffer.int).also { buffer.get(it) }
        assertEquals("image/jpeg", String(mime))
        assertEquals(0, buffer.int)
        assertEquals(640, buffer.int)
        assertEquals(480, buffer.int)
        assertEquals(24, buffer.int)
        assertEquals(0, buffer.int)
        assertEquals(3, buffer.int)
        assertEquals(listOf<Byte>(1, 2, 3), ByteArray(3).also { buffer.get(it) }.toList())
        assertFalse(buffer.hasRemaining())
    }
}

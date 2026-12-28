package com.guimi.photoframe.server

import com.guimi.photoframe.data.MediaItem
import com.guimi.photoframe.data.MediaOrientation
import com.guimi.photoframe.data.MediaType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

class MediaDownloadHelperTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun sampleItem(
        id: String = "a1b2c3d4e5f60000",
        fileName: String = "1735312345678_a1b2c3d4e5f60000.jpg",
        originalName: String = "IMG_2048.JPG"
    ) = MediaItem(
        id = id,
        fileName = fileName,
        originalName = originalName,
        mimeType = "image/jpeg",
        mediaType = MediaType.PHOTO,
        width = 3000,
        height = 2000,
        orientation = MediaOrientation.LANDSCAPE,
        durationMs = 0L,
        sizeBytes = 1024L,
        addedAt = 1735312345678L,
        takenAt = 1735312345678L
    )

    @Test
    fun buildSafeDownloadNamePreservesReadableNamesAndBeautifiesGenericOnes() {
        assertEquals("IMG_2048.JPG", MediaDownloadHelper.buildSafeDownloadName(sampleItem(originalName = "IMG_2048.JPG")))
        assertEquals("海边日落.jpg", MediaDownloadHelper.buildSafeDownloadName(sampleItem(originalName = "../海边日落.jpg")))

        val generic = MediaDownloadHelper.buildSafeDownloadName(sampleItem(originalName = "upload.jpg"))
        assertTrue(generic.startsWith("AquaLume_"))
        assertTrue(generic.endsWith("_a1b2c3.jpg"))

        val internal = MediaDownloadHelper.buildSafeDownloadName(
            sampleItem(originalName = "1735312345678_a1b2c3d4e5f60000.jpg")
        )
        assertTrue(internal.startsWith("AquaLume_"))
    }

    @Test
    fun buildContentDispositionEncodesChineseAndProvidesAsciiFallback() {
        val header = MediaDownloadHelper.buildContentDisposition("海边合影 01.jpg")
        assertTrue(header.startsWith("attachment; filename=\""))
        assertTrue(header.contains("filename*=UTF-8''"))
        assertTrue(header.contains("%20"))
        assertFalse(header.contains("+"))
    }

    @Test
    fun writeStoredZipRoundTripsMultipleFilesWithDuplicateAndChineseNames() {
        val f1 = tempFolder.newFile("p1.jpg").apply { writeBytes("JPEG_BYTES_ONE_12345".toByteArray()) }
        val f2 = tempFolder.newFile("p2.jpg").apply { writeBytes("JPEG_BYTES_TWO_67890".toByteArray()) }
        val f3 = tempFolder.newFile("p3.mp4").apply { writeBytes("MP4_VIDEO_PAYLOAD_ABC".toByteArray()) }

        val out = ByteArrayOutputStream()
        MediaDownloadHelper.writeStoredZip(
            listOf(
                "IMG_001.jpg" to f1,
                "img_001.jpg" to f2,
                "家庭聚会.mp4" to f3
            ),
            out
        )

        val unpacked = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray()), StandardCharsets.UTF_8).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                unpacked[entry.name] = zis.readBytes()
                zis.closeEntry()
            }
        }

        assertEquals(3, unpacked.size)
        assertArrayEquals(f1.readBytes(), unpacked["IMG_001.jpg"])
        assertArrayEquals(f2.readBytes(), unpacked["img_001 (2).jpg"])
        assertArrayEquals(f3.readBytes(), unpacked["家庭聚会.mp4"])
    }

    @Test
    fun parseRequestedIdsHandlesFormJsonAndQuery() {
        val (all1, ids1) = MediaDownloadHelper.parseRequestedIds(
            rawBody = "ids=abc%2Cdef%2Cabc",
            contentType = "application/x-www-form-urlencoded",
            query = emptyMap()
        )
        assertFalse(all1)
        assertEquals(listOf("abc", "def"), ids1)

        val (all2, ids2) = MediaDownloadHelper.parseRequestedIds(
            rawBody = """{"ids":["x1","x2"]}""",
            contentType = "application/json",
            query = emptyMap()
        )
        assertFalse(all2)
        assertEquals(listOf("x1", "x2"), ids2)

        val (all3, _) = MediaDownloadHelper.parseRequestedIds(
            rawBody = "all=1",
            contentType = "application/x-www-form-urlencoded",
            query = emptyMap()
        )
        assertTrue(all3)
    }

    @Test
    fun chunkedOutputStreamProducesValidHttpChunkFraming() {
        val raw = ByteArrayOutputStream()
        val chunked = HttpChunkedOutputStream(raw, chunkBufferSize = 4)
        chunked.write("HelloWorld".toByteArray(StandardCharsets.US_ASCII))
        chunked.finish()
        assertEquals(
            "4\r\nHell\r\n4\r\noWor\r\n2\r\nld\r\n0\r\n\r\n",
            raw.toString(StandardCharsets.US_ASCII.name())
        )
    }
}

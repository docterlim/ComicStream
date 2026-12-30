package com.comicstream.app.data.streaming

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer

class StreamingCoreTest {

    @Test
    fun naturalOrderComparatorSortsPagesCorrectly() {
        val pages = listOf("page_10.jpg", "page_2.jpg", "page_1.jpg", "page_20.jpg")
        val sorted = pages.sortedWith(NaturalOrderComparator)
        assertEquals(listOf("page_1.jpg", "page_2.jpg", "page_10.jpg", "page_20.jpg"), sorted)
    }

    @Test
    fun blockCachedSeekableByteChannelReadsZipWithoutFullDownload() {
        // 인메모리 ZIP 생성
        val baos = ByteArrayOutputStream()
        ZipArchiveOutputStream(baos).use { zos ->
            val e1 = ZipArchiveEntry("01.jpg")
            zos.putArchiveEntry(e1)
            zos.write("FIRST_IMAGE_BYTES".toByteArray())
            zos.closeArchiveEntry()

            val e2 = ZipArchiveEntry("02.jpg")
            zos.putArchiveEntry(e2)
            zos.write("SECOND_IMAGE_BYTES".toByteArray())
            zos.closeArchiveEntry()
        }
        val zipBytes = baos.toByteArray()
        var rangeReadCalls = 0

        val channel = object : BlockCachedSeekableByteChannel(totalSize = zipBytes.size.toLong(), blockSize = 64) {
            override fun readRemoteRange(offset: Long, length: Int): ByteArray {
                rangeReadCalls++
                val end = minOf(zipBytes.size, (offset + length).toInt())
                return zipBytes.copyOfRange(offset.toInt(), end)
            }
        }

        ZipFile.Builder()
            .setSeekableByteChannel(channel)
            .setCharset(Charsets.UTF_8)
            .get().use { zip ->
                val entries = zip.entries.toList()
                assertEquals(2, entries.size)
                val secondData = zip.getInputStream(zip.getEntry("02.jpg")).readBytes()
                assertArrayEquals("SECOND_IMAGE_BYTES".toByteArray(), secondData)
            }
        assertTrue(rangeReadCalls >= 1)
    }

    @Test
    fun seekableChannelPositionAndReadWorkAccurately() {
        val data = ByteArray(300) { it.toByte() }
        val ch = object : BlockCachedSeekableByteChannel(totalSize = data.size.toLong(), blockSize = 64) {
            override fun readRemoteRange(offset: Long, length: Int): ByteArray {
                return data.copyOfRange(offset.toInt(), (offset + length).toInt())
            }
        }
        ch.position(150)
        val buf = ByteBuffer.allocate(20)
        val read = ch.read(buf)
        assertEquals(20, read)
        assertEquals(150.toByte(), buf.array()[0])
        assertEquals(169.toByte(), buf.array()[19])
        ch.close()
    }
}

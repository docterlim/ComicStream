package com.comicstream.app.data.streaming

import com.comicstream.app.domain.model.RemoteEntry
import com.comicstream.app.domain.model.SortField
import com.comicstream.app.domain.model.SortOrder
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
    fun sortRemoteEntriesSupportsNameDateSizeWithFoldersFirst() {
        val entries = listOf(
            RemoteEntry("b.zip", "/b.zip", isDirectory = false, size = 300, modifiedTime = 1000L),
            RemoteEntry("a.zip", "/a.zip", isDirectory = false, size = 100, modifiedTime = 3000L),
            RemoteEntry("dir_z", "/dir_z", isDirectory = true, size = 0, modifiedTime = 500L),
            RemoteEntry("dir_a", "/dir_a", isDirectory = true, size = 0, modifiedTime = 2000L)
        )

        val byNameAsc = sortRemoteEntries(entries, SortField.NAME, SortOrder.ASC)
        assertEquals(listOf("dir_a", "dir_z", "a.zip", "b.zip"), byNameAsc.map { it.name })

        val byDateDesc = sortRemoteEntries(entries, SortField.DATE, SortOrder.DESC)
        assertEquals(listOf("dir_a", "dir_z", "a.zip", "b.zip"), byDateDesc.map { it.name })

        val bySizeDesc = sortRemoteEntries(entries, SortField.SIZE, SortOrder.DESC)
        assertEquals(listOf("dir_a", "dir_z", "b.zip", "a.zip"), bySizeDesc.map { it.name })
    }

    @Test
    fun hangulIndexHelperExtractsChosungAndAlphabet() {
        assertEquals("ㅇ", HangulIndexHelper.extractIndexKey("원피스_108권.zip"))
        assertEquals("ㄱ", HangulIndexHelper.extractIndexKey("귀멸의칼날.cbz"))
        assertEquals("ㄱ", HangulIndexHelper.extractIndexKey("꼬마버스.zip"))
        assertEquals("S", HangulIndexHelper.extractIndexKey("slam_dunk.zip"))
        assertEquals("#", HangulIndexHelper.extractIndexKey("001_prologue.zip"))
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

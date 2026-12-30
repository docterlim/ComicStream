package com.comicstream.app.data.streaming

import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.NonWritableChannelException
import java.nio.channels.SeekableByteChannel
import java.util.LinkedHashMap

/**
 * 원격 파일 스트리밍 시 네트워크 왕복(RTT)을 최소화하기 위한
 * Read-Ahead 블록 캐시 기반 SeekableByteChannel 추상 클래스.
 */
abstract class BlockCachedSeekableByteChannel(
    private val totalSize: Long,
    private val blockSize: Int = 128 * 1024, // 128 KB
    private val maxCachedBlocks: Int = 32     // 최대 4 MB 메모리 블록 캐시
) : SeekableByteChannel {

    private var currentPosition: Long = 0L
    @Volatile
    private var open: Boolean = true
    private val lock = Any()

    private val blockCache = object : LinkedHashMap<Long, ByteArray>(maxCachedBlocks + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ByteArray>?): Boolean {
            return size > maxCachedBlocks
        }
    }

    protected abstract fun readRemoteRange(offset: Long, length: Int): ByteArray

    override fun read(dst: ByteBuffer): Int = synchronized(lock) {
        if (!open) throw ClosedChannelException()
        if (currentPosition >= totalSize) return -1
        if (!dst.hasRemaining()) return 0

        var totalCopied = 0
        while (dst.hasRemaining() && currentPosition < totalSize) {
            val blockIndex = currentPosition / blockSize
            val blockOffset = (currentPosition % blockSize).toInt()
            val blockData = getOrFetchBlock(blockIndex) ?: break

            val availableInBlock = blockData.size - blockOffset
            if (availableInBlock <= 0) break

            val toCopy = minOf(dst.remaining(), availableInBlock)
            dst.put(blockData, blockOffset, toCopy)
            currentPosition += toCopy
            totalCopied += toCopy
        }

        return if (totalCopied == 0 && currentPosition >= totalSize) -1 else totalCopied
    }

    private fun getOrFetchBlock(blockIndex: Long): ByteArray? {
        blockCache[blockIndex]?.let { return it }

        val startOffset = blockIndex * blockSize
        if (startOffset >= totalSize) return null
        val fetchLen = minOf(blockSize.toLong(), totalSize - startOffset).toInt()
        val fetched = readRemoteRange(startOffset, fetchLen)
        if (fetched.isNotEmpty()) {
            blockCache[blockIndex] = fetched
        }
        return fetched
    }

    override fun position(): Long = synchronized(lock) { currentPosition }

    override fun position(newPosition: Long): SeekableByteChannel = synchronized(lock) {
        if (!open) throw ClosedChannelException()
        require(newPosition >= 0L) { "Negative position: $newPosition" }
        currentPosition = newPosition
        this
    }

    override fun size(): Long = totalSize

    override fun isOpen(): Boolean = open

    override fun close() {
        synchronized(lock) {
            open = false
            blockCache.clear()
        }
    }

    override fun write(src: ByteBuffer): Int = throw NonWritableChannelException()

    override fun truncate(size: Long): SeekableByteChannel = throw NonWritableChannelException()
}

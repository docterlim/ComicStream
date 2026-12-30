package com.comicstream.app.data.remote

import com.comicstream.app.domain.model.RemoteEntry
import com.comicstream.app.domain.model.ServerConfig
import java.io.Closeable
import java.nio.channels.SeekableByteChannel

interface RemoteClient : Closeable {
    val config: ServerConfig
    suspend fun connect()
    suspend fun testConnection(): Result<String>
    suspend fun listDirectory(path: String): List<RemoteEntry>
    suspend fun openSeekableChannel(path: String, fileSize: Long): SeekableByteChannel
    suspend fun readBytes(path: String): ByteArray
    fun isConnected(): Boolean
}

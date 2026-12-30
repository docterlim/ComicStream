package com.comicstream.app.data.remote

import com.comicstream.app.data.streaming.BlockCachedSeekableByteChannel
import com.comicstream.app.data.streaming.NaturalOrderComparator
import com.comicstream.app.domain.model.RemoteEntry
import com.comicstream.app.domain.model.ServerConfig
import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.channels.SeekableByteChannel
import java.util.Properties

class SftpRemoteClient(override val config: ServerConfig) : RemoteClient {

    private var session: Session? = null
    private var channelSftp: ChannelSftp? = null
    private val mutex = Mutex()
    private val ioLock = Any()

    override fun isConnected(): Boolean {
        return session?.isConnected == true && channelSftp?.isConnected == true
    }

    override suspend fun connect() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (isConnected()) return@withLock
            disconnectInternal()

            val jsch = JSch()
            val newSession = jsch.getSession(config.username, config.host, config.port).apply {
                setPassword(config.password)
                val props = Properties().apply {
                    put("StrictHostKeyChecking", "no")
                    put("PreferredAuthentications", "password,keyboard-interactive,publickey")
                }
                setConfig(props)
                timeout = 15_000
            }
            newSession.connect(15_000)

            val sftp = newSession.openChannel("sftp") as ChannelSftp
            sftp.connect(15_000)
            runCatching {
                sftp.setFilenameEncoding(config.encoding)
            }

            session = newSession
            channelSftp = sftp
        }
    }

    override suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            connect()
            val sftp = channelSftp ?: error("SFTP 채널 초기화 실패")
            val targetPath = config.initialPath.ifBlank { "/" }
            val attrs = sftp.stat(targetPath)
            if (!attrs.isDir) {
                error("지정한 초기 경로가 디렉터리가 아닙니다: $targetPath")
            }
            "SFTP 연결 성공 (${config.host}:${config.port})"
        }.also {
            close()
        }
    }

    override suspend fun listDirectory(path: String): List<RemoteEntry> = withContext(Dispatchers.IO) {
        connect()
        val sftp = channelSftp ?: error("SFTP 연결되지 않음")
        val normalized = path.ifBlank { "/" }

        val rawEntries = synchronized(ioLock) {
            @Suppress("UNCHECKED_CAST")
            sftp.ls(normalized) as java.util.Vector<ChannelSftp.LsEntry>
        }

        val entries = rawEntries.mapNotNull { entry ->
            val name = entry.filename
            if (name == "." || name == "..") return@mapNotNull null
            val isDir = entry.attrs.isDir
            val fullPath = if (normalized.endsWith("/")) "$normalized$name" else "$normalized/$name"
            RemoteEntry(
                name = name,
                path = fullPath,
                isDirectory = isDir,
                size = entry.attrs.size,
                modifiedTime = entry.attrs.mTime * 1000L
            )
        }

        entries.sortedWith { a, b ->
            if (a.isDirectory != b.isDirectory) {
                if (a.isDirectory) -1 else 1
            } else {
                NaturalOrderComparator.compare(a.name, b.name)
            }
        }
    }

    override suspend fun openSeekableChannel(path: String, fileSize: Long): SeekableByteChannel =
        withContext(Dispatchers.IO) {
            connect()
            val sftp = channelSftp ?: error("SFTP 연결되지 않음")
            val actualSize = if (fileSize > 0L) fileSize else synchronized(ioLock) { sftp.stat(path).size }

            object : BlockCachedSeekableByteChannel(totalSize = actualSize) {
                override fun readRemoteRange(offset: Long, length: Int): ByteArray {
                    synchronized(ioLock) {
                        if (!isConnected()) {
                            // 동기 재연결 시도
                            session?.disconnect()
                            val jsch = JSch()
                            val s = jsch.getSession(config.username, config.host, config.port).apply {
                                setPassword(config.password)
                                setConfig(Properties().apply { put("StrictHostKeyChecking", "no") })
                                timeout = 15_000
                            }
                            s.connect(15_000)
                            val c = s.openChannel("sftp") as ChannelSftp
                            c.connect(15_000)
                            runCatching { c.setFilenameEncoding(config.encoding) }
                            session = s
                            channelSftp = c
                        }
                        val activeSftp = channelSftp ?: error("SFTP 연결 끊김")
                        activeSftp.get(path, null, offset).use { input ->
                            val buffer = ByteArray(length)
                            var totalRead = 0
                            while (totalRead < length) {
                                val read = input.read(buffer, totalRead, length - totalRead)
                                if (read == -1) break
                                totalRead += read
                            }
                            return if (totalRead == length) buffer else buffer.copyOf(totalRead)
                        }
                    }
                }
            }
        }

    override suspend fun readBytes(path: String): ByteArray = withContext(Dispatchers.IO) {
        connect()
        val sftp = channelSftp ?: error("SFTP 연결되지 않음")
        synchronized(ioLock) {
            sftp.get(path).use { input ->
                val out = ByteArrayOutputStream()
                input.copyTo(out)
                out.toByteArray()
            }
        }
    }

    private fun disconnectInternal() {
        runCatching { channelSftp?.disconnect() }
        runCatching { session?.disconnect() }
        channelSftp = null
        session = null
    }

    override fun close() {
        synchronized(ioLock) {
            disconnectInternal()
        }
    }
}

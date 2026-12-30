package com.comicstream.app.data.remote

import com.comicstream.app.data.streaming.BlockCachedSeekableByteChannel
import com.comicstream.app.data.streaming.NaturalOrderComparator
import com.comicstream.app.domain.model.ProtocolType
import com.comicstream.app.domain.model.RemoteEntry
import com.comicstream.app.domain.model.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import java.io.ByteArrayOutputStream
import java.nio.channels.SeekableByteChannel

class FtpRemoteClient(override val config: ServerConfig) : RemoteClient {

    private var ftpClient: FTPClient? = null
    private val mutex = Mutex()
    private val ioLock = Any()

    override fun isConnected(): Boolean = ftpClient?.isConnected == true

    override suspend fun connect() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (isConnected()) {
                val alive = runCatching { ftpClient?.sendNoOp() == true }.getOrDefault(false)
                if (alive) return@withLock
            }
            connectBlocking()
        }
    }

    private fun connectBlocking() {
        disconnectInternal()
        val client = if (config.protocol == ProtocolType.FTPS) {
            FTPSClient(false)
        } else {
            FTPClient()
        }
        client.controlEncoding = config.encoding
        client.connectTimeout = 15_000
        client.defaultTimeout = 15_000
        client.connect(config.host, config.port)

        if (!FTPReply.isPositiveCompletion(client.replyCode)) {
            client.disconnect()
            error("FTP 서버 연결 거부 (코드: ${client.replyCode})")
        }

        if (!client.login(config.username, config.password)) {
            client.disconnect()
            error("FTP 로그인 실패: 아이디 또는 비밀번호를 확인하세요.")
        }

        if (config.protocol == ProtocolType.FTPS && client is FTPSClient) {
            runCatching {
                client.execPBSZ(0)
                client.execPROT("P")
            }
        }

        client.setFileType(FTP.BINARY_FILE_TYPE)
        if (config.passiveMode) {
            client.enterLocalPassiveMode()
        } else {
            client.enterLocalActiveMode()
        }
        client.soTimeout = 20_000
        ftpClient = client
    }

    override suspend fun testConnection(): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            connect()
            val client = ftpClient ?: error("FTP 연결 실패")
            val targetPath = config.initialPath.ifBlank { "/" }
            if (!client.changeWorkingDirectory(targetPath)) {
                error("초기 경로 접근 실패: $targetPath")
            }
            val restSupported = runCatching {
                val reply = client.rest("0")
                FTPReply.isPositiveIntermediate(reply) || FTPReply.isPositiveCompletion(reply)
            }.getOrDefault(false)

            val restNote = if (restSupported) "부분 읽기(REST) 지원" else "REST 미지원(순차 읽기 권장)"
            "${config.protocol.label} 연결 성공 ($restNote)"
        }.also {
            close()
        }
    }

    override suspend fun listDirectory(path: String): List<RemoteEntry> = withContext(Dispatchers.IO) {
        connect()
        val client = ftpClient ?: error("FTP 연결되지 않음")
        val normalized = path.ifBlank { "/" }

        val files = synchronized(ioLock) {
            client.listFiles(normalized)
        }

        val entries = files.mapNotNull { file ->
            val name = file.name ?: return@mapNotNull null
            if (name == "." || name == "..") return@mapNotNull null
            val fullPath = if (normalized.endsWith("/")) "$normalized$name" else "$normalized/$name"
            RemoteEntry(
                name = name,
                path = fullPath,
                isDirectory = file.isDirectory,
                size = file.size,
                modifiedTime = file.timestamp?.timeInMillis ?: 0L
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
            val client = ftpClient ?: error("FTP 연결되지 않음")
            val actualSize = if (fileSize > 0L) fileSize else synchronized(ioLock) {
                client.mlistFile(path)?.size ?: client.listFiles(path).firstOrNull()?.size ?: 0L
            }

            object : BlockCachedSeekableByteChannel(
                totalSize = actualSize,
                blockSize = 256 * 1024 // FTP 데이터 소켓 오버헤드 감소를 위해 256KB 블록 사용
            ) {
                override fun readRemoteRange(offset: Long, length: Int): ByteArray {
                    synchronized(ioLock) {
                        if (!isConnected()) {
                            connectBlocking()
                        }
                        val activeClient = ftpClient ?: error("FTP 연결 끊김")
                        activeClient.setRestartOffset(offset)
                        val stream = activeClient.retrieveFileStream(path)
                            ?: error("FTP 스트림 열기 실패 (오프셋: $offset, 응답: ${activeClient.replyString})")

                        val buffer = ByteArray(length)
                        var totalRead = 0
                        try {
                            while (totalRead < length) {
                                val read = stream.read(buffer, totalRead, length - totalRead)
                                if (read == -1) break
                                totalRead += read
                            }
                        } finally {
                            runCatching { stream.close() }
                            // REST 중간 중단 시 서버 응답 정리
                            runCatching { activeClient.completePendingCommand() }
                        }
                        return if (totalRead == length) buffer else buffer.copyOf(totalRead)
                    }
                }
            }
        }

    override suspend fun readBytes(path: String): ByteArray = withContext(Dispatchers.IO) {
        connect()
        val client = ftpClient ?: error("FTP 연결되지 않음")
        synchronized(ioLock) {
            val out = ByteArrayOutputStream()
            val ok = client.retrieveFile(path, out)
            if (!ok) error("FTP 파일 읽기 실패: ${client.replyString}")
            out.toByteArray()
        }
    }

    private fun disconnectInternal() {
        runCatching {
            if (ftpClient?.isConnected == true) {
                ftpClient?.logout()
                ftpClient?.disconnect()
            }
        }
        ftpClient = null
    }

    override fun close() {
        synchronized(ioLock) {
            disconnectInternal()
        }
    }
}

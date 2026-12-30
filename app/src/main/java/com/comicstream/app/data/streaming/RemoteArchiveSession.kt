package com.comicstream.app.data.streaming

import com.comicstream.app.data.remote.RemoteClient
import com.comicstream.app.domain.model.ProtocolType
import com.comicstream.app.data.remote.FtpRemoteClient
import com.comicstream.app.data.remote.SftpRemoteClient
import com.comicstream.app.domain.model.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipFile
import java.io.Closeable
import java.nio.channels.SeekableByteChannel
import java.nio.charset.Charset

object RemoteClientFactory {
    fun create(config: ServerConfig): RemoteClient {
        return when (config.protocol) {
            ProtocolType.SFTP -> SftpRemoteClient(config)
            ProtocolType.FTP, ProtocolType.FTPS -> FtpRemoteClient(config)
        }
    }
}

/**
 * 원격 ZIP/CBZ 파일을 다운로드하지 않고 SeekableByteChannel로 열어
 * 목차 파싱 및 개별 페이지 바이트 추출을 수행하는 세션 클래스.
 */
class RemoteArchiveSession private constructor(
    private val channel: SeekableByteChannel,
    private val zipFile: ZipFile,
    val entries: List<ZipArchiveEntry>
) : Closeable {

    val pageCount: Int get() = entries.size

    suspend fun readPageBytes(pageIndex: Int): ByteArray = withContext(Dispatchers.IO) {
        val entry = entries.getOrNull(pageIndex) ?: error("잘못된 페이지 인덱스: $pageIndex")
        zipFile.getInputStream(entry).use { input ->
            input.readBytes()
        }
    }

    override fun close() {
        runCatching { zipFile.close() }
        runCatching { channel.close() }
    }

    companion object {
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")

        suspend fun open(
            client: RemoteClient,
            remotePath: String,
            fileSize: Long,
            encoding: String
        ): RemoteArchiveSession = withContext(Dispatchers.IO) {
            val channel = client.openSeekableChannel(remotePath, fileSize)
            try {
                val charset = runCatching { Charset.forName(encoding) }.getOrDefault(Charsets.UTF_8)
                val zipFile = ZipFile.Builder()
                    .setSeekableByteChannel(channel)
                    .setCharset(charset)
                    .setUseUnicodeExtraFields(true)
                    .get()

                val imageEntries = zipFile.entries.toList()
                    .filter { entry ->
                        !entry.isDirectory &&
                            entry.name.substringAfterLast('.', "").lowercase() in IMAGE_EXTENSIONS &&
                            !entry.name.contains("__MACOSX")
                    }
                    .sortedWith { a, b -> NaturalOrderComparator.compare(a.name, b.name) }

                RemoteArchiveSession(channel, zipFile, imageEntries)
            } catch (e: Throwable) {
                runCatching { channel.close() }
                throw e
            }
        }
    }
}

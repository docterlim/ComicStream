package com.comicstream.app.data.streaming

import android.util.LruCache
import com.comicstream.app.data.local.AppStorage
import com.comicstream.app.data.remote.RemoteClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.security.MessageDigest

/**
 * 현재 열람 중인 원격 압축파일(또는 이미지 폴더)에 대해
 * L1 메모리 LruCache + L2 임시 디스크 캐시 + 슬라이딩 윈도우 프리페칭을 관리합니다.
 */
class ComicPageManager(
    private val storage: AppStorage,
    private val client: RemoteClient,
    private val archiveSession: RemoteArchiveSession?,
    private val folderImages: List<String> = emptyList(),
    private val bookId: String
) : Closeable {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val fetchMutex = Mutex()
    private var prefetchJob: Job? = null

    // L1 메모리 캐시: 최대 48 MB
    private val memoryCache = object : LruCache<Int, ByteArray>(48 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: ByteArray): Int = value.size
    }

    val totalPages: Int
        get() = archiveSession?.pageCount ?: folderImages.size

    fun getPageName(index: Int): String {
        return archiveSession?.entries?.getOrNull(index)?.name?.substringAfterLast('/')
            ?: folderImages.getOrNull(index)?.substringAfterLast('/')
            ?: "page_${index + 1}"
    }

    suspend fun loadPage(pageIndex: Int): ByteArray = withContext(Dispatchers.IO) {
        memoryCache.get(pageIndex)?.let { return@withContext it }

        val tempFile = getTempCacheFile(pageIndex)
        if (tempFile.exists() && tempFile.length() > 0L) {
            val bytes = tempFile.readBytes()
            memoryCache.put(pageIndex, bytes)
            return@withContext bytes
        }

        val bytes = fetchMutex.withLock {
            memoryCache.get(pageIndex)?.let { return@withLock it }
            val fetched = if (archiveSession != null) {
                archiveSession.readPageBytes(pageIndex)
            } else {
                val path = folderImages.getOrNull(pageIndex) ?: error("페이지 범위 초과: $pageIndex")
                client.readBytes(path)
            }
            memoryCache.put(pageIndex, fetched)
            runCatching {
                tempFile.writeBytes(fetched)
                storage.trimTempPageCacheIfNeeded()
            }
            fetched
        }
        bytes
    }

    fun prefetchAround(currentPage: Int) {
        prefetchJob?.cancel()
        val settings = storage.settings.value
        val ahead = settings.prefetchAhead.coerceIn(1, 10)
        val behind = settings.prefetchBehind.coerceIn(0, 5)

        val targets = buildList {
            for (i in 1..ahead) add(currentPage + i)
            for (i in 1..behind) add(currentPage - i)
        }.filter { it in 0 until totalPages }

        prefetchJob = scope.launch {
            for (idx in targets) {
                if (memoryCache.get(idx) == null) {
                    runCatching { loadPage(idx) }
                }
            }
        }
    }

    private fun getTempCacheFile(pageIndex: Int): File {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest("$bookId:$pageIndex".toByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(storage.tempPageCacheDir, "${hash}.img")
    }

    override fun close() {
        prefetchJob?.cancel()
        scope.cancel()
        memoryCache.evictAll()
        runCatching { archiveSession?.close() }
        runCatching { client.close() }
    }
}

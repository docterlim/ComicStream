package com.comicstream.app.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.comicstream.app.domain.model.AppSettings
import com.comicstream.app.domain.model.FavoriteFolder
import com.comicstream.app.domain.model.ReadingHistory
import com.comicstream.app.domain.model.RemoteEntry
import com.comicstream.app.domain.model.ServerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

class AppStorage(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
    }

    private val serversFile = File(context.filesDir, "servers.json")
    private val historyFile = File(context.filesDir, "history.json")
    private val favoritesFile = File(context.filesDir, "favorites.json")
    private val settingsFile = File(context.filesDir, "settings.json")

    /** 영구 썸네일 저장소: 설정에서 직접 삭제하지 않는 한 절대 자동 삭제되지 않음 */
    val thumbnailDir = File(context.filesDir, "thumbnails").apply { mkdirs() }

    /** 임시 페이지 캐시: LRU 방식으로 용량 한도 내에서만 유지 */
    val tempPageCacheDir = File(context.cacheDir, "pages").apply { mkdirs() }

    private val _servers = MutableStateFlow<List<ServerConfig>>(loadServers())
    val servers: StateFlow<List<ServerConfig>> = _servers.asStateFlow()

    private val _history = MutableStateFlow<List<ReadingHistory>>(loadHistory())
    val history: StateFlow<List<ReadingHistory>> = _history.asStateFlow()

    private val _favorites = MutableStateFlow<List<FavoriteFolder>>(loadFavorites())
    val favorites: StateFlow<List<FavoriteFolder>> = _favorites.asStateFlow()

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun loadServers(): List<ServerConfig> {
        if (!serversFile.exists()) return emptyList()
        return runCatching {
            val raw = json.decodeFromString<List<ServerConfig>>(serversFile.readText())
            raw.map { it.copy(password = CryptoHelper.decrypt(it.password)) }
        }.getOrDefault(emptyList())
    }

    fun saveServer(server: ServerConfig) {
        val current = _servers.value.toMutableList()
        val idx = current.indexOfFirst { it.id == server.id }
        if (idx >= 0) current[idx] = server else current.add(server)
        _servers.value = current
        persistServers(current)
    }

    fun deleteServer(serverId: String) {
        val updated = _servers.value.filterNot { it.id == serverId }
        _servers.value = updated
        persistServers(updated)
    }

    private fun persistServers(list: List<ServerConfig>) {
        val encrypted = list.map { it.copy(password = CryptoHelper.encrypt(it.password)) }
        serversFile.writeText(json.encodeToString(encrypted))
    }

    private fun loadHistory(): List<ReadingHistory> {
        if (!historyFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<ReadingHistory>>(historyFile.readText())
                .sortedByDescending { it.lastReadAt }
        }.getOrDefault(emptyList())
    }

    fun upsertHistory(item: ReadingHistory) {
        val current = _history.value.toMutableList()
        current.removeAll { it.id == item.id }
        current.add(0, item)
        val trimmed = current.take(100)
        _history.value = trimmed
        historyFile.writeText(json.encodeToString(trimmed))
    }

    fun getHistoryFor(serverId: String, filePath: String): ReadingHistory? {
        val key = "$serverId:$filePath"
        return _history.value.firstOrNull { it.id == key }
    }

    fun removeHistory(historyId: String) {
        val updated = _history.value.filterNot { it.id == historyId }
        _history.value = updated
        historyFile.writeText(json.encodeToString(updated))
    }

    fun clearHistory() {
        _history.value = emptyList()
        historyFile.writeText("[]")
    }

    private fun loadFavorites(): List<FavoriteFolder> {
        if (!favoritesFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<FavoriteFolder>>(favoritesFile.readText())
                .sortedByDescending { it.createdAt }
        }.getOrDefault(emptyList())
    }

    fun toggleFavorite(server: ServerConfig, folderPath: String, folderName: String): Boolean {
        val normalizedPath = folderPath.trimEnd('/').ifBlank { "/" }
        val key = "${server.id}:$normalizedPath"
        val current = _favorites.value.toMutableList()
        val removed = current.removeAll { it.id == key }
        if (!removed) {
            current.add(
                0,
                FavoriteFolder(
                    id = key,
                    serverId = server.id,
                    serverAlias = server.alias.ifBlank { server.host },
                    folderPath = normalizedPath,
                    folderName = folderName.ifBlank { normalizedPath.substringAfterLast('/').ifBlank { "/" } }
                )
            )
        }
        _favorites.value = current
        favoritesFile.writeText(json.encodeToString(current))
        return !removed
    }

    fun removeFavorite(favoriteId: String) {
        val updated = _favorites.value.filterNot { it.id == favoriteId }
        _favorites.value = updated
        favoritesFile.writeText(json.encodeToString(updated))
    }

    private fun loadSettings(): AppSettings {
        if (!settingsFile.exists()) return AppSettings()
        return runCatching {
            json.decodeFromString<AppSettings>(settingsFile.readText())
        }.getOrDefault(AppSettings())
    }

    fun updateSettings(newSettings: AppSettings) {
        _settings.value = newSettings
        settingsFile.writeText(json.encodeToString(newSettings))
    }

    // --- 영구 썸네일 저장소 (수동 삭제 전까지 계속 보존) ---

    fun getThumbnailFile(serverId: String, remotePath: String): File {
        val key = sha256("$serverId:$remotePath")
        return File(thumbnailDir, "$key.webp")
    }

    fun hasThumbnail(serverId: String, remotePath: String): Boolean {
        val file = getThumbnailFile(serverId, remotePath)
        return file.exists() && file.length() > 0L
    }

    suspend fun saveThumbnailFromBytes(serverId: String, remotePath: String, imageBytes: ByteArray): File? =
        withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, bounds)
                val targetWidth = 240
                var sampleSize = 1
                while (bounds.outWidth / sampleSize > targetWidth * 2) {
                    sampleSize *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, opts)
                    ?: return@withContext null

                val outFile = getThumbnailFile(serverId, remotePath)
                FileOutputStream(outFile).use { fos ->
                    @Suppress("DEPRECATION")
                    bitmap.compress(Bitmap.CompressFormat.WEBP, 80, fos)
                }
                bitmap.recycle()
                outFile
            }.getOrNull()
        }

    fun getThumbnailTotalBytes(): Long {
        return thumbnailDir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    fun clearAllThumbnails() {
        thumbnailDir.listFiles()?.forEach { it.delete() }
    }

    // --- 임시 페이지 캐시 (LRU 한도 관리) ---

    fun getTempPageCacheBytes(): Long {
        return tempPageCacheDir.listFiles()?.sumOf { it.length() } ?: 0L
    }

    fun clearTempPageCache() {
        tempPageCacheDir.listFiles()?.forEach { it.delete() }
    }

    fun trimTempPageCacheIfNeeded() {
        val limitBytes = _settings.value.tempCacheLimitMb.toLong() * 1024L * 1024L
        val files = tempPageCacheDir.listFiles()?.sortedBy { it.lastModified() }?.toMutableList() ?: return
        var total = files.sumOf { it.length() }
        while (total > limitBytes && files.isNotEmpty()) {
            val oldest = files.removeAt(0)
            total -= oldest.length()
            oldest.delete()
        }
    }

    // --- 탐색기 세션 캐시 및 스크롤 위치 복원 ---

    private val scrollPositions = mutableMapOf<String, Pair<Int, Int>>()
    private val directoryCache = mutableMapOf<String, List<RemoteEntry>>()

    fun saveScrollPosition(serverId: String, path: String, index: Int, offset: Int) {
        val key = "$serverId:${path.trimEnd('/').ifBlank { "/" }}"
        scrollPositions[key] = index to offset
    }

    fun getScrollPosition(serverId: String, path: String): Pair<Int, Int>? {
        val key = "$serverId:${path.trimEnd('/').ifBlank { "/" }}"
        return scrollPositions[key]
    }

    fun putCachedDirectory(serverId: String, path: String, entries: List<RemoteEntry>) {
        val key = "$serverId:${path.trimEnd('/').ifBlank { "/" }}"
        directoryCache[key] = entries
    }

    fun getCachedDirectory(serverId: String, path: String): List<RemoteEntry>? {
        val key = "$serverId:${path.trimEnd('/').ifBlank { "/" }}"
        return directoryCache[key]
    }

    private fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}

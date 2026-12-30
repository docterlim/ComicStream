package com.comicstream.app.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class ProtocolType(val defaultPort: Int, val label: String) {
    SFTP(22, "SFTP"),
    FTP(21, "FTP"),
    FTPS(990, "FTPS")
}

@Serializable
data class ServerConfig(
    val id: String,
    val alias: String,
    val protocol: ProtocolType = ProtocolType.SFTP,
    val host: String,
    val port: Int = protocol.defaultPort,
    val username: String,
    val password: String = "",
    val initialPath: String = "/",
    val encoding: String = "UTF-8",
    val passiveMode: Boolean = true
)

data class RemoteEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val modifiedTime: Long = 0L
) {
    val extension: String
        get() = name.substringAfterLast('.', "").lowercase()

    val isZipArchive: Boolean
        get() = !isDirectory && extension in setOf("zip", "cbz")

    val isSolidWarningArchive: Boolean
        get() = !isDirectory && extension in setOf("rar", "cbr", "7z")

    val isComicArchive: Boolean
        get() = isZipArchive || isSolidWarningArchive

    val isImageFile: Boolean
        get() = !isDirectory && extension in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
}

@Serializable
enum class ReadingDirection(val label: String) {
    LEFT_TO_RIGHT("좌 → 우"),
    RIGHT_TO_LEFT("우 → 좌 (일본만화)"),
    WEBTOON("웹툰 (세로 스크롤)")
}

@Serializable
enum class ScaleMode(val label: String) {
    FIT_SCREEN("화면 맞춤"),
    FIT_WIDTH("너비 맞춤"),
    ORIGINAL("원본 크기")
}

@Serializable
enum class SortField(val label: String) {
    NAME("이름순"),
    DATE("날짜순"),
    SIZE("크기순")
}

@Serializable
enum class SortOrder(val label: String) {
    ASC("오름차순"),
    DESC("내림차순")
}

@Serializable
enum class TapZoneMode(val label: String) {
    HORIZONTAL("좌 / 우 탭"),
    VERTICAL("상 / 하 탭")
}

@Serializable
enum class BrowserViewMode(val label: String) {
    LIST("목록형"),
    GRID("바둑판형")
}

@Serializable
data class FavoriteFolder(
    val id: String, // "${serverId}:${folderPath}"
    val serverId: String,
    val serverAlias: String,
    val folderPath: String,
    val folderName: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class ReadingHistory(
    val id: String, // "${serverId}:${filePath}"
    val serverId: String,
    val filePath: String,
    val fileName: String,
    val currentPage: Int,
    val totalPages: Int,
    val lastReadAt: Long,
    val readingDirection: ReadingDirection = ReadingDirection.LEFT_TO_RIGHT,
    val encodingOverride: String? = null
)

@Serializable
data class AppSettings(
    val prefetchAhead: Int = 4,
    val prefetchBehind: Int = 2,
    val allowMobileData: Boolean = true,
    val tempCacheLimitMb: Int = 500,
    val defaultEncoding: String = "UTF-8",
    val sortField: SortField = SortField.NAME,
    val sortOrder: SortOrder = SortOrder.ASC,
    val tapZoneMode: TapZoneMode = TapZoneMode.HORIZONTAL,
    val reverseTapDirection: Boolean = false,
    val browserViewMode: BrowserViewMode = BrowserViewMode.LIST
)

package com.comicstream.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.comicstream.app.data.local.AppStorage
import com.comicstream.app.data.remote.RemoteClient
import com.comicstream.app.data.streaming.RemoteArchiveSession
import com.comicstream.app.data.streaming.RemoteClientFactory
import com.comicstream.app.data.streaming.sortRemoteEntries
import com.comicstream.app.domain.model.BrowserViewMode
import com.comicstream.app.domain.model.RemoteEntry
import com.comicstream.app.domain.model.ServerConfig
import com.comicstream.app.domain.model.SortField
import com.comicstream.app.domain.model.SortOrder
import com.comicstream.app.ui.theme.AccentTeal
import com.comicstream.app.ui.theme.PrimaryBlue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun BrowserScreen(
    storage: AppStorage,
    server: ServerConfig,
    initialPathOverride: String? = null,
    onBack: () -> Unit,
    onOpenArchive: (RemoteEntry) -> Unit,
    onOpenImageFolder: (folderPath: String, imagePaths: List<String>) -> Unit
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val history by storage.history.collectAsState()
    val favorites by storage.favorites.collectAsState()
    val settings by storage.settings.collectAsState()

    var currentPath by rememberSaveable(server.id, initialPathOverride) {
        mutableStateOf((initialPathOverride ?: server.initialPath).ifBlank { "/" })
    }
    var entries by remember { mutableStateOf<List<RemoteEntry>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var solidWarningEntry by remember { mutableStateOf<RemoteEntry?>(null) }
    var inspectedEntry by remember { mutableStateOf<RemoteEntry?>(null) }

    val thumbVersions = remember { mutableStateMapOf<String, Int>() }
    val thumbSemaphore = remember { Semaphore(2) }
    val clientHolder = remember(server.id) { mutableStateOf<RemoteClient?>(null) }

    DisposableEffect(server.id) {
        onDispose {
            clientHolder.value?.close()
        }
    }

    fun loadDirectory(targetPath: String) {
        isLoading = true
        errorMsg = null
        scope.launch {
            runCatching {
                val client = clientHolder.value ?: RemoteClientFactory.create(server).also {
                    clientHolder.value = it
                }
                val list = client.listDirectory(targetPath)
                currentPath = targetPath
                entries = list
            }.onFailure { e ->
                errorMsg = e.message ?: "디렉터리를 불러올 수 없습니다."
            }
            isLoading = false
        }
    }

    LaunchedEffect(server.id, initialPathOverride) {
        loadDirectory(currentPath)
    }

    val navigateUpOrBack = {
        val root = server.initialPath.ifBlank { "/" }.trimEnd('/').ifBlank { "/" }
        val normalizedCurrent = currentPath.trimEnd('/').ifBlank { "/" }
        if (normalizedCurrent == root || normalizedCurrent == "/") {
            onBack()
        } else {
            val parent = normalizedCurrent.substringBeforeLast('/', "/").ifBlank { "/" }
            loadDirectory(parent)
        }
    }

    BackHandler(enabled = !showSearch) {
        navigateUpOrBack()
    }

    // 리스트에 보이는 ZIP/CBZ 항목의 표지 썸네일을 백그라운드에서 자동 생성 (이미 영구 저장된 경우 건너뜀)
    LaunchedEffect(entries) {
        val zipTargets = entries.filter { it.isZipArchive && !storage.hasThumbnail(server.id, it.path) }
        if (zipTargets.isEmpty()) return@LaunchedEffect

        launch(Dispatchers.IO) {
            val thumbClient = RemoteClientFactory.create(server)
            try {
                for (item in zipTargets) {
                    if (storage.hasThumbnail(server.id, item.path)) continue
                    thumbSemaphore.withPermit {
                        runCatching {
                            RemoteArchiveSession.open(
                                client = thumbClient,
                                remotePath = item.path,
                                fileSize = item.size,
                                encoding = server.encoding
                            ).use { session ->
                                if (session.pageCount > 0) {
                                    val firstBytes = session.readPageBytes(0)
                                    storage.saveThumbnailFromBytes(server.id, item.path, firstBytes)
                                    withContext(Dispatchers.Main) {
                                        thumbVersions[item.path] = (thumbVersions[item.path] ?: 0) + 1
                                    }
                                }
                            }
                        }
                    }
                }
            } finally {
                thumbClient.close()
            }
        }
    }

    val filteredEntries = remember(entries, searchQuery, settings.sortField, settings.sortOrder) {
        val visible = entries.filter { it.isDirectory || it.isComicArchive || it.isImageFile }
        val searched = if (searchQuery.isBlank()) visible
        else visible.filter { it.name.contains(searchQuery, ignoreCase = true) }
        sortRemoteEntries(searched, settings.sortField, settings.sortOrder)
    }

    val folderImages = remember(entries, settings.sortField, settings.sortOrder) {
        sortRemoteEntries(
            entries.filter { it.isImageFile },
            settings.sortField,
            settings.sortOrder
        ).map { it.path }
    }

    val normalizedCurrentPath = currentPath.trimEnd('/').ifBlank { "/" }
    val isCurrentFolderFavorite = favorites.any { it.id == "${server.id}:$normalizedCurrentPath" }

    fun handleEntryClick(entry: RemoteEntry) {
        when {
            entry.isDirectory -> loadDirectory(entry.path)
            entry.isZipArchive -> onOpenArchive(entry)
            entry.isSolidWarningArchive -> solidWarningEntry = entry
            entry.isImageFile -> {
                val idx = folderImages.indexOf(entry.path).coerceAtLeast(0)
                val reordered = folderImages.drop(idx) + folderImages.take(idx)
                onOpenImageFolder(currentPath, reordered)
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    if (showSearch) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("파일명 검색...", color = Color.White.copy(alpha = 0.7f)) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Color.White,
                                unfocusedBorderColor = Color.White.copy(alpha = 0.5f)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Column {
                            Text(server.alias, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${server.protocol.label} • $currentPath",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = PrimaryBlue,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                navigationIcon = {
                    IconButton(onClick = navigateUpOrBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "상위/뒤로")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        val added = storage.toggleFavorite(
                            server = server,
                            folderPath = normalizedCurrentPath,
                            folderName = normalizedCurrentPath.substringAfterLast('/').ifBlank { server.alias }
                        )
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                if (added) "현재 폴더를 즐겨찾기에 추가했습니다." else "즐겨찾기에서 해제했습니다."
                            )
                        }
                    }) {
                        Icon(
                            if (isCurrentFolderFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = "현재 폴더 즐겨찾기",
                            tint = if (isCurrentFolderFavorite) Color(0xFFFACC15) else Color.White
                        )
                    }
                    IconButton(onClick = {
                        val nextMode = if (settings.browserViewMode == BrowserViewMode.LIST) {
                            BrowserViewMode.GRID
                        } else {
                            BrowserViewMode.LIST
                        }
                        storage.updateSettings(settings.copy(browserViewMode = nextMode))
                    }) {
                        Icon(
                            if (settings.browserViewMode == BrowserViewMode.LIST) Icons.Default.GridView
                            else Icons.AutoMirrored.Filled.ViewList,
                            contentDescription = "보기 형식 전환"
                        )
                    }
                    IconButton(onClick = {
                        showSearch = !showSearch
                        if (!showSearch) searchQuery = ""
                    }) {
                        Icon(if (showSearch) Icons.Default.Close else Icons.Default.Search, contentDescription = "검색")
                    }
                    Box {
                        IconButton(onClick = { showSortMenu = true }) {
                            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = "정렬")
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false }
                        ) {
                            SortField.entries.forEach { field ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            field.label,
                                            fontWeight = if (settings.sortField == field) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    trailingIcon = {
                                        if (settings.sortField == field) {
                                            Icon(Icons.Default.Check, contentDescription = null, tint = PrimaryBlue)
                                        }
                                    },
                                    onClick = {
                                        storage.updateSettings(settings.copy(sortField = field))
                                        showSortMenu = false
                                    }
                                )
                            }
                            HorizontalDivider()
                            SortOrder.entries.forEach { order ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            order.label,
                                            fontWeight = if (settings.sortOrder == order) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    trailingIcon = {
                                        if (settings.sortOrder == order) {
                                            Icon(Icons.Default.Check, contentDescription = null, tint = PrimaryBlue)
                                        }
                                    },
                                    onClick = {
                                        storage.updateSettings(settings.copy(sortOrder = order))
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }
                    IconButton(onClick = { loadDirectory(currentPath) }) {
                        Icon(Icons.Default.Refresh, contentDescription = "새로고침")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (folderImages.isNotEmpty()) {
                Surface(
                    color = AccentTeal.copy(alpha = 0.12f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(onClick = { onOpenImageFolder(currentPath, folderImages) })
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null, tint = AccentTeal)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "이 폴더의 이미지 ${folderImages.size}장 바로 보기",
                            color = AccentTeal,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            Box(modifier = Modifier.fillMaxSize()) {
                when {
                    isLoading -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(12.dp))
                            Text("원격 디렉터리를 불러오는 중...", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    errorMsg != null -> {
                        Column(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(errorMsg ?: "", color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { loadDirectory(currentPath) }) {
                                Text("다시 시도")
                            }
                        }
                    }

                    filteredEntries.isEmpty() -> {
                        Text(
                            "표시할 폴더나 만화책 파일이 없습니다.",
                            modifier = Modifier.align(Alignment.Center),
                            color = Color(0xFF64748B)
                        )
                    }

                    settings.browserViewMode == BrowserViewMode.GRID -> {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 108.dp),
                            contentPadding = PaddingValues(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(filteredEntries, key = { it.path }) { entry ->
                                val itemHistory = history.firstOrNull { it.id == "${server.id}:${entry.path}" }
                                val thumbVersion = thumbVersions[entry.path] ?: 0
                                val thumbFile = remember(entry.path, thumbVersion) {
                                    storage.getThumbnailFile(server.id, entry.path)
                                }
                                val normalizedEntryPath = entry.path.trimEnd('/').ifBlank { "/" }
                                val isEntryFav = entry.isDirectory &&
                                    favorites.any { it.id == "${server.id}:$normalizedEntryPath" }

                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .combinedClickable(
                                            onClick = { handleEntryClick(entry) },
                                            onLongClick = { inspectedEntry = entry }
                                        ),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                                ) {
                                    Column {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(0.72f)
                                                .background(
                                                    if (entry.isDirectory) Color(0xFFE2E8F0)
                                                    else Color(0xFFDBEAFE)
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (!entry.isDirectory && thumbFile.exists()) {
                                                AsyncImage(
                                                    model = thumbFile,
                                                    contentDescription = entry.name,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = when {
                                                        entry.isDirectory -> Icons.Default.Folder
                                                        entry.isImageFile -> Icons.Default.Image
                                                        else -> Icons.Default.MenuBook
                                                    },
                                                    contentDescription = null,
                                                    tint = if (entry.isDirectory) Color(0xFF64748B) else PrimaryBlue,
                                                    modifier = Modifier.size(38.dp)
                                                )
                                            }

                                            if (itemHistory != null) {
                                                val isDone = itemHistory.currentPage + 1 >= itemHistory.totalPages
                                                Surface(
                                                    color = (if (isDone) AccentTeal else PrimaryBlue).copy(alpha = 0.88f),
                                                    shape = RoundedCornerShape(6.dp),
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .padding(6.dp)
                                                ) {
                                                    Text(
                                                        if (isDone) "완독" else "${itemHistory.currentPage + 1}/${itemHistory.totalPages}p",
                                                        color = Color.White,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }

                                            if (entry.isDirectory) {
                                                IconButton(
                                                    onClick = {
                                                        val added = storage.toggleFavorite(server, normalizedEntryPath, entry.name)
                                                        scope.launch {
                                                            snackbarHostState.showSnackbar(
                                                                if (added) "'${entry.name}' 즐겨찾기 추가" else "즐겨찾기 해제"
                                                            )
                                                        }
                                                    },
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .size(32.dp)
                                                ) {
                                                    Icon(
                                                        if (isEntryFav) Icons.Default.Star else Icons.Default.StarBorder,
                                                        contentDescription = "즐겨찾기",
                                                        tint = if (isEntryFav) Color(0xFFFACC15) else Color(0xFF475569),
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                            }
                                        }

                                        Text(
                                            text = entry.name,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            minLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Start,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    else -> {
                        LazyColumn(
                            contentPadding = PaddingValues(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(filteredEntries, key = { it.path }) { entry ->
                                val itemHistory = history.firstOrNull { it.id == "${server.id}:${entry.path}" }
                                val thumbVersion = thumbVersions[entry.path] ?: 0
                                val thumbFile = remember(entry.path, thumbVersion) {
                                    storage.getThumbnailFile(server.id, entry.path)
                                }
                                val normalizedEntryPath = entry.path.trimEnd('/').ifBlank { "/" }
                                val isEntryFav = entry.isDirectory &&
                                    favorites.any { it.id == "${server.id}:$normalizedEntryPath" }

                                Card(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .combinedClickable(
                                            onClick = { handleEntryClick(entry) },
                                            onLongClick = { inspectedEntry = entry }
                                        ),
                                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(width = 48.dp, height = 64.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(
                                                    if (entry.isDirectory) Color(0xFFE2E8F0)
                                                    else Color(0xFFDBEAFE)
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (!entry.isDirectory && thumbFile.exists()) {
                                                AsyncImage(
                                                    model = thumbFile,
                                                    contentDescription = entry.name,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = when {
                                                        entry.isDirectory -> Icons.Default.Folder
                                                        entry.isImageFile -> Icons.Default.Image
                                                        else -> Icons.Default.MenuBook
                                                    },
                                                    contentDescription = null,
                                                    tint = if (entry.isDirectory) Color(0xFF64748B) else PrimaryBlue
                                                )
                                            }
                                        }

                                        Spacer(Modifier.width(12.dp))

                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                entry.name,
                                                fontWeight = FontWeight.SemiBold,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Spacer(Modifier.height(2.dp))
                                            val meta = when {
                                                entry.isDirectory -> "폴더"
                                                entry.isZipArchive -> "${formatSize(entry.size)} • ZIP 스트리밍"
                                                entry.isSolidWarningArchive -> "${formatSize(entry.size)} • ${entry.extension.uppercase()}"
                                                else -> formatSize(entry.size)
                                            }
                                            Text(
                                                meta,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = Color(0xFF64748B)
                                            )
                                        }

                                        if (entry.isDirectory) {
                                            IconButton(onClick = {
                                                val added = storage.toggleFavorite(server, normalizedEntryPath, entry.name)
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        if (added) "'${entry.name}' 즐겨찾기 추가" else "즐겨찾기 해제"
                                                    )
                                                }
                                            }) {
                                                Icon(
                                                    if (isEntryFav) Icons.Default.Star else Icons.Default.StarBorder,
                                                    contentDescription = "즐겨찾기",
                                                    tint = if (isEntryFav) Color(0xFFFACC15) else Color(0xFF94A3B8)
                                                )
                                            }
                                        }

                                        if (itemHistory != null) {
                                            val isDone = itemHistory.currentPage + 1 >= itemHistory.totalPages
                                            Surface(
                                                color = (if (isDone) AccentTeal else PrimaryBlue).copy(alpha = 0.14f),
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    if (isDone) "완독" else "${itemHistory.currentPage + 1}/${itemHistory.totalPages}p",
                                                    color = if (isDone) AccentTeal else PrimaryBlue,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // 긴 파일명 전체 확인 및 즐겨찾기/열기 롱클릭 다이얼로그
    inspectedEntry?.let { entry ->
        val normalizedEntryPath = entry.path.trimEnd('/').ifBlank { "/" }
        val isEntryFav = entry.isDirectory && favorites.any { it.id == "${server.id}:$normalizedEntryPath" }
        AlertDialog(
            onDismissRequest = { inspectedEntry = null },
            title = { Text(if (entry.isDirectory) "폴더 상세 정보" else "파일 상세 정보") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("전체 이름:", style = MaterialTheme.typography.labelMedium, color = Color(0xFF64748B))
                    Text(entry.name, fontWeight = FontWeight.Bold)
                    if (!entry.isDirectory) {
                        Text("크기: ${formatSize(entry.size)}", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("경로: ${entry.path}", style = MaterialTheme.typography.bodySmall, color = Color(0xFF64748B))
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    inspectedEntry = null
                    handleEntryClick(entry)
                }) {
                    Text(if (entry.isDirectory) "폴더 열기" else "바로 보기")
                }
            },
            dismissButton = {
                if (entry.isDirectory) {
                    TextButton(onClick = {
                        val added = storage.toggleFavorite(server, normalizedEntryPath, entry.name)
                        inspectedEntry = null
                        scope.launch {
                            snackbarHostState.showSnackbar(
                                if (added) "'${entry.name}' 즐겨찾기 추가" else "즐겨찾기 해제"
                            )
                        }
                    }) {
                        Text(if (isEntryFav) "즐겨찾기 해제" else "즐겨찾기 추가")
                    }
                } else {
                    TextButton(onClick = { inspectedEntry = null }) {
                        Text("닫기")
                    }
                }
            }
        )
    }

    solidWarningEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { solidWarningEntry = null },
            title = { Text("압축 포맷 안내 (${entry.extension.uppercase()})") },
            text = {
                Text(
                    "현재 버전은 다운로드 없는 부분 스트리밍에 최적화된 ZIP / CBZ 포맷을 기본 지원합니다.\n" +
                        "RAR / 7z 파일은 Solid 압축 시 순차 해제가 필요하여 스트리밍이 제한될 수 있습니다."
                )
            },
            confirmButton = {
                TextButton(onClick = { solidWarningEntry = null }) {
                    Text("확인")
                }
            }
        )
    }
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> "%.2f GB".format(gb)
        mb >= 1.0 -> "%.1f MB".format(mb)
        kb >= 1.0 -> "%.0f KB".format(kb)
        else -> "$bytes B"
    }
}

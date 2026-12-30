package com.comicstream.app.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.comicstream.app.data.local.AppStorage
import com.comicstream.app.data.streaming.ComicPageManager
import com.comicstream.app.data.streaming.RemoteArchiveSession
import com.comicstream.app.data.streaming.RemoteClientFactory
import com.comicstream.app.domain.model.PageNavPosition
import com.comicstream.app.domain.model.ReadingDirection
import com.comicstream.app.domain.model.ReadingHistory
import com.comicstream.app.domain.model.ScaleMode
import com.comicstream.app.domain.model.ServerConfig
import com.comicstream.app.ui.theme.PrimaryBlue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ViewerScreen(
    storage: AppStorage,
    server: ServerConfig,
    remotePath: String,
    fileName: String,
    fileSize: Long,
    folderImagePaths: List<String> = emptyList(),
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val settings by storage.settings.collectAsState()
    val savedHistory = remember(server.id, remotePath) {
        storage.getHistoryFor(server.id, remotePath)
    }

    var encoding by remember { mutableStateOf(savedHistory?.encodingOverride ?: server.encoding) }
    var readingDirection by remember { mutableStateOf(savedHistory?.readingDirection ?: ReadingDirection.LEFT_TO_RIGHT) }
    var scaleMode by remember { mutableStateOf(ScaleMode.FIT_SCREEN) }

    var pageManager by remember { mutableStateOf<ComicPageManager?>(null) }
    var isOpening by remember { mutableStateOf(true) }
    var openError by remember { mutableStateOf<String?>(null) }
    var showHud by remember { mutableStateOf(true) }
    var showQuickSettings by remember { mutableStateOf(false) }
    var currentPage by remember { mutableIntStateOf(savedHistory?.currentPage ?: 0) }

    // 압축파일/폴더 스트리밍 세션 오픈 (인코딩 변경 시 재오픈)
    LaunchedEffect(server.id, remotePath, encoding) {
        isOpening = true
        openError = null
        pageManager?.close()
        pageManager = null

        runCatching {
            val client = RemoteClientFactory.create(server)
            val manager = if (folderImagePaths.isNotEmpty()) {
                ComicPageManager(
                    storage = storage,
                    client = client,
                    archiveSession = null,
                    folderImages = folderImagePaths,
                    bookId = "${server.id}:$remotePath"
                )
            } else {
                val session = RemoteArchiveSession.open(
                    client = client,
                    remotePath = remotePath,
                    fileSize = fileSize,
                    encoding = encoding
                )
                if (session.pageCount == 0) {
                    session.close()
                    error("압축파일 내에 표시할 이미지가 없습니다.")
                }
                ComicPageManager(
                    storage = storage,
                    client = client,
                    archiveSession = session,
                    bookId = "${server.id}:$remotePath"
                )
            }
            pageManager = manager
            if (currentPage >= manager.totalPages) currentPage = 0

            // 표지 썸네일이 아직 없다면 0페이지로 영구 썸네일 저장
            if (!storage.hasThumbnail(server.id, remotePath) && manager.totalPages > 0) {
                launch(Dispatchers.IO) {
                    runCatching {
                        val coverBytes = manager.loadPage(0)
                        storage.saveThumbnailFromBytes(server.id, remotePath, coverBytes)
                    }
                }
            }
        }.onFailure { e ->
            openError = e.message ?: "파일을 열 수 없습니다."
        }
        isOpening = false
    }

    DisposableEffect(Unit) {
        onDispose {
            pageManager?.close()
        }
    }

    // 페이지 변경 시 열람 이력 저장 및 프리페칭 트리거
    LaunchedEffect(currentPage, pageManager, readingDirection, encoding) {
        val mgr = pageManager ?: return@LaunchedEffect
        mgr.prefetchAround(currentPage)
        storage.upsertHistory(
            ReadingHistory(
                id = "${server.id}:$remotePath",
                serverId = server.id,
                filePath = remotePath,
                fileName = fileName,
                currentPage = currentPage,
                totalPages = mgr.totalPages,
                lastReadAt = System.currentTimeMillis(),
                readingDirection = readingDirection,
                encodingOverride = encoding
            )
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF111827))
    ) {
        when {
            isOpening -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(color = PrimaryBlue)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "압축 해제 없이 목차를 불러오는 중...",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "${server.protocol.label} 스트리밍 • $encoding",
                        color = Color(0xFF94A3B8),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            openError != null -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        openError ?: "오류 발생",
                        color = Color(0xFFFCA5A5),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onBack) { Text("돌아가기") }
                }
            }

            pageManager != null -> {
                val mgr = pageManager!!
                val total = mgr.totalPages

                if (readingDirection == ReadingDirection.WEBTOON) {
                    val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentPage)
                    LaunchedEffect(listState.firstVisibleItemIndex) {
                        currentPage = listState.firstVisibleItemIndex
                    }
                    LaunchedEffect(currentPage) {
                        if (listState.firstVisibleItemIndex != currentPage) {
                            listState.animateScrollToItem(currentPage)
                        }
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures(onTap = { showHud = !showHud })
                            }
                    ) {
                        items(total, key = { it }) { idx ->
                            StreamingComicImage(
                                manager = mgr,
                                pageIndex = idx,
                                scaleMode = ScaleMode.FIT_WIDTH,
                                enableZoom = false,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                } else {
                    val pagerState = rememberPagerState(
                        initialPage = currentPage,
                        pageCount = { total }
                    )
                    LaunchedEffect(pagerState.currentPage) {
                        currentPage = pagerState.currentPage
                    }
                    LaunchedEffect(currentPage) {
                        if (pagerState.currentPage != currentPage) {
                            pagerState.scrollToPage(currentPage)
                        }
                    }

                    HorizontalPager(
                        state = pagerState,
                        reverseLayout = (readingDirection == ReadingDirection.RIGHT_TO_LEFT),
                        modifier = Modifier.fillMaxSize()
                    ) { pageIdx ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(readingDirection, total) {
                                    detectTapGestures(
                                        onTap = { offset ->
                                            val w = size.width
                                            when {
                                                offset.x < w * 0.3f -> {
                                                    val next = if (readingDirection == ReadingDirection.RIGHT_TO_LEFT) {
                                                        (pagerState.currentPage + 1).coerceAtMost(total - 1)
                                                    } else {
                                                        (pagerState.currentPage - 1).coerceAtLeast(0)
                                                    }
                                                    scope.launch { pagerState.animateScrollToPage(next) }
                                                }
                                                offset.x > w * 0.7f -> {
                                                    val next = if (readingDirection == ReadingDirection.RIGHT_TO_LEFT) {
                                                        (pagerState.currentPage - 1).coerceAtLeast(0)
                                                    } else {
                                                        (pagerState.currentPage + 1).coerceAtMost(total - 1)
                                                    }
                                                    scope.launch { pagerState.animateScrollToPage(next) }
                                                }
                                                else -> showHud = !showHud
                                            }
                                        }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            StreamingComicImage(
                                manager = mgr,
                                pageIndex = pageIdx,
                                scaleMode = scaleMode,
                                enableZoom = true,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

                // 상단 오버레이 HUD
                AnimatedVisibility(
                    visible = showHud,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.TopCenter)
                ) {
                    Surface(color = Color(0xCC0F172A)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .statusBarsPadding()
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = onBack) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "뒤로",
                                    tint = Color.White
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    fileName,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${server.protocol.label} 스트리밍 • ${mgr.getPageName(currentPage)}",
                                    color = Color(0xFF38BDF8),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { showQuickSettings = true }) {
                                Icon(Icons.Default.Tune, contentDescription = "뷰어 설정", tint = Color.White)
                            }
                        }
                    }
                }

                // 하단 오버레이 HUD
                AnimatedVisibility(
                    visible = showHud,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    Surface(color = Color(0xCC0F172A)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "${currentPage + 1} / $total 페이지",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "${readingDirection.label} • $encoding",
                                    color = Color(0xFF94A3B8),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (total > 1) {
                                Slider(
                                    value = currentPage.toFloat(),
                                    onValueChange = { currentPage = it.toInt().coerceIn(0, total - 1) },
                                    valueRange = 0f..(total - 1).toFloat(),
                                    colors = SliderDefaults.colors(
                                        thumbColor = PrimaryBlue,
                                        activeTrackColor = PrimaryBlue
                                    )
                                )
                            }
                        }
                    }
                }
                // 설정된 위치에 따른 이전/다음 페이지 버튼 배치
                PageNavOverlay(
                    position = settings.pageNavPosition,
                    currentPage = currentPage,
                    totalPages = total,
                    showHud = showHud,
                    onPrev = {
                        if (currentPage > 0) currentPage -= 1
                    },
                    onNext = {
                        if (currentPage < total - 1) currentPage += 1
                    }
                )
            }
        }
    }

    // SCR-05 뷰어 퀵 설정 바텀시트
    if (showQuickSettings) {
        ModalBottomSheet(onDismissRequest = { showQuickSettings = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("뷰어 빠른 설정", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                Text("열람 방향", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReadingDirection.entries.forEach { dir ->
                        FilterChip(
                            selected = readingDirection == dir,
                            onClick = { readingDirection = dir },
                            label = { Text(dir.label) }
                        )
                    }
                }

                Text("화면 맞춤", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScaleMode.entries.forEach { mode ->
                        FilterChip(
                            selected = scaleMode == mode,
                            onClick = { scaleMode = mode },
                            label = { Text(mode.label) }
                        )
                    }
                }

                Text("페이지 이전/다음 버튼 위치", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PageNavPosition.entries.forEach { pos ->
                        FilterChip(
                            selected = settings.pageNavPosition == pos,
                            onClick = { storage.updateSettings(settings.copy(pageNavPosition = pos)) },
                            label = { Text(pos.label) }
                        )
                    }
                }

                Text("압축파일 파일명 인코딩 (한글 깨짐 시 전환)", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("UTF-8", "CP949", "EUC-KR").forEach { enc ->
                        FilterChip(
                            selected = encoding == enc,
                            onClick = {
                                encoding = enc
                                showQuickSettings = false
                            },
                            label = { Text(enc) }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun BoxScope.PageNavOverlay(
    position: PageNavPosition,
    currentPage: Int,
    totalPages: Int,
    showHud: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit
) {
    if (totalPages <= 1) return

    val canPrev = currentPage > 0
    val canNext = currentPage < totalPages - 1

    when (position) {
        PageNavPosition.LEFT_RIGHT -> {
            NavPillButton(
                label = "이전",
                isPrev = true,
                enabled = canPrev,
                onClick = onPrev,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 10.dp)
            )
            NavPillButton(
                label = "다음",
                isPrev = false,
                enabled = canNext,
                onClick = onNext,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 10.dp)
            )
        }

        PageNavPosition.LEFT -> {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                NavPillButton(label = "이전", isPrev = true, enabled = canPrev, onClick = onPrev)
                NavPillButton(label = "다음", isPrev = false, enabled = canNext, onClick = onNext)
            }
        }

        PageNavPosition.RIGHT -> {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                NavPillButton(label = "이전", isPrev = true, enabled = canPrev, onClick = onPrev)
                NavPillButton(label = "다음", isPrev = false, enabled = canNext, onClick = onNext)
            }
        }

        PageNavPosition.TOP -> {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = if (showHud) 68.dp else 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NavPillButton(label = "이전", isPrev = true, enabled = canPrev, onClick = onPrev)
                NavPillButton(label = "다음", isPrev = false, enabled = canNext, onClick = onNext)
            }
        }

        PageNavPosition.BOTTOM -> {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = if (showHud) 88.dp else 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NavPillButton(label = "이전", isPrev = true, enabled = canPrev, onClick = onPrev)
                NavPillButton(label = "다음", isPrev = false, enabled = canNext, onClick = onNext)
            }
        }
    }
}

@Composable
private fun NavPillButton(
    label: String,
    isPrev: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(24.dp),
        color = Color(0x990F172A),
        contentColor = if (enabled) Color.White else Color.White.copy(alpha = 0.35f),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isPrev) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = label,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(2.dp))
                Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            } else {
                Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.width(2.dp))
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = label,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun StreamingComicImage(
    manager: ComicPageManager,
    pageIndex: Int,
    scaleMode: ScaleMode,
    enableZoom: Boolean,
    modifier: Modifier = Modifier
) {
    var bitmap by remember(manager, pageIndex) { mutableStateOf<Bitmap?>(null) }
    var loadError by remember(manager, pageIndex) { mutableStateOf<String?>(null) }
    var scale by remember(pageIndex) { mutableFloatStateOf(1f) }
    var offsetX by remember(pageIndex) { mutableFloatStateOf(0f) }
    var offsetY by remember(pageIndex) { mutableFloatStateOf(0f) }

    LaunchedEffect(manager, pageIndex) {
        loadError = null
        runCatching {
            val bytes = manager.loadPage(pageIndex)
            withContext(Dispatchers.Default) {
                decodeSampledBitmap(bytes, maxDimension = 2400)
            }
        }.onSuccess { bmp ->
            if (bmp != null) bitmap = bmp else loadError = "이미지 디코딩 실패"
        }.onFailure { e ->
            loadError = e.message ?: "페이지 로드 실패"
        }
    }

    Box(
        modifier = modifier.let { base ->
            if (enableZoom) {
                base.pointerInput(pageIndex) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(1f, 4f)
                        scale = newScale
                        if (newScale > 1f) {
                            offsetX += pan.x
                            offsetY += pan.y
                        } else {
                            offsetX = 0f
                            offsetY = 0f
                        }
                    }
                }
            } else base
        },
        contentAlignment = Alignment.Center
    ) {
        when {
            bitmap != null -> {
                val contentScale = when (scaleMode) {
                    ScaleMode.FIT_SCREEN -> ContentScale.Fit
                    ScaleMode.FIT_WIDTH -> ContentScale.FillWidth
                    ScaleMode.ORIGINAL -> ContentScale.None
                }
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = "페이지 ${pageIndex + 1}",
                    contentScale = contentScale,
                    modifier = Modifier
                        .fillMaxWidth()
                        .let { if (scaleMode != ScaleMode.FIT_WIDTH) it.fillMaxHeight() else it }
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offsetX,
                            translationY = offsetY
                        )
                )
            }

            loadError != null -> {
                Text(
                    loadError ?: "",
                    color = Color(0xFFFCA5A5),
                    modifier = Modifier.padding(24.dp)
                )
            }

            else -> {
                CircularProgressIndicator(
                    color = PrimaryBlue,
                    modifier = Modifier.padding(48.dp)
                )
            }
        }
    }
}

private fun decodeSampledBitmap(bytes: ByteArray, maxDimension: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sampleSize = 1
    while (bounds.outWidth / sampleSize > maxDimension || bounds.outHeight / sampleSize > maxDimension) {
        sampleSize *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}

package com.comicstream.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.comicstream.app.data.local.AppStorage
import com.comicstream.app.domain.model.TapZoneMode
import com.comicstream.app.ui.theme.PrimaryBlue

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    storage: AppStorage,
    onBack: () -> Unit
) {
    val settings by storage.settings.collectAsState()
    var tempCacheBytes by remember { mutableLongStateOf(storage.getTempPageCacheBytes()) }
    var thumbBytes by remember { mutableLongStateOf(storage.getThumbnailTotalBytes()) }
    var showDeleteThumbDialog by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("앱 설정 및 저장소 관리") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                "스트리밍 & 프리페치",
                style = MaterialTheme.typography.titleSmall,
                color = PrimaryBlue,
                fontWeight = FontWeight.Bold
            )

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("미리 읽기(Prefetch) 페이지 수: 앞 ${settings.prefetchAhead}장")
                    Slider(
                        value = settings.prefetchAhead.toFloat(),
                        onValueChange = {
                            storage.updateSettings(settings.copy(prefetchAhead = it.toInt()))
                        },
                        valueRange = 1f..10f,
                        steps = 8
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("모바일 데이터 스트리밍 허용", modifier = Modifier.alignByBaseline())
                        Switch(
                            checked = settings.allowMobileData,
                            onCheckedChange = {
                                storage.updateSettings(settings.copy(allowMobileData = it))
                            }
                        )
                    }
                }
            }

            Text(
                "임시 페이지 캐시 vs 영구 썸네일 저장소",
                style = MaterialTheme.typography.titleSmall,
                color = PrimaryBlue,
                fontWeight = FontWeight.Bold
            )

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        "임시 페이지 캐시 (현재 ${formatMb(tempCacheBytes)} / 최대 ${settings.tempCacheLimitMb} MB)",
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "열람 중 디코딩한 페이지 이미지만 한도 내에서 자동 LRU 순환 관리됩니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF64748B)
                    )
                    OutlinedButton(
                        onClick = {
                            storage.clearTempPageCache()
                            tempCacheBytes = storage.getTempPageCacheBytes()
                        }
                    ) {
                        Text("임시 페이지 캐시 비우기")
                    }

                    HorizontalDivider()

                    Text(
                        "영구 썸네일 저장소 (현재 ${formatMb(thumbBytes)})",
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "리스트에서 최초 생성된 표지 썸네일은 자동 삭제되지 않고 계속 보존됩니다. 아래 버튼으로 직접 삭제할 때만 지워집니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF64748B)
                    )
                    OutlinedButton(
                        onClick = { showDeleteThumbDialog = true },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text("영구 썸네일 전체 삭제")
                    }
                }
            }

            Text(
                "기본 호환성",
                style = MaterialTheme.typography.titleSmall,
                color = PrimaryBlue,
                fontWeight = FontWeight.Bold
            )

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("기본 원격 파일 인코딩", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("UTF-8", "CP949", "EUC-KR").forEach { enc ->
                            FilterChip(
                                selected = settings.defaultEncoding == enc,
                                onClick = { storage.updateSettings(settings.copy(defaultEncoding = enc)) },
                                label = { Text(enc) }
                            )
                        }
                    }
                }
            }

            Text(
                "뷰어 터치 넘김 설정",
                style = MaterialTheme.typography.titleSmall,
                color = PrimaryBlue,
                fontWeight = FontWeight.Bold
            )

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("터치 페이지 넘김 영역 (중앙 탭은 메뉴)", fontWeight = FontWeight.SemiBold)
                    Text(
                        "화면을 좌/우 또는 상/하로 나누어 탭했을 때 이전/다음 페이지로 이동합니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF64748B)
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TapZoneMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.tapZoneMode == mode,
                                onClick = { storage.updateSettings(settings.copy(tapZoneMode = mode)) },
                                label = { Text(mode.label) }
                            )
                        }
                    }

                    HorizontalDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val dirDesc = if (settings.tapZoneMode == TapZoneMode.HORIZONTAL) {
                            if (settings.reverseTapDirection) "좌측 탭 = 다음 / 우측 탭 = 이전" else "좌측 탭 = 이전 / 우측 탭 = 다음"
                        } else {
                            if (settings.reverseTapDirection) "상단 탭 = 다음 / 하단 탭 = 이전" else "상단 탭 = 이전 / 하단 탭 = 다음"
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("이전/다음 터치 방향 반전", fontWeight = FontWeight.SemiBold)
                            Text(dirDesc, style = MaterialTheme.typography.bodySmall, color = Color(0xFF64748B))
                        }
                        Switch(
                            checked = settings.reverseTapDirection,
                            onCheckedChange = {
                                storage.updateSettings(settings.copy(reverseTapDirection = it))
                            }
                        )
                    }
                }
            }
        }
    }

    if (showDeleteThumbDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteThumbDialog = false },
            title = { Text("영구 썸네일 삭제") },
            text = { Text("보존 중인 모든 만화 표지 썸네일(${formatMb(thumbBytes)})을 삭제하시겠습니까?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        storage.clearAllThumbnails()
                        thumbBytes = storage.getThumbnailTotalBytes()
                        showDeleteThumbDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("삭제") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteThumbDialog = false }) { Text("취소") }
            }
        )
    }
}

private fun formatMb(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb < 0.1 && bytes > 0) "${bytes / 1024} KB" else "%.1f MB".format(mb)
}

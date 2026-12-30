package com.comicstream.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.comicstream.app.data.local.AppStorage
import com.comicstream.app.domain.model.PageNavPosition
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
                "뷰어 조작 버튼 배치",
                style = MaterialTheme.typography.titleSmall,
                color = PrimaryBlue,
                fontWeight = FontWeight.Bold
            )

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("페이지 이전/다음 버튼 위치", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "뷰어 화면에서 이전/다음 페이지 이동 버튼의 배치를 선택합니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF64748B)
                    )
                    Spacer(Modifier.height(8.dp))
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

package com.comicstream.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.comicstream.app.data.local.AppStorage
import com.comicstream.app.data.streaming.RemoteClientFactory
import com.comicstream.app.domain.model.ProtocolType
import com.comicstream.app.domain.model.ServerConfig
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerEditScreen(
    storage: AppStorage,
    existingServer: ServerConfig?,
    onBack: () -> Unit,
    onSaved: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var protocol by remember { mutableStateOf(existingServer?.protocol ?: ProtocolType.SFTP) }
    var alias by remember { mutableStateOf(existingServer?.alias ?: "") }
    var host by remember { mutableStateOf(existingServer?.host ?: "") }
    var portText by remember { mutableStateOf((existingServer?.port ?: protocol.defaultPort).toString()) }
    var username by remember { mutableStateOf(existingServer?.username ?: "") }
    var password by remember { mutableStateOf(existingServer?.password ?: "") }
    var initialPath by remember { mutableStateOf(existingServer?.initialPath ?: "/") }
    var encoding by remember { mutableStateOf(existingServer?.encoding ?: storage.settings.value.defaultEncoding) }
    var passiveMode by remember { mutableStateOf(existingServer?.passiveMode ?: true) }
    var showPassword by remember { mutableStateOf(false) }

    var isTesting by remember { mutableStateOf(false) }
    var testResultMsg by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    fun buildConfig(): ServerConfig? {
        val cleanHost = host.trim()
        val portNum = portText.toIntOrNull()
        if (cleanHost.isEmpty() || portNum == null || portNum !in 1..65535) {
            testResultMsg = false to "올바른 호스트 주소와 포트(1~65535)를 입력하세요."
            return null
        }
        return ServerConfig(
            id = existingServer?.id ?: UUID.randomUUID().toString(),
            alias = alias.trim().ifBlank { cleanHost },
            protocol = protocol,
            host = cleanHost,
            port = portNum,
            username = username.trim(),
            password = password,
            initialPath = initialPath.trim().ifBlank { "/" },
            encoding = encoding,
            passiveMode = passiveMode
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existingServer == null) "원격 서버 추가" else "서버 설정 수정") },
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("프로토콜 선택", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProtocolType.entries.forEach { p ->
                    FilterChip(
                        selected = protocol == p,
                        onClick = {
                            if (protocol != p) {
                                val wasDefault = portText == protocol.defaultPort.toString()
                                protocol = p
                                if (wasDefault) portText = p.defaultPort.toString()
                            }
                        },
                        label = { Text(p.label) }
                    )
                }
            }

            OutlinedTextField(
                value = alias,
                onValueChange = { alias = it },
                label = { Text("서버 별칭 (예: 집 NAS)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("호스트 (IP 또는 도메인)") },
                    singleLine = true,
                    modifier = Modifier.weight(2f)
                )
                OutlinedTextField(
                    value = portText,
                    onValueChange = { portText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("포트") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }

            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("사용자 이름") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("비밀번호") },
                singleLine = true,
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "비밀번호 표시 전환"
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = initialPath,
                onValueChange = { initialPath = it },
                label = { Text("초기 진입 경로") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Text("파일명 인코딩", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("UTF-8", "CP949", "EUC-KR").forEach { enc ->
                    FilterChip(
                        selected = encoding == enc,
                        onClick = { encoding = enc },
                        label = { Text(enc) }
                    )
                }
            }

            if (protocol != ProtocolType.SFTP) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("FTP Passive Mode (PASV) 사용", modifier = Modifier.alignByBaseline())
                    Switch(checked = passiveMode, onCheckedChange = { passiveMode = it })
                }
            }

            testResultMsg?.let { (ok, msg) ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (ok) Color(0xFFDCFCE7) else Color(0xFFFEE2E2)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        msg,
                        color = if (ok) Color(0xFF166534) else Color(0xFF991B1B),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val cfg = buildConfig() ?: return@OutlinedButton
                        isTesting = true
                        testResultMsg = null
                        scope.launch {
                            val res = RemoteClientFactory.create(cfg).testConnection()
                            isTesting = false
                            testResultMsg = res.fold(
                                onSuccess = { true to it },
                                onFailure = { false to "연결 실패: ${it.message}" }
                            )
                        }
                    },
                    enabled = !isTesting,
                    modifier = Modifier.weight(1f)
                ) {
                    if (isTesting) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text("연결 테스트")
                    }
                }

                Button(
                    onClick = {
                        val cfg = buildConfig() ?: return@Button
                        storage.saveServer(cfg)
                        onSaved()
                    },
                    enabled = !isTesting,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("저장하기")
                }
            }
        }
    }
}

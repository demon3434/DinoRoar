package com.example.dinoroar.ui.settings

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.stt.SttModelItemUi
import com.example.dinoroar.stt.SttModelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
fun VoiceSttSettingsSection(
    sttModelManager: SttModelManager,
    coroutineScope: CoroutineScope,
    textPrimary: Color,
    textSecondary: Color,
    neonBlue: Color,
    neonGreen: Color,
    neonAmber: Color,
    neonRed: Color,
    cardBg: Color
) {
    val context = LocalContext.current
    val uiState by sttModelManager.uiState.collectAsStateWithLifecycle()
    var pendingDeleteModel by remember { mutableStateOf<SttModelItemUi?>(null) }

    LaunchedEffect(Unit) {
        sttModelManager.reloadLocalState()
        sttModelManager.refreshServerStatus(forceRefresh = true)
    }

    // 1. 顶部全局启停开关卡片
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "🎙️ 启用日记语音输入",
                        color = textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "关闭后将隐藏写日记页面的麦克风按钮，并立即释放已加载的语音模型内存",
                        color = textSecondary,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Switch(
                    checked = uiState.isFeatureEnabled,
                    onCheckedChange = { enabled ->
                        coroutineScope.launch {
                            sttModelManager.setFeatureEnabled(enabled)
                            val tip = if (enabled) "已开启日记语音输入" else "已关闭语音输入并释放模型内存"
                            Toast.makeText(context, tip, Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = neonAmber,
                        checkedTrackColor = neonAmber.copy(alpha = 0.5f)
                    )
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "当前生效引擎: ${sttModelManager.getCurrentEngineDisplayName()}",
                    color = if (uiState.isFeatureEnabled) neonGreen else textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                TextButton(
                    enabled = !uiState.isRefreshingStatus,
                    onClick = {
                        coroutineScope.launch {
                            sttModelManager.refreshServerStatus(forceRefresh = true)
                            Toast.makeText(context, "已刷新服务器语音服务与模型状态", Toast.LENGTH_SHORT).show()
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = if (uiState.isRefreshingStatus) "刷新中..." else "↻ 刷新状态",
                        color = neonBlue,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }

    if (!uiState.isFeatureEnabled) {
        return
    }

    // 2. 服务端云端 STT 区块（仅在服务端启用了云端 STT 时按需展示）
    if (uiState.serverStt.enabled) {
        Text(
            text = "🖥️ 秘密基地云端服务",
            color = neonAmber,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )

        val isServerSelected = uiState.effectiveEngineId == SttModelManager.ENGINE_SERVER &&
            uiState.selectedEngineId == SttModelManager.ENGINE_SERVER
        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = cardBg),
            border = BorderStroke(
                width = if (isServerSelected) 1.5.dp else 1.dp,
                color = if (isServerSelected) neonGreen else textSecondary.copy(alpha = 0.2f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "秘密基地服务器语音识别",
                        color = textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    StatusTag(
                        text = if (uiState.serverStt.online) "在线就绪" else "暂不可达",
                        color = if (uiState.serverStt.online) neonGreen else neonAmber
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "调用服务器满血 SenseVoice 全精度模型识别，免占手机本地存储空间（需连网）",
                    color = textSecondary,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    enabled = !isServerSelected,
                    onClick = {
                        coroutineScope.launch {
                            sttModelManager.selectEngine(SttModelManager.ENGINE_SERVER)
                            Toast.makeText(context, "已切换为秘密基地服务器识别", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isServerSelected) neonGreen.copy(alpha = 0.25f) else neonBlue
                    ),
                    modifier = Modifier.fillMaxWidth().height(40.dp)
                ) {
                    Text(
                        text = if (isServerSelected) "✓ 当前启用中" else "切换使用服务器识别",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    // 3. 手机本地中文离线模型列表
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "📱 手机本地离线模型（极速 · 断网可用）",
            color = neonAmber,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
        if (uiState.models.any { !it.availableOnServer && it.serverStatus != "downloading" }) {
            TextButton(
                onClick = {
                    coroutineScope.launch {
                        sttModelManager.triggerServerModelSync()
                            .onSuccess { msg -> Toast.makeText(context, msg, Toast.LENGTH_SHORT).show() }
                            .onFailure { e -> Toast.makeText(context, "同步触发失败: ${e.message}", Toast.LENGTH_SHORT).show() }
                    }
                },
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
            ) {
                Text("通知基地拉取", color = neonBlue, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            }
        }
    }

    uiState.models.forEach { model ->
        val isActive = uiState.effectiveEngineId == model.id
        val isDownloadingThis = uiState.downloadingModelId == model.id
        val sizeDesc = when {
            model.localSizeBytes > 0 -> "${model.localSizeBytes / (1024 * 1024)} MB · 已下载至手机本地"
            model.serverSizeBytes > 0 -> "${model.serverSizeBytes / (1024 * 1024)} MB · 可从服务器高速下载"
            model.serverStatus == "downloading" -> "约 ${model.approxSizeMb} MB · 服务器正在后台缓存 (${model.serverDownloadProgress}%)"
            model.serverStatus == "failed" -> "约 ${model.approxSizeMb} MB · 服务器拉取失败，可点右上角重试"
            else -> "约 ${model.approxSizeMb} MB · 待服务器准备模型归档"
        }

        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = cardBg),
            border = BorderStroke(
                width = if (isActive) 1.5.dp else 1.dp,
                color = if (isActive) neonGreen else textSecondary.copy(alpha = 0.2f)
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = model.name,
                        color = textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    if (model.hasUpdate) {
                        StatusTag(text = "有新版本", color = neonAmber)
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    StatusTag(
                        text = model.badge.ifBlank { "离线中文" },
                        color = if (model.recommended) neonAmber else neonBlue
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = model.description,
                    color = textSecondary,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = sizeDesc,
                    color = if (model.isDownloadedLocally) neonGreen else textSecondary.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )

                if (isDownloadingThis) {
                    Spacer(modifier = Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { uiState.downloadProgress },
                        color = neonBlue,
                        trackColor = textSecondary.copy(alpha = 0.2f),
                        modifier = Modifier.fillMaxWidth().height(6.dp)
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "${uiState.downloadStageText} ${(uiState.downloadProgress * 100).toInt()}%",
                        color = neonBlue,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                } else {
                    Spacer(modifier = Modifier.height(12.dp))
                    if (model.isDownloadedLocally) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                enabled = !isActive && uiState.downloadingModelId == null,
                                onClick = {
                                    coroutineScope.launch {
                                        sttModelManager.selectEngine(model.id)
                                        Toast.makeText(context, "已启用本地模型：${model.name}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isActive) neonGreen.copy(alpha = 0.25f) else neonBlue
                                ),
                                modifier = Modifier.weight(1f).height(40.dp)
                            ) {
                                Text(
                                    text = if (isActive) "✓ 当前启用中" else "切换启用",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (model.hasUpdate) {
                                Button(
                                    enabled = uiState.downloadingModelId == null,
                                    onClick = {
                                        coroutineScope.launch {
                                            sttModelManager.downloadAndActivateModel(model)
                                                .onSuccess {
                                                    Toast.makeText(context, "${model.name} 已更新至最新版本！", Toast.LENGTH_SHORT).show()
                                                }
                                                .onFailure { err ->
                                                    Toast.makeText(context, "更新失败: ${err.message}", Toast.LENGTH_LONG).show()
                                                }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = neonAmber),
                                    modifier = Modifier.height(40.dp)
                                ) {
                                    Text("⬆ 更新", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            OutlinedButton(
                                enabled = uiState.downloadingModelId == null,
                                onClick = { pendingDeleteModel = model },
                                border = BorderStroke(1.dp, neonRed.copy(alpha = 0.7f)),
                                modifier = Modifier.height(40.dp)
                            ) {
                                Text("清理缓存", color = neonRed, fontSize = 12.sp)
                            }
                        }
                    } else {
                        Button(
                            enabled = model.availableOnServer && uiState.downloadingModelId == null,
                            onClick = {
                                coroutineScope.launch {
                                    sttModelManager.downloadAndActivateModel(model)
                                        .onSuccess {
                                            Toast.makeText(context, "${model.name} 下载并启用成功！", Toast.LENGTH_SHORT).show()
                                        }
                                        .onFailure { err ->
                                            Toast.makeText(context, "下载失败: ${err.message}", Toast.LENGTH_LONG).show()
                                        }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = neonBlue),
                            modifier = Modifier.fillMaxWidth().height(40.dp)
                        ) {
                            val btnLabel = when {
                                model.availableOnServer -> "⬇ 从服务器下载并启用"
                                model.serverStatus == "downloading" -> "服务器正在缓存 (${model.serverDownloadProgress}%)..."
                                else -> "服务器暂未就绪该模型"
                            }
                            Text(btnLabel, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }

    // 4. 免下载兜底：Android 系统自带语音识别（带国产手机兼容性预检保护）
    Text(
        text = "🤖 系统免下载兜底",
        color = neonAmber,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace
    )

    val isSysSupported = uiState.isSystemSttSupported
    val isSysActive = isSysSupported && uiState.effectiveEngineId == SttModelManager.ENGINE_SYSTEM
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        border = BorderStroke(
            width = if (isSysActive) 1.5.dp else 1.dp,
            color = if (isSysActive) neonGreen else textSecondary.copy(alpha = 0.2f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Android 系统自带语音识别",
                    color = if (isSysSupported) textPrimary else textSecondary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                StatusTag(
                    text = if (isSysSupported) "免下载" else "系统不支持",
                    color = if (isSysSupported) neonBlue else textSecondary
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (isSysSupported) {
                    "调用手机系统内置语音服务，免下载模型；识别精度与离线支持取决于手机厂商实现"
                } else {
                    "检测到当前手机系统未内置兼容的原生语音服务（部分国产定制系统已精简），请下载上方离线模型使用"
                },
                color = textSecondary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                enabled = isSysSupported && !isSysActive && uiState.downloadingModelId == null,
                onClick = {
                    coroutineScope.launch {
                        sttModelManager.selectEngine(SttModelManager.ENGINE_SYSTEM)
                        Toast.makeText(context, "已切换为系统自带语音识别", Toast.LENGTH_SHORT).show()
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isSysActive) neonGreen.copy(alpha = 0.25f) else neonBlue
                ),
                modifier = Modifier.fillMaxWidth().height(40.dp)
            ) {
                val sysBtnText = when {
                    !isSysSupported -> "当前手机系统不支持此服务"
                    isSysActive -> "✓ 当前启用中"
                    else -> "切换使用系统自带语音"
                }
                Text(sysBtnText, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }

    // 清理本地模型确认对话框
    pendingDeleteModel?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteModel = null },
            containerColor = cardBg,
            title = {
                Text("清理本地语音模型缓存", color = textPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                val mb = (target.localSizeBytes / (1024 * 1024)).coerceAtLeast(1)
                Text(
                    "确定从手机删除「${target.name}」（约 $mb MB）吗？删除后可随时在局域网内从服务器重新下载。",
                    color = textSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toDelete = target
                        pendingDeleteModel = null
                        coroutineScope.launch {
                            sttModelManager.deleteLocalModel(toDelete.id)
                            Toast.makeText(context, "已清理 ${toDelete.name} 本地缓存", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("确认清理", color = neonRed, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteModel = null }) {
                    Text("取消", color = textSecondary)
                }
            }
        )
    }
}

@Composable
private fun StatusTag(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.55f))
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}


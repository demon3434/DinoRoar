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
import com.example.dinoroar.network.NetworkRouteManager
import com.example.dinoroar.stt.SttDownloadUiEvent
import com.example.dinoroar.stt.SttModelDownloadHelper
import com.example.dinoroar.stt.SttModelItemUi
import com.example.dinoroar.stt.SttModelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Composable
fun VoiceSttSettingsSection(
    sttModelManager: SttModelManager,
    networkRouteManager: NetworkRouteManager,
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
    var pendingExtranetDownload by remember { mutableStateOf<Pair<SttModelItemUi, Boolean>?>(null) }

    LaunchedEffect(Unit) {
        sttModelManager.reloadLocalState()
        sttModelManager.refreshServerStatus(forceRefresh = true)
    }

    // 订阅单例后台下载完成 / 取消 / 失败事件反馈
    LaunchedEffect(sttModelManager) {
        sttModelManager.downloadEvents.collect { evt ->
            when (evt) {
                is SttDownloadUiEvent.Completed -> {
                    val tip = if (evt.isUpdate) "${evt.modelName} 已更新至最新版本！" else "${evt.modelName} 下载并启用成功！"
                    Toast.makeText(context, tip, Toast.LENGTH_SHORT).show()
                }
                is SttDownloadUiEvent.Cancelled -> {
                    Toast.makeText(context, "已取消下载并清理临时缓存文件", Toast.LENGTH_SHORT).show()
                }
                is SttDownloadUiEvent.Failed -> {
                    Toast.makeText(context, "下载失败: ${evt.reason}", Toast.LENGTH_LONG).show()
                }
            }
        }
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
                        text = "关闭后将隐藏写日记页面的语音灵动岛，并立即释放已加载的语音模型内存",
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
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "当前生效引擎: ${sttModelManager.getCurrentEngineDisplayName()}",
                    color = if (uiState.isFeatureEnabled) neonGreen else textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f)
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
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        softWrap = false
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "秘密基地服务器语音识别",
                        color = textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f)
                    )
                    VoiceSttStatusTag(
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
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

    // 3. 手机本地中文离线模型列表与存储透明看板
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "📱 手机本地离线模型（极速 · 断网可用）",
                color = neonAmber,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.weight(1f)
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
                    Text(
                        text = "通知基地拉取",
                        color = neonBlue,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        // 存储空间占用与一键巡检残留栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val diskText = SttModelDownloadHelper.formatStorageSize(uiState.totalLocalDiskBytes)
            Text(
                text = "💾 本地模型目录占用: $diskText",
                color = textSecondary,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.weight(1f)
            )
            if (uiState.downloadingModelId == null) {
                TextButton(
                    onClick = {
                        coroutineScope.launch {
                            val freed = sttModelManager.cleanupResidualsIfIdle()
                            sttModelManager.reloadLocalState()
                            val msg = if (freed > 0L) {
                                "已清理 ${SttModelDownloadHelper.formatStorageSize(freed)} 未完成的残留临时文件"
                            } else {
                                "检查完毕，手机本地无任何残留临时文件"
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text(
                        text = "🧹 检查残留",
                        color = neonBlue,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }

    uiState.models.forEach { model ->
        LocalSttModelItemCard(
            model = model,
            isActive = uiState.effectiveEngineId == model.id,
            isDownloadingThis = uiState.downloadingModelId == model.id,
            anyModelDownloading = uiState.downloadingModelId != null,
            downloadProgress = uiState.downloadProgress,
            downloadStageText = uiState.downloadStageText,
            textPrimary = textPrimary,
            textSecondary = textSecondary,
            neonBlue = neonBlue,
            neonGreen = neonGreen,
            neonAmber = neonAmber,
            neonRed = neonRed,
            cardBg = cardBg,
            onActivate = {
                coroutineScope.launch {
                    sttModelManager.selectEngine(model.id)
                    Toast.makeText(context, "已启用本地模型：${model.name}", Toast.LENGTH_SHORT).show()
                }
            },
            onStartDownload = { isUpdate ->
                if (networkRouteManager.isCurrentIntranet()) {
                    sttModelManager.startModelDownload(model, isUpdate = isUpdate)
                } else {
                    pendingExtranetDownload = model to isUpdate
                }
            },
            onCancelDownload = {
                sttModelManager.cancelCurrentDownload()
            },
            onRequestDelete = { pendingDeleteModel = model }
        )
    }

    // 4. 免下载兜底：Android 系统自带语音识别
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Android 系统自带语音识别",
                    color = if (isSysSupported) textPrimary else textSecondary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f)
                )
                VoiceSttStatusTag(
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
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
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
                    "确定从手机删除「${target.name}」（约 $mb MB）吗？删除后可随时重新从服务器下载。",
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

    // 非内网环境下载模型流量与耗时二次确认对话框
    pendingExtranetDownload?.let { (target, isUpdate) ->
        AlertDialog(
            onDismissRequest = { pendingExtranetDownload = null },
            containerColor = cardBg,
            title = {
                Text("当前处于非内网环境", color = textPrimary, fontWeight = FontWeight.Bold)
            },
            text = {
                val sizeMb = target.approxSizeMb.coerceAtLeast(1)
                Text(
                    "检测到当前未使用家庭局域网直连，离线模型「${target.name}」体积约 $sizeMb MB，外网下载速度较慢且可能消耗移动流量，建议回家连入家庭 Wi-Fi 后下载。是否仍要立即下载？",
                    color = textSecondary,
                    fontSize = 13.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toDownload = target
                        val updateFlag = isUpdate
                        pendingExtranetDownload = null
                        sttModelManager.startModelDownload(toDownload, isUpdate = updateFlag)
                    }
                ) {
                    Text("继续下载", color = neonAmber, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingExtranetDownload = null }) {
                    Text("取消", color = textSecondary)
                }
            }
        )
    }
}

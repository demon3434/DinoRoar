package com.example.dinoroar.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.stt.SttModelItemUi

@Composable
internal fun VoiceSttStatusTag(text: String, color: Color) {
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
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

/**
 * 单个手机本地离线语音模型卡片（支持实时进度网速展示与「✕ 取消」即时断流清理）
 */
@Composable
internal fun LocalSttModelItemCard(
    model: SttModelItemUi,
    isActive: Boolean,
    isDownloadingThis: Boolean,
    anyModelDownloading: Boolean,
    downloadProgress: Float,
    downloadStageText: String,
    textPrimary: Color,
    textSecondary: Color,
    neonBlue: Color,
    neonGreen: Color,
    neonAmber: Color,
    neonRed: Color,
    cardBg: Color,
    onActivate: () -> Unit,
    onStartDownload: (isUpdate: Boolean) -> Unit,
    onCancelDownload: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val sizeDesc = when {
        model.localSizeBytes > 0 -> "${model.localSizeBytes / (1024 * 1024)} MB · 已下载至手机本地"
        model.serverSizeBytes > 0 -> "${model.serverSizeBytes / (1024 * 1024)} MB · 可从服务器下载"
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
                    VoiceSttStatusTag(text = "有新版本", color = neonAmber)
                    Spacer(modifier = Modifier.width(6.dp))
                }
                VoiceSttStatusTag(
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
                Spacer(modifier = Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { downloadProgress },
                    color = neonBlue,
                    trackColor = textSecondary.copy(alpha = 0.2f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$downloadStageText (${(downloadProgress * 100).toInt()}%)",
                        color = neonBlue,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = neonRed.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, neonRed.copy(alpha = 0.8f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onCancelDownload() }
                    ) {
                        Text(
                            text = "✕ 取消",
                            color = neonRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(12.dp))
                if (model.isDownloadedLocally) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            enabled = !isActive && !anyModelDownloading,
                            onClick = onActivate,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isActive) neonGreen.copy(alpha = 0.25f) else neonBlue
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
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
                                enabled = !anyModelDownloading,
                                onClick = { onStartDownload(true) },
                                colors = ButtonDefaults.buttonColors(containerColor = neonAmber),
                                modifier = Modifier.height(40.dp)
                            ) {
                                Text("⬆ 更新", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        OutlinedButton(
                            enabled = !anyModelDownloading,
                            onClick = onRequestDelete,
                            border = BorderStroke(1.dp, neonRed.copy(alpha = 0.7f)),
                            modifier = Modifier.height(40.dp)
                        ) {
                            Text("清理缓存", color = neonRed, fontSize = 12.sp)
                        }
                    }
                } else {
                    Button(
                        enabled = model.availableOnServer && !anyModelDownloading,
                        onClick = { onStartDownload(false) },
                        colors = ButtonDefaults.buttonColors(containerColor = neonBlue),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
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


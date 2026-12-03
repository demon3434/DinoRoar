package com.example.dinoroar.ui.settings

import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.data.DataRepository
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.utils.FileUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private data class MediaCacheStats(
    val audioCount: Int = 0,
    val audioSize: Long = 0L,
    val imageCount: Int = 0,
    val imageSize: Long = 0L,
    val videoCount: Int = 0,
    val videoSize: Long = 0L,
    val totalSize: Long = 0L
)

/**
 * 多媒体数据传输、缓存统计与一键清理设置区块。
 */
@Composable
fun MediaSettingsSection(
    securePrefs: SecurePrefs,
    repository: DataRepository,
    coroutineScope: CoroutineScope,
    textPrimary: Color,
    textSecondary: Color,
    neonAmber: Color,
    cardBg: Color,
    onNavigateToVideoQuality: () -> Unit
) {
    val context = LocalContext.current
    val allAttachments by repository.allAttachmentsFlow.collectAsState(initial = emptyList())

    val mediaStats by remember(allAttachments) {
        derivedStateOf {
            var audioCount = 0
            var audioSize = 0L
            var imageCount = 0
            var imageSize = 0L
            var videoCount = 0
            var videoSize = 0L
            var totalSize = 0L

            allAttachments.forEach { att ->
                val path = att.localFilePath ?: return@forEach
                val file = File(path)
                if (file.exists()) {
                    val size = file.length()
                    totalSize += size
                    val mime = att.mimeType.lowercase(Locale.US)
                    when {
                        mime.startsWith("audio/") -> {
                            audioCount++
                            audioSize += size
                        }
                        mime.startsWith("image/") -> {
                            imageCount++
                            imageSize += size
                        }
                        mime.startsWith("video/") -> {
                            videoCount++
                            videoSize += size
                        }
                    }
                }
            }
            MediaCacheStats(audioCount, audioSize, imageCount, imageSize, videoCount, videoSize, totalSize)
        }
    }

    Text(
        text = "📁 多媒体数据传输与压缩设置",
        color = textPrimary,
        fontSize = 17.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace
    )

    var isWifiOnlyEnabled by remember { mutableStateOf(securePrefs.isWifiOnlyEnabled) }
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "📶 仅限 WiFi 同步媒体",
                    color = textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "开启后，录音和视频附件只会在连接 WiFi时上传",
                    color = textSecondary,
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Switch(
                checked = isWifiOnlyEnabled,
                onCheckedChange = {
                    isWifiOnlyEnabled = it
                    securePrefs.isWifiOnlyEnabled = it
                    Toast.makeText(context, "设置已保存", Toast.LENGTH_SHORT).show()
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = neonAmber,
                    checkedTrackColor = neonAmber.copy(alpha = 0.5f)
                )
            )
        }
    }

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onNavigateToVideoQuality() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "🎬 视频压缩品质 (全局设定)",
                    color = textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                val qualityLabel = when (securePrefs.globalVideoQuality) {
                    "360p" -> "极小 (360P)"
                    "480p" -> "标清 (480P)"
                    "720p" -> "高清 (720P)"
                    "1080p" -> "超清 (1080P)"
                    else -> "高清 (720P)"
                }
                Text(
                    text = "当前压缩质量: $qualityLabel",
                    color = textSecondary,
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = textSecondary
            )
        }
    }

    Spacer(modifier = Modifier.height(8.dp))

    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "🧹 多媒体附件管理",
                color = textPrimary,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "清理多媒体附件缓存，联网后仍可从秘密基地预览播放。",
                color = textSecondary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                lineHeight = 16.sp
            )

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MediaStatColumn(
                    title = "🔊 语音",
                    count = mediaStats.audioCount,
                    sizeBytes = mediaStats.audioSize,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    neonAmber = neonAmber,
                    modifier = Modifier.weight(1f)
                )
                MediaStatColumn(
                    title = "📸 图片",
                    count = mediaStats.imageCount,
                    sizeBytes = mediaStats.imageSize,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    neonAmber = neonAmber,
                    modifier = Modifier.weight(1f)
                )
                MediaStatColumn(
                    title = "📹 视频",
                    count = mediaStats.videoCount,
                    sizeBytes = mediaStats.videoSize,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    neonAmber = neonAmber,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = textSecondary.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("本地缓存总计：", color = textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(
                    FileUtils.formatFileSize(mediaStats.totalSize, decimals = 2),
                    color = neonAmber,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    coroutineScope.launch(Dispatchers.IO) {
                        try {
                            val synced = repository.getAllSyncedAttachments()
                            var cleanedCount = 0
                            var cleanedSize = 0L
                            synced.forEach { att ->
                                val path = att.localFilePath ?: return@forEach
                                val file = File(path)
                                if (file.exists()) {
                                    cleanedSize += file.length()
                                    file.delete()
                                }
                                repository.insertAttachment(att.copy(localFilePath = null))
                                cleanedCount++
                            }
                            withContext(Dispatchers.Main) {
                                val mb = "%.2f".format(cleanedSize / (1024f * 1024f))
                                Toast.makeText(
                                    context,
                                    "清理缓存成功！已清理 $cleanedCount 个缓存文件，释放约 ${mb}MB 空间！",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        } catch (e: Exception) {
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, "清理缓存失败: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = neonAmber),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("立即清理", color = Color.Black, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun MediaStatColumn(
    title: String,
    count: Int,
    sizeBytes: Long,
    textPrimary: Color,
    textSecondary: Color,
    neonAmber: Color,
    modifier: Modifier = Modifier
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Text(title, color = textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(4.dp))
        Text("$count 个文件", color = textSecondary, fontSize = 11.sp)
        Text(
            FileUtils.formatFileSize(sizeBytes, decimals = 2),
            color = neonAmber,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

/**
 * 视频压缩清晰度单选子页面区块。
 */
@Composable
fun VideoQualitySettingsSection(
    securePrefs: SecurePrefs,
    textPrimary: Color,
    neonBlue: Color,
    cardBg: Color,
    onQualitySelected: () -> Unit
) {
    val context = LocalContext.current
    Text(
        text = "🎬 视频录像压缩品质 (三级单选)",
        color = textPrimary,
        fontSize = 17.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace
    )

    val qualities = listOf(
        "360p" to "极小体积 (360P) [日记留影最省空间]",
        "480p" to "标清流畅 (480P) [适合家庭小空间调试]",
        "720p" to "高清标准 (720P) [清晰省流最佳比例]",
        "1080p" to "超清画质 (1080P) [细节饱满画幅清晰]"
    )

    qualities.forEach { (id, label) ->
        val isSelected = securePrefs.globalVideoQuality == id
        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = cardBg),
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    width = if (isSelected) 2.dp else 1.dp,
                    color = if (isSelected) neonBlue else Color.Transparent,
                    shape = RoundedCornerShape(12.dp)
                )
                .clickable {
                    securePrefs.globalVideoQuality = id
                    Toast.makeText(context, "视频压缩品质已保存！", Toast.LENGTH_SHORT).show()
                    onQualitySelected()
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = label,
                    color = if (isSelected) neonBlue else textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                if (isSelected) {
                    Text(text = "✔", color = neonBlue, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}


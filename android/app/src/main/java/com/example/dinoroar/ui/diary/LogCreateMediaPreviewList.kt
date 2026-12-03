package com.example.dinoroar.ui.diary

import android.content.Intent
import android.media.MediaPlayer
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.example.dinoroar.data.local.ActivityStateTracker
import com.example.dinoroar.data.local.AttachmentEntity
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.common.downloadAttachmentFile
import com.example.dinoroar.ui.common.rememberUriImage
import com.example.dinoroar.ui.common.rememberVideoThumbnail
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * 日记编辑/创建页面已选多媒体留念（图片、视频、录音）预览与重命名列表组件。
 */
@Composable
fun LogCreateMediaPreviewList(
    selectedImageUris: MutableList<Uri>,
    selectedVideoUris: MutableList<Uri>,
    recordedFiles: MutableList<File>,
    tempAttachments: MutableList<TempAttachment>,
    initialAttachments: List<AttachmentEntity>,
    apiService: DinoApiService,
    securePrefs: SecurePrefs,
    neonBlue: Color,
    neonGreen: Color,
    neonRed: Color,
    textPrimary: Color,
    textSecondary: Color,
    cardBg: Color,
    onPreviewImage: (Uri) -> Unit,
    onRemoveImage: (Uri) -> Unit,
    onRemoveVideo: (Uri) -> Unit,
    onRemoveAudio: (File) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val isDark = LocalAppColors.current.isDark

    var activeVoiceFile by remember { mutableStateOf<File?>(null) }
    var isVoicePlaying by remember { mutableStateOf(false) }
    var voicePositionMs by remember { mutableLongStateOf(0L) }
    var voiceDurationMs by remember { mutableLongStateOf(0L) }
    var lastSeekElapsedMs by remember { mutableLongStateOf(0L) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    fun stopAndReleaseVoicePlayer() {
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        mediaPlayer?.release()
        mediaPlayer = null
        activeVoiceFile = null
        isVoicePlaying = false
        voicePositionMs = 0L
        voiceDurationMs = 0L
    }

    DisposableEffect(Unit) {
        onDispose {
            stopAndReleaseVoicePlayer()
        }
    }

    LaunchedEffect(recordedFiles.size) {
        val current = activeVoiceFile
        if (current != null && recordedFiles.none { it.absolutePath == current.absolutePath }) {
            stopAndReleaseVoicePlayer()
        }
    }

    LaunchedEffect(activeVoiceFile, isVoicePlaying, mediaPlayer) {
        val player = mediaPlayer
        if (activeVoiceFile == null || !isVoicePlaying || player == null) return@LaunchedEffect
        while (true) {
            if (mediaPlayer !== player) break
            try {
                val duration = player.duration.coerceAtLeast(0).toLong()
                val inSeekDebounce = (SystemClock.elapsedRealtime() - lastSeekElapsedMs) < 400L
                val position = if (inSeekDebounce) {
                    voicePositionMs
                } else {
                    player.currentPosition.coerceAtLeast(0).toLong()
                }
                voiceDurationMs = duration
                voicePositionMs = position
            } catch (_: Exception) {
                break
            }
            delay(250L)
        }
    }

    fun findTempAttachmentForUri(uri: Uri): TempAttachment? =
        tempAttachments.find {
            it.sourceUri == uri || (uri.scheme == "file" && it.file?.absolutePath == uri.path)
        }

    fun resolveMediaSize(uri: Uri, tempAtt: TempAttachment?): Long = when {
        tempAtt?.status == "ready" && tempAtt.file != null -> tempAtt.file.length()
        uri.scheme == "file" -> initialAttachments.find { it.localFilePath == uri.path }?.fileSize ?: 0L
        else -> 0L
    }

    fun updateTempTitle(tempAtt: TempAttachment?, newTitle: String) {
        val idx = tempAttachments.indexOfFirst { it.uuid == tempAtt?.uuid }
        if (idx != -1) {
            tempAttachments[idx] = tempAttachments[idx].copy(title = newTitle)
        }
    }

    suspend fun ensureLocalFileReady(uri: Uri, downloadingHint: String, failedHint: String): Boolean {
        val targetFile = if (uri.scheme == "file") File(uri.path ?: "") else null
        if (targetFile != null && !targetFile.exists()) {
            Toast.makeText(context, downloadingHint, Toast.LENGTH_SHORT).show()
            val initialAtt = initialAttachments.find { it.localFilePath == targetFile.absolutePath }
            val uuid = initialAtt?.uuid ?: targetFile.nameWithoutExtension
            val ok = downloadAttachmentFile(apiService, uuid, targetFile)
            if (!ok) {
                Toast.makeText(context, failedHint, Toast.LENGTH_SHORT).show()
                return false
            }
        }
        return true
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // A. 已选图片现场留念
        if (selectedImageUris.isNotEmpty()) {
            Text(
                text = "📸 已选图片现场留念 (${selectedImageUris.size}/9):",
                color = textPrimary,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                selectedImageUris.chunked(3).forEach { chunk ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        chunk.forEach { uri ->
                            val bitmap = rememberUriImage(uri, context)
                            val tempAtt = findTempAttachmentForUri(uri)
                            EditableMediaGridCard(
                                thumbnail = bitmap,
                                contentDescription = "Image preview",
                                isVideo = false,
                                isCompressing = tempAtt?.status == "compressing",
                                fileSizeBytes = resolveMediaSize(uri, tempAtt),
                                title = tempAtt?.title,
                                cardBg = cardBg,
                                neonBlue = neonBlue,
                                neonGreen = neonGreen,
                                textPrimary = textPrimary,
                                textSecondary = textSecondary,
                                deleteContentDescription = "删除图片",
                                modifier = Modifier.weight(1f),
                                onCardClick = {
                                    coroutineScope.launch {
                                        if (ensureLocalFileReady(uri, "正在从秘密基地拉取图片留念...", "拉取图片失败，请检查网络连接！")) {
                                            onPreviewImage(uri)
                                        }
                                    }
                                },
                                onDeleteClick = { onRemoveImage(uri) },
                                onTitleChange = { updateTempTitle(tempAtt, it) }
                            )
                        }
                        repeat(3 - chunk.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // B. 已选视频现场留念
        if (selectedVideoUris.isNotEmpty()) {
            Text(
                text = "🎥 已选视频现场留念 (${selectedVideoUris.size}/3):",
                color = textPrimary,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                selectedVideoUris.chunked(3).forEach { chunk ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        chunk.forEach { uri ->
                            val thumbnail = rememberVideoThumbnail(uri, context)
                            val tempAtt = findTempAttachmentForUri(uri)
                            EditableMediaGridCard(
                                thumbnail = thumbnail,
                                contentDescription = "Video preview",
                                isVideo = true,
                                isCompressing = tempAtt?.status == "compressing",
                                fileSizeBytes = resolveMediaSize(uri, tempAtt),
                                title = tempAtt?.title,
                                cardBg = cardBg,
                                neonBlue = neonBlue,
                                neonGreen = neonGreen,
                                textPrimary = textPrimary,
                                textSecondary = textSecondary,
                                deleteContentDescription = "删除视频",
                                modifier = Modifier.weight(1f),
                                onCardClick = {
                                    coroutineScope.launch {
                                        if (!ensureLocalFileReady(uri, "正在从秘密基地拉取视频留念...", "拉取视频失败，请检查网络连接！")) {
                                            return@launch
                                        }
                                        try {
                                            ActivityStateTracker.markOneShotSystemExternalJump()
                                            val playUri = if (uri.scheme == "file") {
                                                val file = File(uri.path ?: "")
                                                FileProvider.getUriForFile(context, "com.example.dinoroar.fileprovider", file)
                                            } else {
                                                uri
                                            }
                                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                                setDataAndType(playUri, "video/*")
                                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                            }
                                            context.startActivity(intent)
                                        } catch (e: Exception) {
                                            ActivityStateTracker.consumeOneShotSystemExternalJump()
                                            Log.e("LogCreateScreen", "Play video failed", e)
                                            Toast.makeText(context, "无法播放该视频", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                },
                                onDeleteClick = { onRemoveVideo(uri) },
                                onTitleChange = { updateTempTitle(tempAtt, it) }
                            )
                        }
                        repeat(3 - chunk.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        // C. 已选语音留言列表
        if (recordedFiles.isNotEmpty()) {
            Text(
                text = "🔊 已选语音留念 (${recordedFiles.size}/5):",
                color = textPrimary,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace
            )

            recordedFiles.forEachIndexed { index, voiceFile ->
                val isCurrentActive = activeVoiceFile?.absolutePath == voiceFile.absolutePath
                val isCurrentPlaying = isCurrentActive && isVoicePlaying
                val tempAtt = tempAttachments.find { it.file?.absolutePath == voiceFile.absolutePath }
                val audioSize = when {
                    tempAtt?.status == "ready" && tempAtt.file != null -> tempAtt.file.length()
                    voiceFile.exists() -> voiceFile.length()
                    else -> initialAttachments.find { it.localFilePath == voiceFile.absolutePath }?.fileSize ?: 0L
                }
                AudioAttachmentRow(
                    index = index,
                    initialTitle = tempAtt?.title,
                    audioSizeBytes = audioSize,
                    isActive = isCurrentActive,
                    isPlaying = isCurrentPlaying,
                    currentPositionMs = if (isCurrentActive) voicePositionMs else 0L,
                    durationMs = if (isCurrentActive) voiceDurationMs else 0L,
                    isDark = isDark,
                    cardBg = cardBg,
                    neonBlue = neonBlue,
                    neonRed = neonRed,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    audioKey = voiceFile.absolutePath,
                    onTogglePlay = {
                        when {
                            isCurrentActive && isVoicePlaying -> {
                                mediaPlayer?.pause()
                                isVoicePlaying = false
                            }
                            isCurrentActive && !isVoicePlaying -> {
                                val player = mediaPlayer
                                if (player != null) {
                                    player.start()
                                    isVoicePlaying = true
                                } else {
                                    stopAndReleaseVoicePlayer()
                                }
                            }
                            else -> {
                                coroutineScope.launch {
                                    if (!voiceFile.exists()) {
                                        Toast.makeText(context, "正在从秘密基地读取留言录音...", Toast.LENGTH_SHORT).show()
                                        val initialAtt = initialAttachments.find { it.localFilePath == voiceFile.absolutePath }
                                        val uuid = initialAtt?.uuid ?: voiceFile.nameWithoutExtension
                                        val ok = downloadAttachmentFile(apiService, uuid, voiceFile)
                                        if (!ok) {
                                            Toast.makeText(context, "读取录音失败，请检查网络连接！", Toast.LENGTH_SHORT).show()
                                            return@launch
                                        }
                                    }
                                    stopAndReleaseVoicePlayer()
                                    try {
                                        val created = MediaPlayer().apply {
                                            setDataSource(voiceFile.absolutePath)
                                            prepare()
                                            setOnCompletionListener { stopAndReleaseVoicePlayer() }
                                            setOnErrorListener { _, _, _ ->
                                                stopAndReleaseVoicePlayer()
                                                Toast.makeText(context, "播放失败", Toast.LENGTH_SHORT).show()
                                                true
                                            }
                                            start()
                                        }
                                        mediaPlayer = created
                                        activeVoiceFile = voiceFile
                                        isVoicePlaying = true
                                        voiceDurationMs = created.duration.coerceAtLeast(0).toLong()
                                        voicePositionMs = 0L
                                    } catch (_: Exception) {
                                        stopAndReleaseVoicePlayer()
                                        Toast.makeText(context, "播放失败", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                    },
                    onSeekTo = { targetMs ->
                        if (activeVoiceFile?.absolutePath == voiceFile.absolutePath) {
                            lastSeekElapsedMs = SystemClock.elapsedRealtime()
                            voicePositionMs = targetMs
                            try {
                                mediaPlayer?.seekTo(targetMs.toInt())
                            } catch (_: Exception) {
                            }
                        }
                    },
                    onTitleChange = { updateTempTitle(tempAtt, it) },
                    onDeleteClick = {
                        if (isCurrentActive) {
                            stopAndReleaseVoicePlayer()
                        }
                        val isExisting = initialAttachments.any { it.localFilePath == voiceFile.absolutePath }
                        if (!isExisting) {
                            voiceFile.delete()
                        }
                        onRemoveAudio(voiceFile)
                    }
                )
            }
        }
    }
}

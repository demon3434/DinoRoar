@file:OptIn(androidx.media3.common.util.UnstableApi::class)
package com.example.dinoroar.ui.diary

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.example.dinoroar.data.local.AttachmentEntity
import com.example.dinoroar.data.local.StorageDirs
import com.example.dinoroar.network.MediaCacheManager
import com.example.dinoroar.utils.FileUtils
import kotlinx.coroutines.delay
import java.io.File
import java.util.Locale

private const val SEEK_DEBOUNCE_WINDOW_MS = 400L

/**
 * 日记详情页音频试听区块的当前播放状态快照。
 */
data class AudioPlaybackUiState(
    val activeAudioUuid: String? = null,
    val isPlaying: Boolean = false,
    val bufferingAudioUuid: String? = null,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L
)

/**
 * 点击音频卡片顶部播放区时解析出的交互动作。
 */
enum class AudioTapAction {
    PLAY_NEW,
    PAUSE,
    RESUME,
    STOP,
    IGNORE
}

/**
 * 根据当前播放状态、点击目标与下载拦截态决定触发动作：
 * - 下载中忽略点击；
 * - 当前目标仍在缓冲中时停止释放；
 * - 当前目标正在播放时暂停并保留进度条；
 * - 当前目标处于暂停态时继续播放；
 * - 其余情况均释放旧实例并切入新条目播放。
 */
fun resolveAudioTapAction(
    state: AudioPlaybackUiState,
    clickedUuid: String,
    isDownloading: Boolean
): AudioTapAction = when {
    isDownloading -> AudioTapAction.IGNORE
    state.activeAudioUuid == clickedUuid && state.bufferingAudioUuid == clickedUuid -> AudioTapAction.STOP
    state.activeAudioUuid == clickedUuid && state.isPlaying -> AudioTapAction.PAUSE
    state.activeAudioUuid == clickedUuid && !state.isPlaying -> AudioTapAction.RESUME
    else -> AudioTapAction.PLAY_NEW
}

/**
 * 解析音频展示标题：优先取用户自定义备注，其次取原始文件名，缺省时按序号兜底。
 */
fun resolveAudioDisplayTitle(title: String?, fileName: String, index: Int): String {
    val cleanTitle = title?.trim().orEmpty()
    if (cleanTitle.isNotEmpty()) return cleanTitle
    val cleanFileName = fileName.trim()
    if (cleanFileName.isNotEmpty()) return cleanFileName
    return "语音留念 #${index + 1}"
}

/**
 * 将毫秒时长格式化为易读的时间文本（不足 1 小时为 `MM:SS`，满 1 小时为 `H:MM:SS`）。
 */
fun formatAudioDuration(durationMs: Long): String {
    if (durationMs <= 0L) return "00:00"
    val totalSeconds = durationMs / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

/**
 * 日记详情页录音附件试听区块（分区标题 + 高对比度卡片列表 + 单条目互斥 ExoPlayer 边下边播与进度拖动）。
 */
@Composable
fun LogDetailAudioSection(
    audioAttachments: List<AttachmentEntity>,
    isDownloadingMap: Map<String, Boolean>,
    serverBaseUrl: String,
    token: String?,
    isDark: Boolean,
    cardBg: Color,
    neonBlue: Color,
    neonGreen: Color,
    textPrimary: Color,
    textSecondary: Color,
    onAudioPlaybackFinished: (AttachmentEntity) -> Unit
) {
    val context = LocalContext.current
    var playbackState by remember { mutableStateOf(AudioPlaybackUiState()) }
    var audioPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var lastSeekElapsedMs by remember { mutableLongStateOf(0L) }

    fun releaseActivePlayer() {
        audioPlayer?.stop()
        audioPlayer?.release()
        audioPlayer = null
        playbackState = AudioPlaybackUiState()
    }

    DisposableEffect(Unit) {
        onDispose {
            audioPlayer?.release()
            audioPlayer = null
        }
    }

    // 附件列表变化且当前活跃条目已被移除时，立刻停播并清理状态
    LaunchedEffect(audioAttachments) {
        val activeUuid = playbackState.activeAudioUuid ?: playbackState.bufferingAudioUuid
        if (activeUuid != null && audioAttachments.none { it.uuid == activeUuid }) {
            releaseActivePlayer()
        }
    }

    // 仅在播放态轮询当前位置与总时长，并在刚触发 Seek 的短窗口内避免旧位置闪回
    LaunchedEffect(playbackState.activeAudioUuid, playbackState.isPlaying, audioPlayer) {
        val activeUuid = playbackState.activeAudioUuid
        val player = audioPlayer
        if (activeUuid == null || !playbackState.isPlaying || player == null) return@LaunchedEffect
        while (true) {
            if (audioPlayer !== player) break
            val duration = player.duration.takeIf { it > 0L } ?: playbackState.durationMs
            val inSeekDebounce = (SystemClock.elapsedRealtime() - lastSeekElapsedMs) < SEEK_DEBOUNCE_WINDOW_MS
            val position = if (inSeekDebounce) {
                playbackState.currentPositionMs
            } else {
                player.currentPosition.coerceAtLeast(0L)
            }
            if (position != playbackState.currentPositionMs || duration != playbackState.durationMs) {
                playbackState = playbackState.copy(
                    currentPositionMs = position,
                    durationMs = duration
                )
            }
            delay(250L)
        }
    }

    if (audioAttachments.isEmpty()) return

    Text(
        text = "🔊 现场录音 (${audioAttachments.size}):",
        color = textPrimary,
        fontSize = 14.sp,
        fontFamily = FontFamily.Monospace
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        audioAttachments.forEachIndexed { index, att ->
            val isDownloading = isDownloadingMap[att.uuid] ?: false
            val isActiveThis = playbackState.activeAudioUuid == att.uuid
            val isPlayingThis = isActiveThis && playbackState.isPlaying
            val isBufferingThis = playbackState.bufferingAudioUuid == att.uuid
            val sizeStr = remember(att.fileSize) { FileUtils.formatFileSize(att.fileSize) }
            val displayTitle = remember(att.title, att.fileName, index) {
                resolveAudioDisplayTitle(att.title, att.fileName, index)
            }

            AudioAttachmentCard(
                audioKey = att.uuid,
                displayTitle = displayTitle,
                sizeStr = sizeStr,
                isDownloading = isDownloading,
                isActive = isActiveThis,
                isPlaying = isPlayingThis,
                isBuffering = isBufferingThis,
                currentPositionMs = if (isActiveThis) playbackState.currentPositionMs else 0L,
                durationMs = if (isActiveThis) playbackState.durationMs else 0L,
                isDark = isDark,
                cardBg = cardBg,
                neonBlue = neonBlue,
                neonGreen = neonGreen,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                onTogglePlayPause = {
                    when (resolveAudioTapAction(playbackState, att.uuid, isDownloading)) {
                        AudioTapAction.IGNORE -> Unit
                        AudioTapAction.STOP -> releaseActivePlayer()
                        AudioTapAction.PAUSE -> {
                            audioPlayer?.pause()
                            playbackState = playbackState.copy(isPlaying = false)
                        }
                        AudioTapAction.RESUME -> {
                            val player = audioPlayer
                            if (player == null) {
                                releaseActivePlayer()
                            } else {
                                player.play()
                                playbackState = playbackState.copy(isPlaying = true)
                            }
                        }
                        AudioTapAction.PLAY_NEW -> {
                            releaseActivePlayer()
                            startAudioPlayback(
                                context = context,
                                att = att,
                                serverBaseUrl = serverBaseUrl,
                                token = token,
                                onPlayerCreated = { created -> audioPlayer = created },
                                onStateUpdate = { update -> playbackState = update(playbackState) },
                                onReleaseCurrent = { releaseActivePlayer() },
                                isCurrentPlayer = { candidate -> audioPlayer === candidate },
                                onAudioPlaybackFinished = onAudioPlaybackFinished
                            )
                        }
                    }
                },
                onSeekTo = { targetMs ->
                    if (playbackState.activeAudioUuid == att.uuid) {
                        lastSeekElapsedMs = SystemClock.elapsedRealtime()
                        playbackState = playbackState.copy(currentPositionMs = targetMs)
                        audioPlayer?.seekTo(targetMs)
                    }
                }
            )
        }
    }
}

/**
 * 构建并启动单条音频的 ExoPlayer 边下边播实例，失败时自动释放并复位状态。
 */
private fun startAudioPlayback(
    context: Context,
    att: AttachmentEntity,
    serverBaseUrl: String,
    token: String?,
    onPlayerCreated: (ExoPlayer) -> Unit,
    onStateUpdate: ((AudioPlaybackUiState) -> AudioPlaybackUiState) -> Unit,
    onReleaseCurrent: () -> Unit,
    isCurrentPlayer: (ExoPlayer) -> Boolean,
    onAudioPlaybackFinished: (AttachmentEntity) -> Unit
) {
    onStateUpdate {
        AudioPlaybackUiState(
            activeAudioUuid = att.uuid,
            isPlaying = true,
            bufferingAudioUuid = att.uuid
        )
    }
    val localFile = StorageDirs.resolveUserMediaFile(context, att.localFilePath, "${att.uuid}.m4a")
    val streamUrl = "$serverBaseUrl/api/attachments/download/${att.uuid}?token=${token ?: ""}"
    val playUri = if (localFile.exists()) Uri.fromFile(localFile) else Uri.parse(streamUrl)

    var player: ExoPlayer? = null
    try {
        val cacheFactory = MediaCacheManager.createCacheDataSourceFactory(context, token)
        val mediaItem = MediaItem.Builder()
            .setUri(playUri)
            .setMimeType(MimeTypes.AUDIO_MP4)
            .build()
        val mediaSource = ProgressiveMediaSource.Factory(cacheFactory)
            .createMediaSource(mediaItem)

        val createdPlayer = ExoPlayer.Builder(context).build()
        player = createdPlayer
        onPlayerCreated(createdPlayer)
        createdPlayer.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (!isCurrentPlayer(createdPlayer)) return
                when (state) {
                    Player.STATE_BUFFERING -> {
                        onStateUpdate { it.copy(bufferingAudioUuid = att.uuid) }
                    }
                    Player.STATE_READY -> {
                        onStateUpdate {
                            it.copy(
                                bufferingAudioUuid = null,
                                durationMs = createdPlayer.duration.coerceAtLeast(0L),
                                isPlaying = createdPlayer.playWhenReady
                            )
                        }
                    }
                    Player.STATE_ENDED -> {
                        onReleaseCurrent()
                        onAudioPlaybackFinished(att)
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!isCurrentPlayer(createdPlayer)) return
                onReleaseCurrent()
                Toast.makeText(
                    context,
                    "音频播放出错：${error.localizedMessage ?: "无法播放该音频"}",
                    Toast.LENGTH_SHORT
                ).show()
            }
        })
        createdPlayer.setMediaSource(mediaSource)
        createdPlayer.prepare()
        createdPlayer.playWhenReady = true
    } catch (e: Exception) {
        player?.release()
        onReleaseCurrent()
        Toast.makeText(
            context,
            "音频播放出错：${e.message ?: "无法播放该音频"}",
            Toast.LENGTH_SHORT
        ).show()
    }
}

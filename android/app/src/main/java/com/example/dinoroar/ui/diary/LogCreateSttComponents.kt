package com.example.dinoroar.ui.diary

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.media.DiagnosticLogger
import com.example.dinoroar.stt.SttCoordinator
import com.example.dinoroar.stt.SttStartOutcome
import com.example.dinoroar.stt.TooShortAudioException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private object Log {
    fun i(tag: String, msg: String) { DiagnosticLogger.log(tag, "I", msg) }
    fun w(tag: String, msg: String, tr: Throwable? = null) { DiagnosticLogger.log(tag, "W", msg, tr) }
    fun e(tag: String, msg: String, tr: Throwable? = null) { DiagnosticLogger.log(tag, "E", msg, tr) }
}

enum class SttTargetField {
    TITLE,
    CONTENT,
    OWN_THOUGHTS
}

/**
 * 屏幕中央半透明音浪与手势提示 HUD (Center Wave HUD)
 */
@Composable
fun CenterWaveHud(
    isRecording: Boolean,
    isTranscribing: Boolean,
    isCancelHovered: Boolean,
    amplitude: Float = 0.5f,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = if (isCancelHovered) Color(0xD98B0000) else Color(0xD91E2235),
            border = BorderStroke(
                width = 1.dp,
                color = if (isCancelHovered) Color(0xFFFF5555) else Color(0xFF00E5FF)
            ),
            shadowElevation = 8.dp,
            modifier = Modifier.padding(32.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = when {
                        isTranscribing -> "🦖 小恐龙正在识别中..."
                        isCancelHovered -> "⚠️ 松开手指，取消识别"
                        else -> "🎙️ 小恐龙正在倾听..."
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )

                Spacer(modifier = Modifier.height(16.dp))

                if (isTranscribing) {
                    CircularProgressIndicator(
                        color = Color(0xFF00E5FF),
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(36.dp)
                    )
                } else {
                    val scale = (0.35f + amplitude.coerceIn(0f, 1f) * 0.85f)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.height(34.dp)
                    ) {
                        val baseHeights = if (isCancelHovered) {
                            listOf(8f, 12f, 8f, 12f, 8f)
                        } else {
                            listOf(14f * scale, 26f * scale, 20f * scale, 30f * scale, 16f * scale)
                        }
                        baseHeights.forEach { h ->
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(h.coerceIn(6f, 34f).dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(if (isCancelHovered) Color(0xFFFF5555) else Color(0xFF00E5FF))
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = when {
                        isTranscribing -> "请稍等片刻，文字即将呈现"
                        isCancelHovered -> "释放后将直接丢弃本次录音"
                        else -> "💡 向上滑动手指可取消语音录制"
                    },
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.8f)
                )
            }
        }
    }
}

/**
 * 带着 🎙️ 图标的语音转写交互胶囊按钮（底层由 SttCoordinator 自动调度云端 / 本地离线 / 系统语音）
 */
@Composable
fun VoiceInputButton(
    targetField: SttTargetField,
    sttCoordinator: SttCoordinator,
    onAppendText: (SttTargetField, String) -> Unit,
    onHudStateChange: (active: Boolean, recording: Boolean, transcribing: Boolean, cancel: Boolean) -> Unit,
    onPressStart: ((SttTargetField) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sttUiState by sttCoordinator.uiState.collectAsStateWithLifecycle()

    // 若用户在设置菜单关闭了语音输入总开关，直接隐藏麦克风按钮
    if (!sttUiState.isFeatureEnabled) {
        return
    }

    var isRecording by remember { mutableStateOf(false) }
    var isTranscribing by remember { mutableStateOf(false) }
    var isCancelHovered by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            if (isRecording) {
                scope.launch {
                    sttCoordinator.cancelSession()
                }
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            Toast.makeText(context, "已获取麦克风权限，请长按按钮开始说话～", Toast.LENGTH_SHORT).show()
        } else {
            Log.w("VoiceInputButton", "RECORD_AUDIO permission denied by user")
            Toast.makeText(context, "语音功能需要麦克风录音权限哦！", Toast.LENGTH_SHORT).show()
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = when {
            isTranscribing -> Color(0xFF1E2A38)
            isRecording && isCancelHovered -> Color(0xFF8B0000)
            isRecording -> Color(0xFFD32F2F)
            else -> Color(0xFF2A2D3E)
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isRecording) Color(0xFFFF5555) else Color(0xFF3F445D)
        ),
        modifier = modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    if (isTranscribing) continue

                    onPressStart?.invoke(targetField)

                    val hasPerm = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED

                    if (!hasPerm) {
                        Log.i("VoiceInputButton", "Requesting RECORD_AUDIO permission...")
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        continue
                    }

                    // 异步启动选定的 STT 会话
                    isCancelHovered = false
                    var sessionStarted = false
                    scope.launch {
                        when (sttCoordinator.startSession()) {
                            SttStartOutcome.STARTED -> {
                                sessionStarted = true
                                isRecording = true
                                onHudStateChange(true, true, false, false)
                            }
                            SttStartOutcome.NO_AVAILABLE_ENGINE -> {
                                Toast.makeText(
                                    context,
                                    "当前未配置可用语音引擎，请前往「设置 → 语音识别设置」下载启用离线模型",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                            SttStartOutcome.FEATURE_DISABLED -> {}
                            SttStartOutcome.DEVICE_START_FAILED -> {
                                Toast.makeText(context, "无法启动录音或语音服务", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }

                    var isCancelled = false
                    val startY = down.position.y

                    while (true) {
                        val event = awaitPointerEvent()
                        val pointerChange = event.changes.firstOrNull { it.id == down.id }
                        if (pointerChange == null || !pointerChange.pressed) {
                            break
                        }
                        pointerChange.consume()

                        val dragDistanceY: Float = pointerChange.position.y - startY
                        val currentCancelled = dragDistanceY < -200.0f
                        if (isCancelHovered != currentCancelled && (isRecording || sessionStarted)) {
                            isCancelHovered = currentCancelled
                            onHudStateChange(true, true, false, currentCancelled)
                        }
                        isCancelled = currentCancelled
                    }

                    scope.launch {
                        if (!isRecording && !sessionStarted) {
                            sttCoordinator.cancelSession()
                            onHudStateChange(false, false, false, false)
                            return@launch
                        }

                        isRecording = false
                        if (isCancelled) {
                            Log.i("VoiceInputButton", "STT recording cancelled by swipe-up")
                            sttCoordinator.cancelSession()
                            onHudStateChange(false, false, false, false)
                            return@launch
                        }

                        isTranscribing = true
                        onHudStateChange(true, false, true, false)

                        try {
                            val outcome = sttCoordinator.stopAndTranscribe()
                            withContext(Dispatchers.Main) {
                                outcome.onSuccess { res ->
                                    val rawText = res.text.trim()
                                    val cleanText = rawText.replace(Regex("^[?。.,！!？\\s]+$"), "")
                                    if (cleanText.isNotBlank()) {
                                        onAppendText(targetField, rawText)
                                        val toastMsg = res.fallbackNotice ?: "✨ 语音转换成功！"
                                        val duration = if (res.fallbackNotice != null) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
                                        Toast.makeText(context, toastMsg, duration).show()
                                    } else {
                                        val toastMsg = res.fallbackNotice ?: "没听清，请长按说话再试一次哦～"
                                        Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
                                    }
                                }.onFailure { err ->
                                    if (err is TooShortAudioException) {
                                        Toast.makeText(context, err.message ?: "说话时间太短啦，请长按说话哦～", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Log.e("VoiceInputButton", "STT failed: ${err.message}", err)
                                        Toast.makeText(context, "语音识别失败: ${err.message}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        } finally {
                            withContext(Dispatchers.Main) {
                                isTranscribing = false
                                onHudStateChange(false, false, false, false)
                            }
                        }
                    }
                }
            }
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "🎙️", fontSize = 13.sp)
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = when {
                    isTranscribing -> "识别中..."
                    isRecording -> "松开结束"
                    else -> "按住说话"
                },
                fontSize = 12.sp,
                color = if (isRecording) Color.White else Color(0xFFB0BEC5),
                fontWeight = if (isRecording) FontWeight.Bold else FontWeight.Normal
            )
        }
    }
}

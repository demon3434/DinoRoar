package com.example.dinoroar.ui.diary

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.media.DiagnosticLogger
import com.example.dinoroar.stt.SttCoordinator
import com.example.dinoroar.stt.SttStartOutcome
import com.example.dinoroar.stt.TooShortAudioException
import com.example.dinoroar.theme.LocalAppColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot

private object SttUiLog {
    fun i(tag: String, msg: String) { DiagnosticLogger.log(tag, "I", msg) }
    fun w(tag: String, msg: String, tr: Throwable? = null) { DiagnosticLogger.log(tag, "W", msg, tr) }
    fun e(tag: String, msg: String, tr: Throwable? = null) { DiagnosticLogger.log(tag, "E", msg, tr) }
}

private enum class GestureReleaseIntent {
    NONE,
    CANCEL,
    LOCK_HANDS_FREE,
    STOP_AND_TRANSCRIBE
}

/**
 * 挂载在日记编辑页底部的「右下角双拼灵动胶囊 ↔ 底部主题恐龙语音岛」：
 * - 仅包裹底部实际区域且绝不在兄弟节点挂全屏 pointerInput，100% 不干扰底层表单滚动、文本框唤起输入法与保存按钮；
 * - 目标选择小舱独立悬浮于主胶囊正上方，主胶囊固定双字宽度，0 横向伸缩跳变；
 * - 支持 <250ms 轻点免提锁定、≥250ms 长按对讲（↑ 上滑取消 + ← 左滑向屏幕内侧锁定免提）。
 */
@Composable
fun BoxScope.NeonDinoVoiceIslandOverlay(
    voiceController: LogCreateVoiceFormController,
    sttCoordinator: SttCoordinator,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    val themeColors = LocalAppColors.current
    val palette = remember(themeColors) { buildVoiceIslandPalette(themeColors) }

    val sttUiState by sttCoordinator.uiState.collectAsStateWithLifecycle()
    val liveAmplitude by sttCoordinator.liveAmplitudeFlow.collectAsStateWithLifecycle()

    if (!sttUiState.isFeatureEnabled) {
        return
    }

    val activeTargetField = voiceController.activeTargetField
    val targetSelectorExpanded = voiceController.targetSelectorExpanded

    var mode by remember { mutableStateOf(VoiceIslandMode.IDLE) }
    var hoverTarget by remember { mutableStateOf(VoiceHoverTarget.NONE) }
    var elapsedSeconds by remember { mutableIntStateOf(0) }
    var lockedSessionTarget by remember { mutableStateOf(activeTargetField) }

    val currentTargetRef by rememberUpdatedState(activeTargetField)

    // 展开目标选择器时支持系统返回键分层优先收起
    BackHandler(enabled = targetSelectorExpanded) {
        voiceController.targetSelectorExpanded = false
    }

    // 录音计时秒表
    val isTimerRunning = mode == VoiceIslandMode.PRESSING_WARMUP ||
        mode == VoiceIslandMode.HOLD_TALKING ||
        mode == VoiceIslandMode.LOCKED_HANDS_FREE

    LaunchedEffect(isTimerRunning) {
        if (isTimerRunning) {
            elapsedSeconds = 0
            while (true) {
                delay(1000L)
                elapsedSeconds += 1
            }
        } else {
            elapsedSeconds = 0
        }
    }

    // 页面退出时兜底清理活跃录音会话
    DisposableEffect(Unit) {
        onDispose {
            voiceController.targetSelectorExpanded = false
            scope.launch {
                sttCoordinator.cancelSession()
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            Toast.makeText(context, "已获取麦克风权限，轻点或按住即可说话～", Toast.LENGTH_SHORT).show()
        } else {
            SttUiLog.w("VoiceIsland", "RECORD_AUDIO permission denied by user")
            Toast.makeText(context, "语音输入需要麦克风录音权限哦！", Toast.LENGTH_SHORT).show()
        }
    }

    fun cancelActiveVoiceSession() {
        scope.launch {
            SttUiLog.i("VoiceIsland", "Voice session cancelled by user")
            sttCoordinator.cancelSession()
            hoverTarget = VoiceHoverTarget.NONE
            mode = VoiceIslandMode.IDLE
        }
    }

    fun finishAndTranscribeSession(targetFieldForSession: SttTargetField) {
        scope.launch {
            hoverTarget = VoiceHoverTarget.NONE
            mode = VoiceIslandMode.TRANSCRIBING
            try {
                val outcome = sttCoordinator.stopAndTranscribe()
                withContext(Dispatchers.Main) {
                    outcome.onSuccess { res ->
                        val rawText = res.text.trim()
                        val cleanText = rawText.replace(Regex("^[?。.,！!？\\s]+$"), "")
                        if (cleanText.isNotBlank()) {
                            voiceController.appendVoiceText(targetFieldForSession, rawText)
                            if (res.fallbackNotice != null) {
                                Toast.makeText(context, res.fallbackNotice, Toast.LENGTH_LONG).show()
                            }
                        } else {
                            val msg = res.fallbackNotice ?: "没听清，再说一次试试吧～"
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    }.onFailure { err ->
                        if (err is TooShortAudioException) {
                            Toast.makeText(context, "说话时间太短啦，轻点可免提长录、按住可对讲哦～", Toast.LENGTH_SHORT).show()
                        } else {
                            SttUiLog.e("VoiceIsland", "STT failed: ${err.message}", err)
                            Toast.makeText(context, "语音识别失败: ${err.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            } finally {
                withContext(Dispatchers.Main) {
                    mode = VoiceIslandMode.IDLE
                }
            }
        }
    }

    // 仅贴合底部边缘渲染，绝不覆盖上方表单内容区
    Box(
        modifier = modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.BottomEnd
    ) {
        // 展开态：底部居中的主题恐龙语音岛与上方空间双靶心（← 左滑免提 | ↑ 上滑取消）
        AnimatedVisibility(
            visible = mode != VoiceIslandMode.IDLE,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 }),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AnimatedVisibility(
                    visible = mode == VoiceIslandMode.HOLD_TALKING,
                    enter = fadeIn() + slideInVertically(initialOffsetY = { it / 3 }),
                    exit = fadeOut()
                ) {
                    VoiceSpatialTargetsRow(
                        hoverTarget = hoverTarget,
                        palette = palette
                    )
                }

                ExpandedVoiceIslandBar(
                    mode = mode,
                    activeTarget = lockedSessionTarget,
                    hoverTarget = hoverTarget,
                    palette = palette,
                    amplitude = liveAmplitude,
                    elapsedSeconds = elapsedSeconds,
                    onCancelLocked = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        cancelActiveVoiceSession()
                    },
                    onFinishLocked = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        finishAndTranscribeSession(lockedSessionTarget)
                    }
                )
            }
        }

        // 待命态：右下角双拼撞色灵动胶囊 + 正上方独立悬浮选择小舱（0 横向跳变）
        if (mode == VoiceIslandMode.IDLE ||
            mode == VoiceIslandMode.PRESSING_WARMUP ||
            mode == VoiceIslandMode.HOLD_TALKING
        ) {
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier
                    .padding(end = 18.dp, bottom = 14.dp)
                    .onGloballyPositioned { coords ->
                        voiceController.selectorSafeBoundsInRoot = coords.boundsInRoot()
                    }
                    .alpha(if (mode == VoiceIslandMode.IDLE) 1f else 0f)
            ) {
                FloatingTargetPickerBubble(
                    visible = targetSelectorExpanded && mode == VoiceIslandMode.IDLE,
                    activeTarget = activeTargetField,
                    palette = palette,
                    onSelectTarget = { selected ->
                        focusManager.clearFocus()
                        keyboardController?.hide()
                        voiceController.selectTargetSilently(selected)
                    },
                    modifier = Modifier.padding(bottom = 8.dp)
                )

                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = palette.islandBg,
                    border = BorderStroke(1.5.dp, palette.islandBorder),
                    shadowElevation = 10.dp
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(end = 4.dp)
                    ) {
                        SilentTargetFieldTrigger(
                            activeTarget = activeTargetField,
                            expanded = targetSelectorExpanded,
                            palette = palette,
                            onToggleExpand = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                voiceController.targetSelectorExpanded = !targetSelectorExpanded
                            }
                        )

                        // 右侧实心高亮宝石触发键（0ms 热启动 + 轻点免提 / 长按对讲双模手势）
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = palette.actionPillBg,
                            shadowElevation = 2.dp,
                            modifier = Modifier
                                .padding(vertical = 4.dp)
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        if (mode != VoiceIslandMode.IDLE) {
                                            return@awaitEachGesture
                                        }
                                        down.consume()

                                        // 1. 先锁存原文本框光标位置，再释放焦点并收起软键盘（保证后续再点同一文本框能正常重唤输入法）
                                        voiceController.targetSelectorExpanded = false
                                        val sessionTarget = currentTargetRef
                                        lockedSessionTarget = sessionTarget
                                        voiceController.captureLatch(sessionTarget)
                                        focusManager.clearFocus()
                                        keyboardController?.hide()

                                        // 2. 校验麦克风录音权限
                                        val hasPerm = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (!hasPerm) {
                                            SttUiLog.i("VoiceIsland", "Requesting RECORD_AUDIO permission")
                                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            return@awaitEachGesture
                                        }

                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val downTimeMs = System.currentTimeMillis()
                                        hoverTarget = VoiceHoverTarget.NONE
                                        mode = VoiceIslandMode.PRESSING_WARMUP

                                        var startOutcome: SttStartOutcome? = null
                                        var gestureReleased = false
                                        var releaseIntent = GestureReleaseIntent.NONE

                                        val startJob = scope.launch {
                                            val outcome = sttCoordinator.startSession()
                                            startOutcome = outcome
                                            when (outcome) {
                                                SttStartOutcome.STARTED -> {
                                                    if (gestureReleased) {
                                                        when (releaseIntent) {
                                                            GestureReleaseIntent.CANCEL -> cancelActiveVoiceSession()
                                                            GestureReleaseIntent.STOP_AND_TRANSCRIBE -> {
                                                                finishAndTranscribeSession(sessionTarget)
                                                            }
                                                            GestureReleaseIntent.LOCK_HANDS_FREE,
                                                            GestureReleaseIntent.NONE -> {
                                                                mode = VoiceIslandMode.LOCKED_HANDS_FREE
                                                            }
                                                        }
                                                    }
                                                }
                                                SttStartOutcome.NO_AVAILABLE_ENGINE -> {
                                                    mode = VoiceIslandMode.IDLE
                                                    Toast.makeText(
                                                        context,
                                                        "当前未配置可用语音引擎，请前往「设置 → 语音识别设置」下载启用离线模型",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }
                                                SttStartOutcome.FEATURE_DISABLED -> {
                                                    mode = VoiceIslandMode.IDLE
                                                }
                                                SttStartOutcome.DEVICE_START_FAILED -> {
                                                    mode = VoiceIslandMode.IDLE
                                                    Toast.makeText(context, "无法启动录音或语音服务", Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        }

                                        val warmupJob = scope.launch {
                                            delay(250L)
                                            if (!gestureReleased && mode == VoiceIslandMode.PRESSING_WARMUP) {
                                                mode = VoiceIslandMode.HOLD_TALKING
                                            }
                                        }

                                        var totalDragPx = Offset.Zero
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id }
                                            if (change == null || !change.pressed) {
                                                break
                                            }
                                            totalDragPx += change.positionChange()
                                            change.consume()

                                            val dragDpX = with(density) { totalDragPx.x.toDp().value }
                                            val dragDpY = with(density) { totalDragPx.y.toDp().value }

                                            if (mode == VoiceIslandMode.PRESSING_WARMUP &&
                                                (dragDpY < -34f || dragDpX <= -34f)
                                            ) {
                                                mode = VoiceIslandMode.HOLD_TALKING
                                            }

                                            val detectedHover = when {
                                                dragDpX <= -44f && dragDpY > -95f -> VoiceHoverTarget.LOCK
                                                dragDpY < -46f -> VoiceHoverTarget.CANCEL
                                                else -> VoiceHoverTarget.NONE
                                            }
                                            if (detectedHover != hoverTarget) {
                                                hoverTarget = detectedHover
                                                if (detectedHover != VoiceHoverTarget.NONE) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                }
                                            }
                                        }

                                        gestureReleased = true
                                        warmupJob.cancel()

                                        val pressDurationMs = System.currentTimeMillis() - downTimeMs
                                        val totalDragDpX = with(density) { totalDragPx.x.toDp().value }
                                        val totalDragDpY = with(density) { totalDragPx.y.toDp().value }
                                        val totalMoveDp = hypot(totalDragDpX, totalDragDpY)

                                        if (startOutcome != null && startOutcome != SttStartOutcome.STARTED) {
                                            startJob.cancel()
                                            hoverTarget = VoiceHoverTarget.NONE
                                            mode = VoiceIslandMode.IDLE
                                            return@awaitEachGesture
                                        }

                                        when {
                                            hoverTarget == VoiceHoverTarget.CANCEL -> {
                                                releaseIntent = GestureReleaseIntent.CANCEL
                                                if (startOutcome == SttStartOutcome.STARTED) {
                                                    cancelActiveVoiceSession()
                                                } else {
                                                    mode = VoiceIslandMode.IDLE
                                                }
                                            }

                                            hoverTarget == VoiceHoverTarget.LOCK ||
                                                (pressDurationMs < 250L && totalMoveDp < 18f) -> {
                                                releaseIntent = GestureReleaseIntent.LOCK_HANDS_FREE
                                                hoverTarget = VoiceHoverTarget.NONE
                                                mode = VoiceIslandMode.LOCKED_HANDS_FREE
                                            }

                                            else -> {
                                                releaseIntent = GestureReleaseIntent.STOP_AND_TRANSCRIBE
                                                if (startOutcome == SttStartOutcome.STARTED) {
                                                    finishAndTranscribeSession(sessionTarget)
                                                } else {
                                                    mode = VoiceIslandMode.TRANSCRIBING
                                                }
                                            }
                                        }
                                    }
                                }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
                            ) {
                                Text(text = "🎙️", fontSize = 13.sp)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "说话",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = palette.onActionPill
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

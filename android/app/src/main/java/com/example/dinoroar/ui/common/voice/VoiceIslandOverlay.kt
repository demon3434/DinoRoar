package com.example.dinoroar.ui.common.voice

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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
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
import androidx.compose.ui.unit.Dp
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

private enum class CommonVoiceReleaseIntent {
    NONE,
    CANCEL,
    LOCK_HANDS_FREE,
    STOP_AND_TRANSCRIBE
}

/**
 * 全端通用「右下角语音灵动胶囊 ↔ 底部主题恐龙语音岛」悬浮覆盖层：
 * - 自动跟随软键盘（IME）上浮（`.navigationBarsPadding().imePadding()`），且键盘弹出时自动收紧避让边距；
 * - 支持受控 `visible` 动态显隐：隐藏时自动终止未完成的录音会话，避免泄露采集；
 * - 单字段搜索模式展示紧凑 `🎙️ 说话` 胶囊并自动剥离尾部句号标点；多字段模式完整支持无键盘目标切换。
 */
@Composable
fun BoxScope.DinoVoiceIslandOverlay(
    controller: VoiceInputController,
    visible: Boolean = true,
    sttCoordinator: SttCoordinator? = LocalSttCoordinator.current,
    idleBottomPadding: Dp = 14.dp,
    idleEndPadding: Dp = 18.dp,
    onBoundsInRootChanged: ((Rect) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (sttCoordinator == null) return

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

    var mode by remember { mutableStateOf(VoiceIslandMode.IDLE) }
    var hoverTarget by remember { mutableStateOf(VoiceHoverTarget.NONE) }
    var elapsedSeconds by remember { mutableIntStateOf(0) }
    var lockedTargetSpec by remember { mutableStateOf(controller.activeTarget) }

    val activeTarget = controller.activeTarget
    val currentTargetRef by rememberUpdatedState(activeTarget)
    val targetSelectorExpanded = !controller.isSingleField && controller.targetSelectorExpanded

    // 动态隐藏或功能关闭时立即安全终止活跃录音，避免后台采集残留
    LaunchedEffect(visible, sttUiState.isFeatureEnabled) {
        if (!visible || !sttUiState.isFeatureEnabled) {
            controller.targetSelectorExpanded = false
            if (mode != VoiceIslandMode.IDLE) {
                sttCoordinator.cancelSession()
                hoverTarget = VoiceHoverTarget.NONE
                mode = VoiceIslandMode.IDLE
            }
        }
    }

    if (!sttUiState.isFeatureEnabled) return

    BackHandler(enabled = visible && targetSelectorExpanded) {
        controller.targetSelectorExpanded = false
    }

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

    DisposableEffect(Unit) {
        onDispose {
            controller.targetSelectorExpanded = false
            kotlinx.coroutines.CoroutineScope(Dispatchers.Main.immediate).launch {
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
            DiagnosticLogger.log("VoiceIsland", "W", "RECORD_AUDIO permission denied")
            Toast.makeText(context, "语音输入需要麦克风录音权限哦！", Toast.LENGTH_SHORT).show()
        }
    }

    fun cancelActiveVoiceSession() {
        scope.launch {
            sttCoordinator.cancelSession()
            hoverTarget = VoiceHoverTarget.NONE
            mode = VoiceIslandMode.IDLE
        }
    }

    fun finishAndTranscribeSession(targetSpec: VoiceTargetSpec) {
        scope.launch {
            hoverTarget = VoiceHoverTarget.NONE
            mode = VoiceIslandMode.TRANSCRIBING
            try {
                val outcome = sttCoordinator.stopAndTranscribe()
                withContext(Dispatchers.Main) {
                    outcome.onSuccess { res ->
                        val rawText = res.text.trim()
                        val cleanCheck = rawText.replace(Regex("^[?。.,！!？\\s]+$"), "")
                        if (cleanCheck.isNotBlank()) {
                            controller.dispatchRecognizedText(targetSpec.key, rawText)
                            if (res.fallbackNotice != null) {
                                Toast.makeText(context, res.fallbackNotice, Toast.LENGTH_LONG).show()
                            }
                        } else {
                            Toast.makeText(context, res.fallbackNotice ?: "没听清，再说一次试试吧～", Toast.LENGTH_SHORT).show()
                        }
                    }.onFailure { err ->
                        if (err is TooShortAudioException) {
                            Toast.makeText(context, "说话时间太短啦，轻点可免提长录、按住可对讲哦～", Toast.LENGTH_SHORT).show()
                        } else {
                            DiagnosticLogger.log("VoiceIsland", "E", "STT failed: ${err.message}", err)
                            Toast.makeText(context, "语音识别失败: ${err.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            } finally {
                withContext(Dispatchers.Main) { mode = VoiceIslandMode.IDLE }
            }
        }
    }

    if (!visible && mode == VoiceIslandMode.IDLE) return

    val isImeVisible = WindowInsets.ime.getBottom(density) > 0
    val effectiveBottomPadding = if (isImeVisible) 10.dp else idleBottomPadding
    val effectiveEndPadding = if (isImeVisible) 16.dp else idleEndPadding

    Box(
        modifier = modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.BottomEnd
    ) {
        AnimatedVisibility(
            visible = visible && mode != VoiceIslandMode.IDLE,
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
                    VoiceSpatialTargetsRow(hoverTarget = hoverTarget, palette = palette)
                }

                ExpandedVoiceIslandBar(
                    mode = mode,
                    activeTargetLabel = lockedTargetSpec.shortLabel,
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
                        finishAndTranscribeSession(lockedTargetSpec)
                    }
                )
            }
        }

        if (visible && (mode == VoiceIslandMode.IDLE ||
                mode == VoiceIslandMode.PRESSING_WARMUP ||
                mode == VoiceIslandMode.HOLD_TALKING)
        ) {
            Column(
                horizontalAlignment = Alignment.End,
                modifier = Modifier
                    .padding(end = effectiveEndPadding, bottom = effectiveBottomPadding)
                    .onGloballyPositioned { coords ->
                        val bounds = coords.boundsInRoot()
                        controller.selectorSafeBoundsInRoot = bounds
                        onBoundsInRootChanged?.invoke(bounds)
                    }
                    .alpha(if (mode == VoiceIslandMode.IDLE) 1f else 0f)
            ) {
                if (!controller.isSingleField) {
                    FloatingVoiceTargetBubble(
                        visible = targetSelectorExpanded && mode == VoiceIslandMode.IDLE,
                        targets = controller.targets,
                        activeTargetKey = activeTarget.key,
                        palette = palette,
                        onSelectTarget = { selectedKey ->
                            focusManager.clearFocus()
                            keyboardController?.hide()
                            controller.selectTargetSilently(selectedKey)
                        },
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = palette.islandBg,
                    border = BorderStroke(1.5.dp, palette.islandBorder),
                    shadowElevation = 10.dp
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(
                            start = if (controller.isSingleField) 4.dp else 0.dp,
                            end = 4.dp
                        )
                    ) {
                        if (!controller.isSingleField) {
                            SilentVoiceTargetTrigger(
                                activeTarget = activeTarget,
                                expanded = targetSelectorExpanded,
                                palette = palette,
                                onToggleExpand = {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                    controller.targetSelectorExpanded = !targetSelectorExpanded
                                }
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = palette.actionPillBg,
                            shadowElevation = 2.dp,
                            modifier = Modifier
                                .padding(vertical = 4.dp)
                                .pointerInput(Unit) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        if (mode != VoiceIslandMode.IDLE) return@awaitEachGesture
                                        down.consume()

                                        controller.targetSelectorExpanded = false
                                        val sessionTarget = currentTargetRef
                                        lockedTargetSpec = sessionTarget
                                        controller.captureLatch(sessionTarget.key)
                                        focusManager.clearFocus()
                                        keyboardController?.hide()

                                        val hasPerm = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (!hasPerm) {
                                            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            return@awaitEachGesture
                                        }

                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val downTimeMs = System.currentTimeMillis()
                                        hoverTarget = VoiceHoverTarget.NONE
                                        mode = VoiceIslandMode.PRESSING_WARMUP

                                        var startOutcome: SttStartOutcome? = null
                                        var gestureReleased = false
                                        var releaseIntent = CommonVoiceReleaseIntent.NONE

                                        val startJob = scope.launch {
                                            val outcome = sttCoordinator.startSession()
                                            startOutcome = outcome
                                            when (outcome) {
                                                SttStartOutcome.STARTED -> {
                                                    if (gestureReleased) {
                                                        when (releaseIntent) {
                                                            CommonVoiceReleaseIntent.CANCEL -> cancelActiveVoiceSession()
                                                            CommonVoiceReleaseIntent.STOP_AND_TRANSCRIBE ->
                                                                finishAndTranscribeSession(sessionTarget)
                                                            CommonVoiceReleaseIntent.LOCK_HANDS_FREE,
                                                            CommonVoiceReleaseIntent.NONE ->
                                                                mode = VoiceIslandMode.LOCKED_HANDS_FREE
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
                                                SttStartOutcome.FEATURE_DISABLED -> mode = VoiceIslandMode.IDLE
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
                                            if (change == null || !change.pressed) break
                                            totalDragPx += change.positionChange()
                                            change.consume()

                                            val dragDpX = with(density) { totalDragPx.x.toDp().value }
                                            val dragDpY = with(density) { totalDragPx.y.toDp().value }

                                            if (mode == VoiceIslandMode.PRESSING_WARMUP && (dragDpY < -34f || dragDpX <= -34f)) {
                                                mode = VoiceIslandMode.HOLD_TALKING
                                            }
                                            val detected = when {
                                                dragDpX <= -44f && dragDpY > -95f -> VoiceHoverTarget.LOCK
                                                dragDpY < -46f -> VoiceHoverTarget.CANCEL
                                                else -> VoiceHoverTarget.NONE
                                            }
                                            if (detected != hoverTarget) {
                                                hoverTarget = detected
                                                if (detected != VoiceHoverTarget.NONE) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                }
                                            }
                                        }

                                        gestureReleased = true
                                        warmupJob.cancel()

                                        val pressMs = System.currentTimeMillis() - downTimeMs
                                        val moveDp = hypot(
                                            with(density) { totalDragPx.x.toDp().value },
                                            with(density) { totalDragPx.y.toDp().value }
                                        )

                                        if (startOutcome != null && startOutcome != SttStartOutcome.STARTED) {
                                            startJob.cancel()
                                            hoverTarget = VoiceHoverTarget.NONE
                                            mode = VoiceIslandMode.IDLE
                                            return@awaitEachGesture
                                        }

                                        when {
                                            hoverTarget == VoiceHoverTarget.CANCEL -> {
                                                releaseIntent = CommonVoiceReleaseIntent.CANCEL
                                                if (startOutcome == SttStartOutcome.STARTED) cancelActiveVoiceSession()
                                                else mode = VoiceIslandMode.IDLE
                                            }
                                            hoverTarget == VoiceHoverTarget.LOCK || (pressMs < 250L && moveDp < 18f) -> {
                                                releaseIntent = CommonVoiceReleaseIntent.LOCK_HANDS_FREE
                                                hoverTarget = VoiceHoverTarget.NONE
                                                mode = VoiceIslandMode.LOCKED_HANDS_FREE
                                            }
                                            else -> {
                                                releaseIntent = CommonVoiceReleaseIntent.STOP_AND_TRANSCRIBE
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

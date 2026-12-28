package com.example.dinoroar.ui.diary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.data.local.SecurePrefs
import com.example.dinoroar.media.AudioRecorder
import com.example.dinoroar.network.DinoApiService
import com.example.dinoroar.stt.SttCoordinator
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.diary.components.EnergyBoostBanner

/**
 * 日记编辑页面的纯 UI 渲染层（Box + Scaffold + 所有子 Section + 语音灵动岛 + 心情选择浮层）。
 * 与业务状态、ViewModel 及 ActivityResultLauncher 解耦，统一通过 [LogCreateUiState] 与 [LogCreateCallbacks] 驱动。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogCreateScreenContent(
    state: LogCreateUiState,
    callbacks: LogCreateCallbacks,
    audioRecorder: AudioRecorder,
    sttCoordinator: SttCoordinator,
    apiService: DinoApiService,
    securePrefs: SecurePrefs,
    modifier: Modifier = Modifier
) {
    val appColors = LocalAppColors.current
    val darkBg = appColors.darkBg
    val cardBg = appColors.cardBg
    val neonBlue = appColors.neonBlue
    val neonGreen = appColors.neonGreen
    val neonRed = appColors.neonRed
    val neonAmber = appColors.neonAmber
    val textPrimary = appColors.textPrimary
    val textSecondary = appColors.textSecondary

    val scrollState = rememberScrollState()
    val voiceFormController = remember {
        LogCreateVoiceFormController(
            initialTarget = if (state.title.isBlank()) SttTargetField.TITLE else SttTargetField.CONTENT
        )
    }

    // 编辑已有日记异步载入非空标题且用户尚未手动选择时，默认指向「事情经过」
    LaunchedEffect(state.title.isNotBlank()) {
        if (state.title.isNotBlank() &&
            !voiceFormController.hasManualSelection &&
            voiceFormController.activeTargetField == SttTargetField.TITLE
        ) {
            voiceFormController.activeTargetField = SttTargetField.CONTENT
        }
    }

    var rootBoxOriginInRoot by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                rootBoxOriginInRoot = coords.positionInRoot()
            }
            .then(
                if (voiceFormController.targetSelectorExpanded) {
                    // 挂载在共同祖先父容器上（非兄弟遮挡层），仅在选择器展开时观察外部触摸自动收起，绝不消费事件
                    Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(
                                pass = PointerEventPass.Initial,
                                requireUnconsumed = false
                            )
                            val touchInRoot = rootBoxOriginInRoot + down.position
                            if (!voiceFormController.selectorSafeBoundsInRoot.contains(touchInRoot)) {
                                voiceFormController.targetSelectorExpanded = false
                            }
                        }
                    }
                } else {
                    Modifier
                }
            )
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            "🦖 编辑日记 🦕",
                            color = neonAmber,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = callbacks.onBackClick) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = neonAmber
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = darkBg)
                )
            },
            containerColor = darkBg,
            modifier = Modifier.fillMaxSize()
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(16.dp)
            ) {
                // 0.0 自动找回的新建草稿提示条
                if (state.showRestoredDraftBanner) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = neonGreen.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, neonGreen.copy(alpha = 0.42f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "🦕 已自动找回上次未保存的草稿",
                                color = textPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = callbacks.onDiscardRestoredDraft) {
                                Text("清空重写", color = neonRed, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            TextButton(onClick = callbacks.onDismissRestoredDraftBanner) {
                                Text("继续写", color = neonGreen, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // 0. 限时蛋能量加倍激励条（仅新建日记且存在有效活动时呈现，随滚动上移，绝不遮挡底部键盘与语音岛）
                if (!state.isEditMode && state.activeBoostSummary?.has_active == true) {
                    EnergyBoostBanner(
                        summary = state.activeBoostSummary,
                        rawContent = state.content,
                        hasMedia = state.tempAttachments.isNotEmpty() || state.recordedFiles.isNotEmpty()
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }

                // 1. 守护恐龙心情
                LogCreateMoodSection(
                    selectedMoodDinoId = state.selectedMoodDinoId,
                    dinos = state.dinos,
                    cardBg = cardBg,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    neonBlue = neonBlue,
                    neonAmber = neonAmber,
                    neonGreen = neonGreen,
                    onClick = callbacks.onMoodClick
                )

                Spacer(modifier = Modifier.height(16.dp))

                // 2. 关联关系人物
                LogCreatePersonSection(
                    selectedPersons = state.selectedPersons,
                    selectedPersonUuids = state.selectedPersonUuids,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    neonBlue = neonBlue,
                    onNavigateToPersonSelect = callbacks.onNavigateToPersonSelect
                )

                Spacer(modifier = Modifier.height(16.dp))

                // 3. 标题/正文/悄悄话 输入区
                LogCreateFormSection(
                    title = state.title,
                    onTitleChange = callbacks.onTitleChange,
                    content = state.content,
                    onContentChange = callbacks.onContentChange,
                    ownThoughts = state.ownThoughts,
                    onOwnThoughtsChange = callbacks.onOwnThoughtsChange,
                    sttCoordinator = sttCoordinator,
                    voiceController = voiceFormController,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    neonBlue = neonBlue
                )

                Spacer(modifier = Modifier.height(16.dp))

                // 4. 贴纸画板与商城入口
                LogCreateStickerSection(
                    stickers = state.stickers,
                    stickerCacheMap = state.stickerCacheMap,
                    serverBaseUrl = state.serverBaseUrl,
                    cardBg = cardBg,
                    neonBlue = neonBlue,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    canvasInstanceId = state.canvasInstanceId,
                    canvasAspectRatio = state.canvasAspectRatio,
                    canvasImageUrl = state.canvasImageUrl,
                    onSelectCanvasClick = callbacks.onSelectCanvasClick,
                    onSelectStickerClick = callbacks.onSelectStickerClick
                )

                Spacer(modifier = Modifier.height(16.dp))

                // 5. 多媒体工具栏（相册/拍照/视频/录音）
                LogCreateMediaSection(
                    selectedImageUrisCount = state.selectedImageUris.size,
                    selectedVideoUrisCount = state.selectedVideoUris.size,
                    recordedFilesCount = state.recordedFiles.size,
                    isRecording = state.isRecording,
                    onPickImage = callbacks.onPickImage,
                    onCaptureImage = callbacks.onCaptureImage,
                    onPickVideo = callbacks.onPickVideo,
                    onCaptureVideo = callbacks.onCaptureVideo,
                    onPickAudio = callbacks.onPickAudio,
                    onToggleRecording = callbacks.onToggleRecording,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    neonRed = neonRed
                )

                Spacer(modifier = Modifier.height(16.dp))

                // 已选多媒体附件预览与命名管理区
                LogCreateMediaPreviewList(
                    selectedImageUris = state.selectedImageUris,
                    selectedVideoUris = state.selectedVideoUris,
                    recordedFiles = state.recordedFiles,
                    tempAttachments = state.tempAttachments,
                    initialAttachments = state.initialAttachments,
                    apiService = apiService,
                    securePrefs = securePrefs,
                    neonBlue = neonBlue,
                    neonGreen = neonGreen,
                    neonRed = neonRed,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary,
                    cardBg = cardBg,
                    onPreviewImage = callbacks.onPreviewImage,
                    onRemoveImage = callbacks.onRemoveImage,
                    onRemoveVideo = callbacks.onRemoveVideo,
                    onRemoveAudio = callbacks.onRemoveAudio
                )

                Spacer(modifier = Modifier.height(28.dp))

                // 底部双通道保存栏
                LogCreateBottomBar(
                    onSaveToBase = callbacks.onSaveToBase,
                    onSaveToTreehole = callbacks.onSaveToTreehole,
                    neonAmber = neonAmber,
                    isSaving = state.isCompressing
                )

                LogCreateCompressingOverlay(
                    isCompressing = state.isCompressing,
                    cardBg = cardBg,
                    neonBlue = neonBlue,
                    textPrimary = textPrimary,
                    textSecondary = textSecondary
                )

                if (state.showExitConfirmDialog) {
                    LogCreateExitConfirmDialog(
                        onDismiss = callbacks.onExitConfirmDismiss,
                        onSaveToBase = callbacks.onExitConfirmSaveToBase,
                        onSaveToTreehole = callbacks.onExitConfirmSaveToTreehole,
                        onDiscard = callbacks.onExitConfirmDiscard,
                        cardBg = cardBg,
                        neonAmber = neonAmber,
                        neonBlue = neonBlue,
                        neonRed = neonRed,
                        textPrimary = textPrimary,
                        textSecondary = textSecondary
                    )
                }

                if (state.previewImageUri != null) {
                    LogCreateImagePreviewDialog(
                        previewImageUri = state.previewImageUri,
                        onDismiss = callbacks.onPreviewImageDismiss
                    )
                }

                // 预留底部安全避让高度，确保滚动到底部时双通道保存按钮不被右下角语音胶囊遮挡
                Spacer(modifier = Modifier.height(84.dp))
            }
        }

        // 🎙️ 顶层全局悬浮胶囊与底部恐龙语音岛
        NeonDinoVoiceIslandOverlay(
            voiceController = voiceFormController,
            sttCoordinator = sttCoordinator,
            visible = !state.showMoodSelectScreen && !state.isCompressing && !state.hideMainVoiceIsland
        )

        // 心情选择器全屏滑入覆盖层
        AnimatedVisibility(
            visible = state.showMoodSelectScreen,
            enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
            exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut()
        ) {
            LogMoodSelectView(
                currentMoodId = state.selectedMoodDinoId,
                dinos = state.dinos,
                onMoodSelected = callbacks.onMoodSelected,
                onNavigateBack = callbacks.onMoodSelectBack,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

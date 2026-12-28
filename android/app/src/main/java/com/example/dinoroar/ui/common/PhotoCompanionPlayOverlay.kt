package com.example.dinoroar.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.data.repository.AiPhotoPlayStore
import com.example.dinoroar.data.repository.AiRepository
import com.example.dinoroar.network.AiPhotoPlayQueuedLogSummaryDto
import kotlinx.coroutines.delay

/**
 * 大图「逗一逗小恐龙」浮层托管状态（支持操作方式 A 准备卡、多花样异步队列、撞限解堵与单花样独立风格草稿）。
 */
@Stable
data class PhotoPlayOverlayUiState(
    val attachmentUuid: String = "",
    val expanded: Boolean = false,
    val selectedMode: String? = null,
    val draftChoices: Map<String, StyleSelectionChoice> = emptyMap(),
    val localStartMsByMode: Map<String, Long> = emptyMap(),
    val quotaBlockMessage: String? = null,
    val quotaQueuedLogs: List<AiPhotoPlayQueuedLogSummaryDto> = emptyList(),
    val hintMessage: String? = null,
    val isUnreadableHint: Boolean = false,
    val localReactionReply: String? = null,
    val stylePanelOpen: Boolean = false,
    val stylePanelForRefresh: Boolean = false,
    val writerIntroOpen: Boolean = false
)

/**
 * 全屏大图页底部可折叠「逗一逗小恐龙」互动浮层（纯点选态，不挂载语音灵动岛）。
 * - 切花样只展示准备卡或缓存结果，不直接触发生成；
 * - 允许多花样并发排队不锁死按钮，支持单花样停止与 ≥2 任务全部停止；
 * - 前台存在活跃任务时每 2.5s 轻轮询拉取状态并静默标记 completed 通知已读。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoCompanionPlayOverlay(
    attachmentUuid: String,
    caption: String?,
    aiRepository: AiRepository,
    isOnline: Boolean,
    state: PhotoPlayOverlayUiState,
    onStateChange: (PhotoPlayOverlayUiState) -> Unit,
    onEnqueuePlay: (
        mode: String,
        forceRefresh: Boolean,
        templateMode: String,
        templateId: Int?,
        companionName: String,
        canTriggerPlay: Boolean
    ) -> Unit,
    onCancelModeTask: (mode: String) -> Unit,
    onCancelAllPhotoTasks: () -> Unit,
    onCancelLogTasks: (logUuid: String) -> Unit
) {
    val status by aiRepository.statusFlow.collectAsStateWithLifecycle()
    val cachedPlays by aiRepository.observePhotoPlays(attachmentUuid).collectAsStateWithLifecycle(initialValue = emptyList())
    val tasksMap by aiRepository.photoPlayStore.tasksByAttachmentFlow.collectAsStateWithLifecycle()
    val photoTasks = tasksMap[attachmentUuid].orEmpty()
    val tasksByMode = remember(photoTasks) { photoTasks.associateBy { it.playMode } }
    val activeTasks = remember(photoTasks) { photoTasks.filter { it.status in AiPhotoPlayStore.ACTIVE_STATUSES } }

    val companionName = status?.companionName?.takeIf { it.isNotBlank() } ?: "小恐龙"
    val currentState = if (state.attachmentUuid == attachmentUuid) state else PhotoPlayOverlayUiState(attachmentUuid = attachmentUuid)
    val canTriggerPlay = status?.enabled == true
    val hasHistoryData = status?.hasHistoryData == true
    val showPlayCard = canTriggerPlay || cachedPlays.isNotEmpty() || activeTasks.isNotEmpty()
    val showStyleSwitch = canTriggerPlay && canShowStyleSwitch(status)

    val cachedByMode = remember(cachedPlays) { cachedPlays.associateBy { it.playMode } }
    val selectedMode = currentState.selectedMode
    val activeItem = selectedMode?.let { cachedByMode[it] }
    val activeModeSpec = remember(selectedMode) { PHOTO_PLAY_MODE_SPECS.firstOrNull { it.code == selectedMode } }

    LaunchedEffect(attachmentUuid, isOnline, canTriggerPlay, hasHistoryData) {
        if (isOnline && (canTriggerPlay || hasHistoryData)) {
            val readIds = aiRepository.fetchAttachmentPhotoPlays(attachmentUuid)
            if (readIds.isNotEmpty()) aiRepository.markNotificationsRead(readIds)
        }
    }

    LaunchedEffect(attachmentUuid, isOnline, activeTasks.size) {
        if (!isOnline || activeTasks.isEmpty()) return@LaunchedEffect
        while (true) {
            delay(2500L)
            val readIds = aiRepository.fetchAttachmentPhotoPlays(attachmentUuid)
            if (readIds.isNotEmpty()) aiRepository.markNotificationsRead(readIds)
        }
    }

    var nowMs by remember(attachmentUuid) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(currentState.expanded, activeTasks.size) {
        if (!currentState.expanded || activeTasks.isEmpty()) return@LaunchedEffect
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    val swallowInteraction = remember { MutableInteractionSource() }
    val maxExpandedBodyHeight = (LocalConfiguration.current.screenHeightDp * 0.46f).dp

    fun resolveModeChoice(mode: String): StyleSelectionChoice {
        val cached = cachedByMode[mode]
        if (cached != null && cached.preferredTemplateMode == "fixed" && cached.preferredTemplateId != null) {
            return StyleSelectionChoice(mode = "fixed", templateId = cached.preferredTemplateId)
        }
        return currentState.draftChoices[mode] ?: StyleSelectionChoice(mode = "random", templateId = null)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .clickable(interactionSource = swallowInteraction, indication = null) { },
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (!caption.isNullOrBlank()) {
            Text(
                text = caption,
                color = Color.White.copy(alpha = 0.88f),
                fontSize = 12.5.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            )
        }

        if (showPlayCard) {
            val queueSuffix = if (activeTasks.isNotEmpty()) " · ${activeTasks.size} 个排队中" else ""
            val headerTitle = if (currentState.expanded) {
                "🦕 逗一逗${companionName}$queueSuffix"
            } else {
                "✨ 逗一逗${companionName}（${cachedPlays.size}/4 已解锁$queueSuffix）"
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFF111827).copy(alpha = 0.88f),
                border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onStateChange(currentState.copy(expanded = !currentState.expanded)) },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = headerTitle,
                            color = Color(0xFFFDE68A),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (activeTasks.size >= 2) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = Color(0xFFEF4444).copy(alpha = 0.25f),
                                    border = BorderStroke(1.dp, Color(0xFFFCA5A5).copy(alpha = 0.55f)),
                                    modifier = Modifier.clickable(onClick = onCancelAllPhotoTasks)
                                ) {
                                    Text(
                                        text = "⏹ 全部停止",
                                        color = Color(0xFFFEE2E2),
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Text(
                                text = if (currentState.expanded) "收起 ▾" else "展开 ▴",
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 11.5.sp
                            )
                        }
                    }

                    AnimatedVisibility(visible = currentState.expanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = maxExpandedBodyHeight)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                PHOTO_PLAY_MODE_SPECS.forEach { spec ->
                                    val isSelected = selectedMode == spec.code
                                    val task = tasksByMode[spec.code]
                                    val badge = when {
                                        task?.status == "sleeping" -> " 🌙"
                                        task?.status in AiPhotoPlayStore.ACTIVE_STATUSES -> " ⏳"
                                        cachedByMode.containsKey(spec.code) -> " ✓"
                                        else -> ""
                                    }
                                    val bg = if (isSelected) Color(0xFFF59E0B).copy(alpha = 0.28f) else Color.White.copy(alpha = 0.09f)
                                    val bd = if (isSelected) Color(0xFFFBBF24) else Color.White.copy(alpha = 0.20f)
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = bg,
                                        border = BorderStroke(1.dp, bd),
                                        modifier = Modifier.clickable {
                                            onStateChange(
                                                currentState.copy(
                                                    selectedMode = spec.code,
                                                    localReactionReply = null,
                                                    hintMessage = null,
                                                    isUnreadableHint = false,
                                                    quotaBlockMessage = null,
                                                    quotaQueuedLogs = emptyList()
                                                )
                                            )
                                        }
                                    ) {
                                        Text(
                                            text = "${spec.label}$badge",
                                            color = if (isSelected) Color(0xFFFEF3C7) else Color.White.copy(alpha = 0.9f),
                                            fontSize = 12.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }

                            if (!currentState.quotaBlockMessage.isNullOrBlank()) {
                                PhotoPlayQuotaBlockCard(
                                    message = currentState.quotaBlockMessage,
                                    queuedLogs = currentState.quotaQueuedLogs,
                                    onCancelLog = onCancelLogTasks
                                )
                            }

                            if (selectedMode != null && activeModeSpec != null) {
                                val selTask = tasksByMode[selectedMode]
                                val isBusyMode = selTask?.status in AiPhotoPlayStore.ACTIVE_STATUSES

                                if (isBusyMode && selTask != null) {
                                    val elapsed = resolveTaskElapsedSeconds(
                                        localStartMs = currentState.localStartMsByMode[selectedMode],
                                        startedAtIso = selTask.startedAt,
                                        createdAtIso = selTask.createdAt,
                                        nowMs = nowMs
                                    )
                                    PhotoPlayWaitingBar(
                                        taskStatus = selTask.status,
                                        companionName = companionName,
                                        elapsedSec = elapsed,
                                        compact = activeItem != null,
                                        onStop = { onCancelModeTask(selectedMode) }
                                    )
                                } else if (activeItem == null && selTask?.status == "unreadable") {
                                    Text(
                                        text = selTask.resultMessage.ifBlank { "${companionName}揉揉眼睛，这张没看清～" },
                                        color = Color(0xFFFEF3C7),
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(Color(0xFF374151).copy(alpha = 0.8f), RoundedCornerShape(10.dp))
                                            .padding(10.dp)
                                    )
                                } else if (activeItem == null && selTask?.status == "failed") {
                                    Text(
                                        text = selTask.resultMessage.ifBlank { "${companionName}刚才走神了，再点一次试试吧" },
                                        color = Color(0xFFFEF3C7),
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(Color(0xFF78350F).copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                            .padding(10.dp)
                                    )
                                }

                                if (!currentState.hintMessage.isNullOrBlank()) {
                                    val hintBg = if (currentState.isUnreadableHint) {
                                        Color(0xFF374151).copy(alpha = 0.8f)
                                    } else {
                                        Color(0xFF78350F).copy(alpha = 0.55f)
                                    }
                                    Text(
                                        text = currentState.hintMessage,
                                        color = Color(0xFFFEF3C7),
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(hintBg, RoundedCornerShape(10.dp))
                                            .padding(10.dp)
                                    )
                                }

                                if (activeItem != null) {
                                    PhotoPlayResultCard(
                                        item = activeItem,
                                        companionName = companionName,
                                        canTrigger = canTriggerPlay,
                                        canSwitchStyle = showStyleSwitch,
                                        isBusyMode = isBusyMode,
                                        localReactionReply = currentState.localReactionReply,
                                        onOpenWriterIntro = { onStateChange(currentState.copy(writerIntroOpen = true)) },
                                        onRefresh = {
                                            onEnqueuePlay(selectedMode, true, "default", null, companionName, canTriggerPlay)
                                        },
                                        onOpenStylePicker = {
                                            onStateChange(currentState.copy(stylePanelOpen = true, stylePanelForRefresh = true))
                                        },
                                        onReactionSelect = { reply -> onStateChange(currentState.copy(localReactionReply = reply)) }
                                    )
                                } else if (!isBusyMode) {
                                    val draft = currentState.draftChoices[selectedMode]
                                        ?: StyleSelectionChoice(mode = "random", templateId = null)
                                    PhotoPlayReadyCard(
                                        spec = activeModeSpec,
                                        companionName = companionName,
                                        styleLabel = formatPhotoPlayDraftChoiceLabel(status, draft),
                                        canTrigger = canTriggerPlay,
                                        canSwitchStyle = showStyleSwitch,
                                        onOpenStylePicker = {
                                            onStateChange(currentState.copy(stylePanelOpen = true, stylePanelForRefresh = false))
                                        },
                                        onSummon = {
                                            onEnqueuePlay(selectedMode, false, draft.mode, draft.templateId, companionName, canTriggerPlay)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (currentState.writerIntroOpen && activeItem != null) {
        AiWriterMiniCardDialog(
            templateId = activeItem.templateId,
            templateName = activeItem.templateName,
            templateBadge = activeItem.templateBadge,
            templateIntro = activeItem.templateIntro,
            availableTemplates = status?.availableTemplates.orEmpty(),
            canSwitchStyle = showStyleSwitch,
            onSwitchStyle = {
                onStateChange(currentState.copy(writerIntroOpen = false, stylePanelOpen = true, stylePanelForRefresh = true))
            },
            onDismiss = { onStateChange(currentState.copy(writerIntroOpen = false)) }
        )
    }

    if (showStyleSwitch && currentState.stylePanelOpen && status != null && selectedMode != null) {
        AiStylePickerSheetDialog(
            status = status!!,
            selected = resolveModeChoice(selectedMode),
            hideFollowDefault = true,
            onSelect = { picked ->
                val norm = if (picked.mode == "fixed" && picked.templateId != null) {
                    StyleSelectionChoice(mode = "fixed", templateId = picked.templateId)
                } else {
                    StyleSelectionChoice(mode = "random", templateId = null)
                }
                val nextDrafts = currentState.draftChoices + (selectedMode to norm)
                val forRefresh = currentState.stylePanelForRefresh
                onStateChange(
                    currentState.copy(
                        draftChoices = nextDrafts,
                        stylePanelOpen = false,
                        stylePanelForRefresh = false,
                        writerIntroOpen = false
                    )
                )
                if (forRefresh) {
                    onEnqueuePlay(selectedMode, true, norm.mode, norm.templateId, companionName, canTriggerPlay)
                }
            },
            onDismiss = { onStateChange(currentState.copy(stylePanelOpen = false, stylePanelForRefresh = false)) }
        )
    }
}

package com.example.dinoroar.ui.diary.components

import android.widget.Toast
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.dinoroar.data.local.AttachmentEntity
import com.example.dinoroar.data.repository.AiRepository
import com.example.dinoroar.data.sync.AiNotificationCoordinator
import com.example.dinoroar.network.AiCorrectionIssueDto
import com.example.dinoroar.network.AiDeepDiscussionDto
import com.example.dinoroar.network.AiDiaryPhotoPlayDto
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.common.AiWriterMiniCardDialog
import com.example.dinoroar.ui.common.AiWriterStyleBadge
import com.example.dinoroar.ui.common.DEFAULT_WRITER_BADGE
import com.example.dinoroar.ui.common.canShowStyleSwitch
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

private val sectionJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
}

private fun decodeStrList(raw: String?): List<String> = runCatching {
    if (raw.isNullOrBlank()) emptyList() else sectionJson.decodeFromString<List<String>>(raw)
}.getOrDefault(emptyList())

private fun decodeIssues(raw: String?): List<AiCorrectionIssueDto> = runCatching {
    if (raw.isNullOrBlank()) emptyList() else sectionJson.decodeFromString<List<AiCorrectionIssueDto>>(raw)
}.getOrDefault(emptyList())

private fun decodeDeepDiscussion(raw: String?): AiDeepDiscussionDto? = runCatching {
    if (raw.isNullOrBlank()) null else sectionJson.decodeFromString<AiDeepDiscussionDto>(raw)
}.getOrNull()

private fun decodePhotoPlays(raw: String?): List<AiDiaryPhotoPlayDto> = runCatching {
    if (raw.isNullOrBlank()) emptyList() else sectionJson.decodeFromString<List<AiDiaryPhotoPlayDto>>(raw)
}.getOrDefault(emptyList())

/**
 * 日记详情页底部只读伙伴卡片（双态：暖心回信 / 常规拍立得彩蛋 + 写作小建议）。
 * - 情绪熔断 comfort 模式：柔和暖色卡片、隐藏搞笑彩蛋与阅读奖励进度条，底部默认收起文字小建议；
 *   仅在孩子主动展开文字建议后才恢复仔细阅读计时与幂等领奖，避免出戏与情绪功利化。
 * - 纯阅读与点选态，不挂载语音灵动岛；全程动态渲染 companionName，不含生硬“AI”字样。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiFeedbackSection(
    logUuid: String,
    scrollState: ScrollState,
    aiRepository: AiRepository,
    aiNotificationCoordinator: AiNotificationCoordinator,
    isOnline: Boolean,
    imageAttachments: List<AttachmentEntity> = emptyList(),
    onOpenPhotoPreview: ((AttachmentEntity) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appColors = LocalAppColors.current

    val status by aiRepository.statusFlow.collectAsStateWithLifecycle()
    val entity by aiRepository.observeFeedback(logUuid).collectAsStateWithLifecycle(initialValue = null)
    val inFlightTasks by aiRepository.inFlightTasksFlow.collectAsStateWithLifecycle()

    var remoteTaskStatus by remember(logUuid) { mutableStateOf<String?>(null) }
    var isCheckingInitialStatus by remember(logUuid) { mutableStateOf(isOnline) }
    var showRerunConfirm by remember(logUuid) { mutableStateOf(false) }
    var isRerunning by remember(logUuid) { mutableStateOf(false) }
    var rewardAttempted by remember(logUuid) { mutableStateOf(false) }
    var elapsedSeconds by remember(logUuid) { mutableIntStateOf(0) }
    var hasReachedBottom by remember(logUuid) { mutableStateOf(false) }
    var isComfortAdviceExpanded by remember(logUuid) { mutableStateOf(false) }
    var isWriterIntroExpanded by remember(logUuid) { mutableStateOf(false) }

    LaunchedEffect(logUuid, isOnline) {
        if (isOnline) {
            isCheckingInitialStatus = true
            val effectiveStatus = status ?: aiRepository.refreshStatus()
            if (effectiveStatus?.enabled == true || effectiveStatus?.hasHistoryData == true) {
                val fetched = aiRepository.fetchSingleFeedback(logUuid)
                remoteTaskStatus = fetched?.taskStatus
            }
        }
        isCheckingInitialStatus = false
    }

    val shouldShow = (status?.enabled == true) || (entity != null)
    if (!shouldShow) return
    val canTriggerNewAnalysis = status?.enabled == true

    val companionName = entity?.companionName?.takeIf { it.isNotBlank() }
        ?: status?.companionName?.takeIf { it.isNotBlank() }
        ?: "小恐龙"

    val effectiveTaskStatus = inFlightTasks[logUuid] ?: remoteTaskStatus ?: entity?.taskStatus
    val activeTaskUi = resolveActiveTaskUi(
        taskStatus = effectiveTaskStatus ?: if (isRerunning) "submitting" else null,
        companionName = companionName
    )
    val isQueued = activeTaskUi != null

    LaunchedEffect(logUuid, isQueued, isOnline) {
        if (!isQueued || !isOnline) return@LaunchedEffect
        repeat(40) {
            delay(3000L)
            val polled = aiRepository.fetchSingleFeedback(logUuid)
            if (polled != null) {
                remoteTaskStatus = polled.taskStatus
                if (polled.taskStatus !in AiRepository.ACTIVE_TASK_STATUSES) return@LaunchedEffect
            }
        }
    }

    val isComfortMode = entity?.responseMode == "comfort" && !entity?.comfortLetter.isNullOrBlank()
    val rewardTrackingEnabled = canTriggerNewAnalysis && (!isComfortMode || isComfortAdviceExpanded)

    val readRewardEnergy = (entity?.readRewardEnergy ?: status?.readRewardEnergy ?: 0).coerceAtLeast(0)
    val readMinSeconds = (entity?.readMinSeconds ?: status?.readMinSeconds ?: 15).coerceAtLeast(0)

    val isAtBottomNow by remember {
        derivedStateOf {
            scrollState.maxValue == 0 || scrollState.value >= scrollState.maxValue - 48
        }
    }
    LaunchedEffect(isAtBottomNow, entity, rewardTrackingEnabled) {
        if (entity != null && rewardTrackingEnabled && isAtBottomNow) {
            hasReachedBottom = true
        }
    }

    // 前台仔细阅读计时器（comfort 模式下未展开底部文字建议前严禁启动计时与弹窗）
    LaunchedEffect(rewardTrackingEnabled, entity?.logUuid, entity?.rewardClaimed, readRewardEnergy) {
        val currentEntity = entity ?: return@LaunchedEffect
        if (!rewardTrackingEnabled || currentEntity.rewardClaimed || readRewardEnergy <= 0) return@LaunchedEffect
        while (!rewardAttempted) {
            delay(1000L)
            elapsedSeconds += 1
        }
    }

    LaunchedEffect(rewardTrackingEnabled, elapsedSeconds, hasReachedBottom, entity?.rewardClaimed, isOnline) {
        val currentEntity = entity ?: return@LaunchedEffect
        if (!rewardTrackingEnabled || rewardAttempted || currentEntity.rewardClaimed || readRewardEnergy <= 0) return@LaunchedEffect
        if (elapsedSeconds >= readMinSeconds && hasReachedBottom) {
            if (!isOnline) return@LaunchedEffect
            rewardAttempted = true
            aiRepository.claimReadReward(logUuid, elapsedSeconds, true)
                .onSuccess { res ->
                    if (res.claimed || res.alreadyClaimed) {
                        Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                    } else if (res.message.isNotBlank()) {
                        Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
                    }
                }
                .onFailure { rewardAttempted = false }
        }
    }

    val amberInk = if (appColors.isDark) appColors.neonAmber else Color(0xFFB45309)
    val greenInk = if (appColors.isDark) appColors.neonGreen else Color(0xFF047857)
    val blueInk = if (appColors.isDark) appColors.neonBlue else Color(0xFF0369A1)
    val cardBorder = if (isComfortMode) Color(0xFFF59E0B).copy(alpha = 0.42f) else amberInk.copy(alpha = 0.25f)
    val cardHeaderText = if (isComfortMode) "💛 ${companionName}的回信" else "🦕 ${companionName}的建议"

    Card(
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, cardBorder, RoundedCornerShape(14.dp)),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = appColors.cardBg)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = cardHeaderText,
                        color = if (appColors.isDark) appColors.neonAmber else appColors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (entity != null) {
                        val curBadge = entity?.templateBadge.orEmpty().ifBlank { DEFAULT_WRITER_BADGE }
                        AiWriterStyleBadge(
                            badge = curBadge,
                            darkSurface = false,
                            onClick = { isWriterIntroExpanded = true }
                        )
                    }
                }
                if (canTriggerNewAnalysis || activeTaskUi != null) {
                    AiFeedbackActionButton(
                        activeTaskUi = activeTaskUi,
                        isCheckingInitialStatus = isCheckingInitialStatus,
                        hasFeedback = entity != null,
                        companionName = companionName,
                        appColors = appColors,
                        onTriggerClick = {
                            if (!isOnline) {
                                Toast.makeText(
                                    context,
                                    "当前处于离线状态，联网后就能请${companionName}帮忙看看啦",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                showRerunConfirm = true
                            }
                        }
                    )
                } else if (entity != null) {
                    CompanionChip("📚 历史存档", appColors.textSecondary)
                }
            }

            if (entity == null) {
                val emptyText = activeTaskUi?.emptyHint
                    ?: "这篇日记还没有${companionName}的小建议。点右上角按钮，就能请${companionName}温柔地读一读、找闪光点啦～"
                Text(text = emptyText, color = appColors.textSecondary, fontSize = 13.sp, lineHeight = 19.sp)
            } else {
                val current = entity!!
                val badges = remember(current.badgesJson) { decodeStrList(current.badgesJson) }
                val issues = remember(current.issuesJson) { decodeIssues(current.issuesJson) }
                val prompts = remember(current.promptsJson) { decodeStrList(current.promptsJson) }
                val deepDisc = remember(current.deepDiscussionJson) { decodeDeepDiscussion(current.deepDiscussionJson) }
                val themes = remember(current.themesJson) { decodeStrList(current.themesJson) }
                val photoPlays = remember(current.photoPlaysJson) { decodePhotoPlays(current.photoPlaysJson) }

                val writingAdviceBody: @Composable () -> Unit = {
                    if (!isComfortMode && (badges.isNotEmpty() || current.richnessGrade == "TREASURE")) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (current.richnessGrade == "TREASURE") CompanionChip("💎 宝藏素材", amberInk)
                            badges.forEach { badge -> CompanionChip("✨ $badge", greenInk) }
                        }
                    }
                    if (current.summary.isNotBlank()) {
                        Text(text = current.summary, color = appColors.textPrimary, fontSize = 14.sp, lineHeight = 21.sp)
                    }
                    if (issues.isNotEmpty()) {
                        HorizontalDivider(color = appColors.textSecondary.copy(alpha = 0.16f))
                        Text("✍️ 小贴士与妙笔示范（看看就好，不用订正）", color = blueInk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            issues.forEach { item -> AiIssueSuggestionCard(item, companionName, appColors) }
                        }
                    }
                    if (prompts.isNotEmpty()) {
                        HorizontalDivider(color = appColors.textSecondary.copy(alpha = 0.16f))
                        Text("💭 可以回想一下：", color = amberInk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        prompts.forEach { q -> Text("• $q", color = appColors.textPrimary, fontSize = 13.sp, lineHeight = 19.sp) }
                    }
                    if (deepDisc != null) {
                        val deepBg = if (appColors.isDark) appColors.neonGreen.copy(alpha = 0.08f) else Color(0xFFECFDF5)
                        val deepBorder = if (appColors.isDark) appColors.neonGreen.copy(alpha = 0.28f) else Color(0xFFA7F3D0)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(deepBg, RoundedCornerShape(12.dp))
                                .border(1.dp, deepBorder, RoundedCornerShape(12.dp))
                                .padding(11.dp)
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("🌟 这篇很有深度哦！", color = greenInk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Text(deepDisc.highlight, color = appColors.textPrimary, fontSize = 13.sp, lineHeight = 19.sp)
                                deepDisc.questions.forEach { q -> Text("→ $q", color = appColors.textSecondary, fontSize = 12.5.sp, lineHeight = 18.sp) }
                            }
                        }
                    }
                    if (!current.eventSummary.isNullOrBlank() || themes.isNotEmpty()) {
                        HorizontalDivider(color = appColors.textSecondary.copy(alpha = 0.16f))
                        if (!current.eventSummary.isNullOrBlank()) {
                            Text("📚 素材梗概：${current.eventSummary}", color = appColors.textSecondary, fontSize = 12.sp, lineHeight = 17.sp)
                        }
                        if (themes.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                themes.forEach { t -> CompanionChip(t, blueInk) }
                            }
                        }
                    }
                    if (current.rewardClaimed) {
                        Text(
                            text = "✅ 已领取仔细阅读小奖励（+${current.rewardAmount} 蛋能量）",
                            color = greenInk,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    } else if (rewardTrackingEnabled && readRewardEnergy > 0) {
                        val leftSec = (readMinSeconds - elapsedSeconds).coerceAtLeast(0)
                        val tip = when {
                            !isOnline -> "离线也可以安心看～联网后仔细读完就能领取 +$readRewardEnergy 蛋能量"
                            leftSec > 0 -> "再认真看看约 ${leftSec} 秒并滑到底部，可得 +$readRewardEnergy 蛋能量 🥚"
                            !hasReachedBottom -> "轻轻滑到卡片最底部，就能领取 +$readRewardEnergy 蛋能量 🥚"
                            else -> "正在为你发放仔细阅读奖励..."
                        }
                        Text(text = tip, color = amberInk, fontSize = 12.sp)
                    }
                }

                if (isComfortMode) {
                    val hasAdvice = issues.isNotEmpty() || prompts.isNotEmpty() || deepDisc != null || current.summary.isNotBlank()
                    AiComfortLetterContent(
                        comfortLetter = current.comfortLetter.orEmpty(),
                        suggestionCount = issues.size,
                        hasAnyWritingAdvice = hasAdvice,
                        isExpanded = isComfortAdviceExpanded,
                        appColors = appColors,
                        onToggleExpand = { isComfortAdviceExpanded = !isComfortAdviceExpanded },
                        expandedAdviceContent = writingAdviceBody
                    )
                } else {
                    if (photoPlays.isNotEmpty() && imageAttachments.isNotEmpty()) {
                        AiPhotoPlayStrip(
                            photoPlays = photoPlays,
                            imageAttachments = imageAttachments,
                            companionName = companionName,
                            appColors = appColors,
                            onOpenPhotoPreview = onOpenPhotoPreview
                        )
                    }
                    writingAdviceBody()
                }
            }
        }
    }

    if (showRerunConfirm) {
        AiRerunConfirmDialog(
            companionName = companionName,
            confirmEnabled = !isQueued,
            status = status,
            showStylePicker = canShowStyleSwitch(status),
            appColors = appColors,
            onConfirm = { pickedMode, pickedTemplateId ->
                if (isQueued) return@AiRerunConfirmDialog
                showRerunConfirm = false
                isRerunning = true
                remoteTaskStatus = "submitting"
                scope.launch {
                    aiRepository.requestManualRerun(logUuid, pickedMode, pickedTemplateId)
                        .onSuccess { res ->
                            remoteTaskStatus = res.taskStatus
                            if (res.enqueued) aiNotificationCoordinator.onManualRerunTriggered()
                            Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
                        }
                        .onFailure { err ->
                            remoteTaskStatus = null
                            Toast.makeText(context, "暂时联系不上${companionName}：${err.message ?: "请稍后再试"}", Toast.LENGTH_SHORT).show()
                        }
                    isRerunning = false
                }
            },
            onDismiss = { showRerunConfirm = false }
        )
    }

    val miniCardEntity = entity
    if (isWriterIntroExpanded && miniCardEntity != null) {
        AiWriterMiniCardDialog(
            templateId = miniCardEntity.templateId,
            templateName = miniCardEntity.templateName,
            templateBadge = miniCardEntity.templateBadge,
            templateIntro = miniCardEntity.templateIntro,
            availableTemplates = status?.availableTemplates.orEmpty(),
            canSwitchStyle = canTriggerNewAnalysis && canShowStyleSwitch(status),
            onSwitchStyle = {
                if (!isOnline) {
                    Toast.makeText(
                        context,
                        "当前处于离线状态，联网后就能切换作家风格啦",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    showRerunConfirm = true
                }
            },
            onDismiss = { isWriterIntroExpanded = false }
        )
    }
}

package com.example.dinoroar.ui.diary.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.network.AiChildStatusDto
import com.example.dinoroar.network.AiCorrectionIssueDto
import com.example.dinoroar.theme.AppThemeColors
import com.example.dinoroar.ui.common.AiStylePickerSheetDialog
import com.example.dinoroar.ui.common.AiStyleTriggerRow
import com.example.dinoroar.ui.common.formatSelectedStyleSummary
import com.example.dinoroar.ui.common.resolveInitialStyleChoice

/**
 * 日记详情页伙伴分析 3 态进行中状态：
 * - QUEUED（submitting/pending）：排队中，转圈；
 * - THINKING（running）：思考中，转圈；
 * - SLEEPING（sleeping）：打盹中，静态温和图标（不转圈）。
 */
enum class AiActiveTaskStage {
    QUEUED,
    THINKING,
    SLEEPING
}

data class AiTaskStatusUiModel(
    val stage: AiActiveTaskStage,
    val badgeLabel: String,
    val showSpinner: Boolean,
    val emptyHint: String
)

fun resolveActiveTaskUi(
    taskStatus: String?,
    companionName: String
): AiTaskStatusUiModel? = when (taskStatus) {
    "submitting", "pending" -> AiTaskStatusUiModel(
        stage = AiActiveTaskStage.QUEUED,
        badgeLabel = "排队中",
        showSpinner = true,
        emptyHint = "已帮这篇日记排上队啦，前面读完马上就轮到${companionName}认真阅读哦！"
    )
    "running" -> AiTaskStatusUiModel(
        stage = AiActiveTaskStage.THINKING,
        badgeLabel = "思考中",
        showSpinner = true,
        emptyHint = "${companionName}正在认真阅读这篇日记，写好建议后会发消息提醒你哦！"
    )
    "sleeping" -> AiTaskStatusUiModel(
        stage = AiActiveTaskStage.SLEEPING,
        badgeLabel = "打盹中",
        showSpinner = false,
        emptyHint = "${companionName}正在打盹休息，等它醒来后会第一时间帮你读完并提醒你哦！"
    )
    else -> null
}

@Composable
internal fun AiFeedbackActionButton(
    activeTaskUi: AiTaskStatusUiModel?,
    isCheckingInitialStatus: Boolean,
    hasFeedback: Boolean,
    companionName: String,
    appColors: AppThemeColors,
    onTriggerClick: () -> Unit
) {
    when {
        activeTaskUi != null -> {
            val (accent, bgAlpha, borderAlpha) = when (activeTaskUi.stage) {
                AiActiveTaskStage.QUEUED -> Triple(if (appColors.isDark) appColors.neonAmber else Color(0xFFB45309), 0.14f, 0.38f)
                AiActiveTaskStage.THINKING -> Triple(if (appColors.isDark) appColors.neonBlue else Color(0xFF0369A1), 0.14f, 0.38f)
                AiActiveTaskStage.SLEEPING -> Triple(appColors.textSecondary, 0.12f, 0.32f)
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = accent.copy(alpha = bgAlpha),
                border = BorderStroke(1.dp, accent.copy(alpha = borderAlpha))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (activeTaskUi.showSpinner) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 1.8.dp,
                            color = accent
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Bedtime,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = activeTaskUi.badgeLabel,
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        isCheckingInitialStatus -> {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = appColors.neonBlue.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, appColors.neonBlue.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 1.9.dp,
                        color = appColors.neonBlue
                    )
                }
            }
        }
        !hasFeedback -> {
            OutlinedButton(
                onClick = onTriggerClick,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                border = BorderStroke(1.dp, appColors.neonGreen.copy(alpha = 0.45f)),
                modifier = Modifier.height(34.dp)
            ) {
                Icon(
                    Icons.Filled.Psychology,
                    contentDescription = null,
                    tint = appColors.neonGreen,
                    modifier = Modifier.size(17.dp)
                )
                Spacer(modifier = Modifier.size(4.dp))
                Text(
                    "请${companionName}看看",
                    color = appColors.neonGreen,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        else -> {
            OutlinedButton(
                onClick = onTriggerClick,
                contentPadding = PaddingValues(0.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, appColors.neonGreen.copy(alpha = 0.45f)),
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Psychology,
                    contentDescription = "请${companionName}重新思考",
                    tint = appColors.neonGreen,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
internal fun AiRerunConfirmDialog(
    companionName: String,
    confirmEnabled: Boolean,
    status: AiChildStatusDto?,
    showStylePicker: Boolean,
    appColors: AppThemeColors,
    onConfirm: (templateMode: String, templateId: Int?) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedChoice by remember(status?.activeTemplateMode, status?.activeTemplateId, status?.stylePreferenceSource) {
        mutableStateOf(resolveInitialStyleChoice(status))
    }
    var pickerSheetOpen by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = appColors.cardBg,
        title = {
            Text(
                text = "请${companionName}看看这篇日记？",
                color = if (appColors.isDark) appColors.neonAmber else Color(0xFFB45309),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "${companionName}会优先为你阅读这篇日记并整理建议和好词好句。如果${companionName}正在打盹，会在醒来后第一时间帮你读完并提醒你。（原始日记内容绝对不会被修改）",
                    color = appColors.textPrimary,
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp
                )
                if (showStylePicker && status != null) {
                    AiStyleTriggerRow(
                        summaryText = formatSelectedStyleSummary(status, selectedChoice),
                        onClick = { pickerSheetOpen = true }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = confirmEnabled,
                onClick = {
                    if (!showStylePicker) {
                        onConfirm("default", null)
                    } else {
                        onConfirm(selectedChoice.mode, selectedChoice.templateId)
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = appColors.neonGreen,
                    contentColor = Color.Black
                )
            ) {
                Text("好的，去看看", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("先不用", color = appColors.textSecondary)
            }
        }
    )

    if (pickerSheetOpen && showStylePicker && status != null) {
        AiStylePickerSheetDialog(
            status = status,
            selected = selectedChoice,
            onSelect = {
                selectedChoice = it
                pickerSheetOpen = false
            },
            onDismiss = { pickerSheetOpen = false }
        )
    }
}

@Composable
internal fun CompanionChip(
    text: String,
    accent: Color,
    bgColor: Color = accent.copy(alpha = 0.13f),
    borderColor: Color = accent.copy(alpha = 0.35f)
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bgColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Text(
            text = text,
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

/**
 * 精炼贴士与妙笔示范卡片（彻底替代脏灰底 + 浅黄模糊字，兼容全部亮/暗主题高对比度）：
 * - 浅色主题：融入主题底色的通透纸感微底 + 细描边 + 深焦糖/深海蓝/深翠绿高对比徽标与示范条；
 * - 深色主题：柔和低对比深底与清亮霓虹点缀。
 */
@Composable
internal fun AiIssueSuggestionCard(
    item: AiCorrectionIssueDto,
    companionName: String,
    appColors: AppThemeColors
) {
    val isDark = appColors.isDark
    val cardFill = if (isDark) appColors.darkBg.copy(alpha = 0.62f) else appColors.darkBg.copy(alpha = 0.48f)
    val cardBorder = appColors.textSecondary.copy(alpha = if (isDark) 0.22f else 0.16f)

    val (badgeInk, badgeBg, badgeBorder) = when (item.category) {
        "错别字", "病句" -> if (isDark) {
            Triple(appColors.neonAmber, appColors.neonAmber.copy(alpha = 0.14f), appColors.neonAmber.copy(alpha = 0.38f))
        } else {
            Triple(Color(0xFFB45309), Color(0xFFFFF3E0), Color(0xFFFDBA74))
        }
        "流水账", "结构", "逻辑" -> if (isDark) {
            Triple(appColors.neonBlue, appColors.neonBlue.copy(alpha = 0.14f), appColors.neonBlue.copy(alpha = 0.38f))
        } else {
            Triple(Color(0xFF1D4ED8), Color(0xFFEFF6FF), Color(0xFFBFDBFE))
        }
        else -> if (isDark) {
            Triple(appColors.neonGreen, appColors.neonGreen.copy(alpha = 0.14f), appColors.neonGreen.copy(alpha = 0.38f))
        } else {
            Triple(Color(0xFF047857), Color(0xFFECFDF5), Color(0xFFA7F3D0))
        }
    }

    val suggestInk = if (isDark) appColors.neonGreen else Color(0xFF047857)
    val suggestBg = if (isDark) appColors.neonGreen.copy(alpha = 0.10f) else Color(0xFFECFDF5)
    val suggestBorder = if (isDark) appColors.neonGreen.copy(alpha = 0.28f) else Color(0xFFA7F3D0)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(cardFill, RoundedCornerShape(12.dp))
            .border(1.dp, cardBorder, RoundedCornerShape(12.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        CompanionChip(
            text = item.category,
            accent = badgeInk,
            bgColor = badgeBg,
            borderColor = badgeBorder
        )
        if (item.original.isNotBlank()) {
            Text(
                text = "原句：「${item.original}」",
                color = appColors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
        }
        if (item.issue.isNotBlank()) {
            Text(
                text = "小提醒：${item.issue}",
                color = appColors.textPrimary,
                fontSize = 12.5.sp,
                lineHeight = 18.sp
            )
        }
        if (item.suggestion.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(suggestBg, RoundedCornerShape(9.dp))
                    .border(1.dp, suggestBorder, RoundedCornerShape(9.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Text(
                    text = "${companionName}这样写：${item.suggestion}",
                    color = suggestInk,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    lineHeight = 19.sp
                )
            }
        }
    }
}


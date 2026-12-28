package com.example.dinoroar.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.dinoroar.network.AiChildStatusDto
import com.example.dinoroar.network.AiChildTemplateOptionDto
import com.example.dinoroar.theme.LocalAppColors

const val DEFAULT_WRITER_NAME = "经典伙伴文风"
const val DEFAULT_WRITER_BADGE = "📖 经典文风"
const val DEFAULT_WRITER_INTRO = "温和自然、贴合日常的写作伙伴经典文风。"
const val DEFAULT_CATEGORY_ICON = "🏷️"

/**
 * 孩子端文学风格选择结果（与 Web 端共享同一语义协议）。
 */
data class StyleSelectionChoice(
    val mode: String, // follow_default | random | fixed
    val templateId: Int? = null
)

fun resolveInitialStyleChoice(status: AiChildStatusDto?): StyleSelectionChoice {
    if (status?.stylePreferenceSource == "child_memory") {
        if (status.activeTemplateMode == "random") {
            return StyleSelectionChoice(mode = "random", templateId = null)
        }
        if (status.activeTemplateMode == "fixed" && status.activeTemplateId != null) {
            return StyleSelectionChoice(mode = "fixed", templateId = status.activeTemplateId)
        }
    }
    return StyleSelectionChoice(mode = "follow_default", templateId = null)
}

fun canShowStyleSwitch(status: AiChildStatusDto?): Boolean =
    status?.allowChildTemplateSwitch == true && (status.availableTemplates.size >= 2)

fun formatSelectedStyleSummary(
    status: AiChildStatusDto?,
    choice: StyleSelectionChoice
): String = when (choice.mode) {
    "random" -> "🎲 随机盲盒（每次换一位）"
    "fixed" -> {
        val found = status?.availableTemplates?.firstOrNull { it.id == choice.templateId }
        found?.let { it.badgeDisplay.ifBlank { "${it.badgeEmoji} ${it.badgeLabel}".trim() } }
            ?: status?.activeTemplateBadge?.ifBlank { DEFAULT_WRITER_BADGE }
            ?: DEFAULT_WRITER_BADGE
    }
    else -> {
        val def = status?.defaultTemplateBadge?.ifBlank { DEFAULT_WRITER_BADGE } ?: DEFAULT_WRITER_BADGE
        "跟随默认（$def）"
    }
}

/**
 * 可点击作家风格小印章（无「风」字；空快照历史记录回退中性 `📖 经典文风`）。
 */
@Composable
fun AiWriterStyleBadge(
    badge: String,
    darkSurface: Boolean = false,
    onClick: () -> Unit
) {
    val label = badge.ifBlank { DEFAULT_WRITER_BADGE }
    val bg = if (darkSurface) Color(0xFFF59E0B).copy(alpha = 0.24f) else Color(0xFFF59E0B).copy(alpha = 0.14f)
    val bd = if (darkSurface) Color(0xFFFBBF24).copy(alpha = 0.55f) else Color(0xFFF59E0B).copy(alpha = 0.42f)
    val ink = if (darkSurface) Color(0xFFFEF3C7) else Color(0xFFB45309)
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(1.dp, bd),
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Text(
            text = "$label ▾",
            color = ink,
            fontSize = if (darkSurface) 10.5.sp else 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.5.dp)
        )
    }
}

/**
 * 轻量居中「📖 作家小名片」浮层：
 * - 不打断正文排版，不包含与当前日记无关的静态示例句；
 * - 自动去重流派标签（防止「简笔童真 · 简笔童真」重复拼接）；
 * - 支持一键快捷跳转「🎨 换别的作家」。
 */
@Composable
fun AiWriterMiniCardDialog(
    templateId: Int?,
    templateName: String,
    templateBadge: String,
    templateIntro: String,
    availableTemplates: List<AiChildTemplateOptionDto>,
    canSwitchStyle: Boolean,
    onSwitchStyle: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val appColors = LocalAppColors.current
    val meta = availableTemplates.firstOrNull {
        (templateId != null && it.id == templateId) || (templateName.isNotBlank() && it.name == templateName)
    }
    val displayBadge = templateBadge.ifBlank { DEFAULT_WRITER_BADGE }
    val fullName = templateName.ifBlank { meta?.name.orEmpty() }.ifBlank { DEFAULT_WRITER_NAME }
    val rawCategory = meta?.category.orEmpty().trim()
    val showCategoryChip = rawCategory.isNotBlank() && !fullName.contains(rawCategory)
    val intro = templateIntro.ifBlank { meta?.authorIntro.orEmpty() }.ifBlank { DEFAULT_WRITER_INTRO }

    val cardBg = if (appColors.isDark) Color(0xFF1E293B) else appColors.cardBg
    val accent = if (appColors.isDark) Color(0xFFFDE68A) else Color(0xFFB45309)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.54f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = cardBg,
                border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.42f)),
                shadowElevation = 14.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "📖 作家小名片 · $displayBadge",
                            color = accent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (showCategoryChip) {
                            val catIcon = meta?.categoryIcon?.trim()?.ifBlank { DEFAULT_CATEGORY_ICON } ?: DEFAULT_CATEGORY_ICON
                            Text(
                                text = "$catIcon $rawCategory",
                                color = accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .background(Color(0xFFF59E0B).copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }

                    Text(
                        text = fullName,
                        color = appColors.textPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        text = intro,
                        color = appColors.textPrimary.copy(alpha = 0.9f),
                        fontSize = 13.5.sp,
                        lineHeight = 20.sp
                    )

                    Text(
                        text = "💡 读读上面这段话，感受一下这份文字味道吧～",
                        color = appColors.textSecondary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFF59E0B).copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text("知道了", color = appColors.textSecondary)
                        }
                        if (canSwitchStyle && onSwitchStyle != null) {
                            Button(
                                onClick = {
                                    onDismiss()
                                    onSwitchStyle()
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFFF59E0B),
                                    contentColor = Color(0xFF1F2937)
                                )
                            ) {
                                Text("🎨 换别的作家", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 紧凑单行「当前风格」入口条，用于日记「再看看」确认弹窗唤起独立选风格抽屉。
 */
@Composable
fun AiStyleTriggerRow(
    summaryText: String,
    onClick: () -> Unit
) {
    val appColors = LocalAppColors.current
    val accent = if (appColors.isDark) Color(0xFFFDE68A) else Color(0xFFB45309)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFFF59E0B).copy(alpha = 0.10f), RoundedCornerShape(12.dp))
            .border(1.dp, Color(0xFFF59E0B).copy(alpha = 0.36f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "当前风格：$summaryText",
            color = appColors.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "切换 ▸",
            color = accent,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
internal fun StyleBookmarkCard(
    tpl: AiChildTemplateOptionDto,
    isSelected: Boolean,
    cardBg: Color,
    accent: Color,
    textPrimary: Color,
    textSecondary: Color,
    onPick: () -> Unit,
    onPreview: () -> Unit
) {
    val label = tpl.badgeDisplay.ifBlank { "${tpl.badgeEmoji} ${tpl.badgeLabel}".trim() }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) Color(0xFFF59E0B).copy(alpha = 0.20f) else cardBg,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) Color(0xFFFBBF24) else textSecondary.copy(alpha = 0.20f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPick)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (isSelected) "$label ✓" else label,
                    color = if (isSelected) accent else textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (tpl.samplePreview.isNotBlank()) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "查看代表例句",
                        tint = textSecondary.copy(alpha = 0.78f),
                        modifier = Modifier
                            .size(18.dp)
                            .clickable(onClick = onPreview)
                    )
                }
            }
            Text(
                text = tpl.authorIntro.ifBlank { DEFAULT_WRITER_INTRO },
                color = textSecondary,
                fontSize = 11.2.sp,
                lineHeight = 15.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun SamplePreviewOverlay(
    tpl: AiChildTemplateOptionDto,
    cardBg: Color,
    accent: Color,
    textPrimary: Color,
    textSecondary: Color,
    onPick: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = cardBg,
            border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.45f)),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "📖 ${tpl.name}",
                    color = accent,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = tpl.authorIntro.ifBlank { DEFAULT_WRITER_INTRO },
                    color = textPrimary,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp
                )
                if (tpl.samplePreview.isNotBlank()) {
                    Text(
                        text = "代表句感：“${tpl.samplePreview}”",
                        color = textSecondary,
                        fontSize = 12.sp,
                        fontStyle = FontStyle.Italic,
                        lineHeight = 18.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFF59E0B).copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                            .padding(10.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) { Text("返回", color = textSecondary) }
                    Spacer(Modifier.width(6.dp))
                    TextButton(onClick = onPick) {
                        Text("就选这位", color = accent, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

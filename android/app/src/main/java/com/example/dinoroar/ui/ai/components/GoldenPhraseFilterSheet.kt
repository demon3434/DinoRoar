package com.example.dinoroar.ui.ai.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.ai.PhraseFacetsSummary
import com.example.dinoroar.ui.ai.PhraseFilterCriteria
import com.example.dinoroar.ui.ai.PhraseKindFilter
import com.example.dinoroar.ui.ai.PhraseSortMode
import com.example.dinoroar.ui.ai.PhraseViewMode

/**
 * 同窗进阶筛选、排序与视图模式底部抽屉（极简沉浸阅读态：不挂载语音灵动岛）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoldenPhraseFilterSheet(
    visible: Boolean,
    facets: PhraseFacetsSummary,
    criteria: PhraseFilterCriteria,
    viewMode: PhraseViewMode,
    matchedCount: Int,
    onSelectKind: (PhraseKindFilter) -> Unit,
    onToggleTheme: (String) -> Unit,
    onToggleEmotion: (String) -> Unit,
    onSelectSort: (PhraseSortMode) -> Unit,
    onSelectViewMode: (PhraseViewMode) -> Unit,
    onResetAll: () -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val appColors = LocalAppColors.current

    BackHandler(enabled = true) { onDismiss() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onDismiss
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            color = appColors.cardBg,
            tonalElevation = 4.dp,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 660.dp)
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = {}
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FilterAlt,
                            contentDescription = null,
                            tint = if (appColors.isDark) appColors.neonGreen else Color(0xFF047857)
                        )
                        Text(
                            text = "进阶筛选与视图",
                            color = appColors.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "关闭", tint = appColors.textSecondary)
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SheetSection("词 / 句形态") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            PhraseKindFilter.entries.forEach { k ->
                                val opt = facets.kinds.firstOrNull { it.key == k.key }
                                val disabled = k != PhraseKindFilter.ALL && criteria.kind != k && (opt?.matchedCount ?: 0) == 0
                                val label = if (k == PhraseKindFilter.ALL) "全部" else "${k.label} ${opt?.matchedCount ?: 0}"
                                SelectablePill(
                                    text = label,
                                    selected = criteria.kind == k,
                                    disabled = disabled,
                                    accent = appColors.neonGreen,
                                    onClick = { onSelectKind(k) }
                                )
                            }
                        }
                    }

                    if (facets.themes.isNotEmpty()) {
                        SheetSection("关联日记题材") {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                facets.themes.forEach { opt ->
                                    SelectablePill(
                                        text = "${opt.key} ${opt.matchedCount}",
                                        selected = opt.selected,
                                        disabled = !opt.selected && opt.matchedCount == 0,
                                        accent = appColors.neonBlue,
                                        onClick = { onToggleTheme(opt.key) }
                                    )
                                }
                            }
                        }
                    }

                    if (facets.emotions.isNotEmpty()) {
                        SheetSection("关联日记情绪") {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                facets.emotions.forEach { opt ->
                                    SelectablePill(
                                        text = "${opt.key} ${opt.matchedCount}",
                                        selected = opt.selected,
                                        disabled = !opt.selected && opt.matchedCount == 0,
                                        accent = appColors.neonAmber,
                                        onClick = { onToggleEmotion(opt.key) }
                                    )
                                }
                            }
                        }
                    }

                    SheetSection("排序方式") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            PhraseSortMode.entries.forEach { mode ->
                                SelectablePill(
                                    text = mode.label,
                                    selected = criteria.sort == mode,
                                    disabled = false,
                                    accent = appColors.neonBlue,
                                    onClick = { onSelectSort(mode) }
                                )
                            }
                        }
                    }

                    SheetSection("浏览视图") {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SelectablePill(
                                text = "🃏 卡片视图",
                                selected = viewMode == PhraseViewMode.CARD,
                                disabled = false,
                                accent = appColors.neonGreen,
                                onClick = { onSelectViewMode(PhraseViewMode.CARD) }
                            )
                            SelectablePill(
                                text = "📖 按原日记归组",
                                selected = viewMode == PhraseViewMode.GROUPED_BY_DIARY,
                                disabled = false,
                                accent = appColors.neonGreen,
                                onClick = { onSelectViewMode(PhraseViewMode.GROUPED_BY_DIARY) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "清空全部条件",
                        color = appColors.neonRed,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onResetAll)
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    )
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(containerColor = appColors.neonGreen, contentColor = Color.Black),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("查看 $matchedCount 条", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetSection(title: String, content: @Composable () -> Unit) {
    val appColors = LocalAppColors.current
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(text = title, color = appColors.textSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun SelectablePill(
    text: String,
    selected: Boolean,
    disabled: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    val appColors = LocalAppColors.current
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) accent.copy(alpha = 0.16f) else appColors.darkBg.copy(alpha = 0.55f),
        border = BorderStroke(
            1.dp,
            when {
                selected -> accent.copy(alpha = 0.65f)
                disabled -> appColors.textSecondary.copy(alpha = 0.1f)
                else -> appColors.textSecondary.copy(alpha = 0.24f)
            }
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(enabled = !disabled, onClick = onClick)
    ) {
        Text(
            text = text,
            color = when {
                selected -> appColors.textPrimary
                disabled -> appColors.textSecondary.copy(alpha = 0.38f)
                else -> appColors.textSecondary
            },
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
        )
    }
}


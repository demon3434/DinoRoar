package com.example.dinoroar.ui.ai.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.ai.EnrichedGoldenPhrase
import com.example.dinoroar.ui.ai.GoldenPhraseFilterEngine
import com.example.dinoroar.ui.ai.LuckyPoolMode
import com.example.dinoroar.ui.ai.PhraseFacetsSummary

/**
 * 同窗「🎲 随手抽一句」灵感盲盒大字金句卡弹窗（不挂载语音灵动岛）。
 */
@Composable
fun GoldenPhraseLuckyDialog(
    visible: Boolean,
    companionName: String,
    activePool: LuckyPoolMode,
    facets: PhraseFacetsSummary,
    item: EnrichedGoldenPhrase?,
    onSelectPool: (LuckyPoolMode) -> Unit,
    onDrawNext: () -> Unit,
    onToggleFavorite: (EnrichedGoldenPhrase) -> Unit,
    onCopy: (String) -> Unit,
    onOpenDiary: (String) -> Unit,
    onDismiss: () -> Unit
) {
    if (!visible) return
    val appColors = LocalAppColors.current
    val amberInk = if (appColors.isDark) appColors.neonAmber else Color(0xFFB45309)

    BackHandler(enabled = true) { onDismiss() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onClick = onDismiss
            )
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = appColors.cardBg,
            border = BorderStroke(1.dp, appColors.neonBlue.copy(alpha = 0.3f)),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    indication = null,
                    interactionSource = remember { MutableInteractionSource() },
                    onClick = {}
                )
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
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
                            imageVector = Icons.Default.CardGiftcard,
                            contentDescription = null,
                            tint = amberInk,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "灵感盲盒",
                            color = appColors.textPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "关闭", tint = appColors.textSecondary)
                    }
                }

                // 抽卡池切换
                val pools = listOf(
                    LuckyPoolMode.ALL to "全本 ${facets.totalAll}",
                    LuckyPoolMode.FAVORITE to "⭐ 收藏 ${facets.favoriteCount}",
                    LuckyPoolMode.CHILD_ORIGINAL to "✍️ 原句 ${facets.originalCount}"
                )
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    pools.forEach { (pool, label) ->
                        val selected = activePool == pool
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) appColors.neonGreen.copy(alpha = 0.16f) else appColors.darkBg.copy(alpha = 0.5f),
                            border = BorderStroke(
                                1.dp,
                                if (selected) appColors.neonGreen.copy(alpha = 0.6f) else appColors.textSecondary.copy(alpha = 0.2f)
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onSelectPool(pool) }
                        ) {
                            Text(
                                text = label,
                                color = if (selected) appColors.textPrimary else appColors.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                if (item == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val emptyTip = when (activePool) {
                            LuckyPoolMode.FAVORITE -> "收藏夹里还没有句子哦，点卡片上的星星就能收进来～"
                            LuckyPoolMode.CHILD_ORIGINAL -> "还没有攒到你的原创亮句，先切到全本看看吧～"
                            LuckyPoolMode.ALL -> "好词好句本还是空的，写完日记后再来抽盲盒吧！"
                        }
                        Text(
                            text = emptyTip,
                            color = appColors.textSecondary,
                            fontSize = 13.5.sp,
                            textAlign = TextAlign.Center,
                            lineHeight = 20.sp
                        )
                    }
                } else {
                    val isMine = item.entity.sourceType == "child_original"
                    val roleAccent = if (isMine) appColors.neonGreen else appColors.neonBlue
                    val catIcon = GoldenPhraseFilterEngine.categoryIcon(item.canonicalCategory)

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(shape = RoundedCornerShape(999.dp), color = roleAccent.copy(alpha = 0.14f)) {
                                Text(
                                    text = if (isMine) "✍️ 我的原句" else "💡 ${companionName}示范",
                                    color = roleAccent,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                            Surface(shape = RoundedCornerShape(999.dp), color = Color.Gray.copy(alpha = 0.15f)) {
                                Text(
                                    text = "$catIcon ${item.canonicalCategory}",
                                    color = appColors.textSecondary,
                                    fontSize = 11.5.sp,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                )
                            }
                        }

                        Text(
                            text = "“${item.entity.phrase}”",
                            color = appColors.textPrimary,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 30.sp,
                            textAlign = TextAlign.Center
                        )

                        if (item.entity.explanation.isNotBlank()) {
                            Text(
                                text = "💡 ${item.entity.explanation}",
                                color = appColors.textSecondary,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                textAlign = TextAlign.Center
                            )
                        }

                        Text(
                            text = "📖 出自《${item.diaryTitle}》 · ${item.incidentDate}",
                            color = appColors.neonBlue,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    onDismiss()
                                    onOpenDiary(item.entity.logUuid)
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    HorizontalDivider(color = appColors.textSecondary.copy(alpha = 0.14f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onToggleFavorite(item) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (item.entity.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                contentDescription = null,
                                tint = if (item.entity.isFavorite) amberInk else appColors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (item.entity.isFavorite) " 已藏" else " 收藏",
                                fontSize = 12.5.sp,
                                color = appColors.textPrimary
                            )
                        }
                        OutlinedButton(
                            onClick = { onCopy(item.entity.phrase) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, tint = appColors.neonBlue, modifier = Modifier.size(15.dp))
                            Text(" 复制", fontSize = 12.5.sp, color = appColors.textPrimary)
                        }
                        Button(
                            onClick = onDrawNext,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = appColors.neonGreen, contentColor = Color.Black),
                            modifier = Modifier.weight(1.25f)
                        ) {
                            Text("🎁 再抽一句", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}


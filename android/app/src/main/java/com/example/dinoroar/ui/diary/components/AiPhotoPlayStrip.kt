package com.example.dinoroar.ui.diary.components

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.dinoroar.data.local.AttachmentEntity
import com.example.dinoroar.data.local.StorageDirs
import com.example.dinoroar.network.AiDiaryPhotoPlayDto
import com.example.dinoroar.theme.AppThemeColors

/**
 * 层 1 拍立得高光彩蛋卡条（严格过滤当前日记已删除的 attachmentUuid，双重防裂图）。
 * 反应胶囊全部为纯本地 0 延迟微互动，绝不重复触发大模型调用。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AiPhotoPlayStrip(
    photoPlays: List<AiDiaryPhotoPlayDto>,
    imageAttachments: List<AttachmentEntity>,
    companionName: String,
    appColors: AppThemeColors,
    onOpenPhotoPreview: ((AttachmentEntity) -> Unit)?
) {
    val context = LocalContext.current
    val attByUuid = remember(imageAttachments) { imageAttachments.associateBy { it.uuid } }
    val validPlays = remember(photoPlays, attByUuid) {
        photoPlays.filter { attByUuid.containsKey(it.attachmentUuid) }
    }
    if (validPlays.isEmpty()) return

    val selectedReplies = remember(validPlays) { mutableStateMapOf<String, Pair<Int, String>>() }
    val accent = if (appColors.isDark) appColors.neonAmber else Color(0xFFD97706)
    val cardBg = if (appColors.isDark) Color(0xFF1F2937).copy(alpha = 0.72f) else Color(0xFFFFFDF7)
    val borderColor = accent.copy(alpha = if (appColors.isDark) 0.34f else 0.28f)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        validPlays.forEach { play ->
            val att = attByUuid[play.attachmentUuid] ?: return@forEach
            val localFile = remember(att.uuid, att.localFilePath) {
                StorageDirs.resolveUserMediaFile(context, att.localFilePath, "${att.uuid}_image.png")
            }
            val reactionState = selectedReplies[play.attachmentUuid]

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(cardBg, RoundedCornerShape(12.dp))
                    .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    // 拍立得缩略图（点击直达大图预览玩层 2 更多花样）
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White)
                            .border(1.dp, appColors.textSecondary.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                            .clickable(enabled = onOpenPhotoPreview != null && localFile.exists()) {
                                onOpenPhotoPreview?.invoke(att)
                            }
                            .padding(3.dp)
                    ) {
                        if (localFile.exists()) {
                            AsyncImage(
                                model = Uri.fromFile(localFile),
                                contentDescription = play.headline,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .matchParentSize()
                                    .clip(RoundedCornerShape(5.dp))
                            )
                        } else {
                            Box(
                                modifier = Modifier.matchParentSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("📷", fontSize = 22.sp)
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CompanionChip(play.lensLabel.ifBlank { "脑洞小剧场" }, accent)
                        }
                        if (play.headline.isNotBlank()) {
                            Text(
                                text = play.headline,
                                color = appColors.textPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 18.sp
                            )
                        }
                        Text(
                            text = play.bubble,
                            color = appColors.textPrimary.copy(alpha = 0.92f),
                            fontSize = 13.sp,
                            lineHeight = 19.sp
                        )
                    }
                }

                // 0 延迟纯本地微互动反应胶囊 + 大图玩更多入口
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        play.reactions.forEachIndexed { idx, reaction ->
                            val isSelected = reactionState?.first == idx
                            val chipBg = if (isSelected) accent.copy(alpha = 0.22f) else appColors.darkBg.copy(alpha = 0.55f)
                            val chipBorder = if (isSelected) accent else appColors.textSecondary.copy(alpha = 0.22f)
                            val chipInk = if (isSelected) accent else appColors.textSecondary
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = chipBg,
                                border = BorderStroke(1.dp, chipBorder),
                                modifier = Modifier.clickable {
                                    selectedReplies[play.attachmentUuid] = idx to reaction.reply
                                }
                            ) {
                                Text(
                                    text = reaction.label,
                                    color = chipInk,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    if (onOpenPhotoPreview != null && localFile.exists()) {
                        Text(
                            text = "大图玩更多 →",
                            color = if (appColors.isDark) appColors.neonBlue else Color(0xFF0369A1),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onOpenPhotoPreview(att) }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                }

                if (reactionState != null) {
                    Text(
                        text = "🦕 $companionName：${reactionState.second}",
                        color = accent,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(start = 2.dp)
                    )
                }
            }
        }
    }
}


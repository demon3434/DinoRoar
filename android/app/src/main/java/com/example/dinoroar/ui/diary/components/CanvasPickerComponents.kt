package com.example.dinoroar.ui.diary.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.dinoroar.data.local.CanvasInstanceEntity
import com.example.dinoroar.data.local.CanvasSetEntity
import com.example.dinoroar.theme.LocalAppColors

/**
 * 画布选择器底部操作条（展示已选套与比例、支持移除背景或确认选定）。
 */
@Composable
fun CanvasPickerBottomBar(
    selectedSetName: String?,
    selectedRatio: String,
    onRemove: () -> Unit,
    onConfirm: () -> Unit
) {
    val appColors = LocalAppColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(appColors.darkBg)
            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)))
            .padding(16.dp)
            .navigationBarsPadding()
    ) {
        Column {
            val selectionText = if (selectedSetName != null) {
                "已选: $selectedSetName ($selectedRatio)"
            } else {
                "未选择背景画布 (一片空白)"
            }
            Text(
                text = selectionText,
                color = appColors.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onRemove,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.Gray.copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    Text("🚫 移除背景", color = appColors.textPrimary, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
                Button(
                    onClick = onConfirm,
                    colors = ButtonDefaults.buttonColors(containerColor = appColors.neonBlue),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    Text("确定 ✔", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

/**
 * 画布选择器卡片：左侧展示预览缩略图与介绍，右侧提供 4 档长宽比切换按钮。
 */
@Composable
fun CanvasSetFoodItemCard(
    set: CanvasSetEntity,
    instances: List<CanvasInstanceEntity>,
    isUnlocked: Boolean,
    isSelected: Boolean,
    selectedRatio: String,
    serverBaseUrl: String,
    onSelect: (String) -> Unit
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val textPrimary = appColors.textPrimary
    val textSecondary = appColors.textSecondary
    val cardBg = appColors.cardBg
    val neonBlue = appColors.neonBlue

    var previewRatio by remember(set.id, selectedRatio) {
        mutableStateOf(if (isSelected) selectedRatio else instances.firstOrNull()?.aspectRatio ?: "16:9")
    }
    val activeInstance = instances.find { it.aspectRatio == previewRatio } ?: instances.firstOrNull()
    val displayUrl = activeInstance?.let {
        if (it.imageUrl.startsWith("/static/")) serverBaseUrl + it.imageUrl else it.imageUrl
    } ?: ""

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isUnlocked) cardBg.copy(alpha = 0.25f) else cardBg.copy(alpha = 0.1f)
        ),
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) neonBlue else if (isUnlocked) neonBlue.copy(alpha = 0.1f) else Color.Gray.copy(alpha = 0.15f)
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (isUnlocked) {
                    onSelect(previewRatio)
                } else {
                    Toast.makeText(context, "您尚未拥有该画布，请先前往画布商城兑换哦 🥚", Toast.LENGTH_SHORT).show()
                }
            }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .size(width = 130.dp, height = 75.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isUnlocked) Color.Black else cardBg.copy(alpha = 0.35f))
                        .border(
                            1.dp,
                            if (isUnlocked) Color.Gray.copy(alpha = 0.3f) else Color.Gray.copy(alpha = 0.15f),
                            RoundedCornerShape(8.dp)
                        )
                ) {
                    if (displayUrl.isNotBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(context).data(displayUrl).crossfade(true).build(),
                            contentDescription = set.name,
                            contentScale = ContentScale.Fit,
                            colorFilter = if (!isUnlocked) {
                                ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
                            } else null,
                            modifier = Modifier.fillMaxSize().graphicsLayer(alpha = if (!isUnlocked) 0.4f else 1f)
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("无预览图", color = textSecondary, fontSize = 10.sp)
                        }
                    }

                    if (isSelected) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .background(neonBlue, RoundedCornerShape(bottomStart = 8.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text("已选", color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        }
                    } else if (!isUnlocked) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(bottomStart = 8.dp))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text("🔒 未拥有", color = Color.White.copy(alpha = 0.85f), fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = set.name,
                        color = if (isUnlocked) textPrimary else textPrimary.copy(alpha = 0.5f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (!set.description.isNullOrBlank()) {
                        Text(
                            text = set.description,
                            color = if (isUnlocked) textSecondary else textSecondary.copy(alpha = 0.5f),
                            fontSize = 11.sp,
                            maxLines = 2
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            val ratios = listOf("16:9", "4:3", "1:1", "2:1")
            Column(
                modifier = Modifier.width(54.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                horizontalAlignment = Alignment.End
            ) {
                ratios.forEach { ratio ->
                    val isRatioActive = previewRatio == ratio
                    val hasInstance = instances.any { it.aspectRatio == ratio }
                    val chipBg = when {
                        isRatioActive -> if (isSelected) neonBlue else neonBlue.copy(alpha = 0.6f)
                        isUnlocked -> cardBg.copy(alpha = 0.5f)
                        else -> cardBg.copy(alpha = 0.15f)
                    }
                    val chipBorderColor = when {
                        isRatioActive -> if (isSelected) neonBlue else neonBlue.copy(alpha = 0.6f)
                        isUnlocked && hasInstance -> Color.Gray.copy(alpha = 0.4f)
                        else -> Color.Gray.copy(alpha = 0.15f)
                    }
                    val chipTextColor = when {
                        isRatioActive -> Color.White
                        isUnlocked -> textSecondary
                        else -> textSecondary.copy(alpha = 0.4f)
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, chipBorderColor, RoundedCornerShape(6.dp))
                            .background(chipBg, RoundedCornerShape(6.dp))
                            .clickable {
                                previewRatio = ratio
                                if (isUnlocked) onSelect(ratio)
                            }
                            .padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = ratio,
                            fontSize = 9.sp,
                            color = chipTextColor,
                            fontWeight = if (isRatioActive) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        }
    }
}


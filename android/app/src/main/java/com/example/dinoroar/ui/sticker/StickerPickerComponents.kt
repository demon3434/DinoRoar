package com.example.dinoroar.ui.sticker

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.dinoroar.R
import com.example.dinoroar.network.StickerConfigDto
import com.example.dinoroar.ui.common.StickerCountBadge
import com.example.dinoroar.ui.diary.STICKER_MAX_COUNT
import com.example.dinoroar.ui.main.getStickerLocalResource

private fun resolveStickerModelData(imageUrl: String, serverBaseUrl: String): Any {
    val localRes = getStickerLocalResource(imageUrl)
    if (localRes != null) return localRes
    return if (imageUrl.startsWith("/static/")) serverBaseUrl + imageUrl else imageUrl
}

/**
 * 贴纸选择器网格单项卡片：展示贴纸缩略图、名称与右上角实时剩余库存角标。
 * 强制校验单篇日记最多 [STICKER_MAX_COUNT]（12）张贴纸上限。
 */
@Composable
fun StickerPickerGridCard(
    sticker: StickerConfigDto,
    currentCount: Int,
    selectedCount: Int,
    serverBaseUrl: String,
    cardBg: Color,
    neonGreen: Color,
    textPrimary: Color,
    textSecondary: Color,
    isDiscontinued: Boolean = false,
    modifier: Modifier = Modifier,
    onAddSticker: (StickerConfigDto) -> Unit
) {
    val context = LocalContext.current
    val isAvailable = currentCount > 0

    Box(
        modifier = modifier.padding(top = 4.dp, end = 4.dp)
    ) {
        Card(
            shape = RoundedCornerShape(10.dp),
            colors = CardDefaults.cardColors(containerColor = cardBg),
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    1.dp,
                    if (isAvailable) neonGreen.copy(alpha = 0.25f) else Color.Gray.copy(alpha = 0.15f),
                    RoundedCornerShape(10.dp)
                )
                .clickable {
                    if (!isAvailable) {
                        Toast.makeText(context, "该贴纸暂无库存，请先前往贴纸商店兑换哦 🥚", Toast.LENGTH_SHORT).show()
                    } else if (selectedCount >= STICKER_MAX_COUNT) {
                        Toast.makeText(context, "一次最多只能添加 ${STICKER_MAX_COUNT} 张贴纸哦！", Toast.LENGTH_SHORT).show()
                    } else {
                        onAddSticker(sticker)
                    }
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(resolveStickerModelData(sticker.image_url, serverBaseUrl))
                        .crossfade(true)
                        .error(R.drawable.sticker_fallback_logo)
                        .build(),
                    contentDescription = sticker.name,
                    contentScale = ContentScale.Fit,
                    colorFilter = if (!isAvailable) {
                        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
                    } else null,
                    modifier = Modifier
                        .size(44.dp)
                        .graphicsLayer(alpha = if (isAvailable) 1f else 0.4f)
                )

                Spacer(modifier = Modifier.height(3.dp))

                Text(
                    text = sticker.name,
                    color = if (isAvailable) textPrimary else textSecondary.copy(alpha = 0.6f),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }

        StickerCountBadge(
            count = currentCount,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 3.dp, y = (-3).dp)
        )

        if (isDiscontinued) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(x = 2.dp, y = (-2).dp)
                    .background(Color(0xFFD97706), RoundedCornerShape(6.dp))
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            ) {
                Text(
                    text = "已停售",
                    color = Color.White,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/**
 * 贴纸选择器的底部托盘，展示当前已选的贴纸列表（最多 [STICKER_MAX_COUNT] 张），支持单张移除、清空及确定添加带回编辑页。
 */
@Composable
fun StickerPickerBottomTray(
    selectedStickers: MutableList<StickerConfigDto>,
    serverBaseUrl: String,
    cardBg: Color,
    darkBg: Color,
    neonAmber: Color,
    neonRed: Color,
    neonGreen: Color,
    textPrimary: Color,
    onDone: (List<String>) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .wrapContentHeight(),
        color = cardBg,
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .navigationBarsPadding()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "已选贴纸 (${selectedStickers.size}/$STICKER_MAX_COUNT)",
                    color = textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                if (selectedStickers.isNotEmpty()) {
                    Text(
                        text = "清空 🗑",
                        color = neonRed,
                        fontSize = 12.sp,
                        modifier = Modifier.clickable { selectedStickers.clear() }
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LazyRow(
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(end = 8.dp)
                ) {
                    items(selectedStickers) { sticker ->
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(darkBg)
                                .border(1.dp, neonAmber.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                                .padding(4.dp)
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(LocalContext.current)
                                    .data(resolveStickerModelData(sticker.image_url, serverBaseUrl))
                                    .crossfade(true)
                                    .error(R.drawable.mood_triceratops)
                                    .build(),
                                contentDescription = sticker.name,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(14.dp)
                                    .background(Color.Black.copy(alpha = 0.7f), CircleShape)
                                    .clickable { selectedStickers.remove(sticker) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove",
                                    tint = Color.White,
                                    modifier = Modifier.size(8.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Button(
                    onClick = { onDone(selectedStickers.map { it.id.toString() }) },
                    colors = ButtonDefaults.buttonColors(containerColor = neonGreen),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.height(44.dp)
                ) {
                    Text("确定添加", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}

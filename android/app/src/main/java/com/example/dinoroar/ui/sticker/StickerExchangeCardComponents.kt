package com.example.dinoroar.ui.sticker

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.dinoroar.R
import com.example.dinoroar.network.StickerConfigDto
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.common.StickerCountBadge
import com.example.dinoroar.ui.main.getStickerLocalResource

/**
 * 贴纸商城商品卡片（展示特惠价格、已拥有角标、购物车加减步进器）。
 */
@Composable
fun StickerExchangeGridCard(
    sticker: StickerConfigDto,
    ownedCount: Int,
    cartQty: Int,
    currentCartTotalCost: Int,
    eggEnergy: Int,
    isOffline: Boolean,
    serverBaseUrl: String,
    modifier: Modifier = Modifier,
    onAddOne: () -> Unit,
    onRemoveOne: () -> Unit
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val cardBg = appColors.cardBg
    val neonBlue = appColors.neonBlue
    val neonGreen = appColors.neonGreen
    val neonAmber = appColors.neonAmber
    val textPrimary = appColors.textPrimary
    val textSecondary = appColors.textSecondary
    val isOwned = ownedCount > 0

    Box(modifier = modifier.padding(top = 6.dp, end = 6.dp)) {
        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = cardBg),
            modifier = Modifier
                .fillMaxWidth()
                .border(
                    1.dp,
                    if (isOwned) neonGreen.copy(alpha = 0.25f) else Color.Gray.copy(alpha = 0.15f),
                    RoundedCornerShape(12.dp)
                )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 3.dp, end = 3.dp, top = 4.dp, bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val isOnSale = sticker.is_on_sale &&
                    (sticker.original_price != null && sticker.original_price > sticker.exchange_price)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 2.dp, end = 2.dp, top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isOnSale && sticker.original_price != null) {
                        Column(
                            horizontalAlignment = Alignment.Start,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "🥚${sticker.exchange_price}",
                                color = Color(0xFF8B5CF6),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Black,
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 12.sp
                            )
                            Text(
                                text = "${sticker.original_price}",
                                textDecoration = TextDecoration.LineThrough,
                                color = textSecondary.copy(alpha = 0.55f),
                                fontSize = 8.sp,
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 9.sp,
                                modifier = Modifier.padding(start = 12.dp)
                            )
                        }
                    } else {
                        Text(
                            text = "🥚${sticker.exchange_price}",
                            color = neonAmber,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = FontFamily.Monospace
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    Text(
                        text = sticker.name,
                        color = textPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                val localRes = getStickerLocalResource(sticker.image_url)
                val modelData: Any = localRes ?: if (sticker.image_url.startsWith("/static/")) {
                    serverBaseUrl + sticker.image_url
                } else {
                    sticker.image_url
                }
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(modelData)
                        .crossfade(true)
                        .error(R.drawable.sticker_fallback_logo)
                        .build(),
                    contentDescription = sticker.name,
                    contentScale = ContentScale.Fit,
                    colorFilter = if (isOffline) {
                        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
                    } else null,
                    modifier = Modifier
                        .size(68.dp)
                        .graphicsLayer(alpha = if (isOffline) 0.6f else 1.0f)
                )

                Spacer(modifier = Modifier.height(2.dp))

                val tryAdd: (String) -> Unit = { lackEnergyMsg ->
                    when {
                        isOffline -> Toast.makeText(context, "🌐 离线状态下无法完成贴纸兑换，请联网后再试", Toast.LENGTH_SHORT).show()
                        cartQty >= 99 -> Unit
                        currentCartTotalCost + sticker.exchange_price > eggEnergy -> Toast.makeText(context, lackEnergyMsg, Toast.LENGTH_SHORT).show()
                        else -> onAddOne()
                    }
                }

                if (cartQty > 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable(onClick = onRemoveOne),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("－", color = neonBlue, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                        Text(
                            text = cartQty.toString(),
                            color = textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(32.dp),
                            textAlign = TextAlign.Center
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable { tryAdd("蛋能量不足以添加更多哦 🥚") },
                            contentAlignment = Alignment.Center
                        ) {
                            Text("＋", color = neonBlue, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                    }
                } else {
                    Button(
                        onClick = { tryAdd("蛋能量不足，钱不够啦 🥚") },
                        shape = RoundedCornerShape(6.dp),
                        contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = neonBlue),
                        modifier = Modifier
                            .height(22.dp)
                            .width(72.dp)
                    ) {
                        Text(
                            text = "添加",
                            color = Color.Black,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }
        }

        StickerCountBadge(
            count = ownedCount,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 3.dp, y = (-3).dp)
        )
    }
}

/**
 * 贴纸商城底部购物车悬浮结算条。
 */
@Composable
fun StickerExchangeBottomCartBar(
    totalCost: Int,
    totalQty: Int,
    eggEnergy: Int,
    onToggleDrawer: () -> Unit,
    onCheckout: () -> Unit
) {
    val appColors = LocalAppColors.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .navigationBarsPadding(),
        shape = RoundedCornerShape(16.dp),
        color = appColors.cardBg,
        shadowElevation = 8.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, appColors.neonBlue.copy(alpha = 0.3f), RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onToggleDrawer)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(36.dp)) {
                        Text("🛒", fontSize = 24.sp)
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 8.dp, y = (-8).dp)
                                .clip(RoundedCornerShape(50))
                                .background(appColors.neonRed)
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (totalQty > 99) "99+" else totalQty.toString(),
                                color = Color.White,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = "共 $totalQty 张贴纸",
                        color = appColors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "🥚 总消耗: $totalCost 能量 (当前: $eggEnergy)",
                    color = appColors.neonGreen,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }

            Button(
                onClick = onCheckout,
                colors = ButtonDefaults.buttonColors(containerColor = appColors.neonAmber),
                shape = RoundedCornerShape(50),
                modifier = Modifier.height(40.dp)
            ) {
                Text(
                    text = "去结算",
                    color = Color.Black,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
        }
    }
}


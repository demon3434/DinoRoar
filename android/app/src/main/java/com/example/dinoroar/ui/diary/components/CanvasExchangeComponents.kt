package com.example.dinoroar.ui.diary.components

import android.util.Log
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.dinoroar.data.local.CanvasInstanceEntity
import com.example.dinoroar.data.local.CanvasSetEntity
import com.example.dinoroar.data.repository.CanvasRepository
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.common.AssetImageRequests
import kotlinx.coroutines.launch

/**
 * 画布商城商品卡片：支持多比例预览切换、大图点击查看、特惠原价划线与蛋能量兑换入口。
 */
@Composable
fun CanvasExchangeSetCard(
    canvasSet: CanvasSetEntity,
    setInstances: List<CanvasInstanceEntity>,
    isUnlocked: Boolean,
    priceInfo: Pair<Int?, Boolean>?,
    eggEnergy: Int,
    serverBaseUrl: String,
    modifier: Modifier = Modifier,
    onPreviewInstance: (CanvasInstanceEntity) -> Unit,
    onRequestExchange: (CanvasSetEntity) -> Unit
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val cardBg = appColors.cardBg
    val neonBlue = appColors.neonBlue
    val neonAmber = appColors.neonAmber
    val textPrimary = appColors.textPrimary
    val textSecondary = appColors.textSecondary

    var currentIdx by remember(canvasSet.id) { mutableIntStateOf(0) }
    val currentInstance = setInstances.getOrNull(currentIdx)

    Card(
        modifier = modifier.border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(12.dp)),
        colors = CardDefaults.cardColors(containerColor = cardBg),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(95.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.15f))
            ) {
                if (currentInstance != null) {
                    var useOriginalFallback by remember(currentInstance.id, currentInstance.imageUrl, serverBaseUrl) {
                        mutableStateOf(false)
                    }
                    AsyncImage(
                        model = AssetImageRequests.buildCanvasImageRequest(
                            context = context,
                            imageUrl = currentInstance.imageUrl,
                            serverBaseUrl = serverBaseUrl,
                            thumbInstanceId = if (useOriginalFallback) null else currentInstance.id
                        ),
                        contentDescription = canvasSet.name,
                        contentScale = ContentScale.Fit,
                        onError = {
                            if (!useOriginalFallback && currentInstance.id > 0) {
                                useOriginalFallback = true
                            }
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable { onPreviewInstance(currentInstance) }
                    )
                    Surface(
                        color = Color.Black.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(topStart = 6.dp, bottomEnd = 6.dp),
                        modifier = Modifier.align(Alignment.TopStart)
                    ) {
                        Text(
                            text = currentInstance.aspectRatio,
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("暂无图片", color = textSecondary, fontSize = 10.sp)
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            if (setInstances.size > 1) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val isLeftEnabled = currentIdx > 0
                    RatioArrowButton(
                        symbol = "◀",
                        enabled = isLeftEnabled,
                        cardBg = cardBg,
                        textPrimary = textPrimary,
                        onClick = { currentIdx-- }
                    )
                    Text(
                        text = currentInstance?.aspectRatio ?: "2:1",
                        color = textPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                    val isRightEnabled = currentIdx < setInstances.size - 1
                    RatioArrowButton(
                        symbol = "▶",
                        enabled = isRightEnabled,
                        cardBg = cardBg,
                        textPrimary = textPrimary,
                        onClick = { currentIdx++ }
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
            }

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = canvasSet.name,
                color = textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                fontFamily = FontFamily.Monospace,
                overflow = TextOverflow.Ellipsis
            )

            if (!canvasSet.description.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = canvasSet.description,
                    color = textSecondary,
                    fontSize = 9.sp,
                    maxLines = 1,
                    fontFamily = FontFamily.Monospace,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (isUnlocked) {
                Surface(
                    color = neonBlue.copy(alpha = 0.1f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, neonBlue.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "已拥有",
                        color = neonBlue,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    )
                }
            } else {
                val origPrice = priceInfo?.first
                val isOnSale = (priceInfo?.second == true) && (origPrice != null && origPrice > canvasSet.exchangePrice)
                val saleOrigPrice = origPrice?.takeIf { isOnSale }

                Button(
                    onClick = {
                        if (eggEnergy < canvasSet.exchangePrice) {
                            Toast.makeText(context, "🥚 蛋能量不足，多写写日记可以积攒能量哦！", Toast.LENGTH_SHORT).show()
                        } else {
                            onRequestExchange(canvasSet)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isOnSale) Color(0xFF8B5CF6) else neonAmber
                    ),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    modifier = Modifier.fillMaxWidth().height(26.dp)
                ) {
                    if (saleOrigPrice != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                            Text(
                                text = "🥚${canvasSet.exchangePrice}",
                                color = Color.White,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "$saleOrigPrice",
                                textDecoration = TextDecoration.LineThrough,
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = 8.sp,
                                fontFamily = FontFamily.Monospace
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "特惠",
                                color = Color(0xFFFFD166),
                                fontWeight = FontWeight.Black,
                                fontSize = 7.sp
                            )
                        }
                    } else {
                        Text(
                            text = "🥚 ${canvasSet.exchangePrice} 兑换",
                            color = Color.Black,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RatioArrowButton(
    symbol: String,
    enabled: Boolean,
    cardBg: Color,
    textPrimary: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .width(32.dp)
            .height(30.dp)
            .border(
                width = 1.dp,
                color = textPrimary.copy(alpha = if (enabled) 0.25f else 0.08f),
                shape = RoundedCornerShape(6.dp)
            )
            .clip(RoundedCornerShape(6.dp))
            .background(if (enabled) cardBg.copy(alpha = 0.85f) else cardBg.copy(alpha = 0.1f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            color = textPrimary.copy(alpha = if (enabled) 0.8f else 0.15f),
            fontSize = 11.sp
        )
    }
}

/**
 * 画布商城兑换二次确认弹窗：托管网络扣费结算及本地库存同步。
 */
@Composable
fun CanvasExchangeConfirmDialog(
    targetSet: CanvasSetEntity,
    priceInfo: Pair<Int?, Boolean>?,
    serverBaseUrl: String,
    canvasRepository: CanvasRepository,
    onDismiss: () -> Unit,
    onExchanged: (inventory: String, eggEnergy: Int) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val appColors = LocalAppColors.current
    var isSubmitting by remember { mutableStateOf(false) }

    val origPrice = priceInfo?.first
    val isOnSale = (priceInfo?.second == true) && (origPrice != null && origPrice > targetSet.exchangePrice)
    val saleOrigPrice = origPrice?.takeIf { isOnSale }
    val dialogTitle = if (isOnSale) "🎉 节日特惠兑换" else "兑换背景确认"
    val dialogMessage = if (saleOrigPrice != null) {
        val saved = saleOrigPrice - targetSet.exchangePrice
        "✨ 正在参与节日特惠大促！\n\n背景套件：【${targetSet.name}】\n原价：${saleOrigPrice} 蛋能量\n特惠实付：${targetSet.exchangePrice} 蛋能量\n🎉 本次兑换为您立省 ${saved} 蛋能量！\n\n兑换后该系列所有比例画布永久解锁，确认立即兑换吗？"
    } else {
        "是否消耗 🥚 ${targetSet.exchangePrice} 蛋能量兑换画布背景套件【${targetSet.name}】？\n兑换后该背景系列中所有宽高比例的画布都将一并解锁可用哦！"
    }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = {
            Text(
                text = dialogTitle,
                color = appColors.textPrimary,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                fontSize = 15.sp
            )
        },
        text = {
            Text(
                text = dialogMessage,
                color = appColors.textSecondary,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 18.sp
            )
        },
        confirmButton = {
            TextButton(
                enabled = !isSubmitting,
                onClick = {
                    if (serverBaseUrl.isBlank()) {
                        Toast.makeText(context, "⚠️ 尚未连接服务端，无法进行在线兑换", Toast.LENGTH_SHORT).show()
                        return@TextButton
                    }
                    isSubmitting = true
                    coroutineScope.launch {
                        try {
                            val syncPayload = canvasRepository.exchangeCanvasSet(targetSet.id)
                            onExchanged(syncPayload.canvas_inventory, syncPayload.egg_energy)
                            Toast.makeText(context, "🎉 背景套件【${targetSet.name}】兑换成功！", Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) {
                            Log.e("CanvasExchangeScreen", "Exchange failed", e)
                            Toast.makeText(context, "兑换失败: ${e.message}", Toast.LENGTH_SHORT).show()
                        } finally {
                            isSubmitting = false
                            onDismiss()
                        }
                    }
                },
                colors = ButtonDefaults.textButtonColors(
                    contentColor = if (isOnSale) Color(0xFF8B5CF6) else appColors.neonAmber
                )
            ) {
                Text("✨ 立即兑换 🥚", fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
            }
        },
        dismissButton = {
            TextButton(
                enabled = !isSubmitting,
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = appColors.textSecondary)
            ) {
                Text("取消", fontFamily = FontFamily.Monospace)
            }
        },
        containerColor = appColors.cardBg,
        shape = RoundedCornerShape(16.dp),
        properties = DialogProperties(
            usePlatformDefaultWidth = true,
            dismissOnBackPress = !isSubmitting,
            dismissOnClickOutside = !isSubmitting
        )
    )
}


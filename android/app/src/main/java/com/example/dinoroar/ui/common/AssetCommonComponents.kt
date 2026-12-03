package com.example.dinoroar.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.theme.LocalAppColors

/**
 * 贴纸/画布选择器与商城统一顶栏组件。
 * 支持标题、内联/右侧蛋能量展示、加载指示器、状态过滤胶囊以及商城快捷跳转按钮。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssetTopAppBar(
    title: String,
    onBack: () -> Unit,
    eggEnergy: Int,
    isLoading: Boolean = false,
    filterText: String,
    filterSelected: Boolean,
    onFilterToggle: () -> Unit,
    showInlineEnergyPill: Boolean = false,
    showTrailingEnergy: Boolean = false,
    actionButtonText: String? = null,
    onActionClick: (() -> Unit)? = null
) {
    val appColors = LocalAppColors.current
    val darkBg = appColors.darkBg
    val neonAmber = appColors.neonAmber

    TopAppBar(
        title = {
            if (showInlineEnergyPill) {
                val pillTextColor = if (appColors.isDark) neonAmber else appColors.textPrimary
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        color = neonAmber,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        lineHeight = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (appColors.isDark) Color.White.copy(alpha = 0.08f) else neonAmber.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, neonAmber.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "🥚 $eggEnergy",
                                color = pillTextColor,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (isLoading) {
                                Spacer(modifier = Modifier.width(3.dp))
                                CircularProgressIndicator(
                                    modifier = Modifier.size(8.dp),
                                    strokeWidth = 1.dp,
                                    color = pillTextColor
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = title,
                    color = neonAmber,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = neonAmber)
            }
        },
        actions = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(if (actionButtonText != null) 6.dp else 10.dp)
            ) {
                ElegantFilterChip(
                    text = filterText,
                    selected = filterSelected,
                    onToggle = onFilterToggle
                )
                if (showTrailingEnergy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("🥚", fontSize = 16.sp)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "$eggEnergy",
                            color = neonAmber,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
                if (actionButtonText != null && onActionClick != null) {
                    Button(
                        onClick = onActionClick,
                        colors = ButtonDefaults.buttonColors(containerColor = neonAmber),
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text(
                            text = actionButtonText,
                            color = Color.Black,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = darkBg)
    )
}

/**
 * 贴纸卡片右上角红底白字拥有库存角标（超 99 显示 "99+"）
 */
@Composable
fun StickerCountBadge(
    count: Int,
    modifier: Modifier = Modifier
) {
    if (count <= 0) return
    Box(
        modifier = modifier
            .width(24.dp)
            .height(14.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(Color(0xFFFF5252))
            .border(0.5.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(7.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            color = Color.White,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.Center,
            lineHeight = 10.sp,
            style = TextStyle(
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(
                    alignment = LineHeightStyle.Alignment.Center,
                    trim = LineHeightStyle.Trim.Both
                )
            )
        )
    }
}


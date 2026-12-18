package com.example.dinoroar.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.dinoroar.R
import com.example.dinoroar.data.repository.CollectionRepository
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.diary.CollectionMallCardModel

/**
 * 商城 B1 方案共享封面墙：
 * - 固定 2 列响应式 `4:3` 封面卡片网格，适配 360dp 窄屏无横向溢出；
 * - 顶部紧凑搜索栏支持按主题名称/简介实时过滤；
 * - 卡片内展示 4:3 封面（优先读取 L2 本地磁盘缓存）、`🔥 特惠` 徽标、系列数与收集进度条。
 */
@Composable
fun CollectionCoverGrid(
    collections: List<CollectionMallCardModel>,
    serverBaseUrl: String,
    isLoading: Boolean,
    emptyMessage: String,
    accentColor: Color,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onSelectCollection: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current

    val filteredCollections = remember(collections, searchQuery) {
        val kw = searchQuery.trim().lowercase()
        if (kw.isEmpty()) collections
        else collections.filter {
            it.name.lowercase().contains(kw) || (it.description?.lowercase()?.contains(kw) == true)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = {
                Text(
                    text = "搜索主题合集...",
                    fontSize = 13.sp,
                    color = appColors.textSecondary.copy(alpha = 0.7f)
                )
            },
            leadingIcon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Search",
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear",
                            tint = appColors.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = accentColor.copy(alpha = 0.7f),
                unfocusedBorderColor = Color.White.copy(alpha = 0.14f),
                focusedContainerColor = appColors.cardBg,
                unfocusedContainerColor = appColors.cardBg.copy(alpha = 0.7f),
                focusedTextColor = appColors.textPrimary,
                unfocusedTextColor = appColors.textPrimary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        )

        if (isLoading && collections.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = accentColor)
            }
        } else if (filteredCollections.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (searchQuery.isNotBlank()) "未找到包含“$searchQuery”的主题合集" else emptyMessage,
                    color = appColors.textSecondary,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    fontFamily = FontFamily.Monospace
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 84.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filteredCollections, key = { it.collectionId }) { item ->
                    CollectionCoverCard(
                        item = item,
                        coverModel = CollectionRepository.resolveCoverImageModel(
                            context = context,
                            serverBaseUrl = serverBaseUrl,
                            coverImageUrl = item.coverImageUrl
                        ),
                        accentColor = accentColor,
                        onClick = { onSelectCollection(item.collectionId) }
                    )
                }
            }
        }
    }
}

@Composable
private fun CollectionCoverCard(
    item: CollectionMallCardModel,
    coverModel: Any?,
    accentColor: Color,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    val progress = if (item.totalCount > 0) item.ownedCount.toFloat() / item.totalCount else 0f

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = appColors.cardBg),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.22f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .background(Color(0xFF101826))
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(coverModel)
                        .crossfade(true)
                        .error(R.drawable.sticker_fallback_logo)
                        .build(),
                    contentDescription = item.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))
                            )
                        )
                )

                if (item.hasActivePromo) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .background(
                                Brush.horizontalGradient(listOf(Color(0xFFF97316), Color(0xFFEF4444))),
                                RoundedCornerShape(999.dp)
                            )
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "🔥 特惠",
                            color = Color.White,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "${item.seriesCount} 个系列",
                        color = Color.White,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = item.name,
                    color = appColors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "已收集 ${item.ownedCount}/${item.totalCount}",
                        color = appColors.textSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (item.remainingCount == 0) {
                        Text(
                            text = "✓ 已集齐",
                            color = appColors.neonGreen,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    color = accentColor,
                    trackColor = Color.White.copy(alpha = 0.1f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
            }
        }
    }
}


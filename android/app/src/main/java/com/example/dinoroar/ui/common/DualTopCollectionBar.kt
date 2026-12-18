package com.example.dinoroar.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.dinoroar.R
import com.example.dinoroar.data.repository.CollectionRepository
import com.example.dinoroar.theme.LocalAppColors
import com.example.dinoroar.ui.common.voice.VoiceEnabledBottomSheetOverlay
import com.example.dinoroar.ui.common.voice.rememberSingleFieldVoiceController
import com.example.dinoroar.ui.diary.PickerCollectionGroup

/**
 * 选择器 D 方案公共双顶栏：
 * - 第 1 行：主题合集横滑胶囊条 + 右端固定 `☰` 全部合集索引抽屉按钮；
 * - 抽屉已解耦为同窗覆盖层 [CollectionIndexSheetOverlay]，点 `☰` 展开时由宿主在全屏 `Box` 内渲染；
 * - 第 2 行：当前合集下的系列胶囊条；若合集仅含 0/1 个系列则自动折叠隐藏，释放垂直视野。
 */
@Composable
fun <TSeries> DualTopCollectionBar(
    collections: List<PickerCollectionGroup<TSeries>>,
    selectedCollectionId: Int?,
    selectedSeriesId: Int?,
    seriesIdSelector: (TSeries) -> Int,
    seriesNameSelector: (TSeries) -> String,
    accentColor: Color,
    onSelectCollection: (Int) -> Unit,
    onSelectSeries: (Int) -> Unit,
    onOpenDrawer: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (collections.isEmpty()) return

    val appColors = LocalAppColors.current
    val collectionRowState = rememberLazyListState()
    val seriesRowState = rememberLazyListState()

    val activeCollection = remember(collections, selectedCollectionId) {
        collections.find { it.collectionId == selectedCollectionId } ?: collections.first()
    }
    val seriesInCollection = activeCollection.seriesList

    LaunchedEffect(activeCollection.collectionId, collections.size) {
        val idx = collections.indexOfFirst { it.collectionId == activeCollection.collectionId }
        if (idx >= 0) {
            collectionRowState.animateScrollToItem(idx)
        }
    }

    LaunchedEffect(selectedSeriesId, seriesInCollection.size) {
        if (selectedSeriesId != null && seriesInCollection.size > 1) {
            val sIdx = seriesInCollection.indexOfFirst { seriesIdSelector(it) == selectedSeriesId }
            if (sIdx >= 0) {
                seriesRowState.animateScrollToItem(sIdx)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(appColors.darkBg)
    ) {
        // 第 1 行：合集胶囊条 + 右侧 ☰ 索引按钮
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 6.dp, top = 6.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(
                state = collectionRowState,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(collections, key = { it.collectionId }) { col ->
                    val isSelected = col.collectionId == activeCollection.collectionId
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isSelected) accentColor else appColors.cardBg,
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) accentColor else Color.White.copy(alpha = 0.14f)
                        ),
                        modifier = Modifier.clickable { onSelectCollection(col.collectionId) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (col.isDiscontinued) "${col.name}(停售)" else col.name,
                                color = if (isSelected) Color.Black else appColors.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            IconButton(
                onClick = onOpenDrawer,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Menu,
                    contentDescription = "全部主题合集",
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // 第 2 行：系列胶囊条（单系列自动折叠隐藏）
        if (seriesInCollection.size > 1) {
            LazyRow(
                state = seriesRowState,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(seriesInCollection, key = { seriesIdSelector(it) }) { series ->
                    val sid = seriesIdSelector(series)
                    val isSelected = sid == selectedSeriesId
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) accentColor.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.04f),
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) accentColor else Color.White.copy(alpha = 0.1f)
                        ),
                        modifier = Modifier.clickable { onSelectSeries(sid) }
                    ) {
                        Text(
                            text = seriesNameSelector(series),
                            color = if (isSelected) accentColor else appColors.textSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
    }
}

/**
 * 选择器 D 方案同窗合集封面索引抽屉（供宿主全屏根 `Box` 挂载）：
 * - 常规浏览时完全隐藏，仅点击 `☰` 展开抽屉时动态浮现语音灵动岛；
 * - 抽屉内置于同窗 `VoiceEnabledBottomSheetOverlay`，软键盘弹出时抽屉本体、搜索框与灵动岛互不遮挡。
 */
@Composable
fun <TSeries> CollectionIndexSheetOverlay(
    visible: Boolean,
    collections: List<PickerCollectionGroup<TSeries>>,
    selectedCollectionId: Int,
    serverBaseUrl: String,
    accentColor: Color,
    onDismiss: () -> Unit,
    onSelectCollection: (Int) -> Unit
) {
    val context = LocalContext.current
    val appColors = LocalAppColors.current
    var searchKeyword by remember { mutableStateOf("") }

    LaunchedEffect(visible) {
        if (!visible) searchKeyword = ""
    }

    val voiceController = rememberSingleFieldVoiceController(
        label = "搜索合集",
        isSearchField = true
    ) { recognized ->
        searchKeyword = recognized
    }

    val filtered = remember(collections, searchKeyword) {
        val kw = searchKeyword.trim().lowercase()
        if (kw.isEmpty()) collections
        else collections.filter { it.name.lowercase().contains(kw) }
    }

    VoiceEnabledBottomSheetOverlay(
        visible = visible,
        onDismiss = onDismiss,
        voiceController = voiceController,
        containerColor = appColors.darkBg
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
        ) {
            Text(
                text = "📚 选择主题合集 (${collections.size})",
                color = appColors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(modifier = Modifier.height(10.dp))

            OutlinedTextField(
                value = searchKeyword,
                onValueChange = { searchKeyword = it },
                placeholder = { Text("搜索主题合集...", fontSize = 13.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = accentColor) },
                trailingIcon = {
                    if (searchKeyword.isNotEmpty()) {
                        IconButton(onClick = { searchKeyword = "" }) {
                            Icon(Icons.Default.Close, contentDescription = null)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(10.dp))

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 28.dp, bottom = 92.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "未找到“$searchKeyword”相关合集",
                        color = appColors.textSecondary,
                        fontSize = 13.sp
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    contentPadding = PaddingValues(bottom = 84.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 420.dp)
                ) {
                    items(filtered, key = { it.collectionId }) { col ->
                        val isSelected = col.collectionId == selectedCollectionId
                        val coverModel = CollectionRepository.resolveCoverImageModel(
                            context = context,
                            serverBaseUrl = serverBaseUrl,
                            coverImageUrl = col.coverImageUrl
                        )
                        Card(
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = appColors.cardBg),
                            border = BorderStroke(
                                if (isSelected) 2.dp else 1.dp,
                                if (isSelected) accentColor else Color.White.copy(alpha = 0.1f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectCollection(col.collectionId) }
                        ) {
                            Column {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(coverModel)
                                        .crossfade(true)
                                        .error(R.drawable.sticker_fallback_logo)
                                        .build(),
                                    contentDescription = col.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(4f / 3f)
                                )
                                Column(modifier = Modifier.padding(8.dp)) {
                                    Text(
                                        text = col.name,
                                        color = if (isSelected) accentColor else appColors.textPrimary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${col.seriesList.size} 个系列${if (col.isDiscontinued) " · 已停售" else ""}",
                                        color = appColors.textSecondary,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


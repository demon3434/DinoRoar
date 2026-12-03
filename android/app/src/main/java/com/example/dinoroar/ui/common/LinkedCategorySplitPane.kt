package com.example.dinoroar.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.dinoroar.theme.LocalAppColors
import kotlinx.coroutines.launch

/**
 * 贴纸/画布选择器与商城通用的左右联动双栏布局组件。
 * 自动处理加载态、空态、左侧分类定位高亮以及右侧内容滚动双向联动。
 */
@Composable
fun <T> LinkedCategorySplitPane(
    items: List<T>,
    labelSelector: (T) -> String,
    emptyMessage: String,
    isLoading: Boolean = false,
    sectionHeaderPrefix: String = "📁",
    leftPaneWidth: Dp = 96.dp,
    leftItemVerticalPadding: Dp = 18.dp,
    leftItemHorizontalPadding: Dp = 10.dp,
    leftFontSize: TextUnit = 12.sp,
    rightHorizontalPadding: Dp = 12.dp,
    rightBottomPadding: Dp = 80.dp,
    modifier: Modifier = Modifier,
    sectionContent: @Composable ColumnScope.(T) -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val leftListState = rememberLazyListState()
    val rightListState = rememberLazyListState()

    val appColors = LocalAppColors.current
    val darkBg = appColors.darkBg
    val cardBg = appColors.cardBg
    val neonBlue = appColors.neonBlue
    val neonAmber = appColors.neonAmber
    val textSecondary = appColors.textSecondary

    val firstVisibleItemIndex by remember {
        derivedStateOf { rightListState.firstVisibleItemIndex }
    }

    LaunchedEffect(firstVisibleItemIndex, items.size) {
        if (items.isNotEmpty() && firstVisibleItemIndex in items.indices) {
            leftListState.animateScrollToItem(firstVisibleItemIndex)
        }
    }

    if (isLoading) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = neonBlue)
        }
        return
    }

    if (items.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = emptyMessage,
                color = textSecondary,
                fontSize = 13.sp,
                fontFamily = FontFamily.Monospace,
                textAlign = TextAlign.Center
            )
        }
        return
    }

    Row(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = leftListState,
            modifier = Modifier
                .width(leftPaneWidth)
                .fillMaxHeight()
                .background(cardBg.copy(alpha = 0.4f))
                .border(1.dp, Color.White.copy(alpha = 0.08f))
        ) {
            itemsIndexed(items) { index, item ->
                val isSelected = firstVisibleItemIndex == index
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            coroutineScope.launch {
                                rightListState.animateScrollToItem(index)
                            }
                        }
                        .background(if (isSelected) darkBg else Color.Transparent)
                        .padding(vertical = leftItemVerticalPadding, horizontal = leftItemHorizontalPadding),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = labelSelector(item),
                        color = if (isSelected) neonBlue else textSecondary,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        fontSize = leftFontSize,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        LazyColumn(
            state = rightListState,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(horizontal = rightHorizontalPadding),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(bottom = rightBottomPadding)
        ) {
            itemsIndexed(items) { _, item ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "$sectionHeaderPrefix ${labelSelector(item)}",
                        color = neonAmber,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(top = 14.dp, bottom = 8.dp)
                    )
                    sectionContent(item)
                }
            }
        }
    }
}


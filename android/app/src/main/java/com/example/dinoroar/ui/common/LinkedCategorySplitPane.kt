package com.example.dinoroar.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 扁平化双栏列表的单项条目：标题项或系列内的一行子内容。
 */
sealed interface SplitPaneFlatEntry {
    val sectionIndex: Int

    data class Header(override val sectionIndex: Int) : SplitPaneFlatEntry
    data class RowItem(override val sectionIndex: Int, val rowIndexInSection: Int) : SplitPaneFlatEntry
}

/**
 * 多系列按行扁平化索引结构，支持 O(1) 系列起始下标定位与滚动位置反推高亮。
 */
data class LinkedSplitPaneIndex(
    val sectionStartIndices: List<Int>,
    val flatEntries: List<SplitPaneFlatEntry>,
    val flatIndexToSectionIndex: List<Int>
)

/**
 * 根据每个系列的子行数量构建扁平化索引表（每系列为 1 个标题项 + N 个子行项）。
 */
fun buildLinkedSplitPaneIndex(rowCounts: List<Int>): LinkedSplitPaneIndex {
    val startIndices = ArrayList<Int>(rowCounts.size)
    val entries = ArrayList<SplitPaneFlatEntry>()
    val indexToSection = ArrayList<Int>()

    rowCounts.forEachIndexed { sectionIdx, rawCount ->
        val safeRowCount = rawCount.coerceAtLeast(0)
        startIndices.add(entries.size)
        entries.add(SplitPaneFlatEntry.Header(sectionIdx))
        indexToSection.add(sectionIdx)
        for (rowIdx in 0 until safeRowCount) {
            entries.add(SplitPaneFlatEntry.RowItem(sectionIdx, rowIdx))
            indexToSection.add(sectionIdx)
        }
    }

    return LinkedSplitPaneIndex(
        sectionStartIndices = startIndices,
        flatEntries = entries,
        flatIndexToSectionIndex = indexToSection
    )
}

/**
 * 根据当前 LazyColumn 可视状态反推应当高亮的系列索引。
 * 当列表已触底且末项可见时，自动落到最后一个系列，避免短末项系列无法高亮。
 */
fun resolveVisibleSectionIndex(
    index: LinkedSplitPaneIndex,
    firstVisibleItemIndex: Int,
    lastVisibleItemIndex: Int,
    canScrollForward: Boolean,
    currentSelectedIndex: Int
): Int {
    if (index.sectionStartIndices.isEmpty() || index.flatEntries.isEmpty()) {
        return 0
    }
    if (!canScrollForward && lastVisibleItemIndex >= index.flatEntries.lastIndex) {
        return index.sectionStartIndices.lastIndex
    }
    val safeFirst = firstVisibleItemIndex.coerceIn(0, index.flatIndexToSectionIndex.lastIndex)
    return index.flatIndexToSectionIndex.getOrElse(safeFirst) {
        currentSelectedIndex.coerceIn(0, index.sectionStartIndices.lastIndex)
    }
}

/**
 * 贴纸/画布商城通用的「方向 B」按行扁平化左右联动双栏布局组件：
 * - 将每个系列拆分为独立标题项与按行子项进行真正逐行虚拟化；
 * - 点击左侧目录立即 0ms 瞬切（`scrollToItem`）并取消前序定位协程，绝不经过或加载中间系列；
 * - 引入点击锁定/手动拖动解锁守卫，解决末项短系列高亮回弹与左右栏互扯问题。
 */
@Composable
fun <TSection, TRow> LinkedCategorySplitPane(
    sections: List<TSection>,
    sectionKey: (TSection) -> Any,
    labelSelector: (TSection) -> String,
    rowsSelector: (TSection) -> List<TRow>,
    rowKey: (TSection, Int, TRow) -> Any,
    emptyMessage: String,
    isLoading: Boolean = false,
    resetKey: Any? = null,
    sectionHeaderPrefix: String = "📁",
    leftPaneWidth: Dp = 96.dp,
    leftItemVerticalPadding: Dp = 18.dp,
    leftItemHorizontalPadding: Dp = 10.dp,
    leftFontSize: TextUnit = 12.sp,
    rightHorizontalPadding: Dp = 12.dp,
    rightBottomPadding: Dp = 80.dp,
    modifier: Modifier = Modifier,
    rowContent: @Composable (TSection, TRow) -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val leftListState = rememberLazyListState()
    val rightListState = rememberLazyListState()
    var scrollJob by remember { mutableStateOf<Job?>(null) }

    val appColors = LocalAppColors.current
    val darkBg = appColors.darkBg
    val cardBg = appColors.cardBg
    val neonBlue = appColors.neonBlue
    val neonAmber = appColors.neonAmber
    val textSecondary = appColors.textSecondary

    val sectionRowsList = remember(sections) { sections.map(rowsSelector) }
    val splitIndex = remember(sectionRowsList) {
        buildLinkedSplitPaneIndex(sectionRowsList.map { it.size })
    }

    var selectedSectionIndex by remember(resetKey) { mutableIntStateOf(0) }
    var isLockedByClick by remember(resetKey) { mutableStateOf(false) }

    // 切换主题合集时复位滚动位置与锁定状态
    LaunchedEffect(resetKey) {
        scrollJob?.cancel()
        selectedSectionIndex = 0
        isLockedByClick = false
        rightListState.scrollToItem(0)
        leftListState.scrollToItem(0)
    }

    // 仅在用户主动手指拖动右侧列表时解除点击锁定，恢复滚动反向高亮
    LaunchedEffect(rightListState.interactionSource) {
        rightListState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                isLockedByClick = false
            }
        }
    }

    val visibleSectionIndex by remember(splitIndex) {
        derivedStateOf {
            val layoutInfo = rightListState.layoutInfo
            val lastIdx = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            resolveVisibleSectionIndex(
                index = splitIndex,
                firstVisibleItemIndex = rightListState.firstVisibleItemIndex,
                lastVisibleItemIndex = lastIdx,
                canScrollForward = rightListState.canScrollForward,
                currentSelectedIndex = selectedSectionIndex
            )
        }
    }

    LaunchedEffect(visibleSectionIndex, isLockedByClick, sections.size) {
        if (sections.isEmpty()) return@LaunchedEffect
        if (!isLockedByClick && visibleSectionIndex in sections.indices) {
            selectedSectionIndex = visibleSectionIndex
        } else if (selectedSectionIndex !in sections.indices) {
            selectedSectionIndex = 0
        }
    }

    LaunchedEffect(selectedSectionIndex, sections.size) {
        if (sections.isEmpty() || selectedSectionIndex !in sections.indices) return@LaunchedEffect
        val visibleLeft = leftListState.layoutInfo.visibleItemsInfo
        val isVisible = visibleLeft.any { it.index == selectedSectionIndex }
        if (!isVisible) {
            leftListState.animateScrollToItem(selectedSectionIndex)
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

    if (sections.isEmpty()) {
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
            itemsIndexed(
                items = sections,
                key = { _, item -> sectionKey(item) }
            ) { index, item ->
                val isSelected = selectedSectionIndex == index
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val targetFlatIdx = splitIndex.sectionStartIndices.getOrNull(index) ?: return@clickable
                            scrollJob?.cancel()
                            selectedSectionIndex = index
                            isLockedByClick = true
                            scrollJob = coroutineScope.launch {
                                rightListState.scrollToItem(targetFlatIdx)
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
            contentPadding = PaddingValues(bottom = rightBottomPadding)
        ) {
            itemsIndexed(
                items = splitIndex.flatEntries,
                key = { _, entry ->
                    val section = sections[entry.sectionIndex]
                    when (entry) {
                        is SplitPaneFlatEntry.Header -> "header_${sectionKey(section)}"
                        is SplitPaneFlatEntry.RowItem -> {
                            val row = sectionRowsList[entry.sectionIndex][entry.rowIndexInSection]
                            "row_${sectionKey(section)}_${rowKey(section, entry.rowIndexInSection, row)}"
                        }
                    }
                },
                contentType = { _, entry ->
                    when (entry) {
                        is SplitPaneFlatEntry.Header -> "header"
                        is SplitPaneFlatEntry.RowItem -> "row"
                    }
                }
            ) { _, entry ->
                val section = sections[entry.sectionIndex]
                when (entry) {
                    is SplitPaneFlatEntry.Header -> {
                        Text(
                            text = "$sectionHeaderPrefix ${labelSelector(section)}",
                            color = neonAmber,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            fontFamily = FontFamily.Monospace,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    top = if (entry.sectionIndex == 0) 14.dp else 22.dp,
                                    bottom = 8.dp
                                )
                        )
                    }
                    is SplitPaneFlatEntry.RowItem -> {
                        val row = sectionRowsList[entry.sectionIndex][entry.rowIndexInSection]
                        rowContent(section, row)
                    }
                }
            }
        }
    }
}

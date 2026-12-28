package com.example.dinoroar.ui.common

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 双栏扁平化索引引擎与触底高亮判定纯函数单测。
 */
class LinkedSplitPaneIndexTest {

    @Test
    fun buildsFlatIndicesAndMapsBackToSections() {
        // 系列0: 2行, 系列1: 0行(空系列), 系列2: 3行
        val index = buildLinkedSplitPaneIndex(listOf(2, 0, 3))

        assertEquals(listOf(0, 3, 4), index.sectionStartIndices)
        assertEquals(8, index.flatEntries.size)
        assertEquals(listOf(0, 0, 0, 1, 2, 2, 2, 2), index.flatIndexToSectionIndex)

        assertEquals(SplitPaneFlatEntry.Header(0), index.flatEntries[0])
        assertEquals(SplitPaneFlatEntry.RowItem(0, 1), index.flatEntries[2])
        assertEquals(SplitPaneFlatEntry.Header(1), index.flatEntries[3])
        assertEquals(SplitPaneFlatEntry.Header(2), index.flatEntries[4])
        assertEquals(SplitPaneFlatEntry.RowItem(2, 2), index.flatEntries[7])
    }

    @Test
    fun resolvesShortLastSectionWhenScrolledToBottom() {
        // 末项系列仅 1 行，视口首行仍在倒数第二个系列(1)，但列表已触底且末项可见
        val index = buildLinkedSplitPaneIndex(listOf(5, 5, 1))
        val highlighted = resolveVisibleSectionIndex(
            index = index,
            firstVisibleItemIndex = 7, // 处于系列1
            lastVisibleItemIndex = index.flatEntries.lastIndex,
            canScrollForward = false,
            currentSelectedIndex = 2
        )
        assertEquals(2, highlighted)
    }

    @Test
    fun resolvesFirstVisibleSectionDuringNormalScroll() {
        val index = buildLinkedSplitPaneIndex(listOf(5, 5, 4))
        val highlighted = resolveVisibleSectionIndex(
            index = index,
            firstVisibleItemIndex = 6, // 系列1首项在 index 6
            lastVisibleItemIndex = 10,
            canScrollForward = true,
            currentSelectedIndex = 0
        )
        assertEquals(1, highlighted)
    }

    @Test
    fun handlesEmptySectionsSafely() {
        val index = buildLinkedSplitPaneIndex(emptyList())
        assertEquals(0, resolveVisibleSectionIndex(index, 0, 0, false, 0))
    }
}


package com.example.dinoroar.data.ai

import com.example.dinoroar.data.local.AiGoldenPhraseEntity
import com.example.dinoroar.ui.ai.GoldenPhraseFilterEngine
import com.example.dinoroar.ui.ai.LuckyShuffleDeck
import com.example.dinoroar.ui.ai.PhraseFilterCriteria
import com.example.dinoroar.ui.ai.PhraseKindFilter
import com.example.dinoroar.ui.ai.PhraseSortMode
import com.example.dinoroar.ui.ai.PhraseSourceFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 好词好句本纯 Kotlin 筛选、分面、近义词高亮、词句边界判定、按原日记归组与洗牌盲盒单元测试。
 */
class GoldenPhraseFilterEngineTest {

    private fun sampleEntities(): List<AiGoldenPhraseEntity> = listOf(
        AiGoldenPhraseEntity(
            id = 13001,
            logUuid = "log-a",
            phrase = "心跳得像揣了只乱撞的小兔子。",
            category = "比喻修辞",
            canonicalCategory = "修辞比喻",
            phraseKind = "sentence",
            sourceType = "child_original",
            explanation = "写出赛前忐忑感",
            diaryTitle = "雨天接力赛",
            incidentDate = "2026-10-12",
            diaryThemesJson = """["克服困难","校园趣事"]""",
            diaryEmotionsJson = """["紧张转释然"]""",
            isFavorite = true,
            favoritedAt = "2026-12-23 20:00:00"
        ),
        AiGoldenPhraseEntity(
            id = 13002,
            logUuid = "log-a",
            phrase = "筋疲力尽",
            category = "成语积累",
            canonicalCategory = "精炼好词",
            phraseKind = "word",
            sourceType = "companion_suggested",
            explanation = "形容跑完后浑身没力气",
            diaryTitle = "雨天接力赛",
            incidentDate = "2026-10-12",
            diaryThemesJson = """["克服困难","校园趣事"]""",
            diaryEmotionsJson = """["紧张转释然"]""",
            isFavorite = false
        ),
        AiGoldenPhraseEntity(
            id = 13003,
            logUuid = "log-b",
            phrase = "晚霞把湖面染成了橘子汽水色。",
            category = "画面描写",
            canonicalCategory = "画面景物",
            phraseKind = "sentence",
            sourceType = "child_original",
            explanation = "画面感非常温暖",
            diaryTitle = "秋日公园散步",
            incidentDate = "2026-11-05",
            diaryThemesJson = """["自然观察"]""",
            diaryEmotionsJson = """["温暖治愈"]""",
            isFavorite = false
        )
    )

    @Test
    fun detectPhraseKindMatchesBackendBoundaryRules() {
        assertEquals("word", GoldenPhraseFilterEngine.detectPhraseKind("筋疲力尽", "精炼好词"))
        assertEquals("word", GoldenPhraseFilterEngine.detectPhraseKind("“豁然开朗”", "表达润色"))
        assertEquals("sentence", GoldenPhraseFilterEngine.detectPhraseKind("晚霞很美。", "画面景物"))
        assertEquals("sentence", GoldenPhraseFilterEngine.detectPhraseKind("咬紧牙关一步一步冲过终点线", "动作神态"))
    }

    @Test
    fun facetsIntersectionAndSynonymHighlightWorkOffline() {
        val entities = sampleEntities()
        // 默认日记发生日期倒序
        val allRes = GoldenPhraseFilterEngine.computeFilteredResult(entities, PhraseFilterCriteria())
        assertEquals(3, allRes.visibleItems.size)
        assertEquals("log-b", allRes.visibleItems.first().entity.logUuid)
        assertEquals(2, allRes.groupedItems.size)
        assertEquals(1, allRes.facets.favoriteCount)
        assertEquals(2, allRes.facets.originalCount)

        // 选中题材“自然观察”后，“精炼好词”交集应为 0
        val themeRes = GoldenPhraseFilterEngine.computeFilteredResult(
            entities,
            PhraseFilterCriteria(theme = "自然观察")
        )
        assertEquals(1, themeRes.visibleItems.size)
        assertEquals(0, themeRes.facets.categories.first { it.key == "精炼好词" }.matchedCount)

        // 同义词搜索：“累”应命中“筋疲力尽”并给出高亮区间
        val synRes = GoldenPhraseFilterEngine.computeFilteredResult(
            entities,
            PhraseFilterCriteria(query = "累")
        )
        assertEquals(1, synRes.visibleItems.size)
        val hitItem = synRes.visibleItems.first()
        assertEquals("筋疲力尽", hitItem.entity.phrase)
        val ranges = GoldenPhraseFilterEngine.findHighlightRanges(hitItem.entity.phrase, hitItem.matchedTerms)
        assertTrue(ranges.isNotEmpty())

        // 收藏优先 + 短词过滤
        val favRes = GoldenPhraseFilterEngine.computeFilteredResult(
            entities,
            PhraseFilterCriteria(source = PhraseSourceFilter.ALL, sort = PhraseSortMode.FAVORITE_FIRST)
        )
        assertEquals(13001, favRes.visibleItems.first().entity.id)

        val wordRes = GoldenPhraseFilterEngine.computeFilteredResult(
            entities,
            PhraseFilterCriteria(kind = PhraseKindFilter.WORD)
        )
        assertEquals(1, wordRes.visibleItems.size)
        assertEquals(13002, wordRes.visibleItems.first().entity.id)

        // 验证点击选中筛选项后，各维度胶囊相对顺序保持固定不跳动
        val emotionRes = GoldenPhraseFilterEngine.computeFilteredResult(
            entities,
            PhraseFilterCriteria(emotionArc = "紧张转释然")
        )
        assertEquals(
            allRes.facets.emotions.map { it.key },
            emotionRes.facets.emotions.map { it.key }
        )
        assertEquals(
            allRes.facets.themes.map { it.key },
            themeRes.facets.themes.map { it.key }
        )
    }

    @Test
    fun luckyDeckDoesNotRepeatWithinRoundOrAcrossBoundary() {
        val enriched = sampleEntities().map(GoldenPhraseFilterEngine::enrichEntity)
        val deck = LuckyShuffleDeck(Random(42))
        val firstRound = (1..3).map { deck.drawNext("ALL", enriched)!!.entity.id }
        assertEquals(3, firstRound.toSet().size)
        val nextRoundFirst = deck.drawNext("ALL", enriched)!!.entity.id
        assertNotEquals(firstRound.last(), nextRoundFirst)
    }

    @Test
    fun searchTiredDoesNotFalseMatchAccumulateCategoryOrExplanation() {
        val entities = sampleEntities() + AiGoldenPhraseEntity(
            id = 13004,
            logUuid = "log-cat",
            phrase = "蜷缩成一团毛茸茸的小毛球。",
            category = "好词积累",
            canonicalCategory = "精炼好词",
            phraseKind = "sentence",
            sourceType = "child_original",
            explanation = "比喻形象，值得日常积累学习。",
            diaryTitle = "楼道里的三花小猫",
            incidentDate = "2026-11-18"
        )
        val res = GoldenPhraseFilterEngine.computeFilteredResult(entities, PhraseFilterCriteria(query = "累"))
        assertTrue(res.visibleItems.none { it.diaryTitle == "楼道里的三花小猫" })
        assertTrue(res.visibleItems.any { it.entity.phrase == "筋疲力尽" })
    }
}


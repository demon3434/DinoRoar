package com.example.dinoroar.ui.ai

import com.example.dinoroar.data.local.AiGoldenPhraseEntity
import kotlinx.serialization.json.Json
import kotlin.random.Random

enum class PhraseSourceFilter(val label: String) {
    ALL("全部"),
    FAVORITE("我的收藏"),
    CHILD_ORIGINAL("我的原句"),
    COMPANION_SUGGESTED("伙伴示范")
}

enum class PhraseKindFilter(val key: String, val label: String) {
    ALL("", "全部"),
    WORD("word", "短词好词"),
    SENTENCE("sentence", "精彩整句")
}

enum class PhraseSortMode(val label: String) {
    DIARY_DATE_DESC("日记时间最新"),
    FAVORITE_FIRST("收藏优先"),
    DIARY_DATE_ASC("最早记录")
}

enum class PhraseViewMode(val label: String) {
    CARD("卡片"),
    GROUPED_BY_DIARY("按日记")
}

enum class LuckyPoolMode(val label: String) {
    ALL("全本"),
    FAVORITE("我的收藏"),
    CHILD_ORIGINAL("我的原句")
}

data class PhraseFilterCriteria(
    val query: String = "",
    val source: PhraseSourceFilter = PhraseSourceFilter.ALL,
    val canonicalCategory: String = "",
    val kind: PhraseKindFilter = PhraseKindFilter.ALL,
    val theme: String = "",
    val emotionArc: String = "",
    val sort: PhraseSortMode = PhraseSortMode.DIARY_DATE_DESC
) {
    val activeAdvCount: Int
        get() = listOf(
            kind != PhraseKindFilter.ALL,
            theme.isNotBlank(),
            emotionArc.isNotBlank(),
            sort != PhraseSortMode.DIARY_DATE_DESC
        ).count { it }

    val hasAnyFilter: Boolean
        get() = query.isNotBlank() ||
            source != PhraseSourceFilter.ALL ||
            canonicalCategory.isNotBlank() ||
            kind != PhraseKindFilter.ALL ||
            theme.isNotBlank() ||
            emotionArc.isNotBlank()
}

data class EnrichedGoldenPhrase(
    val entity: AiGoldenPhraseEntity,
    val canonicalCategory: String,
    val phraseKind: String,
    val diaryTitle: String,
    val incidentDate: String,
    val themes: List<String>,
    val emotions: List<String>,
    val matchedTerms: List<String> = emptyList()
)

data class PhraseFacetOption(
    val key: String,
    val count: Int,
    val matchedCount: Int,
    val selected: Boolean
)

data class PhraseFacetsSummary(
    val totalAll: Int = 0,
    val favoriteCount: Int = 0,
    val originalCount: Int = 0,
    val suggestedCount: Int = 0,
    val categories: List<PhraseFacetOption> = emptyList(),
    val kinds: List<PhraseFacetOption> = emptyList(),
    val themes: List<PhraseFacetOption> = emptyList(),
    val emotions: List<PhraseFacetOption> = emptyList()
)

data class GoldenPhraseDiaryGroup(
    val logUuid: String,
    val diaryTitle: String,
    val incidentDate: String,
    val tags: List<String>,
    val items: List<EnrichedGoldenPhrase>
)

data class PhraseFilteredResult(
    val allEnriched: List<EnrichedGoldenPhrase> = emptyList(),
    val visibleItems: List<EnrichedGoldenPhrase> = emptyList(),
    val groupedItems: List<GoldenPhraseDiaryGroup> = emptyList(),
    val facets: PhraseFacetsSummary = PhraseFacetsSummary()
)

/**
 * 纯 Kotlin 好词好句过滤、受控归类兜底、儿童近义词高亮、动态分面、归组与洗牌盲盒引擎。
 * 无 Android UI 依赖，100% JVM 单元测试可验证。
 */
object GoldenPhraseFilterEngine {

    private val jsonCodec = Json { ignoreUnknownKeys = true }
    private val sentencePunctRegex = Regex("[。！？!?；;，,、：:]")
    private val whitespaceRegex = Regex("\\s+")
    private val wrapQuoteChars = charArrayOf(' ', '\t', '\r', '\n', '"', '\'', '“', '”', '‘', '’', '《', '》', '「', '」')

    val STANDARD_CATEGORIES: List<String> = listOf(
        "精炼好词", "画面景物", "动作神态", "心理感受", "修辞比喻", "对话金句", "表达润色"
    )

    // 与后端 material_taxonomy 保持 100% 一致的封闭受控顺序，点击筛选项绝不跳位
    val STANDARD_THEMES: List<String> = listOf(
        "写人", "记事", "校园趣事", "成长感悟", "亲情友情", "克服困难", "自然观察", "生活感悟"
    )

    val STANDARD_EMOTION_ARCS: List<String> = listOf(
        "跌宕起伏", "先抑后扬", "温暖治愈", "遗憾反思", "紧张转释然", "委屈到理解", "开心得意", "平静日常"
    )

    private val CATEGORY_ICONS: Map<String, String> = mapOf(
        "精炼好词" to "💎",
        "画面景物" to "🎨",
        "动作神态" to "🏃",
        "心理感受" to "💭",
        "修辞比喻" to "✨",
        "对话金句" to "💬",
        "表达润色" to "📝"
    )

    private val SYNONYM_GROUPS: List<List<String>> = listOf(
        listOf("疲劳", "疲惫", "累", "好累", "太累", "累坏了", "筋疲力尽", "没力气", "辛苦", "乏力", "腿软"),
        listOf("开心", "高兴", "快乐", "兴奋", "雀跃", "喜悦", "得意", "好玩", "有趣", "欢乐"),
        listOf("难过", "伤心", "委屈", "哭", "流泪", "眼泪", "失落", "沮丧", "低落", "难受", "心酸"),
        listOf("害怕", "紧张", "忐忑", "发抖", "心跳", "冒汗", "担心", "焦虑", "慌", "好怕", "生怕"),
        listOf("生气", "愤怒", "气呼呼", "发火", "吵架", "冷战", "矛盾", "赌气"),
        listOf("坚持", "咬牙", "努力", "不放弃", "拼命", "忍住", "克服", "熬过去", "突破"),
        listOf("温暖", "感动", "治愈", "善良", "关心", "照顾", "心疼", "安慰", "鼓励"),
        listOf("暴雨", "下雨", "雨天", "打伞", "雨水", "淋湿", "雷声"),
        listOf("勇敢", "胆大", "鼓起勇气", "迈出", "尝试", "挑战", "战胜")
    )

    private val synonymIndex: Map<String, List<String>> = buildMap {
        SYNONYM_GROUPS.forEach { group ->
            group.forEach { word ->
                val peers = group.filter { it != word }
                put(word, peers)
            }
        }
    }

    fun categoryIcon(canonicalCategory: String): String =
        CATEGORY_ICONS[canonicalCategory] ?: "📝"

    /**
     * 与后端 `phrase_taxonomy.detect_phrase_kind` 保持一致的词/句形态兜底函数。
     */
    fun detectPhraseKind(phrase: String, canonicalCategory: String = ""): String {
        val text = phrase.trim(*wrapQuoteChars)
        if (text.isEmpty()) return "sentence"
        if (sentencePunctRegex.containsMatchIn(text) || text.length > 12) return "sentence"
        if (canonicalCategory == "精炼好词") return "word"
        if (text.length <= 8 && !whitespaceRegex.containsMatchIn(text)) return "word"
        return "sentence"
    }

    private fun parseStringList(raw: String): List<String> {
        if (raw.isBlank() || raw == "[]") return emptyList()
        return runCatching { jsonCodec.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    fun enrichEntity(entity: AiGoldenPhraseEntity): EnrichedGoldenPhrase {
        val canonical = entity.canonicalCategory.takeIf { it.isNotBlank() } ?: "表达润色"
        val kind = entity.phraseKind.takeIf { it == "word" || it == "sentence" }
            ?: detectPhraseKind(entity.phrase, canonical)
        val title = entity.diaryTitle.takeIf { it.isNotBlank() } ?: "我的日记"
        val date = entity.incidentDate.takeIf { it.isNotBlank() } ?: entity.createdAt.take(10)
        return EnrichedGoldenPhrase(
            entity = entity,
            canonicalCategory = canonical,
            phraseKind = kind,
            diaryTitle = title,
            incidentDate = date,
            themes = parseStringList(entity.diaryThemesJson),
            emotions = parseStringList(entity.diaryEmotionsJson)
        )
    }

    fun expandSearchTerms(rawQuery: String): Pair<List<String>, List<String>> {
        val clean = rawQuery.trim()
        if (clean.isEmpty()) return emptyList<String>() to emptyList()
        val primary = LinkedHashSet<String>()
        primary.add(clean)
        clean.split(Regex("[\\s,，。、；;！!？?]+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { primary.add(it) }

        val synonyms = LinkedHashSet<String>()
        primary.forEach { term ->
            val direct = synonymIndex[term]
            if (direct != null) {
                synonyms.addAll(direct)
            } else {
                synonymIndex.forEach { (key, peers) ->
                    if (key.length >= 2 && term.contains(key)) {
                        synonyms.addAll(peers)
                    }
                }
            }
        }
        synonyms.removeAll(primary)
        return primary.toList() to synonyms.take(20)
    }

    private val polysemyExclusions: Map<String, List<String>> = mapOf(
        "累" to listOf("积累", "累计", "累次", "连累", "拖累", "日积月累", "硕果累累")
    )

    private fun termInText(termLow: String, haystack: String): Boolean {
        if (termLow.isBlank() || !haystack.contains(termLow)) return false
        val blocked = polysemyExclusions[termLow] ?: return true
        var cleaned = haystack
        blocked.forEach { cleaned = cleaned.replace(it, "") }
        return cleaned.contains(termLow)
    }

    fun matchTerms(
        item: EnrichedGoldenPhrase,
        primaryTerms: List<String>,
        synonymTerms: List<String>
    ): Pair<Boolean, List<String>> {
        if (primaryTerms.isEmpty() && synonymTerms.isEmpty()) return true to emptyList()
        // 仅匹配卡片可见字段（正文/赏析/标准分类/原日记标题），不查隐藏原始分类以免“好词积累”误中“累”
        val haystack = buildString {
            append(item.entity.phrase).append('\n')
            append(item.entity.explanation).append('\n')
            append(item.canonicalCategory).append('\n')
            append(item.diaryTitle)
        }.lowercase()
        val hits = LinkedHashSet<String>()
        (primaryTerms + synonymTerms).forEach { t ->
            if (termInText(t.lowercase(), haystack)) hits.add(t)
        }
        return hits.isNotEmpty() to hits.toList()
    }

    /**
     * 计算文本中所有需要柔和底色高亮的区间（合并重叠区间）。
     */
    fun findHighlightRanges(text: String, terms: List<String>): List<IntRange> {
        if (text.isEmpty() || terms.isEmpty()) return emptyList()
        val lowerText = text.lowercase()
        val rawRanges = mutableListOf<IntRange>()
        terms.map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sortedByDescending { it.length }
            .forEach { term ->
                var startIdx = 0
                while (startIdx < lowerText.length) {
                    val found = lowerText.indexOf(term, startIdx)
                    if (found < 0) break
                    rawRanges.add(found until (found + term.length))
                    startIdx = found + term.length
                }
            }
        if (rawRanges.isEmpty()) return emptyList()
        rawRanges.sortWith(compareBy({ it.first }, { it.last }))
        val merged = mutableListOf<IntRange>()
        for (range in rawRanges) {
            val prev = merged.lastOrNull()
            if (prev == null || range.first > prev.last + 1) {
                merged.add(range)
            } else {
                merged[merged.lastIndex] = prev.first..maxOf(prev.last, range.last)
            }
        }
        return merged
    }

    private fun matchesCriteria(
        item: EnrichedGoldenPhrase,
        queryHit: Boolean,
        criteria: PhraseFilterCriteria,
        skipDim: String = ""
    ): Boolean {
        if (skipDim != "query" && !queryHit) return false
        if (skipDim != "source") {
            when (criteria.source) {
                PhraseSourceFilter.FAVORITE -> if (!item.entity.isFavorite) return false
                PhraseSourceFilter.CHILD_ORIGINAL -> if (item.entity.sourceType != "child_original") return false
                PhraseSourceFilter.COMPANION_SUGGESTED -> if (item.entity.sourceType != "companion_suggested") return false
                PhraseSourceFilter.ALL -> Unit
            }
        }
        if (skipDim != "category" && criteria.canonicalCategory.isNotBlank()) {
            if (item.canonicalCategory != criteria.canonicalCategory) return false
        }
        if (skipDim != "kind" && criteria.kind != PhraseKindFilter.ALL) {
            if (item.phraseKind != criteria.kind.key) return false
        }
        if (skipDim != "theme" && criteria.theme.isNotBlank()) {
            if (criteria.theme !in item.themes) return false
        }
        if (skipDim != "emotion" && criteria.emotionArc.isNotBlank()) {
            if (criteria.emotionArc !in item.emotions) return false
        }
        return true
    }

    private fun sortItems(items: List<EnrichedGoldenPhrase>, sort: PhraseSortMode): List<EnrichedGoldenPhrase> =
        when (sort) {
            PhraseSortMode.DIARY_DATE_ASC -> items.sortedWith(
                compareBy<EnrichedGoldenPhrase> { it.incidentDate }.thenBy { it.entity.id }
            )
            PhraseSortMode.FAVORITE_FIRST -> items.sortedWith(
                compareByDescending<EnrichedGoldenPhrase> { it.entity.isFavorite }
                    .thenByDescending { it.entity.favoritedAt.orEmpty() }
                    .thenByDescending { it.incidentDate }
                    .thenByDescending { it.entity.id }
            )
            PhraseSortMode.DIARY_DATE_DESC -> items.sortedWith(
                compareByDescending<EnrichedGoldenPhrase> { it.incidentDate }.thenByDescending { it.entity.id }
            )
        }

    fun groupByDiary(items: List<EnrichedGoldenPhrase>): List<GoldenPhraseDiaryGroup> {
        val grouped = LinkedHashMap<String, MutableList<EnrichedGoldenPhrase>>()
        items.forEach { item ->
            grouped.getOrPut(item.entity.logUuid) { mutableListOf() }.add(item)
        }
        return grouped.entries.map { (uuid, list) ->
            val first = list.first()
            GoldenPhraseDiaryGroup(
                logUuid = uuid,
                diaryTitle = first.diaryTitle,
                incidentDate = first.incidentDate,
                tags = (first.themes + first.emotions).distinct().take(4),
                items = list
            )
        }
    }

    fun computeFilteredResult(
        entities: List<AiGoldenPhraseEntity>,
        criteria: PhraseFilterCriteria
    ): PhraseFilteredResult {
        val allEnriched = entities.map(::enrichEntity)
        val (primary, synonyms) = expandSearchTerms(criteria.query)
        val hitById = HashMap<Int, Pair<Boolean, List<String>>>(allEnriched.size)
        val filtered = mutableListOf<EnrichedGoldenPhrase>()

        allEnriched.forEach { item ->
            val hitPair = matchTerms(item, primary, synonyms)
            hitById[item.entity.id] = hitPair
            if (matchesCriteria(item, hitPair.first, criteria)) {
                filtered.add(item.copy(matchedTerms = hitPair.second))
            }
        }
        val sorted = sortItems(filtered, criteria.sort)

        fun buildDim(
            dimName: String,
            extractor: (EnrichedGoldenPhrase) -> List<String>,
            selectedKey: String,
            orderHint: List<String>? = null
        ): List<PhraseFacetOption> {
            val totals = mutableMapOf<String, Int>()
            val matched = mutableMapOf<String, Int>()
            allEnriched.forEach { item ->
                val keys = extractor(item).filter { it.isNotBlank() }.distinct()
                keys.forEach { totals[it] = (totals[it] ?: 0) + 1 }
                val qHit = hitById[item.entity.id]?.first ?: false
                if (matchesCriteria(item, qHit, criteria, skipDim = dimName)) {
                    keys.forEach { matched[it] = (matched[it] ?: 0) + 1 }
                }
            }
            val keys = totals.keys.toMutableList()
            if (selectedKey.isNotBlank() && selectedKey !in keys) keys.add(selectedKey)
            val ordered = if (orderHint != null) {
                keys.sortedWith(
                    compareBy<String> { idx -> orderHint.indexOf(idx).let { if (it >= 0) it else 999 } }
                        .thenByDescending { totals[it] ?: 0 }
                        .thenBy { it }
                )
            } else {
                keys.sortedWith(
                    compareByDescending<String> { totals[it] ?: 0 }
                        .thenBy { it }
                )
            }
            return ordered.map { k ->
                PhraseFacetOption(
                    key = k,
                    count = totals[k] ?: 0,
                    matchedCount = matched[k] ?: 0,
                    selected = (k == selectedKey)
                )
            }
        }

        val facets = PhraseFacetsSummary(
            totalAll = allEnriched.size,
            favoriteCount = allEnriched.count { it.entity.isFavorite },
            originalCount = allEnriched.count { it.entity.sourceType == "child_original" },
            suggestedCount = allEnriched.count { it.entity.sourceType == "companion_suggested" },
            categories = buildDim("category", { listOf(it.canonicalCategory) }, criteria.canonicalCategory, STANDARD_CATEGORIES),
            kinds = buildDim("kind", { listOf(it.phraseKind) }, criteria.kind.key, listOf("word", "sentence")),
            themes = buildDim("theme", { it.themes }, criteria.theme, STANDARD_THEMES),
            emotions = buildDim("emotion", { it.emotions }, criteria.emotionArc, STANDARD_EMOTION_ARCS)
        )

        return PhraseFilteredResult(
            allEnriched = allEnriched,
            visibleItems = sorted,
            groupedItems = groupByDiary(sorted),
            facets = facets
        )
    }
}

/**
 * 防连续重复灵感盲盒洗牌队列：抽完一整轮后才重新洗牌，且新一轮首张不撞上一轮末张。
 */
class LuckyShuffleDeck(
    private val random: Random = Random.Default
) {
    private val queue = ArrayDeque<Int>()
    private var lastDrawnId: Int? = null
    private var lastPoolSignature: String = ""

    fun drawNext(poolKey: String, poolItems: List<EnrichedGoldenPhrase>): EnrichedGoldenPhrase? {
        if (poolItems.isEmpty()) {
            queue.clear()
            return null
        }
        val signature = "$poolKey:${poolItems.size}"
        if (signature != lastPoolSignature) {
            queue.clear()
            lastPoolSignature = signature
        }
        val byId = poolItems.associateBy { it.entity.id }
        while (queue.isNotEmpty()) {
            val candidate = byId[queue.removeFirst()]
            if (candidate != null) {
                lastDrawnId = candidate.entity.id
                return candidate
            }
        }
        val shuffled = poolItems.map { it.entity.id }.shuffled(random).toMutableList()
        if (shuffled.size > 1 && shuffled.first() == lastDrawnId) {
            val first = shuffled[0]
            shuffled[0] = shuffled[1]
            shuffled[1] = first
        }
        shuffled.forEach { queue.addLast(it) }
        val picked = byId[queue.removeFirst()] ?: poolItems.first()
        lastDrawnId = picked.entity.id
        return picked
    }
}


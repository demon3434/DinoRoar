package com.example.dinoroar.data.ai

import com.example.dinoroar.data.sync.AiNotificationCoordinator
import com.example.dinoroar.data.sync.ResetPipelineActions
import com.example.dinoroar.data.sync.ResetScope
import com.example.dinoroar.data.sync.SessionResetCoordinator
import com.example.dinoroar.data.repository.AiRepository
import com.example.dinoroar.network.AiChildStatusDto
import com.example.dinoroar.network.AiDiaryFeedbackDto
import com.example.dinoroar.network.AiGoldenPhraseDeleteResponseDto
import com.example.dinoroar.network.AiGoldenPhraseSyncResponseDto
import com.example.dinoroar.network.AiManualRerunResponseDto
import com.example.dinoroar.network.AiMaterialFacetsResponseDto
import com.example.dinoroar.network.AiMaterialSearchResponseDto
import com.example.dinoroar.network.AiNotificationItemDto
import com.example.dinoroar.network.AiPhotoPlayResponseDto
import com.example.dinoroar.ui.ai.AiSearchViewModel
import com.example.dinoroar.ui.ai.MaterialSearchTab
import com.example.dinoroar.ui.ai.SelectedFacetTags
import com.example.dinoroar.ui.ai.TagCategoryFilter
import com.example.dinoroar.ui.common.StyleSelectionChoice
import com.example.dinoroar.ui.common.canShowStyleSwitch
import com.example.dinoroar.ui.common.resolveInitialStyleChoice
import com.example.dinoroar.ui.diary.components.AiActiveTaskStage
import com.example.dinoroar.ui.diary.components.resolveActiveTaskUi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 阶段四 Android 写作伙伴数据层与两级轮询状态机单元测试。
 */
class AiCompanionDataLayerTest {

    private val testJson = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    @Test
    fun immediatePollingStopsImmediatelyWhenNotificationFound() = runBlocking {
        var calls = 0
        val waits = mutableListOf<Long>()
        val attempts = AiNotificationCoordinator.runImmediatePollingLoop(
            delaysMs = longArrayOf(5_000L, 10_000L, 15_000L, 20_000L),
            delayFn = { waits.add(it) },
            pollOnce = {
                calls++
                calls == 3
            }
        )
        assertEquals(3, attempts)
        assertEquals(3, calls)
        assertEquals(listOf(5_000L, 10_000L, 15_000L), waits)
    }

    @Test
    fun immediatePollingFinishesSequenceWhenNoNotificationArrives() = runBlocking {
        val attempts = AiNotificationCoordinator.runImmediatePollingLoop(
            delaysMs = longArrayOf(1L, 2L, 3L),
            delayFn = {},
            pollOnce = { false }
        )
        assertEquals(3, attempts)
    }

    @Test
    fun immediatePollingAbortsWhenSessionCancelled() = runBlocking {
        var calls = 0
        var active = true
        val attempts = AiNotificationCoordinator.runImmediatePollingLoop(
            delaysMs = longArrayOf(1L, 2L, 3L, 4L),
            delayFn = {},
            shouldContinue = { active },
            pollOnce = {
                calls++
                if (calls == 2) active = false
                false
            }
        )
        assertEquals(2, attempts)
        assertEquals(2, calls)
    }

    @Test
    fun dtoDeserializationMatchesBackendZeroConversionContract() {
        val feedbackRaw = """
            {
              "has_feedback": true,
              "log_uuid": "log-001",
              "companion_name": "小霸王龙",
              "task_status": "completed",
              "feedback_id": 11001,
              "style_level": "L3_TEEN",
              "summary": "转折很真实！",
              "issues": [{"category": "流水账", "original": "原句", "issue": "太简略", "suggestion": "精妙示范"}],
              "prompts": ["当时心里在想什么？"],
              "deep_discussion": {"highlight": "有思考", "questions": ["换作你会怎么做？"]},
              "badges": ["故事大王"],
              "event_summary": "接力赛逆转",
              "richness_grade": "TREASURE",
              "emotion_arcs": ["跌宕起伏"],
              "themes": ["成长感悟"],
              "is_read": false,
              "reward_claimed": false,
              "reward_amount": 0,
              "read_reward_energy": 5,
              "read_min_seconds": 15
            }
        """.trimIndent()
        val fb = testJson.decodeFromString<AiDiaryFeedbackDto>(feedbackRaw)
        assertTrue(fb.hasFeedback)
        assertEquals("小霸王龙", fb.companionName)
        assertEquals(11001, fb.feedbackId)
        assertEquals("TREASURE", fb.richnessGrade)
        assertEquals(1, fb.issues.size)
        assertEquals("有思考", fb.deepDiscussion?.highlight)

        val degradedRaw = """
            {
              "companion_name": "小恐龙",
              "degraded": true,
              "degraded_message": "小恐龙正在打盹，已先为你按标签找到这些相关日记",
              "matches": [{"log_uuid": "log-001", "title": "接力赛", "richness_score": 4.5, "richness_grade": "TREASURE"}],
              "outline": [],
              "writing_tips": "",
              "related_phrases": []
            }
        """.trimIndent()
        val degraded = testJson.decodeFromString<AiMaterialSearchResponseDto>(degradedRaw)
        assertTrue(degraded.degraded)
        assertFalse(degraded.degradedMessage.orEmpty().contains("AI"))
        assertEquals(1, degraded.matches.size)
        assertEquals("local", degraded.searchMode)

        val statusRaw = """
            {
              "enabled": true,
              "companion_name": "小恐龙",
              "has_history_data": true,
              "ai_search_available": false,
              "host_online": false,
              "host_loaded": false,
              "ai_unavailable_hint": "小恐龙正在打盹（主机未开），当前可用左侧词库速查"
            }
        """.trimIndent()
        val st = testJson.decodeFromString<AiChildStatusDto>(statusRaw)
        assertTrue(st.enabled)
        assertTrue(st.hasHistoryData)
        assertFalse(st.aiSearchAvailable)
        assertFalse(st.hostOnline)
        assertTrue(st.aiUnavailableHint.orEmpty().contains("打盹"))

        val localHitRaw = """
            {
              "companion_name": "小恐龙",
              "search_kind": "keyword",
              "search_mode": "local",
              "raw_match_count": 1,
              "degraded": false,
              "matches": [
                {"log_uuid": "run-1", "title": "八百米", "source_type": "analyzed", "matched_terms": ["疲劳", "近义·累"]},
                {"log_uuid": "raw-1", "title": "新日记", "source_type": "raw_diary", "excerpt": "今天跑完操场有点疲劳", "matched_terms": ["疲劳"]}
              ]
            }
        """.trimIndent()
        val localHit = testJson.decodeFromString<AiMaterialSearchResponseDto>(localHitRaw)
        assertEquals("keyword", localHit.searchKind)
        assertEquals("local", localHit.searchMode)
        assertEquals(1, localHit.rawMatchCount)
        assertEquals(listOf("疲劳", "近义·累"), localHit.matches[0].matchedTerms)
        assertEquals("raw_diary", localHit.matches[1].sourceType)
        assertEquals("今天跑完操场有点疲劳", localHit.matches[1].excerpt)

        val facetsRaw = """
            {
              "total_materials": 5,
              "filtered_count": 2,
              "total_tag_count": 8,
              "total_keywords_count": 3,
              "emotion_arcs": [{"tag": "温暖治愈", "count": 3, "matched_count": 2, "selected": true}],
              "themes": [{"tag": "写人", "count": 4, "matched_count": 1, "selected": false}],
              "scenes": [{"tag": "校园", "count": 2, "matched_count": 1, "selected": false}],
              "characters": [{"tag": "妈妈", "count": 2, "matched_count": 0, "selected": false}],
              "keywords": [{"tag": "小猫", "count": 1, "matched_count": 1, "selected": false}]
            }
        """.trimIndent()
        val facets = testJson.decodeFromString<AiMaterialFacetsResponseDto>(facetsRaw)
        assertEquals(5, facets.totalMaterials)
        assertEquals(2, facets.filteredCount)
        assertEquals(8, facets.totalTagCount)
        assertEquals(3, facets.totalKeywordsCount)
        assertTrue(facets.emotionArcs[0].selected)
        assertEquals(2, facets.emotionArcs[0].matchedCount)
        assertEquals("小猫", facets.keywords[0].tag)
    }

    @Test
    fun selectedFacetTagsToggleAndClearFollowIntersectionContract() {
        val empty = SelectedFacetTags()
        assertTrue(empty.isEmpty)

        val step1 = empty.toggled(TagCategoryFilter.EMOTION, "温暖治愈")
            .toggled(TagCategoryFilter.SCENE, "校园")
            .toggled(TagCategoryFilter.KEYWORD, "小猫")
        assertFalse(step1.isEmpty)
        assertEquals(3, step1.allEntries().size)

        // 大小写不敏感取消已选标签，ALL 分支保持不变
        val step2 = step1.toggled(TagCategoryFilter.ALL, "忽略")
            .toggled(TagCategoryFilter.EMOTION, "温暖治愈")
        assertEquals(2, step2.allEntries().size)
        assertTrue(step2.emotionArcs.isEmpty())
        assertEquals(listOf("校园"), step2.scenes)
        assertEquals(listOf("小猫"), step2.keywords)
    }

    @Test
    fun searchBubbleFormattingAndDurationLabelsStayFriendlyWithoutAiWord() {
        assertEquals("1ms", AiSearchViewModel.formatDurationLabel(0L))
        assertEquals("42ms", AiSearchViewModel.formatDurationLabel(42L))
        assertEquals("1.0秒", AiSearchViewModel.formatDurationLabel(1000L))
        assertEquals("2.3秒", AiSearchViewModel.formatDurationLabel(2340L))

        val tagsStart = AiSearchViewModel.buildSearchStartMessage(MaterialSearchTab.TAGS.kind, "小恐龙")
        val kwStart = AiSearchViewModel.buildSearchStartMessage(MaterialSearchTab.KEYWORD.kind, "小恐龙")
        val promptStart = AiSearchViewModel.buildSearchStartMessage(MaterialSearchTab.PROMPT.kind, "小霸王龙")
        assertEquals("正在按所选标签快速筛选...", tagsStart)
        assertEquals("正在通过关键词快速查询...", kwStart)
        assertEquals("正在请小霸王龙深度分析查询...", promptStart)
        assertFalse(promptStart.contains("AI"))

        val tagsDone = AiSearchViewModel.buildSearchDoneMessage(MaterialSearchTab.TAGS.kind, AiSearchViewModel.MODE_LOCAL, 25L, 4)
        val kwDone = AiSearchViewModel.buildSearchDoneMessage(MaterialSearchTab.KEYWORD.kind, AiSearchViewModel.MODE_LOCAL, 38L, 3, rawMatchCount = 1)
        val deepDone = AiSearchViewModel.buildSearchDoneMessage(MaterialSearchTab.PROMPT.kind, AiSearchViewModel.MODE_DEEP, 1850L, 2)
        val fallbackDone = AiSearchViewModel.buildSearchDoneMessage(MaterialSearchTab.PROMPT.kind, AiSearchViewModel.MODE_LOCAL, 120L, 2)
        assertEquals("标签筛选完成 · 耗时 25ms · 找到 4 篇", tagsDone)
        assertEquals("关键词速查完成 · 耗时 38ms · 找到 3 篇（含 1 篇原文命中）", kwDone)
        assertEquals("深度精选完成 · 耗时 1.9秒 · 找到 2 篇", deepDone)
        assertEquals("词库回退完成 · 耗时 120ms · 找到 2 篇", fallbackDone)
        assertFalse(tagsDone.contains("AI"))
        assertFalse(kwDone.contains("AI"))
        assertFalse(deepDone.contains("AI"))
        assertFalse(fallbackDone.contains("AI"))
    }

    @Test
    fun resetPipelineClearsAiSessionStateForBothScopes() = runBlocking {
        val userEvents = mutableListOf<String>()
        SessionResetCoordinator.executeResetPipeline(
            scope = ResetScope.USER_ONLY,
            clearActiveServerUrl = false,
            actions = recordingActions(userEvents)
        )
        assertTrue(userEvents.contains("clearAiSessionState"))
        assertTrue(userEvents.indexOf("clearAiSessionState") < userEvents.indexOf("clearDatabase"))

        val fullEvents = mutableListOf<String>()
        SessionResetCoordinator.executeResetPipeline(
            scope = ResetScope.FULL_SERVER_RESET,
            clearActiveServerUrl = true,
            actions = recordingActions(fullEvents)
        )
        assertTrue(fullEvents.contains("clearAiSessionState"))
        assertTrue(fullEvents.indexOf("clearAiSessionState") < fullEvents.indexOf("clearDatabase"))
    }

    @Test
    fun manualRerunLocksInFlightBlocksDuplicateCallAndUnlocksOnCompletion() = runBlocking {
        val state = MutableStateFlow<Map<String, String>>(emptyMap())
        val uuid = "log-lock-001"
        var apiCalls = 0

        val first = AiRepository.executeManualRerunWithLock(
            stateFlow = state,
            logUuid = uuid,
            companionName = "小恐龙",
            onStatusChanged = { s -> state.value = AiRepository.nextInFlightMap(state.value, uuid, s) },
            callApi = {
                apiCalls++
                AiManualRerunResponseDto(enqueued = true, taskId = 10099, taskStatus = "pending", message = "已排队")
            }
        )
        assertTrue(first.isSuccess)
        assertEquals(1, apiCalls)
        assertEquals("pending", state.value[uuid])

        // 模拟重复点击或退出重进后再次触发：零额外网络请求
        val second = AiRepository.executeManualRerunWithLock(
            stateFlow = state,
            logUuid = uuid,
            companionName = "小恐龙",
            onStatusChanged = { s -> state.value = AiRepository.nextInFlightMap(state.value, uuid, s) },
            callApi = {
                apiCalls++
                AiManualRerunResponseDto(enqueued = true, taskId = 10100, taskStatus = "pending", message = "重复")
            }
        )
        assertTrue(second.isSuccess)
        assertFalse(second.getOrThrow().enqueued)
        assertEquals(1, apiCalls)
        assertEquals("pending", state.value[uuid])

        // 服务端返回 completed 后自动解除锁定
        state.value = AiRepository.nextInFlightMap(state.value, uuid, "completed")
        assertFalse(state.value.containsKey(uuid))
    }

    @Test
    fun resolveActiveTaskUiMapsQueuedThinkingSleepingAndIdleStates() {
        val submitting = resolveActiveTaskUi("submitting", "小恐龙")!!
        assertEquals(AiActiveTaskStage.QUEUED, submitting.stage)
        assertEquals("排队中", submitting.badgeLabel)
        assertTrue(submitting.showSpinner)
        assertTrue(submitting.emptyHint.contains("排上队"))

        val pending = resolveActiveTaskUi("pending", "小霸王龙")!!
        assertEquals(AiActiveTaskStage.QUEUED, pending.stage)
        assertEquals("排队中", pending.badgeLabel)
        assertTrue(pending.showSpinner)
        assertTrue(pending.emptyHint.contains("排上队"))

        val running = resolveActiveTaskUi("running", "小恐龙")!!
        assertEquals(AiActiveTaskStage.THINKING, running.stage)
        assertEquals("思考中", running.badgeLabel)
        assertTrue(running.showSpinner)
        assertTrue(running.emptyHint.contains("认真阅读"))

        val sleeping = resolveActiveTaskUi("sleeping", "小恐龙")!!
        assertEquals(AiActiveTaskStage.SLEEPING, sleeping.stage)
        assertEquals("打盹中", sleeping.badgeLabel)
        assertFalse(sleeping.showSpinner)
        assertTrue(sleeping.emptyHint.contains("打盹"))

        assertNull(resolveActiveTaskUi("completed", "小恐龙"))
        assertNull(resolveActiveTaskUi("failed", "小恐龙"))
        assertNull(resolveActiveTaskUi("paused", "小恐龙"))
        assertNull(resolveActiveTaskUi(null, "小恐龙"))
    }

    @Test
    fun goldenPhraseSyncOver100AndDeleteDtoDeserializationWork() {
        val itemsJson = (1..120).joinToString(",") { idx ->
            """{"id":${13000 + idx},"log_uuid":"log-$idx","phrase":"第${idx}条好词","category":"成语","canonical_category":"精炼好词","phrase_kind":"word","source_type":"companion_suggested","explanation":"赏析$idx","diary_title":"日记$idx","incident_date":"2026-12-01","diary_themes":["校园趣事"],"diary_emotions":["开心得意"],"is_favorite":${idx % 2 == 0},"favorited_at":null,"created_at":"2026-12-01 10:00:00"}"""
        }
        val syncJson = """{"companion_name":"小霸王龙","total":120,"items":[$itemsJson]}"""
        val syncResp = testJson.decodeFromString<AiGoldenPhraseSyncResponseDto>(syncJson)
        assertEquals("小霸王龙", syncResp.companionName)
        assertEquals(120, syncResp.total)
        assertEquals(120, syncResp.items.size)
        assertEquals("精炼好词", syncResp.items.first().canonicalCategory)
        assertEquals("word", syncResp.items.first().phraseKind)
        assertEquals("日记1", syncResp.items.first().diaryTitle)
        assertTrue(syncResp.items[1].isFavorite)

        val delResp = testJson.decodeFromString<AiGoldenPhraseDeleteResponseDto>("""{"removed":true,"id":13001}""")
        assertTrue(delResp.removed)
        assertEquals(13001, delResp.id)
    }

    @Test
    fun literaryStylePreferenceDeserializationAndAutoHighlightWork() {
        val raw = """
            {
              "enabled": true,
              "companion_name": "小恐龙",
              "allow_child_template_switch": true,
              "active_template_mode": "random",
              "active_template_id": null,
              "active_template_badge": "🎲 随机风格",
              "style_preference_source": "child_memory",
              "default_template_badge": "🦕 轻快伙伴",
              "available_templates": [
                {"id": 18001, "name": "轻快幽默伙伴", "badge_emoji": "🦕", "badge_label": "轻快伙伴", "badge_display": "🦕 轻快伙伴", "category": "默认伙伴", "author_intro": "轻松俏皮"},
                {"id": 18011, "name": "朱自清 · 荷塘清润", "badge_emoji": "🪷", "badge_label": "朱自清", "badge_display": "🪷 朱自清", "category": "抒情散文", "author_intro": "清雅韵律"}
              ]
            }
        """.trimIndent()
        val status = testJson.decodeFromString<AiChildStatusDto>(raw)
        assertTrue(canShowStyleSwitch(status))
        assertEquals(StyleSelectionChoice("random", null), resolveInitialStyleChoice(status))

        val fixedMem = status.copy(activeTemplateMode = "fixed", activeTemplateId = 18011)
        assertEquals(StyleSelectionChoice("fixed", 18011), resolveInitialStyleChoice(fixedMem))

        val globalDef = status.copy(stylePreferenceSource = "global_default")
        assertEquals(StyleSelectionChoice("follow_default", null), resolveInitialStyleChoice(globalDef))

        val disabled = status.copy(allowChildTemplateSwitch = false)
        assertFalse(canShowStyleSwitch(disabled))
    }

    @Test
    fun photoPlayQueueQuotaAndNotificationDeepLinkDtoDeserializationWork() {
        val quotaRaw = """
            {
              "ok": false,
              "queued": false,
              "quota_exceeded": true,
              "active_queued_log_count": 5,
              "max_queued_photo_play_logs": 5,
              "message": "小恐龙手里同时排着 5 篇日记的照片啦",
              "queued_logs": [
                {
                  "log_uuid": "log-q-1",
                  "log_title": "春游野餐",
                  "incident_date": "2026-12-27",
                  "pending_count": 2,
                  "running_count": 1,
                  "sleeping_count": 0,
                  "total_active_count": 3
                }
              ]
            }
        """.trimIndent()
        val quotaResp = testJson.decodeFromString<AiPhotoPlayResponseDto>(quotaRaw)
        assertFalse(quotaResp.ok)
        assertFalse(quotaResp.queued)
        assertTrue(quotaResp.quotaExceeded)
        assertEquals(5, quotaResp.activeQueuedLogCount)
        assertEquals(5, quotaResp.maxQueuedPhotoPlayLogs)
        assertEquals(1, quotaResp.queuedLogs.size)
        assertEquals("log-q-1", quotaResp.queuedLogs.first().logUuid)
        assertEquals(3, quotaResp.queuedLogs.first().totalActiveCount)

        val notifRaw = """
            {
              "id": 15088,
              "log_uuid": "log-q-1",
              "feedback_id": 17012,
              "notif_type": "photo_play",
              "attachment_uuid": "att-pic-1",
              "play_mode": "detective",
              "title": "小恐龙写好啦",
              "preview_text": "点开看看吧",
              "is_read": false,
              "is_pushed": false
            }
        """.trimIndent()
        val notif = testJson.decodeFromString<AiNotificationItemDto>(notifRaw)
        assertEquals("photo_play", notif.notifType)
        assertEquals("att-pic-1", notif.attachmentUuid)
        assertEquals("detective", notif.playMode)
    }

    private fun recordingActions(events: MutableList<String>) = ResetPipelineActions(
        advanceSyncGeneration = { events.add("advanceSyncGeneration") },
        cancelWorkManager = { events.add("cancelWorkManager") },
        beginSyncResetAndAwaitIdle = { events.add("beginSyncResetAndAwaitIdle") },
        endSyncReset = { events.add("endSyncReset") },
        cancelSttDownload = { events.add("cancelSttDownload") },
        clearDatabase = { events.add("clearDatabase") },
        clearSessionPrefs = { events.add("clearSessionPrefs") },
        clearStickerMemoryCache = { events.add("clearStickerMemoryCache") },
        clearActiveServerUrl = { events.add("clearActiveServerUrl") },
        clearUserScopedMedia = { events.add("clearUserScopedMedia") },
        clearExoMediaCache = { events.add("clearExoMediaCache") },
        clearServerScopedCache = { events.add("clearServerScopedCache") },
        clearImageCache = { events.add("clearImageCache") },
        cancelAppUpdateDownload = { events.add("cancelAppUpdateDownload") },
        clearAiSessionState = { events.add("clearAiSessionState") }
    )
}


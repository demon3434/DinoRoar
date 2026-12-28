# Tasks

## 1. 后端数据层、受控写法归类、防重跑保护与独立路由 API

- [x] 1.1 在 `backend/app/models_ai.py` 的 `AiGoldenPhrase` 新增 `is_favorite`、`favorited_at`、`is_hidden` 列，并在 `backend/app/ai_database.py` 的 `_ensure_ai_schema_migrations` 中实现 `PRAGMA table_info(ai_golden_phrases)` 幂等平滑加列迁移；验证：在包含旧表结构的临时 SQLite 上执行 `init_ai_database` 后新列就绪且存量记录零丢失。
- [x] 1.2 新建 `backend/app/services/ai/phrase_taxonomy.py`（严格 ≤ 500 行），实现 7 大受控写法主分类（`精炼好词` / `画面景物` / `动作神态` / `心理感受` / `修辞比喻` / `对话金句` / `表达润色`）别名映射与词/句形态识别纯函数 `detect_phrase_kind`，并同步更新 `backend/app/services/ai/prompts.py` 引导新分析优先使用标准分类名；验证：pytest 单测覆盖自由别名归并、兜底归类及标点/字数词句边界判定。
- [x] 1.3 新建 `backend/app/schemas/ai_phrases.py`（并在 `schemas/ai.py` 与 `schemas/__init__.py` 重导出保持兼容）以及 `backend/app/services/ai/phrase_service.py`（严格 ≤ 500 行）：实现联表批量投影（`Log` 标题与 `incident_date` + `AiEssayMaterial` 的 `themes`/`emotion_arcs`，防 N+1）、儿童同义词扩展检索与 `matched_terms`、四维动态交集分面 `facets`、全量同步、按 `user_id` 隔离的收藏标星与软移除、以及防重跑智能合并 `refresh_diary_golden_phrases`；验证：新增 `backend/tests/test_ai_golden_phrases.py` 覆盖四维交集筛选、同义词检索、百条以上全量同步、收藏/移除越权 404 及策略 B 停用账号读写放行。
- [x] 1.4 改造 `backend/app/services/ai/analyzer.py` 改调 `refresh_diary_golden_phrases`（替换原无条件 `DELETE + INSERT`），并在 `backend/app/services/ai/material_raw_search.py` 的 `collect_related_phrases` 增加 `AiGoldenPhrase.is_hidden == False` 过滤；验证：在 `test_ai_golden_phrases.py` 中模拟重跑同一 `log_uuid`，断言已收藏词句与时间保留、新命中同句不重复、已移除词句不复现且素材淘金关联区同步隐藏。
- [x] 1.5 新建 `backend/app/routers/ai_phrases.py`（承接 `GET /golden-phrases`、`GET /golden-phrases/sync`、`PATCH /golden-phrases/{phrase_id}/favorite`、`DELETE /golden-phrases/{phrase_id}`），移除 `backend/app/routers/ai_child.py` 中旧路由并通过 `router.include_router(ai_phrases.router)` 挂载以保持 `ai_child.py` ≤ 500 行；验证：运行 `test_ai_golden_phrases.py` 与既有后端 AI 测试集无回归。
- [x] 1.6 同步更新 `docs/reusable_modules_guide.md`（登记 `phrase_taxonomy.py`、`phrase_service.py` 与 `routers/ai_phrases.py`）和 `docs/android/AI写作助手与作文素材检索对接指南.md`（补充四维查询参数、`/sync`、`/favorite`、`DELETE` 契约及 7 大标准分类枚举）；验证：文档字段名与 `schemas/ai_phrases.py` 100% 一致。

## 2. 孩子端 Web 深度联动、按原日记归组与灵感盲盒

- [x] 2.1 新建 `backend/app/static/css/companion_phrases.css` 与 `backend/app/static/js/companion_phrases_lucky.js`（均严格 ≤ 500 行，复用 `theme_vars.css` 语义变量兼容亮/暗全套主题），实现灵感盲盒大字金句卡弹窗、默认池贴合与 `全本 / ⭐ 收藏 / ✍️ 我的原句` 切换、防连续重复洗牌队列、弹窗内收藏/复制/跳原日记，以及 `mousedown+click` 遮罩防拖拽误触与 `Escape` LIFO 让位给 `#confirmModal` / `#companionNotifModal`；验证：静态门禁校验无原生弹窗与无独立 `AI` 字样。
- [x] 2.2 重构 `backend/app/templates/companion_phrases.html` 与 `backend/app/static/js/companion_phrases.js`（均严格 ≤ 500 行，递增 `?v=` 版本号）：统一标题 `✨ 好词好句本` 与 `🔍 去素材淘金` 跳转按钮、统一 `✍️ 我的原句` / `💡 {companionName}示范` 徽标与 `📖《原日记标题》 · YYYY-MM-DD` 出处；接入关键词防抖检索（`escapeHtml` 后安全包裹 `<mark>` 高亮）、来源/收藏与 7 大写法主筛选条、可折叠进阶筛选（词/句、题材、情绪、排序）、`0` 交集灰显、卡片/按原日记归组双视图、点分类胶囊反选、收藏标星及复用 `showCustomConfirm()` 的软移除确认弹窗；验证：更新 `backend/tests/test_ai_child_web_pages.py` 将新增 JS/CSS 纳入零原生弹窗、防误触与零独立 `AI` 字样门禁并断言新版 DOM 与文案，运行 pytest 全部通过。

## 3. Android Room v21、仓储拆分、极简沉浸 UI 与按需语音灵动岛

- [x] 3.1 升级 `android/app/src/main/java/com/example/dinoroar/data/local/AiEntities.kt`、`AiDaos.kt` 与 `DinoDatabase.kt`（`version = 20 → 21` + 无损 `MIGRATION_20_21`）：补齐 `canonicalCategory`、`phraseKind`、`diaryTitle`、`incidentDate`、`diaryThemesJson`、`diaryEmotionsJson`、`isFavorite`、`favoritedAt` 及局部更新/删除 DAO 方法；验证：编译与现有数据库测试通过，L3 仍随整库清空。
- [x] 3.2 更新 `network/AiDtos.kt` 与 `network/CompanionApiService.kt` 新增全量同步、收藏与软移除 DTO/接口；新建 `data/repository/AiPhraseStore.kt`（≤ 200 行）并瘦身 `data/repository/AiRepository.kt`（≤ 470 行，移除原 `limit=100` 截断逻辑）：实现全量同步单事务原子替换、在线乐观收藏/移除与失败回滚、断网拦截与温和提示；验证：补充 `AiCompanionDataLayerTest.kt` 反序列化与百条以上同步单测并通过。
- [x] 3.3 新建 `ui/ai/GoldenPhraseFilterEngine.kt` 与 `ui/ai/GoldenPhrasesViewModel.kt`（均 ≤ 400 行）：实现纯 Kotlin 四维交集动态分面、儿童近义词本地匹配与高亮区间计算、词/句形态镜像判定、三种排序、按 `log_uuid` 归组及 `LuckyDeck` 防连续重复洗牌队列，并在 `Dispatchers.Default` 计算避免卡顿；验证：新增 `GoldenPhraseFilterEngineTest.kt` JVM 单元测试覆盖筛选、高亮、归组、词句边界与洗牌无连重。
- [x] 3.4 拆分新建 `ui/ai/components/GoldenPhraseCardComponents.kt`、`GoldenPhraseFilterSheet.kt` 与 `GoldenPhraseLuckyDialog.kt`（均 ≤ 400 行），重构 `ui/ai/GoldenPhrasesScreen.kt`（≤ 350 行）并按需微调 `ui/main/MainScreen.kt`：顶栏改常规 `textPrimary` 配 `[🎲] [🎛️] [🔍]`（有进阶条件亮提示圆点），默认隐藏搜索栏与语音胶囊，进阶筛选抽屉与灵感盲盒弹窗采用同窗实现且不挂语音胶囊；仅点 `🔍` 展开搜索框且抽屉/弹层均关闭时浮现 `DinoVoiceIslandOverlay(isSearchField = true)`（收起即调 `cancelSession()`），全程 `.navigationBarsPadding().imePadding()` 与列表底距 `≥ 96.dp`；补齐一键复制反馈、点分类反选与自定义确认弹窗移除；验证：运行 `.\gradlew.bat testDebugUnitTest` 与静态门禁全部通过，并在 `docs/reusable_modules_guide.md` 登记可复用新模块（如 `AiPhraseStore` / `GoldenPhraseFilterEngine`）。

## 4. 全栈集成校验、186 测试服部署与 APK 打包

- [x] 4.1 运行全部后端 AI pytest（含 `test_ai_golden_phrases.py` 与 `test_ai_child_web_pages.py`）、Android `.\gradlew.bat testDebugUnitTest`，并执行本轮所有新增与修改源码文件的 **500 行上限物理行数扫描**与废弃代码零引用检查；验证：测试 100% 通过、所有手写源码文件 ≤ 500 行。
- [x] 4.2 使用 `.\venv\Scripts\python.exe deploy_186.py` 增量部署至 186 测试服务器（严禁自动推送阿里云镜像仓库），校验 `/api/health` 返回 `healthy`、`/companion/phrases` 与 `companion_phrases.css` / `companion_phrases_lucky.js` 返回 `200` 且接口 `/api/ai/golden-phrases/sync` 正常响应。
- [x] 4.3 递增 `android/app/build.gradle.kts` 版本号并执行 `.\scripts\build_apk.bat` 编译打包 Debug APK（或按需 Release），确认产物生成且体积正常。

## Workflow follow-up

- 在 186 测试服与 Android 实机完成双端好词好句本（收藏、确认移除、重跑保护、按原日记归组、灵感盲盒、按需语音灵动岛避让 IME 及离线百条以上体验）验收后，由用户决定是否推送阿里云多架构镜像部署玩客云，并执行 `/opsx-archive` 归档本变更。


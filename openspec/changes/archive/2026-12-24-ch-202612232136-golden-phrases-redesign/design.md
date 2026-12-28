# Design

## Context

参见 [proposal.md](./proposal.md) 中的痛点分析与产品边界。当前双端「好词好句本」已完成基础展示骨架，但在扩展前必须尊重以下仓库现实约束：
- **500 行硬上限临近文件**：`backend/app/routers/ai_child.py`（483 行）、`android/app/src/main/java/com/example/dinoroar/data/repository/AiRepository.kt`（493 行）、`backend/app/services/ai/analyzer.py`（450 行）、`backend/app/static/css/companion.css`（430 行）、`android/app/src/main/java/com/example/dinoroar/data/local/DinoDatabase.kt`（425 行）。本设计明确通过新建独立路由、Schema、Service、Store、CSS 与组件文件保持所有在用手写源码严格 `≤ 500` 行。
- **既有可复用底座**（查阅 `docs/reusable_modules_guide.md`）：后端 `services/ai/material_taxonomy.py`（`extract_search_terms`、`expand_synonym_terms`）、`services/ai/material_raw_search.py`（`resolve_log_title`、`safe_json_list`）；Web 端 `static/js/shared/companion_nav.js`（`window.DinoCompanion`）与 `templates/base.html`（`showCustomConfirm()`、`window.showToast`）；Android 端 `ui/common/voice/`（`DinoVoiceIslandOverlay`、`rememberSingleFieldVoiceController`）与 `ui/common/ElegantFilterChip.kt`。
- **数据隔离与策略 B**：`dinoroar_ai.db` 与主库 `dinoroar.db` 物理分离；账号移出白名单后仍保留历史好词好句只读、筛选、收藏与整理能力。

## Goals / Non-Goals

**Goals:**
- **零重跑盘活存量**：启动自动平滑迁移表结构，仅通过轻量关联 `Log` 与 `AiEssayMaterial` + 别名归并词典，即可把全部老好词好句升级为四维可筛选、可按日记归组、可近义词搜索高亮的完整体验。
- **防重跑保护零丢失**：确保重新分析与旧索引静默升级不冲掉收藏星标、不让已移除词句复现。
- **双端零转换直传与百条突破**：后端与 Android `@Serializable` DTO 字段 1:1 对齐；新增 `/api/ai/golden-phrases/sync` 彻底消除 Android 100 条截断并实现全量 L3 离线秒筛。
- **严守工程纪律**：全部新增/修改文件 `≤ 500` 行，零原生弹窗、零独立 `AI` 字样、零死代码、Android 按需显隐语音灵动岛且同窗防 IME 遮挡。

**Non-Goals:**
- 不支持手动新增/录入好词好句（不做摘抄表单）。
- 不新增独立回收站表/页面。
- 不改动 `dinoroar.db` 任何表，不要求重跑存量日记大模型，孩子端 Web 不接入语音灵动岛。

## Decisions

### 1. 数据模型平滑迁移与防重跑智能合并算法

1. **`dinoroar_ai.db` 表结构演进（`models_ai.py` + `ai_database.py`）**
   - 在 `ai_golden_phrases` 幂等追加 3 列（`_ensure_ai_schema_migrations` 启动检查 `PRAGMA table_info(ai_golden_phrases)`）：
     - `is_favorite BOOLEAN NOT NULL DEFAULT 0`
     - `favorited_at DATETIME NULL`
     - `is_hidden BOOLEAN NOT NULL DEFAULT 0`
   - 保留既有索引 `idx_ai_phrases_user_created`，无需重建表或回填历史行。

2. **防重跑智能合并函数（`services/ai/phrase_service.py::refresh_diary_golden_phrases`）**
   - 替换 `analyzer.py` 原先对同篇 `log_uuid` 的无条件 `DELETE + INSERT`。
   - 规范化键：`norm_key = re.sub(r"\s+", "", phrase.strip()).lower()`。
   - 执行步骤：
     1. 查询该 `log_uuid` 下全部既有 `AiGoldenPhrase` 行，建立 `fav_by_key`（`is_favorite=True`）与 `hidden_keys`（`is_hidden=True`）；
     2. 遍历本次模型新提取的 `golden_phrases`：
        - 若 `norm_key` 在 `hidden_keys` 中 → 直接跳过（维持隐藏，不复现）；
        - 若 `norm_key` 在 `fav_by_key` 中 → 保留原记录的 `id`、`is_favorite=True`、`favorited_at`，仅原地更新 `category`、`source_type`、`explanation`，并从 `fav_by_key` 消费掉避免重复；
        - 其余全新词句 → 正常新增（`is_favorite=False, is_hidden=False`）。
     3. 仅删除**既不在 `fav_by_key` 剩余项中、也不在 `hidden_keys` 中**的旧普通未收藏记录；剩余未在新提取中出现的**已收藏记录**和**已移除记录**完整保留（`hidden` 哨兵防止下次重跑又冒出，直到原日记被彻底删除时由 `cleanup_deleted_logs_ai_data` 整篇清理）。
   - *备选方案放弃原因*：单独建一张黑名单/收藏表会增加跨表同步与主键号段成本；同表软隐藏 + 收藏保留逻辑集中且单事务完成，最简单可靠。

3. **联动过滤「素材淘金」关联好词好句**
   - `services/ai/material_raw_search.py::collect_related_phrases` 增加 `AiGoldenPhrase.is_hidden == False` 条件，确保被孩子移除的词句不再出现在素材淘金结果底部。

### 2. 受控 7 大写法主分类与词/句形态识别（`services/ai/phrase_taxonomy.py`）

- **标准枚举键名（纯中文无 Emoji，前后端零转换直传；UI 渲染层挂载对应图标）**：
  1. `精炼好词`（图标 `💎`）：别名匹配 `好词`、`佳词`、`成语`、`四字`、`动词`、`形容词`、`叠词`、`词汇`、`用词`
  2. `画面景物`（图标 `🎨`）：别名匹配 `画面`、`景物`、`环境`、`场景`、`风景`、`感官`、`细节`、`外景`、`氛围`
  3. `动作神态`（图标 `🏃`）：别名匹配 `动作`、`神态`、`外貌`、`举动`、`姿态`、`人物刻画`
  4. `心理感受`（图标 `💭`）：别名匹配 `心理`、`情绪`、`感受`、`心情`、`内心`、`真情`、`抒情`、`情感`
  5. `修辞比喻`（图标 `✨`）：别名匹配 `修辞`、`比喻`、`拟人`、`排比`、`夸张`、`设问`、`反问`、`对比`、`通感`
  6. `对话金句`（图标 `💬`）：别名匹配 `对话`、`语言`、`金句`、`点睛`、`哲理`、`感悟`、`道理`、`开头`、`结尾`、`升华`
  7. `表达润色`（图标 `📝`）：兜底其余未命中项
- **同步提示词引导**：在 `services/ai/prompts.py` 的 `golden_phrases.category` 说明中引导新分析优先输出上述 7 个标准值，减少未来长尾杂词。
- **词 / 句形态纯函数 `detect_phrase_kind(phrase, canonical_category) -> "word" | "sentence"`**：
  - 去除首尾引号与空白后记为 `text`；
  - 若含句末/分句标点（`。！？!?；;，,、：:`）或字符数 `> 12`，判定为 `"sentence"`；
  - 否则若 `canonical_category == "精炼好词"` 或字符数 `≤ 8` 且不含句内空格断句，判定为 `"word"`；
  - 其余判定为 `"sentence"`。
  - Android `GoldenPhraseFilterEngine.kt` 镜像同一纯函数口径，确保离线过滤与后端 100% 一致（并由单测验证边界用例）。

### 3. API 契约与路由拆分（守住 `ai_child.py` 500 行上限）

- **路由拆分**：新建 `backend/app/routers/ai_phrases.py`（独立 `APIRouter(tags=["Companion"])`），承接全部好词好句接口；在 `ai_child.py` 移除旧 `get_child_golden_phrases` 并在末尾通过 `router.include_router(ai_phrases.router)` 挂载，使既有仅注册 `ai_child.router` 的测试与 `main.py` 零改动兼容，且 `ai_child.py` 降至 ~445 行。
- **Schema 拆分**：新建 `backend/app/schemas/ai_phrases.py`，在 `schemas/ai.py` 与 `schemas/__init__.py` 中重导出保持向后兼容。
- **接口清单**（全路由 `Depends(get_current_user)` 严格按 `current_user.id` 隔离，全部放行停用白名单账号历史操作）：
  1. `GET /api/ai/golden-phrases`（向后兼容旧参数 `page`、`limit`、`query`、`category`、`source_type`）
     - 扩展参数：`canonical_category`、`phrase_kind`（`word`/`sentence`）、`theme`、`emotion_arc`、`sort`（默认 `diary_date_desc`，支持 `favorite_first`、`diary_date_asc`）；`source_type` 新增支持 `"favorite"`（兼容 `"child_original"`、`"companion_suggested"`）。
     - 响应 `AiGoldenPhrasePageResponse`：保留 `total`、`page`、`limit`、`companion_name`、`items`，新增 `facets: AiGoldenPhraseFacetsDto`（含 `total_all`、`favorite_count`、`original_count`、`suggested_count`、以及 `categories` / `phrase_kinds` / `themes` / `emotion_arcs` 的 `{ key, count, matched_count, selected }` 动态真实分面数组）。
     - 单条 `AiGoldenPhraseItemDto` 新增（均有默认值保证旧客户端兼容）：
       ```json
       {
         "id": 13001,
         "log_uuid": "uuid-...",
         "phrase": "心跳得像揣了只乱撞的小兔子。",
         "category": "比喻",
         "canonical_category": "修辞比喻",
         "phrase_kind": "sentence",
         "source_type": "child_original",
         "explanation": "把赛前紧张写活了",
         "diary_title": "雨天接力赛",
         "incident_date": "2026-10-12",
         "diary_themes": ["克服困难"],
         "diary_emotions": ["紧张转释然"],
         "is_favorite": true,
         "favorited_at": "2026-12-23 21:00:00",
         "matched_terms": ["紧张", "心跳"],
         "created_at": "2026-12-20 10:00:00"
       }
       ```
  2. `GET /api/ai/golden-phrases/sync`
     - 返回 `AiGoldenPhraseSyncResponse { companion_name, total, items }`，一次性返回本人全部未隐藏且原日记未删除记录（按 `incident_date DESC, id DESC` 排序），供 Android 全量同步入 Room L3（突破 100 条截断）。
  3. `PATCH /api/ai/golden-phrases/{phrase_id}/favorite`
     - 请求 `{ "is_favorite": true }` → 更新本人未隐藏记录并返回最新 `AiGoldenPhraseItemDto`。
  4. `DELETE /api/ai/golden-phrases/{phrase_id}`
     - 将本人记录置为 `is_hidden = true`，返回 `{ "removed": true, "id": phrase_id }`（重复删除或非本人记录按存在性返回 `404`）。
- **分面联动算法**：
  - 一次性批量拉取本人未隐藏 `AiGoldenPhrase` → 按 `log_uuid` 批量投影主库未删除 `Log(uuid, title, incident_date)` 与 `AiEssayMaterial(log_uuid, themes_json, emotion_arcs_json)`，完全避免 N+1。
  - 若有 `query`，调用 `extract_search_terms` 与 `expand_synonym_terms` 生成 `primary_terms` 与 `synonym_terms`，匹配字段覆盖 `phrase`、`explanation`、`category`、`canonical_category`、`diary_title`，记录去重后的 `matched_terms`（优先原始命中词，其次同义词）。
  - 计算某维度各选项 `matched_count` 时，以**当前其他所有已选维度（含搜索词）过滤后的集合**为基数计算交集篇数（`0` 交集项保留展示供前端灰显禁点，避免死胡同；全局总数为 `0` 的标签不返回）。

### 4. Android 端仓储拆分、Room v21 与极简沉浸 UI 策略

- **Room 数据库升级（`v20 → v21`）**：
  - `AiGoldenPhraseEntity` 新增字段：`canonicalCategory`、`phraseKind`、`diaryTitle`、`incidentDate`、`diaryThemesJson`、`diaryEmotionsJson`、`isFavorite`、`favoritedAt`（均有安全默认值）。
  - `DinoDatabase.kt` 新增 `MIGRATION_20_21` 执行 `ALTER TABLE ai_golden_phrases ADD COLUMN ...`，保证存量 L3 缓存零崩溃平滑升级；退出登录/换号/切服仍随 `clearAllTables()` 彻底清空。
  - `AiGoldenPhraseDao` 补充 `updateFavoriteLocal(id, isFavorite, favoritedAt)` 与 `deleteByIdLocal(id)`，支撑在线写操作的即时乐观更新与失败回滚。
- **仓储拆分（守住 `AiRepository.kt` 500 行上限）**：
  - 新建 `data/repository/AiPhraseStore.kt`（独立 `@Singleton` 或内部协作类），承载 `syncAllGoldenPhrases()`（调 `/api/ai/golden-phrases/sync` 单事务原子替换）、`toggleFavorite(id, target)`（在线请求 + 乐观更新失败回滚 + 断网温和提示）、`removePhrase(id)`（在线软删除 + 本地删行 + 失败回滚）。
  - `AiRepository.kt` 仅保留轻量委托方法并删去原有 `limit = 100` 实现，瘦身至 ~450 行。
- **纯过滤与盲盒引擎（`ui/ai/GoldenPhraseFilterEngine.kt`）**：
  - 无 Android UI 依赖，100% JVM 可测。承担：四维动态交集分面统计、轻量儿童近义词本地表匹配与高亮片段区间计算（`AnnotatedString` 高亮渲染由 UI 层完成）、三种排序、按 `log_uuid` 归组聚合以及防连续重复洗牌盲盒队列 `LuckyDeck`。
- **同窗 UI、极简沉浸态与语音灵动岛避让**：
  - `GoldenPhrasesScreen.kt` 仅做轻量编排（挂载 `GoldenPhrasesViewModel`），顶栏采用 `appColors.textPrimary` 常规配色，右侧按钮依次为 `[🎲]`、`[🎛️]`（有进阶条件亮圆点）、`[🔍]`。
  - 默认收起搜索框；顶部仅保留紧凑两行主筛选条（来源/精选 + 写法分类），以及轻量单行状态/视图切换条（`共 N 条 · 排序 · [卡片|按日记]`）。
  - `GoldenPhraseFilterSheet.kt`：同窗底部抽屉（复用 `Box` 半透明遮罩 + 返回键关闭，无独立窗口），承接词/句形态、原日记题材、原日记情绪、排序与视图，**不挂语音胶囊**。
  - `GoldenPhraseLuckyDialog.kt`：同窗居中大字金句卡，顶部 `全本 / ⭐ 收藏 / ✍️ 我的原句` 切换，内置防重复洗牌，支持收藏/复制/跳原日记/再抽一句，**不挂语音胶囊**。
  - **语音灵动岛显隐红线**：`DinoVoiceIslandOverlay(controller = voiceController, visible = uiState.isSearchExpanded && !isDrawerOpen && !uiState.isFilterSheetOpen && !uiState.isLuckyDialogOpen)`，收起搜索框或打开任一抽屉/弹窗时即刻隐藏并调用 `cancelSession()`；根布局采用 `.navigationBarsPadding().imePadding()`，列表 `contentPadding(bottom = 96.dp)` 防止软键盘与灵动岛遮挡底部卡片。

### 5. 孩子端 Web 拆分与弹窗栈纪律

- **CSS 拆分**：新建 `static/css/companion_phrases.css`（主题语义变量兼容亮/暗全套主题），避免膨胀 `companion.css`（430 行）。
- **JS 拆分**：
  - `static/js/companion_phrases.js`：状态管理、搜索防抖与命中高亮（严格 `escapeHtml` 后再包 `<mark>` 防 XSS）、四维筛选与折叠进阶区、卡片/按原日记归组双视图、收藏切换、复用 `showCustomConfirm()` 移除、点击分类胶囊反选。
  - `static/js/companion_phrases_lucky.js`：灵感盲盒弹窗控制器，内置 `mousedown+click` 双事件遮罩防拖拽误触、防连续重复洗牌、切换抽卡池与弹窗内收藏/复制/跳转；全局 `Escape` 按 LIFO 顺序让位给 `#confirmModal` 和 `#companionNotifModal`。
- **静默红线**：全页严禁出现 `window.alert` / `window.confirm` / `window.prompt` 与生硬独立 `AI` 字样，并同步纳入 `backend/tests/test_ai_child_web_pages.py` 静态扫描门禁。

### 6. 全栈文件 500 行上限拆分预算

| 端 | 文件 | 职责与操作 | 预估行数 |
| :--- | :--- | :--- | :---: |
| Backend | `ai_database.py` | 幂等加列迁移 `is_favorite` / `favorited_at` / `is_hidden` | ~285 |
| Backend | `models_ai.py` | `AiGoldenPhrase` 新增 3 列 | ~245 |
| Backend | `schemas/ai_phrases.py` | **新建**：好词好句扩展/同步/分面/收藏/移除 Schema | ~120 |
| Backend | `schemas/ai.py` & `schemas/__init__.py` | 重导出保持兼容 | ~370 |
| Backend | `services/ai/phrase_taxonomy.py` | **新建**：7 大受控写法归类映射与词/句形态识别纯函数 | ~140 |
| Backend | `services/ai/phrase_service.py` | **新建**：联表查询、同义词检索、动态分面、收藏/移除与防重跑合并 | ~320 |
| Backend | `services/ai/prompts.py` | 引导新分析优先输出 7 大标准写法分类 | ~195 |
| Backend | `services/ai/analyzer.py` | 改调 `refresh_diary_golden_phrases` 保护收藏与隐藏 | ~445 |
| Backend | `services/ai/material_raw_search.py` | `collect_related_phrases` 过滤 `is_hidden == False` | ~240 |
| Backend | `routers/ai_phrases.py` | **新建**：4 个好词好句路由 | ~140 |
| Backend | `routers/ai_child.py` | 移除旧好词好句路由并 `include_router(ai_phrases.router)` | ~445 |
| Web | `templates/companion_phrases.html` | 顶栏 `🎲` / 统计 / 搜索 / 折叠进阶 / 视图切换与盲盒弹层 | ~150 |
| Web | `static/css/companion_phrases.css` | **新建**：筛选栏、高亮 `<mark>`、归组卡与大字盲盒主题样式 | ~280 |
| Web | `static/js/companion_phrases_lucky.js` | **新建**：灵感盲盒洗牌控制器（防误触 + LIFO ESC） | ~190 |
| Web | `static/js/companion_phrases.js` | 重构：四维联动、高亮、归组、收藏、确认移除与反选 | ~390 |
| Android | `data/local/AiEntities.kt` & `AiDaos.kt` | 实体扩列 + 收藏/删除局部 DAO 方法 | ~160 |
| Android | `data/local/DinoDatabase.kt` | 升至 `version = 21` + 无损 `MIGRATION_20_21` | ~450 |
| Android | `network/AiDtos.kt` & `CompanionApiService.kt` | 零转换同步/分面/收藏/移除 DTO 与 API 方法 | ~320 |
| Android | `data/repository/AiPhraseStore.kt` | **新建**：全量同步、乐观收藏、软删除与离线守卫 | ~160 |
| Android | `data/repository/AiRepository.kt` | 委托 `AiPhraseStore`，移除 100 条截断旧实现 | ~455 |
| Android | `ui/ai/GoldenPhraseFilterEngine.kt` | **新建**：四维分面、近义词匹配高亮、排序、归组与 `LuckyDeck` | ~320 |
| Android | `ui/ai/GoldenPhrasesViewModel.kt` | **新建**：统一 UI 状态、筛选抽屉、盲盒与联网写操作 | ~280 |
| Android | `ui/ai/components/GoldenPhraseCardComponents.kt` | **新建**：单词句卡、按原日记归组卡、高亮正文与主筛选条 | ~340 |
| Android | `ui/ai/components/GoldenPhraseFilterSheet.kt` | **新建**：同窗进阶筛选/排序/视图底部抽屉（无语音岛） | ~220 |
| Android | `ui/ai/components/GoldenPhraseLuckyDialog.kt` | **新建**：同窗大字灵感盲盒弹窗（无语音岛） | ~210 |
| Android | `ui/ai/GoldenPhrasesScreen.kt` | 重构：顶栏常规色 `[🎲][🎛️][🔍]`、按需语音灵动岛、确认移除弹窗 | ~290 |

## Risks / Trade-offs

- **[Risk] 存量 `dinoroar_ai.db` 与 Android Room 升级兼容性** → 后端启动通过 `PRAGMA table_info` 幂等 `ALTER TABLE`；Android 显式编写 `MIGRATION_20_21` 添加带默认值的列，避免破坏性清库。
- **[Risk] 仅挂载 `ai_child.router` 的旧测试或调用方路径失效** → `ai_child.py` 末尾直接 `router.include_router(ai_phrases.router)`，路由 URL 前缀与挂载点 100% 保持不变。
- **[Risk] 极端账号积累数千条好词好句导致 Android 全量同步或内存筛选变慢** → 1000 条纯文本 JSON 约 250~350KB（且开启选择性 GZip 中间件压缩后仅 ~60KB）；Android 侧筛选计算在 `Dispatchers.Default` 异步执行防主线程掉帧。
- **[Risk] 儿童关键词高亮拼接 HTML 引发 XSS** → Web 端严格先执行 `DC.escapeHtml()` 转义文本，再用正则仅对纯安全片段包裹 `<mark class="phrase-hit">`，禁止直接拼接未转义原文。
- **[Risk] 离线状态下孩子尝试收藏/移除导致状态与服务端不一致** → 明确区分读/写边界：筛选、检索、归组、盲盒均可在本地 Room 全量离线瞬时使用；收藏与移除仅在联网时执行，断网拦截并弹出温和提示，接口失败自动回滚乐观状态。
- **[Risk] Android 极简沉浸态语音灵动岛在抽屉或弹窗打开时意外残留或触发录音** → 通过 `visible = isSearchExpanded && !isDrawerOpen && !isFilterSheetOpen && !isLuckyDialogOpen` 单一表达式绑定，任一遮挡层打开或收起搜索框立即隐藏并触发 `cancelSession()`。
- **[Risk] 后端词/句判定与 Android 离线判定出现细微差异** → 后端同步接口直接下发 `canonical_category` 与 `phrase_kind` 作为权威字段，Android 优先读取缓存字段、仅在空值兜底时走镜像纯函数，确保双端一致。

## Migration Plan

1. 部署后端后应用启动自动完成 `ai_golden_phrases` 幂等加列迁移（零停机、无损）。
2. 老版本 Android 客户端仍可继续请求 `GET /api/ai/golden-phrases`（返回字段向后兼容且默认过滤 `is_hidden`）；新版本 Android 升级后经 `MIGRATION_20_21` 无损升级 Room，下次联网自动经 `/sync` 补齐全部字段并突破 100 条截断。
3. 回滚方案：新列均为带默认值的附加列，如需回滚代码可直接切回旧版本，无需回滚数据库结构。


# Proposal

## Why

当前双端（孩子端 Web 与 Android）「好词好句本」页面过于简陋，随着日记和伙伴分析不断积累，暴露出四个突出痛点：
1. **筛选维度残缺且自由分类易碎片化**：后端虽预留 `category` 参数但双端均未接入；提示词对 `category` 未做受控收敛，攒多后会出现大量近义杂牌标签（如“景物描写 / 环境描写 / 画面描写”），孩子无法从头翻到底。
2. **真实出处缺失、视觉与文案不统一**：列表未显示原日记标题与真实日记发生日期（Web 误展示 AI 批改入库日 `created_at`，Android 无日期且缺少一键复制），Android 顶栏仍为亮黄标题，Web 跳转按钮仍残存旧的“去作文素材淘金”，双端身份徽标不一致。
3. **百条截断隐患与死板子串检索**：Android `AiRepository.syncGoldenPhrases()` 写死 `page=1, limit=100`，超出 100 条后的早期积累直接丢失；检索仅做精确子串 `LIKE`，无法命中原日记标题或近义词（如搜“紧张”找不到“忐忑/心跳”），也无命中高亮。
4. **缺乏沉淀与温故抓手**：没有收藏标星、没有移除不喜欢的词句、没有按原日记归组，也没有轻量有趣的随手抽卡温故入口，积累越多越无人回看。

因此需要把「好词好句本」升级为**极简沉浸阅读打底、深度四维联动秒找、支持收藏/移除掌控与 🎲 灵感盲盒温故**的个人表达手账本，同时坚持零大模型重跑盘活存量数据。

## What Changes

- **收藏标星与移除词句（含防重跑合并保护）**
  - `dinoroar_ai.db` 的 `ai_golden_phrases` 表平滑加列 `is_favorite`、`favorited_at`、`is_hidden`（零数据丢失，启动自动幂等迁移）。
  - 支持给喜欢的词句标星收藏（并在顶部「⭐ 我的收藏」一键聚焦），也支持将提取偏离或不喜欢的词句软移除（移除前弹出自定义确认弹窗，明示不影响原日记正文；Web 端严禁原生 `window.confirm`）。
  - 软移除同步在「素材淘金」结果底部的「✨ 以上日记里的好词好句」汇总区中过滤隐藏。
  - 日记重新分析（手动补跑、编辑重跑或管理端旧索引静默升级重跑）时执行智能合并保护：**已收藏词句永不丢失、已移除词句不因重跑再次冒出**（仅原日记本身被删除时随日记清理）。

- **四维深度联动筛选、受控写法归类与近义词检索（零重跑盘活存量）**
  - 后端关联本人未删除 `Log`（标题与真实日记发生日期 `incident_date`）与 `AiEssayMaterial`（受控题材 `themes` 与情绪弧线 `emotion_arcs`），零重跑即可产出四维真实索引。
  - 新增受控 **7 大写法主分类**（`精炼好词` / `画面景物` / `动作神态` / `心理感受` / `修辞比喻` / `对话金句` / `表达润色`），通过同义别名词典自动归并存量自由分类，并在未来新分析提示词中引导优先使用标准分类名；自动识别「短词好词 / 精彩整句」形态。
  - 复用 `services/ai/material_taxonomy.py` 的轻量切词与儿童高频同义词群，检索范围覆盖**词句正文 + 赏析说明 + 分类名 + 原日记标题**，并在卡片正文中对命中词做柔和底色高亮。
  - 仅展示当前账号实际命中 `≥ 1` 条的分类/题材/情绪与实时计数；多维叠加筛选时动态重算联动交集计数，`0` 交集项灰显禁点避免点出死胡同。
  - 支持 3 种排序（`日记时间最新` / `收藏优先` / `最早记录`）与 2 种浏览视图（`卡片视图` ↔ `按原日记归组`）；点击卡片上的分类胶囊可快捷反选筛选同类词句。

- **顶栏 🎲 随手抽一句灵感盲盒大字金句卡**
  - 双端顶栏新增轻巧的 `🎲` 按钮，点击弹出大字手账金句卡（默认贴合当前来源筛选池「收藏 / 原句」或回退「全本」，弹窗顶部支持一键切换 `全本 / ⭐ 收藏 / ✍️ 我的原句` 抽卡池）。
  - 内置防连续重复洗牌队列，支持弹窗内直接收藏/取消收藏、复制、跳原日记及「再抽一句」；Web 端弹窗严格遵循 `mousedown+click` 遮罩防拖拽误触与 `Escape` LIFO 逐层关闭。

- **Android 极简沉浸阅读态、按需语音灵动岛与全量 L3 离线缓存**
  - 顶栏改为常规 `textPrimary` 配色，右侧放置 `[🎲] [🎛️] [🔍]`（有进阶条件时 `🎛️` 亮提示圆点）。
  - 保持**极简沉浸阅读态**：默认隐藏搜索栏与语音灵动岛，仅顶部保留轻盈来源/精选与写法主筛选条，进阶筛选（词/句、原日记题材、情绪、排序、视图）收进同窗底部抽屉。
  - 语音灵动岛显隐策略：常规浏览态、进阶筛选抽屉与 🎲 灵感盲盒弹窗内**一律隐藏语音胶囊**；仅点击顶栏 `🔍` 展开搜索框（且侧滑抽屉与弹窗均关闭）时按需动态浮现 `DinoVoiceIslandOverlay(isSearchField = true)`（自动剥离尾部句号），点击 `✕` 收起搜索框即刻隐藏并调用 `cancelSession()` 终止录音；全程采用同窗 `.navigationBarsPadding().imePadding()` 与列表底距 `≥ 96.dp` 防遮挡。
  - 新增全量同步接口 `GET /api/ai/golden-phrases/sync` 彻底突破 100 条截断；Room 数据库平滑升级 `v20 → v21` 缓存完整字段（仍属 ADR-0003 L3 会话临时区，退登/换号/切服随整库清空），离线 `0ms` 支持全部多维筛选、近义词高亮、归组与盲盒；收藏与移除在联网时乐观更新并回写服务端，断网时拦截并温和提示。

- **双端视觉、文案与交互细节对齐**
  - 统一标题 `✨ 好词好句本`，Web 端跳转按钮去“作文”改为 `🔍 去素材淘金`。
  - 统一身份徽标为 `✍️ 我的原句` 与 `💡 {companionName}示范`，统一真实出处为 `📖《原日记标题》 · YYYY-MM-DD`。
  - 补齐 Android 端一键复制按钮与轻量提示反馈，双端严禁出现生硬的独立 `AI` 字样与浏览器原生弹窗。

### Non-goals

- **不支持手动录入/补录好词好句**（坚持全部好词好句自孩子日记与伙伴点评自然生长，绝不变成新的摘抄作业）。
- 不做独立的“好词好句回收站”页面（移除前通过自定义确认弹窗防手滑误删即可）。
- 不修改核心业务主库 `dinoroar.db` 任何表结构，也不要求重跑存量老日记大模型。
- 孩子端 Web 不接入语音灵动岛。

## Capabilities

### New Capabilities

（无——本次全部需求变更均归属于既有能力边界 `ai-writing-companion-core` 与 `ai-child-experience`。）

### Modified Capabilities

- `ai-writing-companion-core`: 新增好词好句受控写法归类、四维深度联动检索、全量同步、收藏标星、软移除及重跑合并保护要求，并确保停用白名单账号（策略 B）历史只读/整理保权。
- `ai-child-experience`: 新增双端好词好句本深度联动筛选、收藏管理、按原日记归组、顶栏 `🎲` 灵感盲盒、Android 极简沉浸按需语音灵动岛及 Room v21 全量 L3 离线缓存边界要求。

## Impact

- **后端（`backend/app/`）**：`ai_database.py`、`models_ai.py`、`services/ai/prompts.py`、`services/ai/analyzer.py`、`services/ai/material_raw_search.py`；新建 `schemas/ai_phrases.py`（经 `schemas/ai.py` 与 `schemas/__init__.py` 聚合导出）、`services/ai/phrase_taxonomy.py`、`services/ai/phrase_service.py`、`routers/ai_phrases.py`（由 `ai_child.py` 通过 `router.include_router(...)` 挂载以守住 `ai_child.py` `≤ 500` 行红线）。
- **孩子端 Web（`backend/app/templates/` & `static/`）**：重构 `templates/companion_phrases.html`、`static/js/companion_phrases.js`；新建 `static/css/companion_phrases.css` 与 `static/js/companion_phrases_lucky.js`（复用 `base.html` `showCustomConfirm()` 与 `window.DinoCompanion`，单文件 `≤ 500` 行）。
- **Android 客户端（`android/app/src/main/java/com/example/dinoroar/`）**：更新 `data/local/AiEntities.kt`、`data/local/AiDaos.kt`、`data/local/DinoDatabase.kt`（`v20 → v21` 无损迁移）、`network/AiDtos.kt`、`network/CompanionApiService.kt`、`data/repository/AiRepository.kt`（拆分新建 `data/repository/AiPhraseStore.kt` 控行）；新建 `ui/ai/GoldenPhraseFilterEngine.kt`、`ui/ai/GoldenPhrasesViewModel.kt`、`ui/ai/components/GoldenPhraseCardComponents.kt`、`ui/ai/components/GoldenPhraseFilterSheet.kt`、`ui/ai/components/GoldenPhraseLuckyDialog.kt`；重构 `ui/ai/GoldenPhrasesScreen.kt` 并调整 `ui/main/MainScreen.kt`（按需传回调）。
- **文档与测试**：同步更新 `docs/reusable_modules_guide.md`、`docs/android/AI写作助手与作文素材检索对接指南.md`；新增/扩充后端 pytest、静态门禁及 Android JVM 单元测试。


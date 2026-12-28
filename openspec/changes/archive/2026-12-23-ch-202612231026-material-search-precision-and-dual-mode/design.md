# Design

## Context

变更背景、用户痛点与目标范围详见 [proposal.md](./proposal.md)。现有核心约束：
- 正式生产服为玩客云（ARMv7 32 位 / 1GB RAM），不能常驻运行 Embedding 或 SLM 小模型；
- 全仓三端在用手写源码严格遵守单文件物理行数 ≤ 500 行（现有 `backend/app/static/css/companion.css` 已 430 行，`android/.../EssayMaterialSearchScreen.kt` 已 422 行，`backend/app/services/ai/analyzer.py` 已 443 行，`backend/app/services/ai/gateway.py` 已 392 行）；
- Android 端需严格遵循 ADR-0003 三层存储、去“AI”拟人化命名及 `ui/common/voice/` 同窗语音灵动岛 + `.navigationBarsPadding().imePadding()` 防遮挡规范；
- Web 端严禁使用原生 `window.alert/confirm/prompt`，统一使用 `showConfirm()` / `showToast()`。

## Goals / Non-Goals

**Goals:**
- 以「空间换时间 + 零额外模型内存」大幅提升本地素材检索速度与准确度，彻底根绝输入“疲劳”却吐出高分无关日记的缺陷；
- 将素材淘金重构为透明可控的两段式纯图标双按钮交互（「放大镜+字典」秒查 vs「放大镜+机器人」深度分析），支持防连点锁、线路状态感知与离线自动置灰提示；
- 统一双端「素材淘金」文案、Android 侧滑抽屉配色与常驻文本框语音灵动岛常驻可见性，并固化到 `AGENTS.md` 全局约束；
- 提供旧版索引老日记低优先级静默升级重跑通道，并回归验证终身单次阅读蛋能量奖励红线；
- 完成 186 测试服部署与 Android Release APK 构建。

**Non-Goals:**
- 不在服务端或玩客云部署任何本地向量/小语言模型容器；
- 不更改原始日记表 `logs` 结构与只读红线；
- 不执行玩客云正式服多架构镜像推送。

## Decisions

### 决策 1：双层标签架构（「前台受控主标签」+「后台开放扩展检索词库」）
- **选择方案**：在单次大模型双档案调用中，同时约束并产出两层标签：
  1. **前台受控主标签**（防手机筛选胶囊无限膨胀）：
     - `STANDARD_EMOTION_ARCS`（6~8 项）：`跌宕起伏`、`先抑后扬`、`温暖治愈`、`遗憾反思`、`紧张转释然`、`委屈到理解`、`开心得意`、`平静日常`；
     - `STANDARD_THEMES`（8~10 项）：`写人`、`记事`、`校园趣事`、`成长感悟`、`亲情友情`、`克服困难`、`自然观察`、`生活感悟`；
     - Prompt 明确指示大模型优先选用上述受控枚举，后端做映射归一化收敛（未知别名归入最接近项或丢弃至主标签外）。
  2. **后台开放扩展检索词库**（不铺到前端胶囊，专供毫秒级秒搜）：
     - `search_keywords`：10~20 个近义触发词、口语词、情绪/身体感受词（例：“跑800米腿软” → `["疲劳","疲惫","累","喘气","累坏了","没力气","坚持","体育课"]`）；
     - `scenes`：场景地点（操场、教室、家里、楼道、公园等）；
     - `characters`：人物与关键对象（妈妈、同桌、老师、流浪猫等）；
     - `writing_points`：冲突、转折与立意要点词（误会、和解、负责任、突破等）。
- **数据库平滑迁移**（`backend/app/models_ai.py` & `backend/app/ai_database.py`）：
  - `AiEssayMaterial` 新增列：`search_keywords_json`（Text，默认 `"[]"`）、`scenes_json`（Text，默认 `"[]"`）、`characters_json`（Text，默认 `"[]"`）、`writing_points_json`（Text，默认 `"[]"`）、`index_version`（Integer，默认 `1`）。
  - 在 `init_ai_database()` 中新增 `_ensure_ai_schema_migrations(conn)`：查询 `PRAGMA table_info(ai_essay_materials)`，幂等执行 `ALTER TABLE ... ADD COLUMN`，兼容 186 与玩客云存量 `dinoroar_ai.db`，零数据损失。
  - 同步更新 `upsert_material_fts()` 把扩展词库拼接写入 FTS5（保持向后兼容，不将其作为唯一召回源，避免 `unicode61` 中文分词缺陷）。
- **备选方案与取舍**：不引入 `bge-small-zh` 或 `Qwen3-0.6B/1.7B`，因玩客云 ARMv7 32 位 / 1GB RAM 缺乏官方 `onnxruntime` 轮子且极易 OOM；用 4.30 的 35B 大模型在入库阶段离线预展开多维语义词库，比现场跑 0.5B 准度更高且运行时内存增量为 0。

### 决策 2：多字段融合本地检索、中文轻量切词与严格零命中门槛
- 新增独立模块 **`backend/app/services/ai/material_taxonomy.py`**（预计 ~220 行，严守 500 行上限），封装：
  - 受控枚举与归一化映射函数；
  - 轻量儿童日记高频同义词双向词典（纯内存字典 < 10 KB，覆盖“疲劳↔累/疲惫/筋疲力尽/困/辛苦/累坏了/没力气”、开心、难过、害怕、生气、坚持、温暖、吵架、和解、帮助、勇敢等高频词群）；
  - 中文轻量切词器：去标点与常见停用词（如“的/了/故事/经历/一次/关于/写一个/让我/心情”），抽出核心词与 2~3 字有效 n-gram 片段（同时保留原查询整词高权重匹配）；
  - **多字段加权相关性评分器**（同时扫描 `AiEssayMaterial` 与主库未删除 `Log` 原文 `title`、`strip_sticker_tags(content)`、`own_thoughts`）：
    - 标题 / 受控主标签 / `search_keywords` 精确命中权重最高；
    - `scenes` / `characters` / `writing_points` / `event_summary` / `key_details` 次之；
    - 日记正文 / 私密悄悄话命中与同义词扩展命中保底（权重略低于原词精确命中）；
    - **硬门槛**：只要用户输入了非空查询词，仅当 `relevance_score > 0` 才允许进入候选列表并返回 `matched_terms`（最多展示 3~4 个命中词）；0 命中一律淘汰！仅当 `query` 为空且至少勾选了一个受控主标签时，才按主标签筛选后以 `richness_score` + 时间排序。
- **重整 `backend/app/services/ai/material_search.py`**：
  - 接口请求 `AiMaterialSearchRequest` 新增 `mode: Literal["local", "ai"] = "local"`，允许 `query: str = Field(default="", max_length=200)`（在服务层校验至少提供非空 `query` 或 `theme` / `emotion_arc` 之一）；
  - 响应 `AiMaterialSearchResponse` 新增 `search_mode: Literal["local", "ai"]`、`host_online: Optional[bool]`、`host_loaded: Optional[bool]`、`ai_search_available: bool`，并在 `AiMaterialMatchItemDto` 新增 `matched_terms: List[str]`；
  - `mode="local"` 完全不调用 `probe_health`，毫秒级返回；
  - `mode="ai"` 先用增强本地检索筛选候选（最多 15 篇），再调用 Qwen4 精排；修改 `prompts.py` 明确告知模型“若候选均与作文需求无关，请返回 `matches: []` 并在 `writing_tips` 给出换词建议，严禁硬凑无关日记”；**删除**原先 `if not ranked_matches: ranked_matches = local_top` 的错误覆盖逻辑。
  - **单用户并发互斥防重锁**：在 `material_search.py` 维护进程内 `_IN_FLIGHT_AI_SEARCH_USERS: set[int]`（配合 `try/finally` 释放），同用户已有 `mode="ai"` 进行中时立即返回友好提示，防止连点重复打爆 2080Ti。

### 决策 3：探活短缓存与状态暴露
- 修改 `backend/app/services/ai/gateway.py` 与 `worker.py`：
  - 新增进程内共享健康态缓存（按规范化 `base_url` 键值缓存 `timestamp` + 探活结果字典），新增 `probe_health_cached(base_url, ttl_seconds=15.0, timeout=1.2, force_refresh=False)` 与 `record_health_snapshot(base_url, snapshot)`；
  - `worker.py` 每次执行 `probe_health` 后同步调用 `record_health_snapshot` 刷新缓存，避免前端状态查询重复打探；
  - `GET /api/ai/status` 支持 `?refresh_host=true` 参数，并新增返回字段：`ai_search_available: bool`、`host_online: bool`、`host_loaded: bool`、`ai_unavailable_hint: Optional[str]`（动态使用 `companion_name`，严禁暴露生硬“AI”字样，如“小恐龙正在打盹（主机未开），当前可用左侧词库速查”）。

### 决策 4：旧版索引老日记静默升级重跑与终身单次阅读奖励
- `schemas/ai.py`：`BackfillScope = Literal["all", "recent_days", "outdated_index"]`。
- `services/ai/task_queue.py`：`start_admin_backfill()` 当 `scope == "outdated_index"` 时，筛选白名单内未删除且在 `ai_essay_materials` 中 `index_version < 2`（或已有 `AiDiaryFeedback` 但缺 `AiEssayMaterial`）且当前无活跃任务的老日记，以 `PRIORITY_LOW` + `source="admin_backfill"` 静默入队。
- 复用既有双重锁（`analyzer.py` Upsert 保留 `is_read` / `reward_claimed` / `reward_amount` / `reward_request_uuid` + `reward_service.py` 主账本 `request_uuid = "ai_read:{user_id}:{log_uuid}"`），确保一篇日记终身最多奖励 1 次且不发送历史通知；补充专项 pytest 回归用例锁死此红线。

### 决策 5：Android 端视觉统一、纯图标双按钮与语音灵动岛常驻
- **文件行数控制与拆分**：
  - `MainDrawerContent.kt`（~245 行）：改文案 `🔍 素材淘金`；「素材淘金」与「好词好句本」统一 `unselectedTextColor = appColors.textSecondary` 并补齐 `Spacer(modifier = Modifier.height(8.dp))`。
  - `AiDtos.kt` / `CompanionApiService.kt` / `AiRepository.kt`：零转换同步新增字段与 `refreshStatus(refreshHost: Boolean = false)`。
  - `AiSearchViewModel.kt`（~160 行）：进页触发 `refreshStatus(refreshHost = false)`，暴露 `activeSearchMode: String?`（用于锁定双按钮及按钮内转圈）、`lastSearchMode: String?`（用于结果徽标）、`isRefreshingHost: Boolean`、`EMOTION_OPTIONS` / `THEME_OPTIONS` 与后端受控枚举 100% 对齐；协程互斥防止快速连点触发双请求。
  - 新建 **`android/app/src/main/java/com/example/dinoroar/ui/ai/components/MaterialSearchComponents.kt`**（~300 行）：
    - `MaterialDualSearchButtons`：放置于文本框**下方**的两个等宽纯图标按钮（无文本！），左侧组合 `Icons.Default.Search` + `Icons.AutoMirrored.Filled.MenuBook`（`contentDescription = "按标签与词库速查"`），右侧组合 `Icons.Default.Search` + `Icons.Default.SmartToy`（`contentDescription = "深度分析并生成提纲"`）；深度线路不可用时右侧置灰禁用（`enabled = aiAvailable && !isSearching`）并在下方展示一句温和提示；任一查询执行中双按钮同时禁用、正在执行的按钮显示 `CircularProgressIndicator`。
    - `MaterialFilterChipsRow`：受控标准主标签，默认展示前排高频项并支持一键「展开/收起更多」。
    - `SearchModeBadge`：结果区顶部鲜明徽标（字典图标 vs 机器人图标）。
    - `MaterialMatchCard`：渲染标题、摘要、命中词高亮标签（`matchedTerms`）、推荐理由、段落分工与跳过流水账提示。
  - 瘦身 **`EssayMaterialSearchScreen.kt`**（≤ 280 行）：
    - 顶栏标题改为 `🔍 ${uiState.companionName}素材淘金`，标题与返回图标不再使用刺眼亮黄 `neonAmber`（对齐常规页面 `appColors.textPrimary` / `appColors.neonGreen` 风格）；右侧新增轻量线路状态灯图标（点击调用 `refreshHost()`）；
    - **`DinoVoiceIslandOverlay(controller = voiceController, visible = true)`**：因页面顶部常驻搜索文本框，保持全周期常驻可见（不再因失焦或出结果而误隐藏），沿用同窗根 `Box` + `.navigationBarsPadding().imePadding()` 及 `LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 96.dp))` 防软键盘与胶囊遮挡。

### 决策 6：孩子端 Web 与 Vue 3 管理端同步改造（控行数）
- `backend/app/templates/base.html`：侧边栏第 290 行改为 `素材淘金`。
- 样式拆分控制 500 行上限：`backend/app/static/css/companion.css` 已 430 行，新建 **`backend/app/static/css/companion_materials.css`**（~90 行）承载纯图标双查询按钮、线路状态胶囊、渠道徽标与命中词样式，在 `companion_materials.html` 中按需引入。
- `backend/app/templates/companion_materials.html` & `backend/app/static/js/companion_materials.js`：标题改为「素材淘金」、下拉选项严格对齐后端受控主标签、文本框下方部署纯组合图标双按钮（内联简洁 SVG 图标「放大镜+字典」与「放大镜+机器人」，无文字，配 `title` 与 `aria-label`）、进页调用 `/api/ai/status` 控制右侧按钮置灰与温和提示、任一查询中双按钮同时禁用、结果顶部渲染对应渠道图标徽标、支持点击状态徽标 `?refresh_host=true` 刷新探活。
- `frontend/src/api/aiAdmin.ts` & `frontend/src/views/ai/components/AiScheduleBackfillCard.vue`：扩展 `BackfillScope` 增加 `outdated_index`（「补齐/升级旧素材检索词库」），并在自定义 `showConfirm` 确认弹窗中明确告知不弹历史通知、不重复发放阅读蛋能量。

### 决策 7：文件行数预算与复用检查

| 文件 | 变更类型 | 预估行数 | 复用 / 边界说明 |
| :--- | :--- | :--- | :--- |
| `backend/app/services/ai/material_taxonomy.py` | 新增 | ~220 | 集中管理受控主标签、同义词词典、轻量中文切词与评分 |
| `backend/app/services/ai/material_search.py` | 修改 | ~310 | 复用 `material_taxonomy` 与 `gateway.probe_health_cached` |
| `backend/app/services/ai/analyzer.py` | 修改 | ~480 | 严控 < 500 行，必要时将归一化辅助下沉 `material_taxonomy` |
| `backend/app/services/ai/gateway.py` | 修改 | ~440 | 新增轻量健康态共享缓存 |
| `backend/app/services/ai/task_queue.py` | 修改 | ~290 | 扩展 `outdated_index` 补跑筛选 |
| `backend/app/static/css/companion_materials.css` | 新增 | ~90 | 避免 `companion.css`（430 行）逼近/突破 500 行 |
| `android/.../ui/ai/components/MaterialSearchComponents.kt` | 新增 | ~300 | 承载纯图标双按钮、受控筛选、通道徽标与结果卡片 |
| `android/.../ui/ai/EssayMaterialSearchScreen.kt` | 修改 | ~260 | 瘦身为顶层编排 + 常驻 `DinoVoiceIslandOverlay` |

### 决策 8：全局约束与发布流程
- 同步强化 `AGENTS.md` 中的语音灵动岛条款：明确“含常驻自然语言搜索/输入文本框的页面在浏览态与结果态须保持语音灵动岛常驻可见，严禁因搜索完成失焦隐藏”。
- 同步更新 `docs/android/AI写作助手与作文素材检索对接指南.md` 与 `docs/reusable_modules_guide.md`。
- 完成后：
  1. 执行 `.\venv\Scripts\python.exe deploy_186.py` 部署到 186 测试服（不触发阿里云推送）；
  2. 递增 `android/app/build.gradle.kts` 版本（`versionCode`: `35` → `36`，`versionName`: `"1.4.4"` → `"1.4.5"`），执行 `scripts\build_apk.bat release` 构建 Release APK。

## Risks / Trade-offs

- **[Risk] 存量 `dinoroar_ai.db` 升级后，老日记暂缺 `index_version=2` 词库** → 通过主库原文融合检索 + 轻量儿童同义词词典兜底，老日记上线即刻就能搜准“疲劳/累”；随后管理员可在后台一键低优先级静默补跑 `outdated_index` 升级全部老日记。
- **[Risk] 某关键词既不在日记原文里也不在基础同义词词典里时，本地速查可能返回 0 条** → 界面明确提示“暂未找到相关记录”，并在深度线路在线时引导点击右侧「放大镜+机器人」让伙伴语义翻找，绝不强行展示无关高分日记。
- **[Risk] 内网 4.30 主机刚开机加载中或偶发卡顿导致 `/health` 波动** → 短缓存（15s）+ 1.2s 连接超时 + 顶部状态灯支持手动强制刷新重探，且本地速查完全不依赖主机探活。
- **[Risk] `analyzer.py` 原已 443 行，追加扩展词库解析可能接近 500 行上限** → 将新增的扩展词库与受控主标签归一化函数直接放在新建的 `material_taxonomy.py` 中，`analyzer.py` 仅做简洁调用，确保物理行数 < 480 行。
- **[Risk] 纯图标按钮可能让低龄孩子第一次不确定含义** → 图标语义选用最直观的「放大镜+书本/字典」与「放大镜+机器人」，配合结果区相同图标徽标与右侧置灰时的简短提示文案形成闭环认知；Android/Web 分别提供无障碍描述与悬浮 `title`。
- **[Risk] `companion_materials.html` 需与 `companion_nav.js` 协同探测状态** → 复用 `window.DinoCompanion.fetchStatus` 支持传 `forceRefresh` 参数，避免重复请求 `/api/ai/status`。


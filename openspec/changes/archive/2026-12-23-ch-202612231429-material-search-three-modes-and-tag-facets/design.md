# Design

## Context

参见 [proposal.md](./proposal.md) 中的痛点分析。当前「素材淘金」已完成后端三模式接口与 Android 端实机打磨（`v1.4.10`），严守全仓三端 500 行硬上限，并复用 `docs/reusable_modules_guide.md` 中既有底座（`material_taxonomy.py`、`DinoVoiceIslandOverlay`、`ElegantFilterChip`、`MaterialHostStatusAction`、`MaterialSearchFloatingBubble`、`window.DinoCompanion`）。下一阶段聚焦让**孩子端 Web 与 Android 全量体验对齐（除语音灵动岛外）**，确保桌面/平板浏览器与手机端一致清晰、直观、零困惑。

## Goals / Non-Goals

**Goals:**
- **彻底解耦三种心智模型**：按标签找（浏览挑菜 + 多选交集零死胡同）、搜关键词（精准速查 + 未分析日记原文兜底）、描述需求（多行长段 + 深度语义精选与提纲）。
- **双端全量体验对齐（除语音灵动岛外）**：统一视觉高亮对比度、动态标题、拼音首字母标签过滤、弹层细节、输入框清空、命中前缀去重、整卡跳原日记、好词好句归属复制与一体化离线引导。
- **零数据库 Schema 变更**：完全基于现有 `dinoroar_ai.db`（`AiEssayMaterial` v2 扩展字段）与主库 `dinoroar.db`（未删除 `Log`）实时聚合与检索。
- **全端契约零转换对齐**：后端 Pydantic Schema 与 Android `@Serializable` DTO 字段名 1:1 直传。
- **零死代码与严守 500 行上限**：下线旧双按钮与静态 16 胶囊组件，合理拆分共享模块控制每个文件严格 `≤ 500` 行。

**Non-Goals:**
- 不引入外部向量数据库、Elasticsearch 或端侧小模型。
- 不改变管理端配置与脱敏看板，也不修改停用账号策略 B 历史保权逻辑。
- 孩子端 Web 不接入语音灵动岛。

## Decisions

### 1. API 契约扩展（零转换直传 + 向后兼容）

1. **新增分面聚合接口 `POST /api/ai/materials/facets`**
   - 请求 `AiMaterialFacetsRequest`:
     ```json
     {
       "selected_emotion_arcs": [],
       "selected_themes": [],
       "selected_scenes": [],
       "selected_characters": [],
       "selected_keywords": [],
       "tag_query": "",
       "max_keywords": 300
     }
     ```
     （`max_keywords` 范围 `1..500`，默认 `300`，完整承接几百个真实标签。）
   - 响应 `AiMaterialFacetsResponse`:
     ```json
     {
       "total_materials": 42,
       "filtered_count": 5,
       "total_tag_count": 186,
       "total_keywords_count": 148,
       "emotion_arcs": [{"tag": "先抑后扬", "count": 6, "matched_count": 5, "selected": false}],
       "themes": [{"tag": "克服困难", "count": 4, "matched_count": 3, "selected": false}],
       "scenes": [{"tag": "操场", "count": 8, "matched_count": 2, "selected": false}],
       "characters": [{"tag": "妈妈", "count": 11, "matched_count": 1, "selected": false}],
       "keywords": [{"tag": "坚持", "count": 5, "matched_count": 2, "selected": false}]
     }
     ```
   - 规则：
     - 仅统计当前用户未删除日记关联的 `AiEssayMaterial`（通过主库轻量投影 `Log.uuid` 校验 `is_deleted == False`）。
     - `emotion_arcs`、`themes`、`scenes`、`characters` 分别取自对应列；`keywords` 聚合 `search_keywords_json + writing_points_json` 并剔除已归入 `scenes` / `characters` 的重复词（按单篇日记去重计数，防止重复虚增）。
     - 支持 `tag_query` 大小写不敏感子串过滤；按 `(selected desc, matched_count desc, count desc, tag asc)` 排序并按 `max_keywords`（上限 `500`）截断下发 `keywords`，同步返回 `total_tag_count` 与 `total_keywords_count`。
     - 跨组/组内全部采用**严格交集（AND）**语义；计算某标签 `t` 的 `matched_count` 时，先对所有已选标签（若 `t` 已选中则照常计入当前交集）求交集日记集合，再看该集合中含有 `t` 的篇数。

2. **扩展检索接口 `POST /api/ai/materials/search`**
   - 请求 `AiMaterialSearchRequest` 新增字段（旧 `query`、`theme`、`emotion_arc`、`mode` 全部保留兼容）：
     - `query: str = Field(default="", max_length=600)`（由 200 放宽至 600，支撑整段需求描述）
     - `search_kind: Optional[Literal["tags", "keyword", "prompt"]] = None`
     - `emotion_arcs: List[str] = Field(default_factory=list)`
     - `themes: List[str] = Field(default_factory=list)`
     - `scenes: List[str] = Field(default_factory=list)`
     - `characters: List[str] = Field(default_factory=list)`
     - `keywords: List[str] = Field(default_factory=list)`
     - `include_facets: bool = False`（`search_kind="tags"` 时客户端传 `true`，单次往返同时刷新结果列表与联动分面）
   - 语义映射（未显式传 `search_kind` 时按旧 `mode` 回退）：`mode="ai"` → `"prompt"`，`mode="local"` 且无 `query` → `"tags"`，其余 → `"keyword"`。
   - 响应 `AiMaterialSearchResponse` 与 `AiMaterialMatchItemDto` 新增：
     - `AiMaterialMatchItemDto.source_type: Literal["analyzed", "raw_diary"] = "analyzed"`
     - `AiMaterialMatchItemDto.excerpt: str = ""`（`raw_diary` 模式下返回命中关键词附近的简短原文片段，约 60~90 字）
     - `AiMaterialSearchResponse.search_kind: Literal["tags", "keyword", "prompt"] = "keyword"`
     - `AiMaterialSearchResponse.raw_match_count: int = 0`
     - `AiMaterialSearchResponse.facets: Optional[AiMaterialFacetsResponse] = None`

### 2. 未分析日记原文兜底检索（`keyword` 模式）
- 仅在 `search_kind == "keyword"` 且存在有效 `clean_query` 时执行：
  - 先检索已分析 `AiEssayMaterial`（关联主库 `Log` 投影），记录 `analyzed_uuids`。
  - 再对主库 `Log.user_id == user_id AND Log.is_deleted == False AND Log.uuid NOT IN analyzed_uuids` 做轻量投影查询（仅取 `uuid/title/incident_date/content/own_thoughts`，最多扫最近 500 篇防极端大户慢查），复用 `extract_search_terms` 与同义词词典做严格相关性打分（零命中即淘汰）。
  - 合并排序：已分析素材排在前列（`source_type="analyzed"`），随后补充命中的未分析日记（`source_type="raw_diary"`，`richness_grade=""`，`richness_score=0.0`，生成命中词上下文 `excerpt`），并在底部气泡文案中区分提示（例如有原文命中时提示 `找到 X 篇素材（含 Y 篇原文命中）`）。

### 3. 长段需求描述初筛候选池（`prompt` 模式）
- `query` 放宽至 `600` 字；若孩子输入整段需求描述（例如“写一件令我感到意外又温暖的事，重点要有细节描写和心理变化”）：
  - 先用切词与同义词打分选出最多 `15` 篇有命中的已分析素材；
  - 若命中的有效素材不足 `15` 篇（或长句较抽象导致字面词元命中偏少），按「含金量高（`richness_score DESC`）+ 覆盖不同情绪/题材多样性」从该账号已分析池补足候选至最多 `15` 篇交给大模型做深层语义判定；
  - 大模型依然被严格约束“允许诚实返回 `matches: []`”，禁止强行凑无关日记。

### 4. 三端模块拆分边界与 500 行上限预算

| 端 | 文件 | 职责与操作 | 预估行数 |
| :--- | :--- | :--- | :---: |
| Backend | `schemas/ai.py` | 扩展 Facet / Search Schema | ~372 |
| Backend | `services/ai/material_facets.py` | 分面统计、多选交集联动、热门词过滤 | ~246 |
| Backend | `services/ai/material_raw_search.py` | 未分析日记原文兜底检索、摘要截取、共享辅助函数 | ~238 |
| Backend | `services/ai/material_search.py` | 三模式编排与 `prompt` 候选池 | ~341 |
| Backend | `routers/ai_child.py` | 新增 `POST /api/ai/materials/facets` | ~483 |
| Web | `static/js/shared/pinyin_initials.js` | **新建**：浏览器零依赖拼音首字母缩写提取工具（`Intl.Collator` 单例 + 按字缓存） | ~75 |
| Web | `templates/companion_materials.html` | 三 Tab 容器、输入框清空按钮、一体化离线引导卡与模板结构 | ~130 |
| Web | `static/css/companion_materials.css` | 三模式 Tab 高对比统一态、清空按钮、原文卡片、好词好句与气泡样式 | ~210 |
| Web | `static/js/companion_materials_tags.js` | 5 维高频条、首屏零闪烁、全量标签索引弹层（拼音首字母/热门置顶/A~Z 计数/清空/防误触+ESC） | ~430 |
| Web | `static/js/companion_materials.js` | 三模式状态机、动态标题、静默首屏、整卡跳转、好词好句升级与复制气泡 | ~440 |
| Android | `network/AiDtos.kt` & `CompanionApiService.kt` | 新增 5 维 Facets DTO 与接口方法 | ~298 |
| Android | `data/repository/AiRepository.kt` | 新增 `fetchMaterialFacets` 与三模式 `searchMaterials` | ~493 |
| Android | `ui/ai/AiSearchViewModel.kt` | 三模式独立状态、5 维联动分面、抽屉态、防重入锁、气泡与 `notifyCopied` | ~464 |
| Android | `ui/ai/components/MaterialTagFilterPane.kt` | 已选条、轻盈触发条、紧凑高频横滑条与 `全部标签` 入口 | ~247 |
| Android | `ui/ai/components/MaterialTagBrowserSheet.kt` | 复用 `VoiceEnabledBottomSheetOverlay` 同窗抽屉 + `PinyinUtils` 首字母秒滤 + 热门/A~Z 快跳 | ~329 |
| Android | `ui/ai/components/MaterialKeywordSearchPane.kt` | 纯关键词框 + 搜索按钮 + 快捷词 | ~120 |
| Android | `ui/ai/components/MaterialPromptSearchPane.kt` | 600 字多行需求框 + 离线/停用引导 + 示例 | ~169 |
| Android | `ui/ai/components/MaterialSearchComponents.kt` | 渠道徽标、命中卡片（行首单次 `命中：` + 浅色深琥珀对比度）与 `MaterialRelatedPhrasesCard` | ~424 |
| Android | `ui/ai/EssayMaterialSearchScreen.kt` | 三 Tab 统一高对比态、面板编排、差异化语音灵动岛 | ~423 |

### 5. Android 语音灵动岛三模式差异化与海量标签定位策略
- **海量标签定位 UX（数百标签秒定位）**：
  - 主界面（`MaterialTagFilterPane.kt`）不平铺全部标签，仅展示「已选标签条」+「🔍 在 N 个标签中查找」搜索触发条 + 3 条紧凑横滑高频条（情绪 / 题材 / 热门场景词 + `全部标签`）。
  - 全量索引抽屉（`MaterialTagBrowserSheet.kt`）直接复用 `VoiceEnabledBottomSheetOverlay`（`ui/common/voice/VoiceOverlayContainers.kt`）：
    - 顶栏为带清空按钮的「搜标签」输入框 + 结果篇数「查看 X 篇」收起按钮；
    - 第二行提供 5 维分类胶囊（`全部 / 情绪 / 题材 / 场景 / 人物 / 关键词`）与排序切换（`🔥 热门` ↔ `A~Z`）；
    - A~Z 模式下提供快捷字母索引栏（仅展示实际存在的首字母，点击瞬跳对应分组），并复用 `PinyinUtils.getAbbreviation` 支持中文子串与拼音首字母缩写实时过滤；
    - 抽屉内标签流布局预留 `bottom = 88.dp` 滚动留白避让右下角语音胶囊。
- **语音灵动岛三模式差异化控制**：
  - `TAGS` Tab：主界面浏览态隐藏语音胶囊；打开 `MaterialTagBrowserSheet` 时由 `VoiceEnabledBottomSheetOverlay` 同窗挂载 `DinoVoiceIslandOverlay`（`rememberSingleFieldVoiceController("说标签名", isSearchField = true)`，自动去尾部句号），支持开口说标签秒定位；关闭抽屉或切离 Tab 立即隐藏并触发 `cancelSession()`。
  - `KEYWORD` Tab：使用 `rememberSingleFieldVoiceController("搜关键词", isSearchField = true)`，`visible = !isDrawerOpen` 常驻显示。
  - `PROMPT` Tab：使用 `rememberSingleFieldVoiceController("说出你的需求", isSearchField = false)`（保留标点与长句连录），`visible = !isDrawerOpen` 常驻显示。
- 所有模式下底部悬浮查询气泡维持 `bottom = 72.dp`，主结果列表 `contentPadding(bottom = 96.dp)`，软键盘弹出时输入区、抽屉、气泡与语音灵动岛同步上浮避让。

### 6. 孩子端 Web 与 Android 全量对齐设计（除语音灵动岛外）

1. **10 项双端对齐对照表**

| 序号 | 对齐维度 | Android 现状 | Web 待对齐方案 |
| :---: | :--- | :--- | :--- |
| 1 | 动态标题与模式文案 | 顶栏 `🔍 {companionName}素材淘金`；第 3 模式「🦕 描述需求」 | `applyHostStatus()` 动态同步主标题 `🔍 {companionName}素材淘金` 与副标题/按钮伙伴名；全站统一「描述需求」 |
| 2 | 标签拼音首字母过滤 | 复用 `PinyinUtils.getAbbreviation` 支持中文与首字母秒滤 | 新建共享工具 `static/js/shared/pinyin_initials.js`，弹层搜索框同步支持中文子串 + 拼音首字母缩写秒滤 |
| 3 | 全量标签弹层细节 | 标题含总标签数、热门排序已选置顶、A~Z 分组显示计数、清晰关闭 | 弹层标题实时更新 `🏷️ 全部标签（N）`；热门排序 `selected` 置顶；A~Z 分组标题显示 `（数量）`；弹层工具栏/页脚补齐一键「清空」按钮 |
| 4 | 首屏零闪烁与静默加载 | `isLoadingFacets` 期间不闪现空态；首次静默拉取素材不弹干扰气泡 | `tagCtrl` 增加加载中态，首次拉取 `facets` 完成前不闪现“暂无标签”；`executeSearch` 支持 `silentBubble` 参数，首屏自动加载不弹悬浮气泡 |
| 5 | Tab 选中高亮与渠道图标 | 三 Tab 统一淡绿底 + 描边，浅色用深文字；渠道徽标区分标签/书本/机器人 | `.mat-mode-tab.active` 统一使用 `--dino-green` 淡底 + 描边 + `--text-main` 高对比字色；`renderModeBadge` 新增 `TAG_SVG` 区分「标签筛选 / 关键词速查 / 深度精选」 |
| 6 | 输入框一键清空 | 关键词框有清空按钮；长段框支持快速清理重填 | `#materialKeywordInput` 与 `#materialPromptInput` 均补齐快捷清空按钮（有内容时显现，点后清空并重新聚焦、重置字数） |
| 7 | 命中词行首单次前缀 | 行首一次 `命中：` 后接纯词胶囊 | 已对齐 `.companion-hit-label` + 纯词 `.companion-hit-pill`，保持样式与换行整齐一致 |
| 8 | 命中卡片与原文命中态 | 整卡点击打开原日记；仅突出「💎 宝藏素材」与「📝 原文命中」；标签上限 5 个；原文命中含琥珀边框与温和说明 | 整卡可点击跳 `/diary/detail?uuid=...`（内部按钮/链接防冒泡）；评级胶囊仅在 `TREASURE` 或 `raw_diary` 时突出；情绪+题材标签上限 5 个；原文命中卡加琥珀边框与「这篇日记尚未完成深度整理，点击可查看全文」说明 |
| 9 | 好词好句卡片与复制反馈 | 独立可点击子卡片，`✍️ 我的原句` / `💡 伙伴示范` + 出自《原日记》+ 整卡跳原日记 + 复制气泡 | 子卡片整卡可点击直达原日记，保留独立「复制」按钮并防冒泡，复制后复用底部 `#materialSearchBubble`（`local` 2 秒自动收起）保持双端反馈一致 |
| 10 | 离线/停用引导与加载态 | 一体化琥珀描边引导卡 + 快捷切 Tab 按钮；提交按钮执行中旋转指示器 | 将 `#materialHostHint` 与 `#materialPromptFallbackBtns` 合并为一体化引导卡容器；`#materialPromptSubmitBtn` 提交中展示 `.bubble-spin` 旋转指示器并防连点 |

2. **零依赖浏览器拼音首字母方案（`backend/app/static/js/shared/pinyin_initials.js`）**
   - 挂载全局 `window.DinoPinyin.getAbbreviation(text)` 与 `getInitialChar(ch)`。
   - 内部仅初始化一次 `Intl.Collator('zh-Hans-CN')` 单例，结合 23 个一级汉字拼音音序边界（`A`..`Z`，跳过无首字 `I/U/V`），并使用内存 `Map` 按字符缓存映射结果，避免数百个标签每次输入重复比较。
   - 英文字符转大写、数字保留、其他符号忽略，与 Android `PinyinUtils.getAbbreviation` 行为 1:1 对齐；零第三方依赖、体积极小（约 2~3KB），同步登记至 `docs/reusable_modules_guide.md` 供孩子端其他搜索页复用。

3. **亮/暗 12 套 Web 主题对比度保障**
   - 严格复用 `theme_vars.css` 语义变量（`--dino-green`、`--accent-cloudy`、`--text-main`、`--text-muted`、`--card-bg`、`--card-border`），禁止写死纯白/亮黄导致浅色主题看不清。
   - 统一 Tab 选中态采用 `background: rgba(34, 197, 94, 0.14); border: 1px solid rgba(34, 197, 94, 0.45); color: var(--text-main);`（暗色与浅色主题均保证高对比度）；浅色主题下的原文命中与宝藏素材徽标使用高对比深琥珀色（例如 `var(--accent-sunny)` 或深琥珀回退色），大屏网格与窄屏单列响应式自适配。

### 7. 死代码清理清单
- Android：已删除 `MaterialDualSearchButtons` 与 `MaterialFilterChipsRow`。
- Web：已删除静态情绪/题材 `<select>`（`#materialEmotionSelect`、`#materialThemeSelect`）及 `#materialLocalSearchBtn` / `#materialDeepSearchBtn` 双按钮与对应冗余 CSS。

## Risks / Trade-offs

- **[Risk] 孩子日记量增长到数千篇后，`keyword` 原文兜底扫描耗时上升** → Mitigation：限制 `raw_diary` 兜底查询仅投影 5 个文本字段且按时间倒序取最近 `500` 篇未分析日记，配合内存轻量切词控制在数十毫秒内；已分析日记走 `AiEssayMaterial` + `FTS5`。
- **[Risk] `keywords` 数百个标签一次性渲染导致滚动卡顿或屏占过高** → Mitigation：后端按篇数降序返回（`max_keywords` 默认 `300` 上限 `500`）；主界面仅渲染单行横滑高频前排，全部数百标签收纳在 `MaterialTagBrowserSheet` / Web 全量标签弹层中，支持拼音/关键词秒滤。
- **[Risk] 浏览器 `Intl.Collator` 对少数多音字/生僻字归类差异** → Mitigation：汉字原词子串匹配永远优先且并存；拼音首字母作为增强定位能力，遇到冷僻字安全归入 `#` 分组，不影响正常检索。
- **[Risk] 旧版 Android 客户端仍发 `{query, theme, emotion_arc, mode}`** → Mitigation：后端保留全部旧字段并自动映射至 `search_kind`，100% 向后兼容。
- **[Risk] 孩子端可见文件混入生硬“AI”字样** → Mitigation：将全部新增 Web JS/HTML/CSS（含 `pinyin_initials.js`）与 Android `ui/ai/components/*.kt` 纳入 `test_ai_child_web_pages.py` 静态正则门禁自动校验。

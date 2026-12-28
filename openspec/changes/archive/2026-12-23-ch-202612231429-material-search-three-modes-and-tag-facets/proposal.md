# Proposal

## Why

现行「素材淘金」页面把短词搜索、标签筛选与整段作文命题要求全部塞进了同一个单行输入框与 16 个硬编码静态胶囊中，实测暴露出三个突出体验痛点：
1. **静态标签脱离实际日记分布**：页面平铺的 16 个情绪/题材胶囊并非来自当前孩子的真实日记，大量无对应日记的“死标签”让人点完只得到 `0 篇`；未来日记增多时也缺乏按真实篇数排序与行内搜索标签的能力。
2. **标签交互反直觉且容易误杀**：点击胶囊只切换高亮、不触发查询，还会作为隐形 AND 条件叠加到后续关键词搜索中（例如忘取消 `校园趣事` 后搜 `学习` 被误杀成 0 篇）。
3. **搜索与长段描述需求职责混淆、未分析日记无法搜到**：单行文本框不适合输入或口述整段需求描述；同时关键词速查仅覆盖已生成素材档案的日记，导致刚写完的新日记或未开启分析账号的日记无法被搜到。

因此需要将「素材淘金」重构为职责清晰、彼此独立且互不干扰的三模式检索体系，让孩子在「按标签找」「搜关键词」「描述需求」之间一键切换、各司其职；并在完成 Android 实机迭代后，让孩子端 Web 除语音灵动岛外实现全量体验对齐。

## What Changes

将 Android 端与孩子端 Web 的「素材淘金」同步重构为三段式独立检索模式（**零数据库表结构破坏性变更**，保留顶栏主机连通状态图标、底部查询进度/耗时/篇数悬浮气泡以及策略 B 菜单常驻与历史资产只读保权规范）：

- **模式 1：🏷️ 按标签找（5 维真实标签 + 海量快查索引抽屉 + 多选交集联动）**
  - 新增后端动态分面聚合接口 `POST /api/ai/materials/facets`，仅返回当前登录孩子未删除日记中实际命中 `≥ 1` 篇的真实标签与篇数，升级为 **5 维清晰分组**：「情绪弧线」「题材方向」「场景地点」「人物角色」「主题关键词」（关键词单次上限放宽至 `500` 以完整承接数百个标签不截断）。
  - **轻盈主界面**：顶部放置「已选标签条」+ 轻量「🔍 在 N 个标签中查找」触发条 + 紧凑横向高频条（情绪 / 题材 / 热门词 + `全部标签 (N)` 入口），不让几百个标签霸占日记列表空间。
  - **海量标签全部索引抽屉 / 弹层**：支持 5 维分类切换、按「🔥 热门」/「A~Z 字母」排序与快捷字母跳转条、中文子串与拼音首字母缩写（Android 复用 `PinyinUtils`，Web 复用共享工具 `static/js/shared/pinyin_initials.js`）实时秒滤，以及一键「查看匹配日记」；**点击即筛、多选交集联动**，每次增删标签同步重算其余标签交集篇数，交集为 `0` 的标签自动灰显禁点，彻底杜绝点出 0 篇死胡同。
- **模式 2：🔎 搜关键词（纯关键词毫秒速查 + 未分析日记原文兜底）**
  - 独立单行搜索框（不叠加任何隐形标签条件），点击搜索或回车直接毫秒级检索。
  - **优先返回已分析素材，同时兜底命中未分析日记原文**：对当前孩子尚未生成 `AiEssayMaterial` 的未删除日记，复用同一套轻量切词与儿童同义词引擎匹配「标题 + 去贴纸正文 + 私密悄悄话」，并在结果卡片显著标注「📝 原文命中」（不展示虚假评级与提纲），确保刚写完的新日记或未纳入分析的账号也能立刻搜到。
- **模式 3：🦕 描述需求（原“作文要求”更名，多行长段描述 + 深度语义选材与写作提纲）**
  - 统一更名为「描述需求」，覆盖更通用的自然语言素材描述与作文题目需求；配备独立多行大文本框（支持最长 `600` 字）并附带常用灵感示例一键回填。
  - 后端升级 `prompt` 模式初筛策略：面向长段需求描述融合切词命中与十维含金量/时间多样性构建候选池（最多 `15` 篇）交给大模型深层语义精选，严格保留“允许空返回、禁止硬凑无关日记”与单用户并发互斥防重锁。
  - 当深度主机离线、加载中或账号未启用分析时，展示温和拟人化引导卡（严禁生硬“AI”字样）并提供一键跳转「按标签找 / 搜关键词」快捷按钮。
- **孩子端 Web 与 Android 全量体验对齐（除语音灵动岛外）**
  - 双端统一高对比度 Tab 选中态（淡绿底 + 描边，浅色主题深色字防发白）、三渠道独立图标徽标（标签/词库/深度精选）、行首单次 `命中：` 前缀后接纯词胶囊、整卡点击打开原日记、原文命中卡琥珀边框与温和说明。
  - 「✨ 以上日记里的好词好句」汇总区双端对齐：明确标注 `📖 出自《原日记标题》`、区分 `✍️ 我的原句` / `💡 {companionName}示范` 身份徽标与分类赏析，支持整卡直达原日记与一键复制气泡反馈。
  - Web 端进一步补齐：浏览器零依赖拼音首字母搜索标签、弹层动态总标签数与热门已选置顶排序及一键清空、首屏加载零空态闪烁与静默拉取不弹干扰气泡、关键词与长段输入框一键清空、动态伙伴主标题 `🔍 {companionName}素材淘金` 及一体化离线/停用引导卡。
- **语音灵动岛三模式差异化显隐（Android）**
  - **按标签找**：常规浏览高频标签条时隐藏语音胶囊；点击「🔍 在 N 个标签中查找 / 全部标签」打开**同窗全部标签索引抽屉**（直接复用 `VoiceEnabledBottomSheetOverlay` 内置 `DinoVoiceIslandOverlay`，`isSearchField = true`，自动去尾部句号）时立即浮现，支持语音说标签名秒定位；关闭抽屉立即隐藏并调用 `cancelSession()` 终止录音。
  - **搜关键词**：因顶部常驻单行关键词框，语音灵动岛在初始态、输入态与结果浏览态保持常驻可见（`isSearchField = true`，自动去尾部句号）。
  - **描述需求**：因常驻多行需求大框，语音灵动岛保持常驻可见，并切换为多行口述模式（`isSearchField = false`，保留标点与断句方便孩子免提连说整段需求）。
  - 全部模式均采用同窗根布局配合 `.navigationBarsPadding().imePadding()` 与充足列表底距（主列表 `≥ 96.dp`、标签抽屉滚动区 `≥ 88.dp`）防软键盘遮挡，同时与底部查询悬浮气泡错位避让。
- **下线旧版冗余交互（零死代码）**：移除旧版并排无文字双图标查询按钮（`MaterialDualSearchButtons`）、旧版静态硬编码筛选栏（`MaterialFilterChipsRow`）与 Web 端静态情绪/题材下拉框，避免双套逻辑并存。

### Non-goals

- 不改动 `dinoroar_ai.db` 现有表结构与主库 `dinoroar.db` 任何表，不新增外部向量库或端侧小模型。
- 不改变既有单篇日记分析流程、阅读蛋能量奖励规则、管理员脱敏看板统计口径或白名单停用保权策略。
- 孩子端 Web 不接入语音灵动岛（保持桌面/平板键鼠与触控轻量体验），其余视觉与功能体验均与 Android 对齐。

## Capabilities

### New Capabilities

（无——本次全部演进均归属于既有能力边界 `ai-writing-companion-core` 与 `ai-child-experience`。）

### Modified Capabilities

- `ai-writing-companion-core`: 新增动态真实标签分面聚合与多选交集联动要求，并扩展 `作文命题淘金检索与 AI 主机关机降级` 以支持 `search_kind: "tags" | "keyword" | "prompt"`、未分析日记原文兜底检索（`source_type: "raw_diary"`）以及长段 `600` 字需求描述（兼容作文要求）初筛与向后兼容。
- `ai-child-experience`: 重构 `素材淘金三模式检索与动态标签分面（含语音灵动岛与 IME 防遮挡）`，将 Android 与孩子端 Web 统一升级为「按标签找 / 搜关键词 / 描述需求」三模式，并补充好词好句归属跳转复制与孩子端 Web 除语音岛外全量体验对齐要求。

## Impact

- **后端（`backend/app/`）**：`schemas/ai.py`、`routers/ai_child.py`、新增 `services/ai/material_facets.py`、`services/ai/material_raw_search.py`、重构 `services/ai/material_search.py`（严格控制单文件 ≤ 500 行）；新增接口 `POST /api/ai/materials/facets` 并向后兼容扩展 `POST /api/ai/materials/search`。
- **孩子端 Web（`backend/app/templates/` & `static/`）**：新建共享工具 `static/js/shared/pinyin_initials.js`（并在 `docs/reusable_modules_guide.md` 登记），重构 `companion_materials.html`、`companion_materials.css`、`companion_materials_tags.js` 与 `companion_materials.js`（严守 500 行上限、零原生弹窗与零独立 `AI` 字样）。
- **Android 客户端（`android/app/src/main/java/com/example/dinoroar/`）**：更新 `network/AiDtos.kt`、`network/CompanionApiService.kt`、`data/repository/AiRepository.kt`、`ui/ai/AiSearchViewModel.kt`、`ui/ai/EssayMaterialSearchScreen.kt`、`ui/ai/components/MaterialSearchComponents.kt`，拆分新建三模式面板组件（`MaterialTagFilterPane.kt`、`MaterialTagBrowserSheet.kt`、`MaterialKeywordSearchPane.kt`、`MaterialPromptSearchPane.kt`）并清理下线旧双按钮与静态胶囊。
- **文档与测试**：同步更新 `docs/reusable_modules_guide.md`、`docs/android/AI写作助手与作文素材检索对接指南.md` 及后端/Android 自动化测试套件与静态门禁。

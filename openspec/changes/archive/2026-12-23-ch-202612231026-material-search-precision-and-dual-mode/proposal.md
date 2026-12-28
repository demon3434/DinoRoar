# Proposal

## Why

实测发现孩子端「作文素材淘金」存在四类影响体验与准确性的核心问题：

1. **菜单视觉与命名不统一**：Android 侧滑抽屉中「🔍 作文素材淘金」单独使用了黄色（`neonAmber`），「✨ 好词好句本」单独使用了绿色（`neonGreen`）且缺少与其余菜单一致的 `8.dp` 间距；且“作文”二字偏应试、与孩子自由翻找素材的定位不符，Android 标题与孩子端 Web 侧边栏也保留了该字样。
2. **检索慢且结果与输入无关**：当内网 4.30 AI 主机关机时，每次检索都同步等待 `probe_health(timeout=2.5s)` 无缓存超时，导致体感偏慢；同时存在五重检索缺陷——`_score_candidate` 无相关性门槛直接把高分宝藏日记塞进结果、未检索核心主库日记原文（标题/正文/悄悄话）、FTS5 `unicode61` 不支持中文分词、自然语言长句不做切词、在线大模型 Prompt 未允许空匹配且后端在空返回时强行用 `local_top` 回填——导致输入“疲劳”却返回《楼道里的三花小猫》《一块橡皮引发的冷战》等毫不相干日记。
3. **查询交互缺乏透明通道与防连点保护，语音灵动岛被误隐藏**：用户无法一眼区分结果是标签库查询还是大模型分析，也缺乏“离线/未开启时置灰深度按钮”与防连点锁；Android 素材淘金页顶部常驻搜索输入框，却在搜索完成清空焦点后将 `DinoVoiceIslandOverlay` 隐藏，破坏连续语音检索体验。
4. **老日记无法补齐新版扩展检索词库**：现有 Admin 历史补跑会跳过已有 `AiDiaryFeedback` 的老日记，后续增加的多维近义检索词库需要一条低优先级静默升级通道（且严格保证不重发蛋能量、不打扰孩子）。

受限于正式生产服玩客云（ARMv7 32 位 / 1GB 内存），本变更明确**不引入额外本地小模型**（零常驻模型内存负担），采用**「空间换时间」路线**：由 4.30 大模型单次分析时离线预展开受控主标签与多维近义检索词库，配合查询侧轻量儿童高频同义词词典与日记原文融合检索，在玩客云上实现毫秒级精准速查与透明可控的双通道交互。

## What Changes

- **双端菜单与命名视觉统一**：
  - Android 侧滑抽屉将「🔍 作文素材淘金」改为「🔍 素材淘金」，「素材淘金」与「✨ 好词好句本」未选中文字色统一为 `appColors.textSecondary` 并补齐 `8.dp` 间距；Android 素材淘金页标题改为「🔍 {companionName}素材淘金」并同步去亮黄高对比标题配色。
  - 孩子端 Web 侧边栏与 `companion_materials.html` 页面标题同步去掉“作文”二字，统一为「素材淘金」。
- **「空间换时间」受控主标签与多维扩展检索词库（不引入小模型）**：
  - `AiEssayMaterial` 新增后台扩展检索列：`search_keywords_json`、`scenes_json`、`characters_json`、`writing_points_json`、`index_version`（默认 `1`，新版分析写入 `2`），通过启动幂等 `ALTER TABLE` 平滑加列兼容存量库。
  - 情绪弧线与题材大类收敛为前台受控标准枚举（防止未来日记增多后手机端筛选胶囊膨胀至几百个），同时支持后台开放扩展词库承载 10~20 个近义触发词/口语表达/场景/人物/写作要点。
- **两段式精准检索、探活短缓存与并发防重**：
  - 检索接口支持显式 `mode: "local" | "ai"`（向后兼容缺省调用），并返回 `search_mode`、`matched_terms` 与 `host_status`。
  - **`mode="local"`（本地标签词库速查）**：完全跳过 AI 主机探活，毫秒级响应；融合 `AiEssayMaterial`（受控主标签、扩展词库、梗概、细节）与主库未删除 `Log` 原文（标题、去贴纸正文、私密悄悄话），内置中文轻量切词与零内存儿童高频同义词词典；**严格执行相关性门槛**（有查询词时 0 命中日记绝不混入），允许无查询词时仅按受控主标签筛选。
  - **`mode="ai"`（深度分析与提纲）**：Prompt 明确允许无相关素材时返回空 `matches: []`，移除后端“空结果强行回填无关 `local_top`”的缺陷；新增单用户并发互斥防重锁，防止连点打爆 2080Ti。
  - 网关新增短期内存健康态缓存（`probe_health_cached`，并与后台 `worker` 共享快照、支持 `refresh_host` 手动刷新），`GET /api/ai/status` 暴露 `ai_search_available`、`host_online`、`host_loaded`、`ai_unavailable_hint`。
- **双端纯图标双查询按钮与结果通道徽标（Android + 孩子端 Web）**：
  - 在搜索文本框**下方**并排提供两个**纯组合图标按钮（无按钮文字，配无障碍语义与悬浮提示）**：左侧「放大镜 + 字典」触发本地标签词库速查，右侧「放大镜 + 机器人」触发深度分析与提纲。
  - 当检测到深度线路关闭、主机离线或模型加载中时，右侧机器人按钮自动置灰禁用并在下方给出简短温和提示（动态伙伴名，不暴露生硬“AI”字样）；支持点击顶部线路状态灯手动刷新探活。
  - 任一查询执行中同时锁定两个按钮防连点，执行中的按钮显示加载指示器；结果区顶部展示鲜明渠道图标徽标（本地字典图标 vs 机器人图标）。
- **Android 语音灵动岛常驻修复与全局约束补充**：
  - 素材淘金页顶部常驻自然语言搜索文本框，`DinoVoiceIslandOverlay`（`isSearchField = true`）在浏览态与查询结果态保持常驻可见，不再因搜索完成清空焦点而误隐藏，结果列表保留 `≥ 96.dp` 底距配合 `.navigationBarsPadding().imePadding()` 防遮挡；同步强化 `AGENTS.md` 中的语音灵动岛全局约束。
- **Admin 旧版素材索引静默升级重跑与终身单次奖励红线**：
  - 管理端历史补跑新增 `outdated_index` 范围（仅对 `index_version < 2` 的已分析老日记低优先级静默重跑补齐扩展词库）；确认并回归测试重跑保留 `is_read` / `reward_claimed` 且配合主账本 `request_uuid = "ai_read:{user_id}:{log_uuid}"` 确保每篇日记终身最多奖励 1 次蛋能量、静默升级不弹孩子历史通知。
- **Non-goals（明确不做）**：
  - 不在玩客云或服务端引入任何本地 Embedding / SLM 小模型容器（保持 0 MB 额外常驻内存）；
  - 不修改孩子原始日记正文（`logs.title` / `logs.content` / `logs.own_thoughts` 保持绝对不可变）；
  - 不改造无关的好词好句本检索协议与日记详情批改卡结构；
  - 不执行玩客云正式服生产推送（本次完成后仅部署到 186 测试服并打包 Android Release APK）。

## Capabilities

### New Capabilities

（无新增独立能力域，全部增量收敛至既有三个写作伙伴能力规格。）

### Modified Capabilities

- `ai-writing-companion-core`: 扩展 `AiEssayMaterial` 的受控主标签与多维扩展检索词库（`index_version = 2`）及启动平滑迁移；重构检索接口为两段式 `mode="local"|"ai"`、中文轻量切词、儿童高频同义词词典、主库原文融合、严格零命中过滤、允许模型空返回、单用户深度查询并发互斥锁与健康探活短缓存；增加旧版索引老日记静默升级重跑及终身单次阅读奖励幂等约束。
- `ai-child-experience`: 统一 Android 抽屉与双端页面「素材淘金」文案及常规配色；双端上线文本框下方纯图标双查询按钮（「放大镜+字典」/「放大镜+机器人」）、线路不可用置灰提示、防连点锁与结果通道图标徽标；收敛受控主标签筛选胶囊；修复 Android 素材淘金页语音灵动岛在常驻文本框场景下的常驻可见性。
- `ai-admin-console`: 在历史老日记低优先级静默补跑中新增 `outdated_index`（「补齐/升级旧素材词库」）范围，并在确认弹窗中明确不弹历史通知、不重复发放阅读蛋能量。

## Impact

- **后端**：`backend/app/models_ai.py`、`backend/app/ai_database.py`、`backend/app/schemas/ai.py`、`backend/app/services/ai/material_taxonomy.py`（新增）、`backend/app/services/ai/prompts.py`、`backend/app/services/ai/analyzer.py`、`backend/app/services/ai/gateway.py`、`backend/app/services/ai/worker.py`、`backend/app/services/ai/material_search.py`、`backend/app/services/ai/task_queue.py`、`backend/app/routers/ai_child.py`、`backend/app/routers/admin_ai.py`。
- **孩子端 Web**：`backend/app/templates/base.html`、`backend/app/templates/companion_materials.html`、`backend/app/static/js/companion_materials.js`、`backend/app/static/css/companion.css`（必要时拆出 `companion_materials.css` 严守 500 行上限）。
- **Vue 3 管理端**：`frontend/src/api/aiAdmin.ts`、`frontend/src/views/ai/components/AiScheduleBackfillCard.vue`。
- **Android 端**：`MainDrawerContent.kt`、`AiDtos.kt`、`CompanionApiService.kt`、`AiRepository.kt`、`AiSearchViewModel.kt`、`EssayMaterialSearchScreen.kt`、`ui/ai/components/MaterialSearchComponents.kt`（新增）、`android/app/build.gradle.kts`（递增版本生成 Release APK）。
- **文档与规范**：`AGENTS.md`（补充常驻文本框页面语音灵动岛常驻约束）、`docs/android/AI写作助手与作文素材检索对接指南.md`、`docs/reusable_modules_guide.md`。
- **API 兼容性**：新增字段均为可选或带默认值，保留旧客户端缺省参数兼容性；不涉及任何数据库破坏性变更，所有新列均幂等平滑添加。
- **验证与交付**：后端 pytest 单测/集成测试、Vue 管理端 `npm run build`、Android 单元测试、部署至 186 测试服（`.\venv\Scripts\python.exe deploy_186.py`）与构建 Android Release APK（`scripts\build_apk.bat release`）。


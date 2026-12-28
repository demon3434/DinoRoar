## Why

当前管理端「🔌 连接与密钥」页面虽然已经具备基础的服务器 JSON 模型模板库，但实际操作心智混乱且关键能力缺失：

1. **无法直接修改任意模型模板**：模板卡片只有「试连 / 切换加载 / 删除」，没有任何「编辑 / 复制 / 重命名 / 导入 / 导出」入口；想改一个**未激活**的模板参数（如修改 `qwen4` 备注、端口或温度下限），必须先冒着打断线上的风险切换加载它，再到下方表单修改并点「更新当前模板」，且即便如此也无法修改模板显示名称、备注、文件名、清空模板密钥或编辑调度/预算参数。
2. **双表单心智割裂、按钮过多且语义重叠**：上半部分「模板库卡片」与下半部分「当前运行态表单」同时堆叠，页面上同时出现「将当前配置存为模板」「另存为模板」「更新当前模板」「仅保存当前运行配置」4 个相似按钮，管理员改完表单点「更新当前模板」后线上却未生效，极易误判或制造运行态与模板文件的长期分裂。
3. **全局业务配置与模型参数混杂**：与具体模型无关的「启用写作伙伴总开关」「写作伙伴展示名称」和具体模型连接参数（Base URL、API Key、Model ID、视觉、推理适配）混在同一表单里。
4. **模型参数被割裂在两个 Tab**：一个 `.json` 模板实际包含 `max_tokens`、`request_timeout_seconds`、`max_concurrency`、`normal_cooldown_seconds`、`backfill_cooldown_seconds`、`offline_probe_interval_seconds` 等 6 个字段，但「连接与密钥」页既看不到也改不了；一旦在「⚙️ 调度与补跑」页调整了其中一项，模型页就会出现原因不明的「运行态有未同步修改」黄标。
5. **缺少新建空白模板、安全克隆、草稿隔离试连、导入/导出脱敏 JSON 与字段级差异对比/一键同步还原能力**。
6. **在 20+ 模型规模下界面拥挤且难定位**：纯 2 列大卡片展示 20 多个模型会产生 10+ 行高卡片与 120+ 个平铺按钮，缺少搜索/筛选/按主机过滤/常用置顶与顶部快速切换，主力模型容易被实验模型淹没。

本变更旨在承接并替代前序 `ch-202612271857-ai-model-profiles-and-inference-adaptation` 中的旧双表单界面约定，将「连接与密钥」彻底重构为以**模型模板为第一公民（Profile-First）**、且可清爽承载 **20+ 模型快速定位**的「🔌 模型与连接」单源工作台，补齐模型模板全生命周期管理闭环。

## What Changes

- **重构前端 Tab 为「🔌 模型与连接」（Profile-First 单源工作台，清爽适配 20+ 模型）**：
  - **顶部独立全局服务与生效摘要栏（`AiGlobalServiceBar.vue`）**：左区仅管理全局业务配置（「启用写作伙伴总开关」「写作伙伴展示名称」），独立保存，与模型切换彻底解耦；右区只读展示当前生效模型摘要、主机在线状态、快捷「试连 / 编辑 / 归档为模板」入口，以及**「⚡ 快速切换」可搜索选择器**（无需翻列表即可搜关键字快速切换目标模型）；当运行态与激活模板存在漂移时，清晰展示**字段级脱敏差异对比清单**，并提供「⬆️ 同步写回模板」与「↩️ 按模板还原」一键操作。
  - **主体模板库升级（拆分为 `AiModelProfilesToolbar.vue` + `AiModelProfilesCard.vue`）**：
    - 顶栏与单行筛选工具栏：提供「🔄 刷新」「📥 导入 JSON」「➕ 新建模板」、**即时搜索框**（同时匹配名称/文件名/Model ID/Base URL/备注/标签）、**快捷筛选胶囊**（`全部` / `⭐ 常用` / `📷 支持看图` / `📝 仅纯文本`）、**按 `Base URL` 自动提取主机筛选下拉**以及 **`☰ 列表 / ⊞ 卡片` 视图切换**（**默认紧凑清单视图**，一屏可见 8~10 项）。
    - 固定排序：`当前生效` → `⭐ 常用置顶` → `最近更新`，确保高频主力模型永不被实验模型淹没。
    - 克制操作区：默认列表与卡片仅显式露出高频操作 **`⚡ 切换启用 / ✓ 生效中`、`✏️ 编辑`、`🔌 试连`**（以及行内 `⭐` 一键置顶），将低频的 **`📋 复制`、`📤 导出（脱敏）`、`↻ 重新加载`、`🗑️ 删除`** 收进 **`⋯ 更多`** 浮层，整页按钮数量大幅下降 60%+，支持直接编辑任意已激活或未激活模板，不再强制先切换。
  - **统一全功能模板编辑器弹窗（新建 `AiModelProfileEditorModal.vue`，复用 `BaseModal.vue`）**：合并新建 / 编辑 / 复制 / 导入 / 归档运行态 5 种入口，按 4 个清晰区块收齐全部 **16 项模型参数**及可选管理元数据（`pinned` 常用置顶、`tags` 短标签如“主力/实验/云端”）；连接与鉴权区块含独立「清空模板密钥」开关；内置「🔌 试连当前草稿」（不落盘、不串线上其他模型 Key）；底部提供语义清晰的双出口（编辑已激活项：主按钮「保存并立即生效」+ 次按钮「仅更新模板」；新建/未激活项：「保存模板」+「保存并切换启用」）。
  - **导入 JSON 弹层（新建 `AiModelProfileImportModal.vue`，复用 `BaseModal.vue`）**：支持选择本地 `.json` 文件或直接粘贴 JSON 文本，校验解析并剥离危险字段后载入统一编辑器核对与试连，再由管理员确认保存；导出功能统一生成 `api_key` 置空的脱敏 `.json` 文件下载。
  - **零死代码清理**：下线并物理删除废弃的 `AiConnectionCard.vue` 与 `AiModelProfileSaveModal.vue`；同步更新 `AiScheduleBackfillCard.vue` 中的跳转引导文案与保存后跨 Tab 刷新联动。
- **后端模块拆分与模板全生命周期 API 增强**：
  - 将原 `model_profile_service.py`（451 行）拆分为存储校验工具模块 `model_profile_storage.py` 与业务编排模块 `model_profile_service.py`，确保全部文件严格 `≤ 500` 行。
  - **JSON 模板向后兼容新增可选管理元数据**：`pinned: bool`（默认 `false`）与 `tags: List[str]`（默认 `[]`，上限 8 个且每项 `≤ 16` 字符）；该两项仅用于管理端置顶、搜索与筛选，**不计入** `active_profile_modified` / `active_profile_diff` 运行态漂移判定；列表返回默认按 `当前生效 → pinned=true → updated_at 倒序` 排序。
  - 新增 `PATCH /api/admin/ai/model-profiles/{profile_key}/pin`：一键切换模板 `pinned` 常用置顶状态（绝不改动 API Key 或运行态配置）。
  - 新增 `PUT /api/admin/ai/model-profiles/{profile_key}`：支持编辑任意已激活/未激活模板全部 16 项参数、名称备注与 `pinned`/`tags`、可选 `new_profile_key` 安全重命名（冲突返回 `409`，重命名当前激活模板时同步更新 `active_profile_key`）、支持 `clear_api_key` 与 `apply_immediately` 原子生效。
  - 新增 `POST /api/admin/ai/model-profiles/test-draft`：支持未保存编辑器草稿的隔离试连（优先使用草稿内输入的新 Key，勾选清空则用空 Key，留空且提供 `source_profile_key` 时仅回退该来源模板自身密钥，**严禁**借用当前线上其他模型的 API Key）。
  - 扩展 `POST /api/admin/ai/model-profiles`：新增 `copy_api_key_from`（服务端侧安全克隆来源模板真实密钥，前端零接触明文）、`apply_immediately`（保存后直接原子启用）以及可选 `pinned`/`tags`。
  - 扩展 `GET /api/admin/ai/model-profiles`：新增脱敏字段级差异列表 `active_profile_diff`（包含字段键、中文标签、模板值摘要与运行态值摘要，密钥仅展示脱敏掩码或变化说明）。
- **保持向后兼容与零新增依赖**：保留既有 `GET`/`POST`/`POST /{key}/activate`/`POST /{key}/test`/`DELETE /{key}` 路由与 `/api/admin/ai/config` 接口兼容，不改动数据库表结构，不新增第三方依赖。

### Non-goals

- 不改动 `dinoroar_ai.db` 与 `dinoroar.db` 表结构（复用既有字段）。
- 不涉及孩子端 Web 与 Android 客户端任何改动（因此无需接入语音灵动岛，也无需新增 `docs/android/` 文档）。
- 不在仓库或初始化代码中硬编码任何个人内网模型、IP 或 API Key。
- 不在本变更中支持多模型同时并发激活（维持单当前激活模型 + 多模板秒切架构）。

## Capabilities

### New Capabilities

（无——本变更完全归属于既有 `ai-admin-console` 能力域。）

### Modified Capabilities

- `ai-admin-console`: 扩展并细化管理端「模型与连接」单源模板优先工作台、全功能 16 字段模板编辑器、字段级差异对比与同步还原、以及模板编辑/重命名/安全克隆/草稿隔离试连/导入导出脱敏 JSON 的全生命周期接口规范。

## Impact

- **后端**：
  - 新增 `backend/app/services/ai/model_profile_storage.py`
  - 修改 `backend/app/services/ai/model_profile_service.py`
  - 修改 `backend/app/schemas/ai_model_profiles.py` 与 `backend/app/schemas/__init__.py`
  - 修改 `backend/app/routers/admin_ai_profiles.py`
  - 扩展测试 `backend/tests/test_ai_model_profiles.py`
- **前端**：
  - 新增 `frontend/src/utils/aiModelProfileForm.ts`
  - 新增 `frontend/src/views/ai/components/AiGlobalServiceBar.vue`
  - 新增 `frontend/src/views/ai/components/AiModelProfileQuickSwitch.vue`
  - 新增 `frontend/src/views/ai/components/AiModelProfilesToolbar.vue`
  - 新增 `frontend/src/views/ai/components/AiModelProfileEditorModal.vue`
  - 新增 `frontend/src/views/ai/components/AiModelProfileImportModal.vue`
  - 重写 `frontend/src/views/ai/components/AiModelProfilesCard.vue`
  - 调整 `frontend/src/api/aiModelProfiles.ts`、`frontend/src/views/ai/components/AiInferenceAdaptFields.vue`、`frontend/src/views/ai/AiAssistantView.vue`、`frontend/src/views/ai/components/AiScheduleBackfillCard.vue`
  - 删除死代码 `frontend/src/views/ai/components/AiConnectionCard.vue`、`frontend/src/views/ai/components/AiModelProfileSaveModal.vue`
- **文档**：
  - 同步更新 `docs/reusable_modules_guide.md`
- **安全与部署**：不修改服务器持久化目录 `{DATA_DIR}/ai_model_profiles/*.json` 的现有文件格式（`schema_version: 1` 完全兼容已导入的 `qwen38-zh-writing-8081.json` 与 `strata-qwen4-35b-8080.json`）；默认测试验证仅面向 186 测试服。


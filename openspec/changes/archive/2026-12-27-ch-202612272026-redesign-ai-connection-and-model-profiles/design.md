## Context

动机与痛点分析见 [proposal.md](./proposal.md)，外部可观察行为契约见 [specs/ai-admin-console/spec.md](./specs/ai-admin-console/spec.md)。

当前代码基线状态：
- 后端：`backend/app/services/ai/model_profile_service.py`（451 行）已实现目录解析、路径安全校验、原子写盘、规范化、脱敏列表、保存（POST）、切换（activate）、隔离试连（test）与删除（delete），接近 500 行硬上限；路由位于 `backend/app/routers/admin_ai_profiles.py`（84 行）；Schema 位于 `backend/app/schemas/ai_model_profiles.py`（81 行）。
- 前端：`frontend/src/views/ai/AiAssistantView.vue` 的「🔌 连接与密钥」Tab 同时挂载 `AiModelProfilesCard.vue`（282 行）与 `AiConnectionCard.vue`（482 行），另有 `AiModelProfileSaveModal.vue`（241 行）与 `AiInferenceAdaptFields.vue`（94 行）。
- 既有数据兼容性：186 测试服 `/workspace/data/ai_model_profiles/` 下已存有 `qwen38-zh-writing-8081.json` 与 `strata-qwen4-35b-8080.json`（均为 `schema_version: 1`），本设计完全兼容既有 JSON 格式，无需迁移数据库或磁盘模板文件。
- 复用底座（查自 `docs/reusable_modules_guide.md`）：管理端复用 `BaseModal.vue`、`showConfirm()`、`showToast()`、`apiClient`、`triggerBlobDownload`（`utils/download.ts`）、`formatDateTime`（`utils/format.ts`）；后端复用 `Depends(get_current_admin)`、`mask_api_key`、`run_connection_test`、`clear_health_cache` 与 `notify_ai_worker`。

## Goals / Non-Goals

**Goals:**
- 建立单一清晰的心智模型（**Profile-First 模板优先**）：模型参数只在模板编辑器内维护，全局业务开关只在顶部栏维护，调度页仍保留高频运行时微调但通过字段级差异对比条形成闭环。
- 补齐模板全生命周期：新建空白模板、直接编辑任意（含未激活）模板全部 16 项参数、可选重命名、服务端安全克隆密钥、草稿隔离试连、导出脱敏 JSON、导入 JSON（文件/粘贴）校验载入、差异同步与还原。
- 严守 500 行上限与零死代码红线：拆分后端存储模块，彻底移除旧 `AiConnectionCard.vue` 与 `AiModelProfileSaveModal.vue`。

**Non-Goals:**
- 不修改 SQLite 表结构，不引入任何新第三方依赖。
- 不改变「单模型运行态 + 多模板切换」的服务端调度模型。
- 不涉及孩子端 Web 或 Android 端（无 Android 输入框改动，无需接入语音灵动岛）。

## Decisions

### 决策 1：采用「Profile-First 单源模板工作台 + 全局开关分离」取代旧双表单
- **原因**：旧版将「模板库」与「运行态大表单」并排堆叠，造成两个可编辑入口和 4 个语义相近按钮，管理员极易分不清「改了谁、线上到底用没用」。
- **方案**：
  - Tab 改名为「🔌 模型与连接」；
  - 顶部 `AiGlobalServiceBar.vue` 左侧只管 `enabled` 与 `companion_name`（独立调用 `updateAdminAiConfig`），右侧只读显示当前生效模型摘要 + 漂移差异对比条（有差异时显示「⬆️ 同步写回模板」「↩️ 按模板还原」；无绑定模板时显示「📥 归档当前运行态为模板」）；
  - 下方 `AiModelProfilesCard.vue` 作为唯一主体，所有模型参数的创建/编辑/复制/导入都在统一的 `AiModelProfileEditorModal.vue` 内完成。
- **备选方案及放弃原因**：若保留底部运行态表单并只在卡片上加「编辑」，页面仍存在两套大表单与两套保存按钮，无法消除心智混乱。

### 决策 2：后端拆分为 `model_profile_storage.py` 与 `model_profile_service.py`
- **原因**：`model_profile_service.py` 已达 451 行，继续加入编辑重命名、克隆密钥、草稿试连与差异计算必然突破 500 行硬上限。
- **方案**：
  - 新建 `backend/app/services/ai/model_profile_storage.py`（预估 ~220 行）：收敛纯存储/校验/序列化底座——`SCHEMA_VERSION`、`STORAGE_HINT`、`PROFILE_DIFF_LABELS`、`get_model_profiles_dir`、`validate_profile_key`、`resolve_profile_path`、`atomic_write_json`、`read_profile_file`、`canonical_fields_from_cfg`、`canonical_fields_from_raw`、`serialize_profile_dto`、`compute_profile_diff`。
  - 重构 `backend/app/services/ai/model_profile_service.py`（预估 ~330 行）：负责业务编排——`list_model_profiles`、`save_model_profile`、`update_model_profile`、`activate_model_profile`、`test_model_profile_connection`、`test_model_profile_draft`、`delete_model_profile`，并在模块顶层 re-export `get_model_profiles_dir`、`validate_profile_key` 保持既有调用方/测试向后兼容。
- **备选方案及放弃原因**：在单文件内压缩空行或缩减校验逻辑会降低可读性并违背 `AGENTS.md` 解耦规范。

### 决策 3：FastAPI 路由声明顺序约束
- `POST /api/admin/ai/model-profiles/test-draft` **必须**声明在 `POST /api/admin/ai/model-profiles/{profile_key}/test` 与其他带路径参数的路由之前（虽然段数不同无直接冲突，仍显式前置 static path 符合 FastAPI 最佳实践并消除歧义）。
- 编辑路由统一使用 `PUT /api/admin/ai/model-profiles/{profile_key}`；所有路由继续强制 `admin: User = Depends(get_current_admin)`。

### 决策 4：密钥安全与零明文流转矩阵

| 场景 | 前端传入密钥行为 | 服务端密钥解析规则 | 返回给前端 |
| :--- | :--- | :--- | :--- |
| 新建空白模板 | 可选填 `api_key` | 有输入则写入；留空则按 `inherit_current_api_key`（空白新建默认 `false`）写入空串或当前线上密钥 | 仅 `has_api_key` + `api_key_masked` |
| 编辑模板（含重命名） | 留空 = 保持不变；输入新值 = 覆盖；勾选 `clear_api_key = true` = 清空 | `clear_api_key` > 非空 `api_key` > 原模板 `api_key` | 仅脱敏掩码 |
| 复制（克隆）模板 | 传 `copy_api_key_from: "<源key>"`，留空 `api_key` | `clear_api_key` > 非空 `api_key` > 来源模板真实 `api_key`（来源不存在返 `404`、损坏返 `400`） | 仅脱敏掩码 |
| 归档当前运行态 | 传 `from_current_config: true` | 直接读取 `cfg.api_key` | 仅脱敏掩码 |
| 草稿隔离试连 `test-draft` | 可选 `api_key`、`clear_api_key`、`source_profile_key` | `clear_api_key` → `""`；非空 `api_key` → 新值；有 `source_profile_key` → 仅读该模板密钥（不存在/损坏返 `404`/`400`）；否则 `""`（**绝不回退线上其他模型 Key**） | 仅连通性结果，不回传 Key |
| 差异对比 `active_profile_diff` | 无 | 逐项对比 `_canonical_fields_from_raw` 与 `_canonical_fields_from_cfg`；`api_key` 仅输出掩码（如 `sk-str***LSfZ` 或 `（未配置）`） | 仅脱敏字符串 |
| 导出 JSON | 无（前端基于 DTO 构建） | 不调用明文接口 | `.json` 下载，`api_key` 强制 `""` |

### 决策 5：重命名原子性与激活标记一致性
- 执行顺序：
  1. 校验原文件 `old_key` 存在（不存在返 `404`）；若 `new_profile_key` 经 `validate_profile_key` 规范化后与 `old_key` 不同：
  2. 检查目标 `new_key.json` 是否存在（存在立即返 `409`，不修改旧文件）；
  3. 对新路径执行 `atomic_write_json`（同目录临时文件 + `fsync` + `os.replace` + 非 Windows `chmod 0600`）；
  4. 新文件落盘成功后再 `old_target.unlink()`；
  5. 若 `cfg.active_profile_key == old_key`（且未同时 `apply_immediately`），同步更新 `cfg.active_profile_key = new_key` 并提交 DB；
  6. 若 `payload.apply_immediately == true`，复用同一份内部激活辅助函数 `_apply_canon_to_cfg(cfg, key, canon)` 原子更新全部运行态字段、提交 DB、`clear_health_cache()` 并由路由调用 `notify_ai_worker()`。

### 决策 6：管理元数据（`pinned` / `tags`）与运行态漂移彻底解耦
- **原因**：在 20+ 模型场景下，管理员会高频点击 `⭐ 常用` 置顶或补充短标签（如 `主力`、`实验`、`云端`）。如果这两项混入运行态规范化比对（`_canonical_fields_from_raw`），会导致每次点星标都误报「运行态有未同步修改」。
- **方案**：
  - `pinned: bool`（默认 `false`）与 `tags: List[str]`（默认 `[]`，自动去重、裁剪、限制最多 8 项且每项 `≤ 16` 字符）仅保存在模板 JSON 顶层，不纳入 `_canonical_fields_from_cfg` 与 `compute_profile_diff`；
  - 新增轻量端点 `PATCH /api/admin/ai/model-profiles/{profile_key}/pin` 仅修改目标文件 `pinned` 字段（原子写盘保留原有全部字段与 API Key），不触碰数据库与调度器；
  - 列表返回固定按 `(is_active desc, pinned desc, updated_at desc, profile_key asc)` 排序（损坏文件置尾）。

### 决策 7：20+ 模型高密度紧凑清单、`⋯ 更多` 浮层与顶部快速切换
- **原因**：纯 2 列大卡片在 20+ 模型下高度失控且满屏 120+ 个按钮；无搜索与按主机筛选难以定位节点。
- **方案**：
  - 默认展示 **紧凑清单视图**（4 列 CSS Grid：`标识/⭐/标签` | `Model ID + host:port + 密钥状态` | `3 项精简能力胶囊` | `启用 / 编辑 / 试连 / ⋯`），每行高约 56~68px，一屏稳定呈现 8~10 项；保留 `☰ 列表 / ⊞ 卡片` 切换（仅存前端组件状态或 `localStorage`）；
  - `⋯ 更多` 浮层采用固定/自适应定位或非裁剪容器渲染（严禁被 `overflow: hidden` 截断），同时绑定点击外部关闭与 `useModalStack` / `Escape` 优先关闭自身（避免误关父级弹层）；
  - 顶部 `AiModelProfileQuickSwitch.vue` 复用 `BaseModal.vue` 或轻下拉浮层（点击 `⚡ 快速切换` 打开，含搜索框与 `生效中 → ⭐ 常用 → 最近更新` 排序），选中后统一走既有 `showConfirm` 切换确认逻辑。

### 决策 8：前端组件拆分与 500 行预算

| 文件路径 | 职责说明 | 预估行数 |
| :--- | :--- | :---: |
| `frontend/src/api/aiModelProfiles.ts` | 新增 `AiModelProfileDiffItem`、`updateAdminAiModelProfile`、`toggleAdminAiModelProfilePin`、`testAdminAiModelProfileDraft`、扩展 `SavePayload`/`Dto`（含 `pinned`/`tags`） | ~185 |
| `frontend/src/utils/aiModelProfileForm.ts` | 表单草稿默认值/回填、16 项字段与 `tags` 校验、Host 提取（用于按主机筛选）、搜索匹配、导入 JSON 解析校验、脱敏 JSON 导出下载（复用 `triggerBlobDownload`） | ~260 |
| `frontend/src/views/ai/components/AiGlobalServiceBar.vue` | 顶部双栏：左「全局服务开关与昵称」独立保存 + 右「当前生效模型摘要、快速切换入口、差异对比清单、同步写回/按模板还原/归档」 | ~290 |
| `frontend/src/views/ai/components/AiModelProfileQuickSwitch.vue` | 顶部「⚡ 快速切换」可搜索选择浮层（匹配名称/Model ID/URL/标签，按生效→星标→最近更新排序） | ~160 |
| `frontend/src/views/ai/components/AiModelProfilesToolbar.vue` | 模板库单行筛选工具栏：即时搜索框、快捷筛选胶囊（全部/常用/支持看图/仅纯文本）、自动提取主机下拉、`☰ 列表 / ⊞ 卡片` 切换 | ~160 |
| `frontend/src/views/ai/components/AiModelProfilesCard.vue` | 模板库主体：顶栏（刷新/导入/新建）+ 挂载 `Toolbar` + 默认紧凑清单 / 可切卡片双视图、`⭐` 置顶、`⋯ 更多` 浮层与行内试连结果条 | ~360 |
| `frontend/src/views/ai/components/AiModelProfileEditorModal.vue` | 统一全功能 4 分组弹窗（`BaseModal.vue`）：新建/编辑/复制/导入/归档 5 模式、含 `pinned`/`tags`、内置草稿试连、双保存出口、可选重命名、清空密钥勾选 | ~430 |
| `frontend/src/views/ai/components/AiModelProfileImportModal.vue` | 导入 JSON 弹窗（`BaseModal.vue`）：选本地 `.json` 文件或粘贴文本 → 校验预览 → 载入编辑器 | ~180 |
| `frontend/src/views/ai/components/AiInferenceAdaptFields.vue` | 既有复用组件，支持可选 `disabled` 与紧凑弹窗排布 | ~110 |
| `frontend/src/views/ai/AiAssistantView.vue` | Tab 改为「🔌 模型与连接」，协调顶部栏、模板库、编辑器、导入弹层与调度页保存后刷新 | ~320 |
| `frontend/src/views/ai/components/AiScheduleBackfillCard.vue` | 仅更新提示文案（`🔌 模型与连接`）与增加说明：调整参数后仅影响运行态，可在模型页一键同步回模板 | ~370 |
| **删除** `AiConnectionCard.vue`、`AiModelProfileSaveModal.vue` | 零引用废弃旧组件清理 | 0（已删） |

### 决策 9：导入导出 JSON 的用户体验与安全边界
- 导出直接用前端已持有的脱敏 DTO 生成标准 `schema_version: 1` JSON（`api_key: ""`）并通过 `utils/download.ts` 的 `triggerBlobDownload` 下载，避免为了导出而新增多余后端下载端点，同时从物理上杜绝明文 Key 被导出误发到群聊或提交 Git。
- 导入仅负责客户端解析与白名单字段提取（丢弃未知危险键、校验数据类型），不自动写盘也不自动激活，一律先进入 `AiModelProfileEditorModal` 由管理员核对地址/密钥/推理参数并可试连后才保存。

### 决策 10：实时调用追踪与安全排空自动切换（`runtime_guard.py`）
- **原因**：原 `activate` 直接覆写运行态配置并清健康缓存，若恰好有日记分析 / 看图互动 / 素材淘金正在调用模型，容易引起前后状态不一致或误打断。
- **方案**：
  - 新建纯内存线程安全模块 `backend/app/services/ai/runtime_guard.py`（`threading.RLock()`，重启自动归零零脏锁）；
  - 在 `worker.py`（含 `probe_health` 后二次防竞态检测）、`photo_play_service.py`、`material_search.py` 3 处真实业务调用点接入 `track_model_call(...)` 与 `is_switch_draining()` 关闸；管理员连通自检 `health_test` 不纳入阻断；
  - 双源兜底结合 `AiTask.status == "running"`，防止进程外或异常窗口漏报；
  - `strict` 遇忙返 HTTP `409`（`detail.code = "MODEL_BUSY"`、`detail.msg` 对齐 `apiClient.ts`）；`queue` 登记 `_PENDING_SWITCH`，在最后一笔调用退出及 Worker `draining` 巡检双保险下自动原子切换；
  - 前端新增 `AiModelSwitchStatusBanner.vue` 与 `AiModelSwitchGuardModal.vue`，并在 `AiAssistantView.vue` 对忙碌/排空态启停 2 秒轻轮询。

## Risks / Trade-offs

- **[Risk] 编辑已激活模板并勾选 `new_profile_key` 重命名时，磁盘写入成功但删除旧文件异常** → 原子写入新文件后再删除旧文件；若 `unlink` 失败捕获记录告警并抛出明确错误，保证新模板文件不丢失且原数据库不进入悬空态。
- **[Risk] 管理员在「调度与补跑」修改 `max_tokens` 后忘记同步模板** → 切回「模型与连接」时自动刷新列表并展开醒目的字段级差异清单（如 `max_tokens：模板 8192 → 运行态 6144`），并提供一键「⬆️ 同步写回模板」和「↩️ 按模板还原」，消除原版“不明原因黄标”困惑。
- **[Risk] `AiModelProfileEditorModal.vue` 字段较多（16 项）导致代码超过 500 行** → 将校验、默认值、导入解析、导出组装下沉至 `utils/aiModelProfileForm.ts`，推理适配区块直接复用 `AiInferenceAdaptFields.vue`，将编辑器组件严格控制在 ~410 行以内。
- **[Risk] 导入的 JSON 若来自其他环境可能带有明文 `api_key`** → 导入解析后不在界面明文展示，仅将其填入 password 类型的「新 API Key」输入框并给出轻量提示（或若管理员希望保持为空可一键清空），保存前可先点击「试连当前草稿」验证。
- **[Risk] 旧前端缓存调用原 `POST /api/admin/ai/model-profiles` 接口** → 保留原接口全部既有字段默认值向后兼容（`copy_api_key_from=None`、`apply_immediately=False`），平滑升级无破坏。

## Migration Plan

1. 无数据库表结构变更、无磁盘模板 JSON 格式变更（保持 `schema_version: 1`）。
2. 按 `tasks.md` 完成后端拆分/扩展、前端重构/死代码清理、单元测试与 `vue-tsc -b && vite build` 构建。
3. 使用默认测试脚本 `.\venv\Scripts\python.exe deploy_186.py` 部署到 186 测试服验证全部交互（编辑未激活模板、新建/克隆/重命名/草稿试连/差异同步还原/导入导出）。
4. 若需回滚，直接回退本变更提交并重新运行 `deploy_186.py` 即可，服务器已有 `.json` 模板文件无需任何修复。


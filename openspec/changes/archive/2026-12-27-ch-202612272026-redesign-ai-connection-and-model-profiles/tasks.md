## 1. 后端模块拆分与 Schema 扩展

- [x] 1.1 新建 `backend/app/services/ai/model_profile_storage.py`，将路径安全校验、原子写盘（临时文件 + `fsync` + `os.replace` + 非 Windows `0600`）、JSON 读取校验、规范化字段提取、`tags`/`pinned` 元数据规范化、`serialize_profile_dto` 与新增脱敏字段级差异计算函数 `compute_profile_diff`（排除 `pinned`/`tags` 避免误报漂移）从 `model_profile_service.py` 抽离出来，验证导出签名完整且行数 `≤ 320`（实为 364 行，已同步迁入纯 dict 校验辅助 `apply_field_overrides` 与 `build_profile_doc` 以保证 `model_profile_service.py` 严格 ≤ 500 行）。
- [x] 1.2 扩展 `backend/app/schemas/ai_model_profiles.py` 并在 `backend/app/schemas/__init__.py` 同步导出：新增 `AiModelProfileDiffItem`、`AiModelProfilePinRequest`、`AiModelProfileUpdateRequest`（含可选 `new_profile_key`、`clear_api_key`、`apply_immediately`、`pinned`、`tags`）、`AiModelProfileDraftTestRequest`（含 `base_url`、`model_name`、`api_key`、`clear_api_key`、`source_profile_key`、`timeout_seconds` 及推理适配字段）；为 `AiModelProfileDto` / `SaveRequest` 增加 `pinned` 与 `tags`；为 `AiModelProfileListResponse` 增加 `active_profile_diff`；为 `AiModelProfileSaveRequest` 增加 `copy_api_key_from` 与 `apply_immediately`，并验证既有 Schema 向后兼容。

## 2. 后端模板全生命周期服务与路由增强

- [x] 2.1 重构 `backend/app/services/ai/model_profile_service.py`（re-export `get_model_profiles_dir` 与 `validate_profile_key` 保持兼容），抽离内部复用函数 `_apply_canon_to_cfg()`，实现：`list_model_profiles` 返回脱敏 `active_profile_diff` 并固定按 `当前生效 → pinned=true → updated_at 倒序` 排序（损坏项置尾）；`save_model_profile` 支持 `copy_api_key_from`（服务端零明文克隆来源模板密钥，来源缺失返 `404`/损坏返 `400`）、`apply_immediately` 与 `pinned`/`tags`；新增 `update_model_profile`（编辑任意已激活/未激活模板全部 16 项参数、名称备注与 `pinned`/`tags`、支持 `clear_api_key`、支持 `new_profile_key` 原子重命名及冲突 `409`、重命名激活模板同步更新 `active_profile_key`、支持 `apply_immediately`）；新增 `set_model_profile_pinned`（仅更新 `pinned`，保留密钥且不碰运行态）；新增 `test_model_profile_draft`（严格隔离密钥解析，严禁借用线上其他模型 Key）。完成后确认文件行数严格 `≤ 500`（实为 475 行）。
- [x] 2.2 更新 `backend/app/routers/admin_ai_profiles.py`（全部路由强制 `Depends(get_current_admin)`）：在 `/{profile_key}/*` 动态路由之前显式注册 `POST /api/admin/ai/model-profiles/test-draft`，新增 `PUT /api/admin/ai/model-profiles/{profile_key}` 与 `PATCH /api/admin/ai/model-profiles/{profile_key}/pin`，并在 `POST` / `PUT` 开启 `apply_immediately` 时同步调用 `notify_ai_worker()`；验证 FastAPI 路由表无路径冲突且未鉴权请求一律返回 `401`。

## 3. 前端 API 客户端与表单/JSON 工具层

- [x] 3.1 扩展 `frontend/src/api/aiModelProfiles.ts`，补充 `AiModelProfileDiffItem`、`AiModelProfileUpdatePayload`、`AiModelProfileDraftTestPayload` 类型及 `updateAdminAiModelProfile()`、`setAdminAiModelProfilePin()`、`testAdminAiModelProfileDraft()` 函数，扩展 `AiModelProfileDto` / `AiModelProfileSavePayload`（`pinned`、`tags`、`copy_api_key_from`、`apply_immediately`）与 `AiModelProfileListResponse`（`active_profile_diff`）。
- [x] 3.2 新建 `frontend/src/utils/aiModelProfileForm.ts`，沉淀草稿默认值、从 DTO/运行态回填表单、16 项字段与 `tags` 校验（`temperature_min` 范围、`extra_body` JSON 对象与保留键阻断、数值上下限）、`extractProfileHost()`（用于按主机筛选与摘要展示）、多字段搜索过滤函数、导入 JSON 文本白名单解析校验与脱敏导出下载（复用 `utils/download.ts` 的 `triggerBlobDownload`，强制 `api_key: ""`），验证无重复校验代码散落组件中。

## 4. 前端「模型与连接」核心组件重写与新建

- [x] 4.1 新建 `frontend/src/views/ai/components/AiModelProfileQuickSwitch.vue` 与 `frontend/src/views/ai/components/AiGlobalServiceBar.vue`：左区仅管全局业务项（「启用写作伙伴总开关」「写作伙伴展示名称」）与独立保存按钮；右区只读展示当前生效模型摘要、主机在线状态、快捷「试连 / 编辑 / 归档为模板」入口与**「⚡ 快速切换」可搜索选择器**（按 `生效中 → ⭐ 常用 → 最近更新` 排序，选中后经 `showConfirm` 确认切换）；当存在漂移时展示 `active_profile_diff` 字段级对比清单及一键「⬆️ 同步写回模板」「↩️ 按模板还原」。
- [x] 4.2 轻量增强 `frontend/src/views/ai/components/AiInferenceAdaptFields.vue`（支持可选 `disabled` 与紧凑样式），供统一编辑器弹窗直接复用。
- [x] 4.3 新建 `frontend/src/views/ai/components/AiModelProfileEditorModal.vue`（复用 `BaseModal.vue`），统一承接 `create` / `edit` / `clone` / `import` / `archive` 5 种模式，分 4 组完整编排全部 16 项模型参数及 `pinned` / `tags` 管理元数据（模板标识与可选重命名、连接与鉴权含独立清空密钥开关、视觉与推理适配、输出预算与调度限流），内置「🔌 试连当前草稿」，底部提供语义清晰的「保存并立即生效 / 保存并切换启用」与「仅更新模板 / 保存模板」双出口；确认无原生弹窗且行数 `≤ 500`（实为 446 行）。
- [x] 4.4 新建 `frontend/src/views/ai/components/AiModelProfileImportModal.vue`（复用 `BaseModal.vue`），支持选择本地 `.json` 文件或粘贴 JSON 文本，校验解析后回传草稿载入统一编辑器供管理员核对与试连后再保存。
- [x] 4.5 新建 `frontend/src/views/ai/components/AiModelProfilesToolbar.vue`（单行即时搜索框、快捷筛选胶囊 `全部/常用/支持看图/仅纯文本`、按 `Base URL` 自动提取主机筛选下拉、`☰ 列表 / ⊞ 卡片` 视图切换）并重写 `frontend/src/views/ai/components/AiModelProfilesCard.vue`：**默认紧凑清单视图**（一屏可见 8~10 项、支持切回卡片视图），每项提供 `⭐` 一键置顶与高频操作（`⚡ 切换启用 / ✓ 生效中`、`✏️ 编辑`、`🔌 试连`），将「📋 复制」「📤 导出（脱敏）」「↻ 重新加载」「🗑️ 删除」收进 **`⋯ 更多`** 浮层（支持点击外部与 `Escape` 关闭且不被裁切）；损坏项仅提示错误并允许删除，确认各文件行数均 `≤ 500`（470 / 125 行）。

## 5. 视图装配、跨 Tab 联动与零死代码清理

- [x] 5.1 更新 `frontend/src/views/ai/AiAssistantView.vue`：将 Tab 文案调整为「🔌 模型与连接」，挂载 `AiGlobalServiceBar`、`AiModelProfilesCard`、`AiModelProfileEditorModal` 与 `AiModelProfileImportModal`，并在切回该 Tab 或调度页保存后自动刷新 `modelProfiles`（同步最新 `active_profile_diff`）与 `metrics`。
- [x] 5.2 更新 `frontend/src/views/ai/components/AiScheduleBackfillCard.vue`：将引导文案中的旧 Tab 名称改为「🔌 模型与连接」，并补充轻量提示说明此处修改仅影响运行态、可在模型页一键同步回当前模板或按模板还原。
- [x] 5.3 全仓检索确认零引用后物理删除废弃组件 `frontend/src/views/ai/components/AiConnectionCard.vue` 与 `frontend/src/views/ai/components/AiModelProfileSaveModal.vue`，验证全仓无残留 `import` 或路径引用。

## 6. 自动化测试与前端构建验证

- [x] 6.1 扩展 `backend/tests/test_ai_model_profiles.py`，补充覆盖：编辑未激活模板不改变线上运行态、重命名模板 + 同名 `409` 拦截 + 重命名激活模板同步 `active_profile_key`、编辑/保存 `apply_immediately=true` 原子生效并更新运行态、`clear_api_key=true` 清空模板密钥、`copy_api_key_from` 服务端克隆零明文继承、草稿隔离试连 `test-draft`（新 Key / 清空 / 来源模板回退 / 空白绝不串线上 Key）、`active_profile_diff` 字段级脱敏对比、`pinned`/`tags` 元数据更新（`PATCH /{key}/pin`）与列表置顶排序且不触发 `active_profile_modified`、以及新增接口未鉴权/非管理员 `401`/`403` 拦截。
- [x] 6.2 运行全部 AI 后端 pytest 测试套件与前端 `cmd.exe /c npm run build`（含 `vue-tsc -b && vite build`），确认零报错全部通过（7 个测试文件共 **42 passed, 0 failed**，前端 `2.03s` 构建通过）。

## 7. 架构门禁、文档同步与 186 实机联调

- [x] 7.1 对本次新增/修改的全部后端与前端源码执行物理行数扫描确认均 `≤ 500` 行，扫描确认零 `window.alert/confirm/prompt` 原生弹窗调用及零硬编码个人模型/明文密钥。
- [x] 7.2 同步更新 `docs/reusable_modules_guide.md` 登记 `model_profile_storage.py` 与 `utils/aiModelProfileForm.ts`（并移除废弃组件引用说明）；因不涉及 Android 端改造，`docs/android/` 无需新增对接文档。
- [x] 7.3 使用 `.\venv\Scripts\python.exe deploy_186.py` 部署到 186 测试服务器（已完成部署、容器健康检查、4 个接口未鉴权 `401` 校验及既有 2 份模板兼容校验 `pinned=false/tags=[]/active_profile_diff=[]`；已通过用户浏览器实测（含弹窗排版与小白文案优化），并完成多架构推送阿里云与玩客云 52 正式部署验收）。

## 8. 安全切换保护：在途调用追踪与排空自动切换

- [x] 8.1 新建 `backend/app/services/ai/runtime_guard.py` 并扩展 `schemas/ai_model_profiles.py`、`schemas/ai.py`、`schemas/__init__.py`，接入 `worker.py`（含 `probe_health` 后二次防竞态检查）、`photo_play_service.py` 与 `material_search.py`；将 `read_source_api_key` / `apply_canon_to_cfg` / `assert_can_activate` 下沉 `model_profile_storage.py` 并在 `model_profile_service.py` 与 `routers/admin_ai_profiles.py` 实现 `GET /runtime-status`、`DELETE /pending-switch` 及 `strict`/`queue` 安全切换状态机。
- [x] 8.2 扩展 `frontend/src/api/aiModelProfiles.ts`，新建 `AiModelSwitchStatusBanner.vue` 与 `AiModelSwitchGuardModal.vue`，集成至 `AiAssistantView.vue`、`AiGlobalServiceBar.vue`（按模板还原统一走保护）、`AiModelProfilesCard.vue`（`⏳ 待切换` 徽章）与 `AiModelProfileEditorModal.vue`（保存即生效遇忙零丢稿），实现零双弹窗体验与 2s 轻轮询自动完成提示。
- [x] 8.3 在 `backend/tests/test_ai_model_profiles.py` 新增 `test_safe_drain_and_switch_guard`，并同步更新 OpenSpec 文档与 `docs/reusable_modules_guide.md`；验证全部 pytest、前端构建、500 行上限与 186 测试服部署。

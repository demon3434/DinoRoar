# Tasks

## 1. 数据库平滑迁移、原生 Schema 单一事实源与指标记账底座

- [x] 1.1 在 `backend/app/models_ai.py` 与 `backend/app/ai_database.py` 中为 `ai_service_configs` 新增 `json_output_mode`（`VARCHAR(16) NOT NULL DEFAULT ''`），为 `ai_run_metrics` 新增 6 个可空脱敏归因列（`template_id`、`template_name`、`model_name`、`temperature`、`finish_reason`、`content_len`），为 `ai_tasks` 新增可空列 `failed_template_ids`（`TEXT`）；验证启动时旧版 SQLite 无损自动扩列且历史记录零丢失。
- [x] 1.2 新建 `backend/app/services/ai/output_schemas.py`，实现 `build_diary_analysis_schema(has_images)`、`build_material_search_schema()` 与 `build_photo_play_schema(play_mode)`（全部对象声明 `additionalProperties: false`、全部数组声明放宽于 normalizer 的 `maxItems`、全部字符串声明 `maxLength`、`deep_discussion` 使用 `anyOf` 允许 `null`、`photo_play.extra` 按 `voice | detective | encyclopedia | mini_story` 精确定义，禁止跨字段共享可变字典）；补充单元测试校验全部变体结构完整性、上限无遗漏及与 `prompts.py`/`photo_prompts.py` 字段对齐。
- [x] 1.3 新建 `backend/app/services/ai/metrics_recorder.py`，集中封装脱敏指标写入 `record_ai_run_metric(...)` 与 `failed_template_ids` JSON 数组解析/追加/去重辅助函数（单任务上限保留最近 16 个 ID），并验证写入字段不含任何正文或敏感文本。

## 2. 网关三态 JSON 约束、模型模板兼容与温度防呆

- [x] 2.1 更新 `backend/app/services/ai/gateway_options.py`：新增 `VALID_JSON_OUTPUT_MODES`、`normalize_json_output_mode`、`resolve_json_output_mode`，扩展 `InferenceOptions` 与 `apply_inference_options_to_body(..., response_schema=None)` 支持 `off | json_object | json_schema` 三态（保留 `extra_body.response_format` 显式覆盖、`expect_json=false` 绝不注入 Schema），并在 `apply_temp_floor=False` 时忽略 `extra_body.temperature` 覆盖；同步补充单元测试验证三态行为与健康自检温度防呆。
- [x] 2.2 更新 `backend/app/services/ai/gateway.py`（必要时将 `_extract_reasoning_tokens` 下沉 `gateway_options.py` 确保文件 `≤ 500` 行）：`GatewayChatResult` 新增 `effective_temperature`，`call_chat_completion` 支持透传 `response_schema` 并回传实际生效温度，`run_connection_test` 兼容 `json_output_mode` 且保持不注入 Schema；运行网关单测确认 503 加载态与空正文区分逻辑无回归。
- [x] 2.3 更新 `backend/app/schemas/ai.py`、`backend/app/schemas/ai_model_profiles.py`、`backend/app/services/ai/config_service.py`、`backend/app/services/ai/model_profile_storage.py` 与 `backend/app/services/ai/model_profile_service.py`（必要时将 `InferenceOptions` 构建下沉 `model_profile_storage.py` 确保 `model_profile_service.py ≤ 500` 行）：读写双向同步 `json_output_mode` 与旧 `use_json_format`，`active_profile_diff` 以 `json_output_mode` 中文标签对比且不重复报 `use_json_format`，隔离试连与草稿试连接受 `json_output_mode`；补充 pytest 验证历史无 `json_output_mode` 的模板 JSON 文件向后兼容且无虚假漂移。

## 3. 业务链路接入、重试避开失败模板、截断分类修正与顿号清洗

- [x] 3.1 更新 `backend/app/services/ai/prompt_template_service.py`：为 `pick_random_template` 与 `resolve_effective_template` 增加 `exclude_template_ids: Optional[Iterable[int]] = None`（向后兼容旧参数 `exclude_template_id`，排除后为空时安全回退全池）；补充单测覆盖多模板连续排除（防 A→B→A 乒乓）、单/双模板池耗尽回退边界。
- [x] 3.2 更新 `backend/app/services/ai/analyzer.py` 与 `backend/app/services/ai/worker.py`（移除 `analyzer.py` 原 `_record_metric` 改调 `metrics_recorder.py`，确保 `analyzer.py ≤ 500` 行）：接入 `build_diary_analysis_schema(has_images=bool(image_data_urls))`；全部成功/失败/CAS superseded 分支记录 D1 脱敏 6 归因列；随机模式在非 `offline`/`loading`/`superseded` 失败时将本次模板 ID 追加写入 `task.failed_template_ids`，重试时联合排除（固定模式不受影响）；有正文但 `is_truncated=True` 且 JSON 解析失败时改记 `error_category="truncated_json"` 与中性重试文案；补充 pytest 覆盖 D1 归因、D2 避重与固定模式豁免、D4 `truncated_json` 分类。
- [x] 3.3 更新 `backend/app/services/ai/photo_play_service.py`、`backend/app/services/ai/material_search.py` 与 `backend/app/services/ai/material_raw_search.py`：接入 `build_photo_play_schema(play_mode)` 与 `build_material_search_schema()`，并通过 `metrics_recorder.py` 记录脱敏归因字段（含 `model_name`、实际温度、`finish_reason`、`content_len`，以及 `photo_play` 的 `template_id`/`template_name`）；补充 pytest 验证两类调用请求体 Schema 注入与归因落库。
- [x] 3.4 更新 `backend/app/services/ai/material_taxonomy.py` 的 `normalize_keyword_list` 与 `backend/app/services/ai/analyzer_normalizer.py` 的 `badges` 归一化（不改变自然语言句子字段语义）：对数组元素按 `[、,，;；]` 二次拆词、去首尾 `#` 与空白、保序去重并受既有上限裁剪；补充单测验证顿号拼接关键词与合并徽章拆分结果。

## 4. 管理端脱敏看板聚合与 Vue 3 前端适配

- [x] 4.1 更新 `backend/app/services/ai/metrics_service.py` 与 `backend/app/schemas/ai.py`：`_collect_unresolved_failed_stats` 兼容 `truncated` 与 `truncated_json`；新增 `AiTemplateHealth7dItemDto` 与看板响应字段 `recent_1h_truncated_count`、`recent_1h_timeout_count`、`recent_24h_retry_error_count`、`template_health_7d`（仅聚合 `template_id IS NOT NULL` 的脱敏流水，零正文泄漏）；补充 pytest 验证近 1h 波动计数（含自动重试已恢复）与近 7 天按模板聚合排序。
- [x] 4.2 更新 `frontend/src/api/aiAdmin.ts`、`frontend/src/api/aiModelProfiles.ts` 与 `frontend/src/utils/aiModelProfileForm.ts`：新增 `JsonOutputMode` 与看板新指标类型；表单草稿、构建、导入解析与脱敏导出双向兼容 `json_output_mode` 与旧 `use_json_format`（导出 `api_key` 仍强制置空）。
- [x] 4.3 更新 `frontend/src/views/ai/components/AiInferenceAdaptFields.vue`、`AiModelProfileEditorModal.vue`、`AiGlobalServiceBar.vue` 与 `AiModelProfilesCard.vue`：将 JSON 约束开关升级为三态下拉（明确推荐关闭思考时启用 `json_schema`），优化温度下限旁三层分工说明（维持现状不新增采样输入框），更新顶部生效摘要与清单/卡片胶囊显示 `Schema约束` / `JSON对象`。
- [x] 4.4 新建 `frontend/src/views/ai/components/AiTemplateHealthTable.vue`（默认折叠的近 7 天按文学模板失败/截断统计表），并更新 `frontend/src/views/ai/components/AiMetricsDashboardCard.vue`：修正错误标签、折线图 tooltip 与顶部告警横幅（区分「思考耗尽截断」与「JSON输出截断」并改为中性引导），新增近 1 小时截断+超时 `>= 3` 的温和黄色波动提醒条并挂载折叠小表。

## 5. 全链路集成验证、500 行门禁与文档同步

- [x] 5.1 运行后端全量 AI 相关 pytest 套件（含新增测试与既有 `test_ai_model_profiles.py`、`test_ai_companion_core.py`、`test_ai_comfort_and_photo_play.py`、`test_ai_material_three_modes.py`、`test_ai_prompt_workshop.py` 等），确认全部通过且零隐私正文泄漏。
- [x] 5.2 运行前端 TypeScript 类型检查与 Vite 生产构建（`frontend/` 下 `npm run build` / `vue-tsc`），确认零类型错误与零打包告警；并人工/检查确认弹窗与提示全部复用既有规范无原生 `alert/confirm/prompt`。
- [x] 5.3 执行本次新增与修改全部手写源码文件物理行数检查（`backend/app/` 与 `frontend/src/`），确认每个文件均严格 `≤ 500` 行；核查本次无 Android 端变更（无需编译 APK 或新增 `docs/android/` 文档）。
- [x] 5.4 同步更新 `docs/reusable_modules_guide.md`，登记新建共享模块 `output_schemas.py`、`metrics_recorder.py` 及 `gateway_options.py`、`prompt_template_service.py` 扩展 API 签名（`AiTemplateHealthTable.vue` 为单页私有组件无需登记）。

## Workflow follow-up

- 在部署测试环境（186）验证无代理直连裸 `llama-server` 与经 8081 代理透传两种场景下的 `json_schema` 表现，并观察近 7 天按模板统计表数据准确性。
- 通过评审与验证后执行变更归档（`openspec-archive-change`），同步 delta specs 至主规格。


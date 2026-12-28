# Proposal

## Why

2026-12-27 在 `192.168.4.30:8081`（`llama.cpp + Qwen3.8-Flash-Next` REAP 剪枝 4-bit）实测中，日记分析任务偶发出现生成退化循环（JSON 字符串数组无限复读），直至撞满 `max_tokens=8192`（约 193 秒）被截断。根因是外部私有代理脚本初版 JSON Schema 未设 `maxItems`/`maxLength`，且代理依赖按 System Prompt 子串猜测任务类型，与 DinoRoar 主仓形成双源维护风险，甚至会与既有 `use_json_format=true`（`{"type": "json_object"}`）发生静默顶替冲突。

同时，故障排查暴露出 5 项可观测性与容错短板：`ai_run_metrics` 缺少模板、模型、温度、结束原因与输出长度归因字段；随机模式重试未排除本任务刚失败的模板；有正文但 JSON 未闭合仍误导性地标记为“思考截断 / 请调大 max_tokens”；管理端运维看板仅统计“未解决 `failed`”导致短时大量隐性重试 0 感知；模型偶发将多个关键词或徽章挤进单条顿号/逗号字符串污染标签检索分面与建议卡展示。本次变更旨在将带上限 `json_schema` 收归 DinoRoar 原生单一事实源，并一次性补齐高性价比可观测与防呆能力。

## What Changes

- **原生 `json_schema` 结构化输出（单一事实源）**：
  - 将推理适配参数升级为三态 `json_output_mode`（`off | json_object | json_schema`，向后兼容既有布尔字段 `use_json_format`）。
  - 新建 `backend/app/services/ai/output_schemas.py` 统一维护带 `maxItems`/`maxLength` 与 `additionalProperties: false` 的严格 JSON Schema，覆盖日记分析（无图版 `diary_analysis_text` / 带图版 `diary_analysis_vision`）、作文素材精排（`material_search`）及层 2 单图看图互动（`photo_play`，**按 `play_mode` 精确约束 `extra` 子对象**，弥补外部代理自由对象遗留漏洞）。
  - 支持零私有代理直连裸 `llama-server` / `vLLM` / OpenAI 兼容服务；经现有 8081 代理转发时，代理检测到请求体已携带 `response_format` 将原样透传，零冲突共存。
- **温度参数维持分层现状并做防呆加固**：
  - 维持「文学风格模板基准温度（`0.31~0.42`）+ 模型模板 `temperature_min` 下限保底 + `extra_body` 扩展采样透传」现有架构，不在模型连接页新增 `top_p`/`repeat_penalty` 等引擎私有独立输入框。
  - 保护健康连通自检（`apply_temp_floor=False`）不被 `extra_body.temperature` 误覆盖，并在 `GatewayChatResult` 中回传实际发送给网关的 `effective_temperature`。
- **脱敏运维指标归因补全（D1）**：
  - `ai_run_metrics` 平滑新增 6 个可空列：`template_id`、`template_name`、`model_name`、`temperature`、`finish_reason`、`content_len`，覆盖 `diary_analysis`、`photo_play` 与 `material_search`，严守零日记正文、零标题与零模型正文脱敏红线。
- **随机模式重试避开已失败模板（D2）**：
  - `ai_tasks` 平滑新增可空列 `failed_template_ids`（JSON 数组字符串），随机模式重试时联合排除上次成功反馈模板与本任务历次失败模板（防止 A→B→A 乒乓）；固定模板模式（`fixed`）保持不变。
- **截断分类细分与前后端 4 处误导文案修正（D4）**：
  - 保留 `gateway.py` 纯思考耗尽（正文为空且存在思考内容）为 `truncated`；将 `analyzer.py` 中有正文但撞满 `max_tokens` 导致 JSON 未闭合的情况细分为 `truncated_json`，改为中性重试提示文案（不再断言思考过长或引导盲目调大 `max_tokens`）。
  - 同步更新 Vue 3 管理端 `AiMetricsDashboardCard.vue` 的错误标签映射、折线图 tooltip 与顶部告警横幅。
- **看板隐性抖动提醒与近 7 天按文学模板失败/截断统计折叠小表（D7 轻量版）**：
  - 补充聚合 `ai_run_metrics` 中近 1 小时（含自动重试恢复）的截断与超时次数及近 24 小时异常重试总计；近 1 小时截断+超时合计 `>= 3` 次时展示温和黄色波动提示条。
  - 新增默认折叠的「近 7 天按文学模板失败/截断统计」脱敏小表，按 `template_id` 聚合总调用数、失败数、截断数、超时数、失败率、平均输出 Tokens 与平均耗时。
- **顿号/逗号粘连清洗**：
  - 在 `normalize_keyword_list`（覆盖 `search_keywords`、`scenes`、`characters`、`writing_points`）与 `feedback.badges` 归一化中按 `[、,，;；]` 二次拆词、去 `#` 与空白、保序去重及长度/条目裁剪，防止畸形长标签污染检索分面与建议卡徽章。
- **Non-goals（明确不做）**：
  - 不修改核心业务主库 `dinoroar.db`。
  - 不变更孩子端 Web 与 Android 客户端接口契约与界面（本次无 Android 新增/变更文本输入框，不涉及语音灵动岛改造，也无需新增 `docs/android/` 对接文档）。
  - 不引入 SSE 流式熔断（D6 改造侵入大且容易误杀开启思考模式的模型）。
  - 不新增 `top_p`/`top_k`/`repeat_penalty` 等引擎私有独立表单项（继续通过 `extra_body` 承载）。
  - 不将模型原始输出正文落库，也不对截断残 JSON 强行修复入库。

## Capabilities

### New Capabilities
<!-- 本次变更聚焦既有写作伙伴核心与管理端能力的增量增强，不新增独立顶层 Capability。 -->

### Modified Capabilities
- `ai-writing-companion-core`: 扩展 AI 专属库平滑加列迁移（`json_output_mode`、`ai_run_metrics` 6 个归因列、`ai_tasks.failed_template_ids`）；新增原生带上限 `json_schema` 单一事实源；升级网关三态 JSON 输出约束与温度防呆；补齐脱敏指标归因与随机重试避开已失败模板集合；细分 `truncated_json` 分类；新增关键词与徽章顿号/逗号粘连清洗。
- `ai-admin-console`: 扩展模型模板全生命周期接口与三态 `json_output_mode` 表单/差异对比/兼容导入导出及温度分层说明；区分管理端看板 `truncated` 与 `truncated_json` 标签、tooltip 与告警文案；新增近 1 小时隐性重试波动提醒条与默认折叠的近 7 天按文学模板失败/截断统计小表。

## Impact

- **后端数据库（`dinoroar_ai.db`）**：`models_ai.py`、`ai_database.py` 幂等扩列迁移，存量旧库零数据丢失。
- **后端服务与 Schema**：新增 `backend/app/services/ai/output_schemas.py`、`backend/app/services/ai/metrics_recorder.py`；修改 `gateway_options.py`、`gateway.py`、`config_service.py`、`model_profile_storage.py`、`model_profile_service.py`、`prompt_template_service.py`、`analyzer.py`、`worker.py`、`photo_play_service.py`、`material_search.py`、`material_raw_search.py`、`material_taxonomy.py`、`analyzer_normalizer.py`、`metrics_service.py`、`schemas/ai.py`、`schemas/ai_model_profiles.py`。
- **Vue 3 管理端**：新增 `frontend/src/views/ai/components/AiTemplateHealthTable.vue`；修改 `api/aiAdmin.ts`、`api/aiModelProfiles.ts`、`utils/aiModelProfileForm.ts`、`AiInferenceAdaptFields.vue`、`AiModelProfileEditorModal.vue`、`AiGlobalServiceBar.vue`、`AiModelProfilesCard.vue`、`AiMetricsDashboardCard.vue`。
- **兼容性与部署**：存量模型模板 JSON 文件与 `ai_service_configs` 旧行自动由 `use_json_format` 推导 `json_output_mode`；不新增第三方依赖；不破坏既有 8081 代理与 Strata `qwen4` 切换能力；严格遵守全仓单文件 `≤ 500` 行上限规范。
- **文档与测试**：新增/补充后端 pytest 覆盖测试与前端类型/构建验证，实施阶段同步登记共享底座至 `docs/reusable_modules_guide.md`。


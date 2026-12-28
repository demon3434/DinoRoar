# Design

## Context

详见 [proposal.md](./proposal.md) 的背景与动机。当前相关模块状态与约束如下：
- 网关层已具备 `InferenceOptions`（`thinking_mode`、`use_json_format`、`temperature_min`、`extra_body`）及多模型独立 JSON 配置模板库（`{DATA_DIR}/ai_model_profiles/*.json`），但 `use_json_format` 仅为布尔开关，只能发送 `{"type": "json_object"}`，无法原生发送带长度上限的 `json_schema`；若启用该开关经过 8081 外部代理，反而会顶替代理注入的 `json_schema`。
- `ai_run_metrics` 当前缺少模板、模型、实际温度、`finish_reason` 与输出长度；`ai_tasks` 缺少已失败模板集合；`AiMetricsDashboardCard.vue` 与 `analyzer.py` 多处把截断硬编码为“思考截断 / 请调大 max_tokens”；`material_taxonomy.py` 与 `analyzer_normalizer.py` 未对顿号/逗号粘连词条做二次拆分。
- **500 行上限预警**（当前物理行数）：`analyzer.py` 496 行、`gateway.py` 496 行、`prompt_template_service.py` 481 行、`model_profile_service.py` 500 行、`AiMetricsDashboardCard.vue` 388 行。本次设计必须通过新建小模块收口职责，确保所有新增与修改源码文件严格 `≤ 500` 行。
- **Android 端无改动**：本次变更不新增或修改任何 Android API 契约或 UI，不涉及语音灵动岛、IME 避让或 `docs/android/` 文档同步。

## Goals / Non-Goals

**Goals:**
- 将 3 类业务（含 `photo_play` 4 种 `play_mode` 子变体）带 `maxItems`/`maxLength` 上限的标准 JSON Schema 收敛为 DinoRoar 后端单一事实源 `output_schemas.py`，支持直连裸 `llama-server` / `vLLM` / OpenAI 兼容服务并与既有 8081 代理零冲突共存。
- 通过三态 `json_output_mode`（`off | json_object | json_schema`）与双向同步 `use_json_format`，实现数据库、模型模板 JSON 与管理端导入导出 100% 向后兼容。
- 维持温度三层分工（作家模板基准温度 + 模型模板 `temperature_min` + `extra_body`），仅加固连通自检不被 `extra_body.temperature` 误覆盖。
- 补齐脱敏指标归因（D1）、随机重试避开全部已失败模板（D2）、截断细分与前后端文案修正（D4）、近 1h 隐性重试提示 + 近 7 天按文学模板失败/截断统计折叠小表（D7 轻量版）以及顿号/逗号粘连拆词清洗。
- 保持所有在用手写源码单文件严格 `≤ 500` 行，并复用 `docs/reusable_modules_guide.md` 既有公共底座。

**Non-Goals:**
- 不引入 SSE 流式熔断（D6）、不增加独立 `top_p`/`repeat_penalty` 等引擎私有表单输入框、不落库模型原始正文、不对截断残 JSON 做修复入库。
- 不修改主库 `dinoroar.db` 或任何孩子端 Web / Android 页面。

## Architecture & Data Flow

```text
  [AiServiceConfig / data/ai_model_profiles/*.json]
         json_output_mode: off | json_object | json_schema
                         │
        ┌────────────────┼────────────────┐
        ▼                ▼                ▼
  [analyzer.py]  [photo_play_service]  [material_search.py]
  has_images?        play_mode             (prompt)
        │                │                │
        └────────────────┼────────────────┘
                         ▼
         [output_schemas.py]（单一事实源，全部数组 maxItems / 字符串 maxLength）
                         │
                         ▼
         [gateway.py + gateway_options.py]
         · off         → 不传 response_format
         · json_object → {"type": "json_object"}
         · json_schema → {"type": "json_schema", "json_schema": {...}}
         · extra_body.response_format 显式存在时保留其覆盖
         · apply_temp_floor=False（连通自检）→ 忽略 extra_body.temperature
                         │
            ┌────────────┴────────────┐
            ▼                         ▼
   裸 llama-server / vLLM       8081 外部代理
   （直接编译 GBNF 约束）       （检测到已有 response_format 原样透传）
                         │
                         ▼
         [metrics_recorder.py] → ai_run_metrics（脱敏 6 归因列）
                         │
                         ▼
         [metrics_service.py] → AiMetricsDashboardCard.vue + AiTemplateHealthTable.vue
```

## Decisions

### Decision 1: 三态 `json_output_mode` 向后兼容策略
- **方案**：在 `ai_service_configs` 与模型模板 JSON 中新增 `json_output_mode`（`off | json_object | json_schema`），保留 `use_json_format: bool`。
- **兼容规则**（统一收口在 `gateway_options.py`）：
  - `normalize_json_output_mode(raw)`：仅接受 `off / json_object / json_schema`，其余返回 `None`；
  - `resolve_json_output_mode(raw_mode, raw_bool)`：若 `raw_mode` 合法直接返回，否则按 `raw_bool` 推导为 `"json_object"`（真）或 `"off"`（假）；
  - 写入运行态或模板 JSON 时同步写入 `use_json_format = (json_output_mode != "off")`；
  - `model_profile_storage.py` 的 `PROFILE_DIFF_LABELS` 将原 `("use_json_format", ...)` 替换为 `("json_output_mode", "JSON 输出约束")`，避免差异面板重复报两条同义项。
- **替代方案对比**：直接复用旧 `use_json_format` 布尔值升级为字符串枚举会破坏旧前端/旧 JSON 反序列化类型契约；新增独立三态字段 + 双向推导零破坏且回滚安全。

### Decision 2: `output_schemas.py` 单一事实源与上限设计
新建 `backend/app/services/ai/output_schemas.py`，仅依赖 Python 标准库，严格对齐 `prompts.py`、`photo_prompts.py` 与 `analyzer_normalizer.py`：

| Schema 函数 / 名称 | 关键结构与约束（全部对象 `additionalProperties: false`） |
|---|---|
| `build_diary_analysis_schema(has_images=False)`<br>(`diary_analysis_text`) | `feedback`：`response_mode` enum(`normal\|comfort`)、`comfort_letter`(str≤600)、`summary`(str≤500)、`issues`(≤5项，每项 `category` enum 含 `错别字\|病句\|逻辑\|结构\|流水账\|表达优化`，字段 str≤400)、`prompts`(≤3，str≤260)、`deep_discussion` `anyOf:[object{highlight≤400, questions≤3(≤260)}, null]`、`badges`(≤4，str≤48)；<br>`material`：`event_summary`(≤400)、`dimension_scores`(10 个固定键，integer 1..5)、`emotion_arcs`(≤4，str≤32)、`themes`(≤5，str≤32)、`search_keywords`(≤22，str≤40)、`scenes`(≤6，str≤40)、`characters`(≤8，str≤40)、`writing_points`(≤8，str≤48)、`key_details`(≤5，str≤260)、`skip_fluff_hints`(≤4，str≤260)；<br>`golden_phrases`(≤6项：`phrase`≤240、`category`≤32、`source_type` enum(`child_original\|companion_suggested`)、`explanation`≤260)。 |
| `build_diary_analysis_schema(has_images=True)`<br>(`diary_analysis_vision`) | 在上表基础上强制 `required` 增加 `photo_plays`（≤4项：`photo_index` int 1..6、`clarity` enum(`clear\|partial\|unclear`)、`skip_play` bool、`lens`≤32、`headline`≤64、`bubble`≤400、`reactions`(2~3项，`label`≤32、`reply`≤160)、`visual_tags`(≤5，str≤32)）。 |
| `build_material_search_schema()`<br>(`material_search`) | `matches`(≤10项：`log_uuid`≤64、`reason`≤400、`suggested_section`≤80、`skip_fluff`≤300)、`outline`(≤8，str≤200)、`writing_tips`(≤400)。 |
| `build_photo_play_schema(play_mode)`<br>(`photo_play_<mode>`) | 公共顶层：`clarity` enum、`skip_play` bool、`lens_label`≤32、`headline`≤64、`content_text`≤400；<br>`extra` 按 `play_mode` 精确约束：<br>• `voice`：`speaker`≤48、`reactions`(2~3项，`label`≤24、`reply`≤120)；<br>• `detective`：`clue`≤160、`reactions`(2~3项，`label`≤24、`reply`≤120)；<br>• `encyclopedia`：`card_type` enum(6类)、`stars` int 1..5、`fun_fact`≤300；<br>• `mini_story`：`mood_tag`≤24。 |

- **GBNF 与 OpenAI 双兼容说明**：所有数组均使用独立构造 helper（严禁跨字段共享可变 dict，规避测试报告 4.2 节中曾踩过的共享对象污染 bug），不使用 `patternProperties` 或递归 `$ref`；`maxItems` 统一略宽于 `analyzer_normalizer.py` 的裁剪上限，防止误伤合法输出。
- **为什么不采用方案 A（`X-DinoRoar-Task` 头）**：方案 A 仍需在 4.30 宿主机脚本双源维护 Schema，换用新裸 `llama-server` 主机仍要重新部署私有代理，且无法解决 `photo_play.extra` 依 `play_mode` 精细约束的问题。

### Decision 3: 数据模型与平滑加列迁移（`models_ai.py` + `ai_database.py`）
- `ai_service_configs`：新增 `json_output_mode = Column(String(16), nullable=False, default="")`（迁移 DDL：`VARCHAR(16) NOT NULL DEFAULT ''`）。
- `ai_run_metrics`：新增 6 个可空列：`template_id` (`INTEGER`)、`template_name` (`VARCHAR(48)`)、`model_name` (`VARCHAR(128)`)、`temperature` (`FLOAT`)、`finish_reason` (`VARCHAR(32)`)、`content_len` (`INTEGER`)。
- `ai_tasks`：新增可空列 `failed_template_ids` (`TEXT`)，存 JSON 数组字符串（如 `"[18031, 18008]"`），解析/追加/去重由 `analyzer.py` 复用小工具完成（单任务上限保留最近 16 个 ID）。
- 全部采用现有 `_ensure_ai_schema_migrations` 幂等 `PRAGMA table_info` + `ALTER TABLE`，零破坏升级。

### Decision 4: 温度分层保持与连通自检防覆盖
- 维持用户确认的现状：不在 UI 新增 `top_p` / `top_k` / `repeat_penalty` 独立输入项，仅在 `AiInferenceAdaptFields.vue` 明确标注“作家模板自带 0.31~0.42 基准温度，此处仅作下限保底；高级采样参数请填下方 `extra_body`”。
- `gateway_options.py` 的 `apply_inference_options_to_body` 在 `apply_temp_floor=False` 时跳过 `extra_body` 中的 `"temperature"` 键，防止健康自检（基准 `0.0`）被误抬高为模型创作温度。
- `call_chat_completion` 在构造 `GatewayChatResult` 时回传 `effective_temperature = float(body.get("temperature", temperature))`，供 D1 记录真实生效温度。

### Decision 5: 随机模式重试避开已失败模板集合（D2）
- `prompt_template_service.py` 的 `pick_random_template` 与 `resolve_effective_template` 扩展可选参数 `exclude_template_ids: Optional[Iterable[int]] = None`（向后兼容保留旧 `exclude_template_id: Optional[int] = None`，内部统一合并为 `set[int]`）；若 `len(pool)` 过滤后为空则回退全池随机。
- `analyzer.py` 在执行日记分析时，仅在**非固定模式**（解析后确定不是 `fixed` 请求/家长固定覆盖）且任务失败类别不属于 `offline`、`loading`、`superseded` 时，将本次 `effective_template.id` 追加写入 `task.failed_template_ids`；重试时联合 `prev_fb_tpl`（或 `recent_fb_tpl`）与 `failed_template_ids` 传入 `exclude_template_ids`。

### Decision 6: 截断分类细分（D4）与看板轻量聚合（D7）
- `gateway.py`：`content` 空且 `reasoning` 非空、`finish_reason != "stop"` 继续保持 `error_category="truncated"`（纯思考耗尽）；
- `analyzer.py`：有正文、`res.is_truncated == True` 且 `parse_json_object` 失败时记 `error_category="truncated_json"`，文案改为：“模型输出触及 max_tokens 上限导致 JSON 未闭合（可能为生成退化或输出超长），任务将自动重试”；
- `metrics_service.py`：
  - `_collect_unresolved_failed_stats` 同时将 `truncated` 与 `truncated_json` 计入 `truncated_alert_count`；
  - 新增近 1 小时 `recent_1h_truncated_count`（`truncated`/`truncated_json` 或 `is_truncated=True`）、`recent_1h_timeout_count`（`error_category == "timeout"`）与近 24 小时 `recent_24h_retry_error_count`（含已自动重试恢复的记录）；
  - 新增 `template_health_7d: List[AiTemplateHealth7dItemDto]`：查询近 7 天 `template_id IS NOT NULL` 且 `task_type IN ('diary_analysis', 'photo_play')` 的 `ai_run_metrics` 行，按 `(template_id, template_name)` 聚合 `total_calls`、`failed_count`、`truncated_count`、`timeout_count`、`failure_rate`、`avg_completion_tokens`、`avg_duration_ms`，按 `truncated_count DESC, failed_count DESC, failure_rate DESC` 排序。

### Decision 7: 顿号/逗号粘连清洗
- 在 `material_taxonomy.py` 的 `normalize_keyword_list` 内，遍历数组元素时先按正则 `re.compile(r"[、,，;；]+")` 拆分成候选词元，再依次 strip、去首尾 `#`、截断 `max_len`、大小写不敏感去重并受 `max_items` 约束。
- 在 `analyzer_normalizer.py` 新增专供 `badges` 使用的 `normalize_split_str_list(raw, max_items)`（或复用拆分正则 helper），不改变 `prompts`、`key_details`、`skip_fluff_hints` 等自然语言句子字段的原有逗号/分号语义！

### Decision 8: 500 行单文件上限拆分与复用登记规划
| 文件路径 | 现行数 | 处理方式 |
|---|---|---|
| `backend/app/services/ai/output_schemas.py` | 新建 | 集中承载 4 类（含 `photo_play` 4 子模式）带上限 JSON Schema，预估 ~260 行 |
| `backend/app/services/ai/metrics_recorder.py` | 新建 | 统一脱敏指标落库 `record_ai_run_metric(...)` 与 `failed_template_ids` 解析/追加 helper，供 `analyzer.py`、`photo_play_service.py`、`material_raw_search.py` 复用，预估 ~90 行 |
| `backend/app/services/ai/analyzer.py` | 496 行 | 移除 `_record_metric` 并委托 `metrics_recorder.py`，净减约 20 行后引入 Schema/D1/D2/D4，严控 ≤ 500 行 |
| `backend/app/services/ai/gateway.py` | 496 行 | 仅增加 `response_schema` 透传参数与 `effective_temperature` 返回字段（净增 ≤ 8 行，≤ 500 行）；必要时把 `_extract_reasoning_tokens` 移至 `gateway_options.py` 留足余量 |
| `backend/app/services/ai/gateway_options.py` | 188 行 | 承载 `json_output_mode` 三态归一化/兼容推导与自检温度防覆盖逻辑，预估 ~240 行 |
| `backend/app/services/ai/prompt_template_service.py` | 481 行 | 合并 `exclude_template_id`/`exclude_template_ids` 过滤逻辑，严控 ≤ 495 行 |
| `backend/app/services/ai/model_profile_service.py` | 500 行 | 仅透传 `json_output_mode`（与 `model_profile_storage.py` 的 `canonical_fields_*`/`apply_field_overrides` 协作），避免越过 500 行（必要时将 `opts = InferenceOptions(...)` 构造抽至 `model_profile_storage.py` 留余量） |
| `backend/app/services/ai/metrics_service.py` | 380 行 | 新增近 1h/24h 抖动与近 7 天模板聚合，预估 ~440 行 |
| `frontend/src/views/ai/components/AiTemplateHealthTable.vue` | 新建 | 页面私有折叠子组件，承载近 7 天按文学模板失败/截断统计表，预估 ~120 行 |
| `frontend/src/views/ai/components/AiMetricsDashboardCard.vue` | 388 行 | 修正截断文案/标签、加近 1h 波动提示条并嵌入 `AiTemplateHealthTable.vue`，预估 ~425 行 |

实施完毕后须将新建的 `output_schemas.py`、`metrics_recorder.py` 及 `gateway_options.py` 扩展 API 同步登记至 `docs/reusable_modules_guide.md`（`AiTemplateHealthTable.vue` 为单页私有子组件，按约定无需登记）。

## Risks / Trade-offs

- **[个别旧版 OpenAI 兼容服务端不支持 `type: "json_schema"`]** → 保持 `json_output_mode` 为按模型模板可配（支持随时切回 `json_object` 或 `off`），绝不强绑所有模型。
- **[`json_schema` 与思考模式并用可能触发部分 `llama-server` 冲突]** → 在 `AiInferenceAdaptFields.vue` 选项提示中明确“推荐在关闭思考模式下启用 `json_schema`”，并保留 `off` / `json_object` 选项。
- **[`json_schema` 上限若过紧可能截断正常长文本]** → 所有数组 `maxItems` 与字符串 `maxLength` 均设置大于服务端 normalizer 与 2026-12-27 实测最大值的安全余量（如 `comfort_letter` ≤ 600、`summary` ≤ 500、`search_keywords` ≤ 22 项），并通过 pytest 校验无缺失边界与无共享可变 dict。
- **[历史存量 `ai_run_metrics` 行无归因列导致统计空值]** → 新列全部可空，近 7 天模板健康表仅聚合 `template_id IS NOT NULL` 的新记录，平滑过渡零报错。
- **[`model_profile_service.py` 现已恰好 500 行]** → 实施时将 `InferenceOptions` 构建与 `json_output_mode` 映射统一下沉 `model_profile_storage.py`，确保改动后文件行数 `≤ 500`。

## Migration Plan

1. 部署升级后，后端启动执行 `init_ai_database()` 幂等自动补齐 `dinoroar_ai.db` 新列，无需手工 SQL；
2. 既有 `ai_service_configs` 与模型模板 JSON 无需重填，自动按 `use_json_format` 推导兼容值；
3. 管理员可在 Qwen3.8 对应模型模板中将 `json_output_mode` 切为 `json_schema`（并推荐保持 `thinking_mode = "off"`、`max_tokens = 4096`），直连裸 `llama-server` 或继续经 8081 代理均可立即生效；
4. 若需回滚，只需切回旧镜像（SQLite 新增可空列与带默认值列不影响旧代码读取，模板 JSON 中保留的 `use_json_format` 仍可被旧版本识别）。


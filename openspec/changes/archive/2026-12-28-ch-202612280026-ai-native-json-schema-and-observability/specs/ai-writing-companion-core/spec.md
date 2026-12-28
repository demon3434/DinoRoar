## MODIFIED Requirements

### Requirement: 运行态模型推理适配参数持久化与平滑扩列迁移
`dinoroar_ai.db` 的 `ai_service_configs` 表 MUST 幂等平滑补齐 `active_profile_key`、`thinking_mode`（默认 `'default'`）、`use_json_format`（默认 `false`）、`json_output_mode`（`VARCHAR(16) NOT NULL DEFAULT ''`，读取为空时自动由旧 `use_json_format` 推导为 `'json_object'` 或 `'off'`，写入时双向同步 `use_json_format = (json_output_mode != 'off')`）、`temperature_min`（可空）与 `extra_body_json`（默认 `'{}'`）六列；`ai_run_metrics` 表 MUST 幂等平滑补齐 6 个可空脱敏归因列：`template_id`、`template_name`、`model_name`、`temperature`、`finish_reason`、`content_len`；`ai_tasks` 表 MUST 幂等平滑补齐可空列 `failed_template_ids`（`TEXT`，JSON 数组字符串）。上述迁移均 MUST 确保旧版数据库升级零数据丢失且默认行为向后兼容。

#### Scenario: 存量 dinoroar_ai.db 启动后无损补齐 5 列
- **WHEN** 服务挂载不包含 `active_profile_key`、`thinking_mode`、`use_json_format`、`temperature_min`、`extra_body_json`、`json_output_mode`、`ai_run_metrics` 归因列或 `ai_tasks.failed_template_ids` 的旧版 `dinoroar_ai.db` 启动初始化时
- **THEN** 系统 SHALL 自动执行幂等加列迁移，保留全部历史配置、任务与指标记录，新增字段安全落为向后兼容默认值或 `NULL`，`ai_service_configs.json_output_mode` 在读取时按旧 `use_json_format` 自动推导兼容值。

#### Scenario: 旧布尔开关 use_json_format 与新三态 json_output_mode 双向同步
- **WHEN** 存量配置行仅设置 `use_json_format = true` 且 `json_output_mode` 为空，或新请求显式更新 `json_output_mode = "json_schema"` / `"off"` 时
- **THEN** 读取配置时前者 SHALL 自动推导为 `json_output_mode = "json_object"`；后者写入时 SHALL 同步将 `use_json_format` 更新为 `true` / `false`，保证旧字段口径一致。

### Requirement: 网关推理适配选项透传、保留键拦截与 llama-server 兼容性
大模型网关 `call_chat_completion` MUST 支持按配置或模板透传 `thinking_mode`（`low` 注入 `{"enable_thinking": true, "reasoning_effort": "low"}`、`off` 注入 `{"enable_thinking": false}`、`default` 不注入）、三态 `json_output_mode`（`off | json_object | json_schema`，向后兼容旧 `use_json_format`）、`temperature_min`（启用保底时抬高温度下限）与 `extra_body`（强校验 JSON 对象、≤ `4096` 字符、禁止覆盖 `model`/`messages`/`stream`）。`expect_json=false` 时 MUST NOT 注入 `response_format`；`expect_json=true` 时 `off` 不注入，`json_object` 注入 `{"type":"json_object"}`，`json_schema` 在提供 `response_schema` 时注入标准 `{"type":"json_schema","json_schema":{...}}`（未提供则回退 `json_object`），且若 `extra_body` 显式携带 `response_format` 则尊重其覆盖（`setdefault` 语义）。当 `apply_temp_floor=false`（如最小连通自检）时，网关 MUST 忽略 `extra_body` 中的 `temperature` 覆盖并保留调用方基准温度；`GatewayChatResult` MUST 回传实际发送给网关的 `effective_temperature` 与 `finish_reason`。网关 MUST 兼容 `llama-server` 模型加载期的 `HTTP 503`（含 `Loading model` / `model is loading` / `unavailable_error`）：`probe_health` 映射为 `online=true, loaded=false`，`call_chat_completion` 映射为 `error_category="loading"`，且后台调度器遇到 `loading` 时 MUST 与 `offline` 一样进入 `sleeping` 休眠态而不消耗失败重试次数。

#### Scenario: 推理适配参数按业务类型精确生效并拦截保留键
- **WHEN** 配置 `thinking_mode="off"`、`json_output_mode="json_schema"`、`temperature_min=0.7` 与自定义 `extra_body`（含 `{"temperature": 0.9, "repeat_penalty": 1.05}`）分别调用带 Schema 的日记分析（`expect_json=true, apply_temp_floor=true`）与连通自检（`expect_json=false, apply_temp_floor=false, temperature=0.0`）时
- **THEN** 日记分析请求体 SHALL 注入 `chat_template_kwargs`、`response_format: {"type": "json_schema", ...}`、生效温度并透传 `repeat_penalty`；连通自检请求体 SHALL 不注入 `response_format` 且保持 `temperature=0.0` 不被 `extra_body.temperature` 覆盖；若尝试保存含 `model`/`messages`/`stream` 的 `extra_body` 则返回 HTTP `400`。

#### Scenario: json_output_mode 三态切换与 extra_body 显式覆盖
- **WHEN** 在 `expect_json=true` 条件下分别设置 `json_output_mode` 为 `"off"`、`"json_object"` 与 `"json_schema"`（带/不带 `response_schema`），或在 `extra_body` 中显式指定自定义 `response_format` 时
- **THEN** `"off"` SHALL 不注入 `response_format`，`"json_object"` SHALL 注入 `{"type": "json_object"}`，`"json_schema"` 带 Schema 时 SHALL 注入完整 `json_schema` 对象（缺省回退 `json_object`）；若 `extra_body` 已含 `response_format` 则 SHALL 保留该显式定义。

#### Scenario: llama-server 503 加载中优雅休眠且不消耗重试次数
- **WHEN** `/health` 或 `/v1/chat/completions` 返回 `HTTP 503` 且响应体包含 `"Loading model"` 时
- **THEN** 探活 SHALL 返回 `online=true, loaded=false`，聊天调用 SHALL 返回 `error_category="loading"`，调度器 SHALL 将任务置为 `sleeping` 且保持 `retry_count` 不变。

#### Scenario: 区分思考结束未闭合标签与真正撞满 max_tokens 截断并输出脱敏诊断
- **WHEN** 模型返回 `content=""` 且 `reasoning_content` 非空，同时 `finish_reason="stop"` 或 `finish_reason="length"` 时
- **THEN** `finish_reason="stop"` 时网关 SHALL 返回 `error_category="empty_content"`、`is_truncated=false` 并提示可能未闭合 `</think>`；`finish_reason="length"` 时 SHALL 返回 `error_category="truncated"`、`is_truncated=true`；若日记分析 JSON 解析失败，日志 SHALL 仅输出脱敏结构诊断（`finish_reason`、长度、token 数与是否含花括号），严禁打印任何模型正文片段。

#### Scenario: 日记分析有正文但撞满 max_tokens 导致 JSON 未闭合时细分为 truncated_json
- **WHEN** 日记分析返回非空正文、`finish_reason="length"`（`is_truncated=true`）且 JSON 解析失败时
- **THEN** 系统 SHALL 返回 `error_category="truncated_json"`、`is_truncated=true` 与中性重试提示文案（不再断言思考过长或引导盲目调大 `max_tokens`），并记录纯脱敏诊断摘要。

## ADDED Requirements

### Requirement: 原生带上限 JSON Schema 单一事实源（覆盖日记分析、素材精排与看图互动）
系统 MUST 在服务端集中维护三类业务任务的标准 JSON Schema（`diary_analysis_text`、`diary_analysis_vision`、`material_search` 及按 `play_mode` 区分的 `photo_play`）。全部数组 MUST 声明 `maxItems`（放宽于服务端归一化裁剪上限），全部字符串 MUST 声明 `maxLength`，全部对象 MUST 声明 `additionalProperties: false`，确保在 `json_output_mode="json_schema"` 时兼容 `llama.cpp` GBNF 约束与 OpenAI/vLLM Structured Outputs，并与外部透传代理零冲突共存。

#### Scenario: 日记分析按是否含有效图片自动切换纯文本与带图 Schema
- **WHEN** `json_output_mode="json_schema"` 下调度器分别分析无有效图片的纯文本日记与携带有效图片槽位的日记时
- **THEN** 纯文本任务 SHALL 注入不含 `photo_plays` 必填项的 `diary_analysis_text` Schema；带图任务 SHALL 注入强制包含 `photo_plays` 的 `diary_analysis_vision` Schema，其中 `deep_discussion` 允许 `object | null`，且所有数组与字符串均携带明确 `maxItems` 与 `maxLength`。

#### Scenario: 层 2 单图看图互动按 play_mode 精确约束 extra 子对象
- **WHEN** 孩子触发 `voice`、`detective`、`encyclopedia` 或 `mini_story` 单图互动且当前模型启用 `json_output_mode="json_schema"` 时
- **THEN** 请求体注入的 `photo_play` Schema SHALL 依据本次实际 `play_mode` 为 `extra` 生成精确属性定义、`maxItems`/`maxLength` 与 `additionalProperties: false`，消除自由对象无上限退化隐患。

#### Scenario: 作文素材精排注入带上限 material_search Schema 且兼容外部代理
- **WHEN** 孩子以 `search_kind="prompt"` 发起深度素材检索且当前模型启用 `json_output_mode="json_schema"` 时
- **THEN** 网关 SHALL 注入含 `matches`、`outline` 与 `writing_tips` 长度上限的 `material_search` Schema；无论直连裸 `llama-server` 还是经由检测到已有 `response_format` 即原样透传的外部代理，请求均 SHALL 正常完成约束解码而不产生冲突。

### Requirement: 脱敏运维指标归因补全
`diary_analysis`、`photo_play` 与 `material_search`（调用大模型分支）在写入 `ai_run_metrics` 时 MUST 记录本次调用的纯脱敏归因字段：`template_id`、`template_name`、`model_name`、`temperature`（实际发送给网关的有效温度）、`finish_reason` 与 `content_len`。严禁将任何日记正文、标题、悄悄话或模型输出文本片段写入指标表。

#### Scenario: 日记分析截断或失败后可按行追溯完整脱敏归因信息
- **WHEN** 某次日记分析或单图看图互动出现 `truncated_json`、`json_parse_error` 或成功返回并落库 `ai_run_metrics` 时
- **THEN** 该条指标行 SHALL 可准确查出对应的 `template_id`、`template_name`、`model_name`、实际生效 `temperature`、`finish_reason` 及输出字符长度 `content_len`，且不含任何敏感正文内容。

### Requirement: 随机模式重试避开本任务已失败模板集合
当随机模板模式下某日记分析任务因模型输出错误、解析失败或超时（排除 `offline`、`loading`、`superseded`）进入重试时，系统 MUST 将本次 `effective_template.id` 追加持久化至 `ai_tasks.failed_template_ids`；后续重试解析随机模板时 MUST 联合排除上次成功反馈模板与本任务已失败模板集合（防止 A→B→A 乒乓）。若排除后无可用启用模板则安全回退全池，固定模板模式（`fixed`）MUST 保持原指定模板不受影响。

#### Scenario: 随机模式连续失败重试不重复抽中已失败模板
- **WHEN** 启用模板池至少包含 3 张模板，某随机模式任务第 1 次使用模板 A 失败、第 2 次使用模板 B 失败，进入第 3 次重试时
- **THEN** 系统在 `ai_tasks.failed_template_ids` 中 SHALL 记录 `[A, B]`，第 3 次抽取模板时 SHALL 同时排除 A 与 B（以及上次成功反馈模板），避免再次抽中已失败模板。

#### Scenario: 固定模板模式与池耗尽安全回退
- **WHEN** 任务显式处于固定模板模式（`fixed`），或随机模式下所有启用模板均已出现在排除集合中（如仅启用 1~2 张模板且均已失败）时
- **THEN** 固定模板模式 SHALL 继续使用原指定模板而不受 `failed_template_ids` 干扰；随机模式池耗尽时 SHALL 安全回退至当前全部启用模板中抽取而不抛异常。

### Requirement: 模型输出关键词与徽章顿号粘连清洗
系统对模型返回的检索扩展词表（`search_keywords`、`scenes`、`characters`、`writing_points`）及 `feedback.badges` 执行归一化时，MUST 对数组元素内夹杂的中文顿号、中英文逗号与分号（`[、,，;；]`）执行二次拆分、去除首尾 `#` 与空白、保序去重，并继续受既有单条最大长度与最大条目数上限约束，防止粘连长串污染标签筛选分面与建议卡徽章展示。

#### Scenario: 单条顿号拼接关键词被自动拆分为独立词条
- **WHEN** 模型返回 `search_keywords: ["操场、接力赛，紧张;释放", "操场"]` 时
- **THEN** 归一化结果 SHALL 拆解并去重为 `["操场", "接力赛", "紧张", "释放"]`，且仍受 `max_items` 与 `max_len` 约束。

#### Scenario: 单条合并徽章被自动拆分为独立短徽章并按上限截断
- **WHEN** 模型返回 `badges: ["细节捕手、真实情感、画面感小达人、故事大王"]` 时
- **THEN** `feedback.badges` 归一化结果 SHALL 拆分为独立徽章词条并按既有上限（如最多 `3` 条）截断为 `["细节捕手", "真实情感", "画面感小达人"]`。

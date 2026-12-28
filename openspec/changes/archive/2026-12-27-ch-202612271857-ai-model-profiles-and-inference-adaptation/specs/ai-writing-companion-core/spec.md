## ADDED Requirements

### Requirement: 运行态模型推理适配参数持久化与平滑扩列迁移
`dinoroar_ai.db` 的 `ai_service_configs` 表 MUST 幂等平滑补齐 `active_profile_key`、`thinking_mode`（默认 `'default'`）、`use_json_format`（默认 `false`）、`temperature_min`（可空）与 `extra_body_json`（默认 `'{}'`）五列，确保旧版数据库升级零数据丢失且默认行为与变更前完全一致。

#### Scenario: 存量 dinoroar_ai.db 启动后无损补齐 5 列
- **WHEN** 服务挂载不包含上述 5 列的旧版 `dinoroar_ai.db` 启动初始化时
- **THEN** 系统 SHALL 自动执行幂等加列迁移，保留全部历史配置与运行记录，新增字段安全落为向后兼容默认值。

### Requirement: 网关推理适配选项透传、保留键拦截与 llama-server 兼容性
大模型网关 `call_chat_completion` MUST 支持按配置或模板透传 `thinking_mode`（`low` 注入 `{"enable_thinking": true, "reasoning_effort": "low"}`、`off` 注入 `{"enable_thinking": false}`、`default` 不注入）、`use_json_format`（仅 `expect_json=true` 时设 `response_format={"type":"json_object"}`）、`temperature_min`（启用保底时抬高温度下限）与 `extra_body`（强校验 JSON 对象、≤ `4096` 字符、禁止覆盖 `model`/`messages`/`stream`）。网关 MUST 兼容 `llama-server` 模型加载期的 `HTTP 503`（含 `Loading model` / `model is loading` / `unavailable_error`）：`probe_health` 映射为 `online=true, loaded=false`，`call_chat_completion` 映射为 `error_category="loading"`，且后台调度器遇到 `loading` 时 MUST 与 `offline` 一样进入 `sleeping` 休眠态而不消耗失败重试次数。

#### Scenario: 推理适配参数按业务类型精确生效并拦截保留键
- **WHEN** 配置 `thinking_mode="off"`、`use_json_format=true`、`temperature_min=0.7` 与自定义 `extra_body` 调用日记分析（`expect_json=true`）或连通自检（`expect_json=false`）时
- **THEN** 日记分析请求体 SHALL 注入 `chat_template_kwargs`、`response_format: {"type": "json_object"}`、温度下限保底与 `extra_body`；连通自检请求体 SHALL 不强制注入 `response_format`；若尝试保存含 `model`/`messages`/`stream` 的 `extra_body` 则返回 HTTP `400`。

#### Scenario: llama-server 503 加载中优雅休眠且不消耗重试次数
- **WHEN** `/health` 或 `/v1/chat/completions` 返回 `HTTP 503` 且响应体包含 `"Loading model"` 时
- **THEN** 探活 SHALL 返回 `online=true, loaded=false`，聊天调用 SHALL 返回 `error_category="loading"`，调度器 SHALL 将任务置为 `sleeping` 且保持 `retry_count` 不变。

#### Scenario: 区分思考结束未闭合标签与真正撞满 max_tokens 截断并输出脱敏诊断
- **WHEN** 模型返回 `content=""` 且 `reasoning_content` 非空，同时 `finish_reason="stop"` 时
- **THEN** 网关 SHALL 返回 `error_category="empty_content"`、`is_truncated=false` 并提示可能未闭合 `</think>`；若日记分析 JSON 解析失败，日志 SHALL 仅输出脱敏结构诊断（`finish_reason`、长度、token 数与是否含花括号），严禁打印任何模型正文片段。


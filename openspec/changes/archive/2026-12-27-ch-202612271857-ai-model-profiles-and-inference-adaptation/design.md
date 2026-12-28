# 设计：服务器多模型配置模板库与推理适配网关

## 1. 存储落位与模板文件 Schema
- **目录解析**：`get_model_profiles_dir()` 优先读取环境变量 `DINOROAR_AI_MODEL_PROFILES_DIR`，默认落盘 `{settings.data_dir}/ai_model_profiles/`，首次使用时自动创建空目录（**零内置个人模型文件**）。
- **单文件 JSON 格式**（`schema_version: 1`）：
  ```json
  {
    "schema_version": 1,
    "profile_key": "my-model",
    "profile_name": "我的模型配置",
    "description": "可选备注",
    "base_url": "http://host:port/v1",
    "api_key": "",
    "model_name": "model-id",
    "image_analysis_enabled": true,
    "max_vision_images": 4,
    "max_tokens": 6144,
    "request_timeout_seconds": 180,
    "max_concurrency": 1,
    "normal_cooldown_seconds": 5,
    "backfill_cooldown_seconds": 20,
    "offline_probe_interval_seconds": 180,
    "thinking_mode": "default",
    "use_json_format": false,
    "temperature_min": null,
    "extra_body": {},
    "updated_at": "2026-12-27 19:00:00"
  }
  ```
- **写入安全性**：
  - `profile_key` 严格白名单校验（剥离末尾 `.json`，禁 `/`, `\`, `..`, 前导 `.` 及非法字符，长度 `1~80`），并以 `resolved.parent == base_dir.resolve()` 兜底防路径穿越。
  - 同目录 `.tmp` 写入 → `flush + fsync` → `os.replace` 原子替换；非 Windows 环境设置 `0o600` 权限保护密钥。
  - 单个 JSON 损坏时列表返回 `corrupted=True` 条目，不影响其余模板浏览、删除或主服务运行。

## 2. 运行态与模板库边界（交互习惯 A）
- **随模板切换的字段**：连接与鉴权（`base_url`、`api_key`、`model_name`）、视觉能力（`image_analysis_enabled`、`max_vision_images`）、调度与输出预算（`max_tokens`、`request_timeout_seconds`、`max_concurrency`、`normal_cooldown_seconds`、`backfill_cooldown_seconds`、`offline_probe_interval_seconds`）、推理适配参数（`thinking_mode`、`use_json_format`、`temperature_min`、`extra_body_json`）与激活标记 `active_profile_key`。
- **留在全局 `dinoroar_ai.db` 不受切换影响的字段**：`enabled`、`companion_name`、`default_style_level`、`default_template_mode`、`default_template_id`、`allow_child_template_switch`、`read_*` 蛋能量规则、`backfill_paused`、账号白名单、任务队列、历史分析与指标。
- **交互 A 规则**：
  - 编辑表单点「仅保存当前运行配置」只更新 `dinoroar_ai.db`，绝不覆写模板文件（模板列表比对后展示「运行态有未同步修改」轻提示）；
  - 点击「更新当前模板」经 `showConfirm` 确认后覆写当前激活模板文件；
  - 点击「另存为模板」或「将当前配置存为模板」打开 `AiModelProfileSaveModal`，同名文件默认返回 HTTP `409`，经管理员确认后以 `overwrite: true` 覆盖；
  - 点击「试连」严格使用目标模板文件内的真实密钥与推理选项（禁用回退线上 DB 密钥），不修改运行态；
  - 点击「切换加载」原子覆盖运行态模型字段、清理健康探活缓存并唤醒调度器。

## 3. 推理适配网关与 `llama-server` 兼容
- 独立纯逻辑模块 `services/ai/gateway_options.py` 封装：
  - `thinking_mode`: `"low"` 注入 `chat_template_kwargs={"enable_thinking": True, "reasoning_effort": "low"}`；`"off"` 注入 `{"enable_thinking": False}`；`"default"` 不注入；若 `extra_body` 同时含 `chat_template_kwargs` 则合并并由显式键优先覆盖。
  - `use_json_format`: 仅在 `expect_json=True` 时 `body.setdefault("response_format", {"type": "json_object"})`（避免干扰非 JSON 的连通性自检）。
  - `temperature_min`: 仅在 `apply_temp_floor=True` 且非空时执行 `max(temperature, temperature_min)`。
  - `extra_body`: 强校验为 JSON 对象、序列化长度 `<= 4096` 字符且禁止包含保留键 `model` / `messages` / `stream`。
- **503 加载态兼容**：`probe_health()` 与 `call_chat_completion()` 识别 `status_code == 503` 且响应体包含 `loading model` / `model is loading` / `unavailable_error` 为 `loaded=False` / `error_category="loading"`；`worker.py` 对 `("offline", "loading")` 均转入 `sleeping` 且不消耗重试次数。
- **空正文细分与脱敏诊断**：`content` 为空且 `reasoning_content` 非空时，`finish_reason == "stop"` 判为 `empty_content`（`is_truncated=False`，提示可能未闭合 `</think>`），否则仍判为 `truncated`（`is_truncated=True`）；`analyzer.py` 在 JSON 解析失败时仅记录脱敏摘要（`finish_reason`、长度、token 数、是否含花括号），严禁记录任何正文。

## 4. `dinoroar_ai.db` 平滑迁移
在 `ai_database.py` 为 `ai_service_configs` 幂等补齐 5 列：
- `active_profile_key VARCHAR(128) NOT NULL DEFAULT ''`
- `thinking_mode VARCHAR(16) NOT NULL DEFAULT 'default'`
- `use_json_format BOOLEAN NOT NULL DEFAULT 0`
- `temperature_min FLOAT`
- `extra_body_json TEXT NOT NULL DEFAULT '{}'`


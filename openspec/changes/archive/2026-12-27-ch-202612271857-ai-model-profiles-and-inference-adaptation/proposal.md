# 提案：服务器多模型配置模板库与推理适配网关

## 背景与问题
1. **模型切换成本高且易出错**：目前 `dinoroar_ai.db` 仅保存单一运行态配置，切换内网模型时（如在 Strata `qwen4-35b-a3b-balanced` 与 `llama-server` 新模型之间切换）需手工重写 URL、API Key、Model ID 与调度参数；2026-12-27 切换实测中已出现因密钥未同步导致的 `HTTP 401` 连续重试消耗。
2. **新推理框架协议与思考策略差异**：不同模型/引擎对默认思考强度（如 `chat_template` 强开 `reasoning_effort='xhigh'`）、低温采样（`0.31~0.42` 易诱发思考死循环）、JSON 语法约束及模型加载期 `HTTP 503 Loading model` 行为各异，缺乏按模型独立保存与透传的推理适配参数。
3. **零硬编码个人内网配置红线**：用户个人内网模型参数绝不应写死在代码初始化逻辑或 Git 仓库中，而应以独立 `.json` 模板文件持久化在服务器数据目录中，支持在 Web 管理端自由浏览、保存、试连与一键切换。

## 变更目标
1. 新增服务器持久化目录 `{DATA_DIR}/ai_model_profiles/*.json`（支持环境变量 `DINOROAR_AI_MODEL_PROFILES_DIR` 覆盖），一模型一独立 `.json` 文件，零预置个人模型。
2. 为运行态 `AiServiceConfig` 与模型模板文件统一纳入**模型推理适配参数**：`thinking_mode`（`default | low | off`）、`use_json_format`、`temperature_min`、`extra_body`（含保留键拦截），以及网关对 `llama-server` `HTTP 503 Loading model` 与 `finish_reason="stop"` 空正文的兼容性与纯脱敏格式诊断日志。
3. Web 管理端「🔌 连接与密钥」采用**交互习惯 A**（运行态配置与模板库适度解耦）：支持浏览模板列表、将当前线上配置一键存为模板、不切线上的独立试连、一键切换加载、仅保存运行态、更新当前模板、另存为新模板及删除模板（全流程脱敏且使用 `BaseModal` / `showConfirm` / `showToast`）。

## 非目标与边界
- 不预置任何具体个人模型、内网 IP 或真实 API Key。
- 不修改核心业务库 `dinoroar.db`，不影响孩子端 Web 或 Android 客户端接口契约。
- 切换模型模板绝不覆盖总开关、伙伴昵称、孩子账号白名单、成长风格档位、文学模板、阅读蛋能量规则或 `backfill_paused` 状态。


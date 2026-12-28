## ADDED Requirements

### Requirement: 服务器多模型配置模板文件库（JSON 持久化与零硬编码）
系统 MUST 支持将不同大模型的连接鉴权、视觉上限、调度限流与推理适配参数保存为服务器持久化目录 `{DATA_DIR}/ai_model_profiles/*.json` 下的独立 JSON 模板文件，严禁在初始化代码或仓库中预置或硬编码任何个人私密模型配置。全部 `/api/admin/ai/model-profiles*` 接口 MUST 强制 `Depends(get_current_admin)` 鉴权，所有列表与响应 MUST 仅返回脱敏后的 API Key 掩码（严禁下发明文密钥）。单个模板文件 JSON 损坏时系统 MUST 容错标记为 `corrupted=true`，不得影响其余模板浏览、删除或主服务运行。

#### Scenario: 将当前线上配置一键固化为服务器独立模板并脱敏回显
- **WHEN** 管理员在「🔌 连接与密钥」点击「将当前配置存为模板」，输入合法模板文件名与名称并提交（`from_current_config=true`）时
- **THEN** 后端 SHALL 通过原子写入将当前运行态的全部模型参数（含数据库内真实 API Key）保存至 `{DATA_DIR}/ai_model_profiles/<key>.json`（非 Windows 权限 `0600`），接口响应 SHALL 仅回显脱敏后的 `api_key_masked` 且不修改当前运行态配置。

#### Scenario: 同名模板防误覆盖与非法路径拦截
- **WHEN** 管理员保存已存在同名模板且未传 `overwrite=true`，或传入含 `..`、`/`、`\` 的非法 `profile_key` 时
- **THEN** 同名未确认覆盖 SHALL 返回 HTTP `409`，前端通过自定义确认弹窗（`showConfirm`）二次确认后再带 `overwrite=true` 提交；非法路径参数 SHALL 一律返回 HTTP `400` 拦截。

#### Scenario: 隔离试连模板与一键原子切换加载
- **WHEN** 管理员在模板列表中点击某模板的「试连」，或在确认弹窗后点击「切换加载」时
- **THEN** 「试连」SHALL 严格使用该模板文件自身的 URL、真实 API Key 与推理适配参数执行探活与最小对话（不回退线上密钥、不改写运行态）；「切换加载」SHALL 原子覆盖 `dinoroar_ai.db` 中的模型相关字段并更新 `active_profile_key`、清理健康缓存并唤醒调度器，且绝不改变总开关、伙伴昵称、白名单、风格模板、蛋能量规则或 `backfill_paused`。

#### Scenario: 非管理员越权访问模型模板接口被拒绝
- **WHEN** 普通孩子账号或未登录用户调用 `/api/admin/ai/model-profiles*` 任意接口时
- **THEN** 服务端 SHALL 返回 HTTP `401` 或 `403`，严禁泄露任何模板列表或配置信息。

### Requirement: 交互习惯 A 与模型推理适配参数管理界面
管理端「🔌 连接与密钥」页面 MUST 支持配置 `max_vision_images`（`1~6`）及「模型推理适配参数」区块（`thinking_mode`：`default | low | off`、`use_json_format` 开关、`temperature_min` 选填与 `extra_body` JSON 对象透传），并遵循运行态与模板库解耦的交互习惯 A：底部提供「连通性自检」「仅保存当前运行配置」「更新当前模板」（有激活模板时显示）与「另存为模板」操作。全部弹窗与确认提示 MUST 复用 `BaseModal.vue`、`showConfirm()` 与 `showToast()`，严禁使用原生弹窗 API。

#### Scenario: 管理员仅修改运行态配置时提示未同步而不误覆写模板
- **WHEN** 当前已激活某稳态模板，管理员调整表单中的推理适配参数或 `max_tokens` 并点击「仅保存当前运行配置」时
- **THEN** 后端 SHALL 仅更新 `dinoroar_ai.db` 而不改动原 `.json` 模板文件；模板列表 SHALL 标记当前激活模板为「运行态有未同步修改」，由管理员决定是否点击「更新当前模板」或「另存为模板」。


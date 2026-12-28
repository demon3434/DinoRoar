# Proposal

## Why

玩客云生产环境实机排查与原报文复现暴露出看图互动（逗一逗小恐龙）与文学风格化用的三大系统性缺陷：① 在 `thinking_mode="off"` + `json_schema` 受控解码下，`clarity` 与前置布尔位 `skip_play` 契约不对称、铁律“杂乱无主体”误伤日常桌面照、层 1 `photo_plays` 缺 `minItems` 约束以及图鉴卡名称写死“恐龙博物图鉴”，导致模型在完全看懂画面并写出 300+ 字优质正文的同时误吐 `skip_play: true`（或层 1 吐空数组 `[]`），被后端 `or` 条件一刀切误杀为 `unreadable`（造成大图图鉴卡连续失败、常规带图日记高达 34% 漏生拍立得彩蛋），且异步队列将 `unreadable` 当作 `ok=True` 终态不触发自动换作家重试、指标假绿 100%；② 提示词注入作家真名与书名却缺失“无痕化用、严禁点名”铁律与后置拦截，导致模型偷懒在正文中冒出“苏老夫子”“苏轼那种豁达劲儿”“欧·亨利式的反转”等作家穿帮字样；③ 内置模板播种函数 `seed_builtin_templates` 对存量 `template_key` 只插不更，导致线上数据库滞留早期旧版模板文案，后续 `.toml` 规则升级无法自动同步生效。现在亟需一次性根治上述缺陷，并在 `186` 测试服镜像玩客云全量正式数据、清空旧分析结果全量重跑验收。

## What Changes

- **重构看图弃权契约、Schema 顺序与后端容错采信（消除假性 `unreadable` 与层 1 空彩蛋）**：
  - 在 `output_schemas.py` 中调整单图看图互动 `photo_play` 与层 1 `diary_analysis_vision.photo_plays` 的字段顺序（将内容字段置于弃权位之前，并以 `clarity: "clear" | "partial" | "unclear"` 作为清晰度主导真相源），同时为带图日记 `photo_plays` 增加 `minItems: 1` 约束（`comfort` 模式下仍由归一化器静默清空），杜绝常规带图日记在长 JSON 末尾偷懒输出空数组 `[]`；
  - 更新 `prompt_defaults.toml` 铁律第 6 条：移除误伤日常桌面照的“杂乱无主体”表述，明确“只要能辨认主要人物、物件或场景即判 `clear`/`partial` 且 `skip_play=false`；仅全黑/全白/重度糊成色块完全无法辨认任何物体时才判 `unclear`”；将 `PLAY_MODE_LABELS["encyclopedia"]` 统一修正为全场景兼容的 `"恐龙图鉴卡"`（并在 `extra.card_type` 合法时优先回填具体卡名）；
  - 升级 `photo_play_service.py` 与 `analyzer_normalizer.py`：只要本地像素预检非 `unreadable`、模型返回 `clarity in ("clear", "partial")` 且正文非空有效（非照抄提示词示范占位词），即便 `skip_play=true` 也采信有效正文落库；同步修复 `collect_avoid_repeat_texts` 双重书名号 `《《...》》`、过滤照抄示范原句及清洗字符串尾部 ` }"` 等受控解码碎字符。
- **看图异步队列防假盲自动换作家重试与真实脱敏指标记账**：
  - 当本地像素预检非 `unreadable`（如 `clear` 或同图已有其他花样成功缓存），模型却返回 `unclear`/空正文弃权（`model_abstain`）或触发作家名号穿帮（`persona_leak`）时，`ai_run_metrics` 如实记为 `success=False` 及对应脱敏 `error_category`，异步队列不再直接作 `unreadable` 终态退出，而是在随机模式下将当前不适配 `template_id` 记入 `failed_template_ids` 并自动消耗重试配额静默换作家重跑；仅当重试耗尽仍判 `unclear` 时才落为 `unreadable` 温和提示。
- **建立“作家风格无痕化用”双保险（提示词隐身铁律 + 零硬编码名号穿帮硬拦截）**：
  - 在 `diary.base_rules`、`photo.shared_rules` 及日记/看图文学风格拼接块中注入【无痕化用铁律】：明确唯一身份始终为 `{companion_name}`，仅暗中借用观察视角、句式节奏与修辞神韵，严禁在任何输出字段提及所借用作家姓名、字号、尊称（如“苏老夫子”“东坡”“欧·亨利式”）、代表作书名或直接默写古诗词原句；
  - 巡检优化双 TOML 分片 33 套内置模板：去除诱导点名书名的规则句式（如《俗世奇人》《飞鸟集》等），为自然/奇人类模板补齐室内人物与学习场景的观察迁移指引，并在 TOML 模板元数据中配置 `persona_leak_terms`（字号/别称/高频名句/代表作）；
  - 新增零硬编码穿帮校验模块（动态聚合模板 `badge_label`、姓氏尊称派生词与 TOML `persona_leak_terms`，豁免孩子日记原文自带词汇）：一旦检出作家穿帮，自动触发带纠偏提示的进程内快速重采样或队列换模板重试，绝不让穿帮文案落库。
- **打通内置文学模板 TOML 平滑升级同步（保护管理员手动定制修改）**：
  - 为 `ai_prompt_templates` 幂等扩列 `builtin_spec_hash`，在 `seed_builtin_templates` 启动时精准识别“未曾被管理员手动改写的存量旧版内置模板”并自动同步至最新 TOML 定义，同时 100% 保留管理员自定义模板与已手动定制修改过的内置模板字段。
- **Non-goals（明确边界与 Android 语音灵动岛评估）**：
  - 本变更纯属后端提示词工程、JSON Schema、归一化校验、异步队列重试策略与内置模板同步升级，**不改动任何 Android / Vue 3 / 孩子端 Web 页面布局，不新增或修改任何 Android 文本输入框或搜索框**（既有大图看图浮层保持纯点选态与语音灵动岛隐藏规范不变，无需 Android 端改造或重编 APK）；
  - 本阶段验证严格在 `186` 测试服务器进行（将玩客云正式数据全量同步至 `186`，清空已分析 AI 派生内容后触发全量重新分析并核验层 1/层 2 生成结果），未经用户后续明确指令绝不推送阿里云或改动玩客云线上数据。

## Capabilities

### New Capabilities
<!-- 无新增独立顶层能力域 -->

### Modified Capabilities
- `ai-writing-companion-core`: 升级单次双档案与单图看图互动的 JSON Schema 约束、清晰度弃权采信判定、作家风格无痕化用防穿帮校验、防假盲队列换模板自动重试与脱敏指标分类，以及内置 33 套文学模板基于规格指纹的无损升级同步机制。

## Impact

- **后端代码（`backend/app/`）**：`models_ai.py`、`ai_database.py`（`ai_prompt_templates.builtin_spec_hash` 平滑加列）、`services/ai/output_schemas.py`、`services/ai/prompt_defaults.toml`、`services/ai/literary_templates_defaults.toml`、`services/ai/literary_templates_extended.toml`、`services/ai/prompt_registry.py`、`services/ai/prompt_template_service.py`、`services/ai/prompts.py`、`services/ai/photo_prompts.py`、`services/ai/analyzer.py`、`services/ai/analyzer_normalizer.py`、`services/ai/photo_play_service.py`、`services/ai/photo_play_helpers.py`、`services/ai/photo_play_queue.py` 及新增轻量校验辅助模块 `services/ai/persona_guard.py`（严守单文件 `≤ 500` 行与零硬编码作家门禁），同步登记 `docs/reusable_modules_guide.md`。
- **客户端兼容性**：API 路径与响应 DTO 字段 100% 向后兼容，Android 与 Web 客户端零改动即可获得高成功率看图互动与纯净无穿帮文风。
- **测试与 186 实据仿真验收**：新增/更新后端单元测试覆盖假性 `skip_play` 采信、`persona_leak` 拦截重试、双重书名号清洗与内置模板升级同步；部署 `186` 后全量迁入玩客云正式数据、清空 AI 已分析表并重跑全量日记与看图花样完成端到端质量审计。


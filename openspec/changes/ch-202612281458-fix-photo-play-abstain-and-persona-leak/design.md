# Design

## Context

详见 `proposal.md - Why`。当前内网主力推理环境为 `qwen38-zh-writing`（运行于 `llama-server` / OpenAI 兼容网关，配置 `thinking_mode = "off"` + `json_output_mode = "json_schema"`）。在零 `<think>` 思考缓冲的 GBNF 语法约束解码下，模型完全按 JSON Schema `properties` 声明顺序自左向右逐 token 生成；与此同时，仓库已有文件行号接近 500 行红线（`prompt_template_service.py` 现为 494 行、`analyzer.py` 现为 469 行、`photo_play_service.py` 现为 421 行），且存在自动化门禁 `test_08_zero_hardcoding_gate` 严禁在 Python/Vue/JS/Kotlin 源码中硬编码任何具体作家名或分类清单。

## Goals / Non-Goals

**Goals:**
- 彻底消除清晰/局部遮挡照片在层 2（大图 4 花样）与层 1（日记拍立得彩蛋）中的假性弃权（False Unreadable）与空数组漏生成，对真正已生成的有效正文零误杀采信，对偶发模型弃权自动换作家模板静默自愈重试；
- 从提示词（隐身化用铁律 + 模板去书名诱导）与代码后置硬防线（零硬编码作家名号/别称/代表作穿帮检测 + 自动纠偏重试）双向根绝“苏老夫子 / 苏轼 / 欧·亨利式”等作家名号乱入正文；
- 打通内置 33 套文学模板在存量 SQLite 数据库上的无损自动升级同步，同时 100% 保护管理员手动修改过的模板；
- 严格遵守单文件 `≤ 500` 行与全栈零硬编码门禁，并在 `186` 测试服利用玩客云全量正式数据完成全库清零重跑闭环审计。

**Non-Goals:**
- 不改动任何前端/移动端 UI 布局、路由或 DTO 结构，不新增任何 Android 文本输入框（Android 端大图看图浮层维持纯点选态与语音灵动岛隐藏规范，免重编 APK）；
- 本次测试部署与全量重跑仅在 `186` 测试服（`192.168.7.186`）执行，绝不修改玩客云（`192.168.7.52`）生产库或未经指令推送阿里云镜像仓库。

## Decisions

### 1. 模块职责切分与 500 行上限守卫（新建共享底座 `services/ai/persona_guard.py`）
- **决策**：查阅 `docs/reusable_modules_guide.md` 后，针对跨 `analyzer.py`（层 1）与 `photo_play_service.py`（层 2）共用的 **“作家名号穿帮检测 + 受控解码碎字符/双重书名号/示范照抄清洗 + 内置模板规格指纹计算与升级同步”** 抽离为单一可复用模块 `backend/app/services/ai/persona_guard.py`（控制在 ~210 行），并将 `prompt_template_service.py`（原 494 行）中的内置模板播种同步细节下沉至该模块，使 `prompt_template_service.py` 降至 ~450 行、`analyzer.py` 保持 ≤ 490 行、`photo_play_service.py` 保持 ≤ 470 行，全部严格 ≤ 500 行，并同步登记至 `docs/reusable_modules_guide.md`。
- **备选方案对比**：若直接把穿帮检测与指纹比对塞进 `prompt_template_service.py` 和 `analyzer.py`，两者将双双突破 500 行红线并产生重复逻辑，故舍弃。

### 2. Schema 字段重排 + `clarity` 单一主导采信（解决 `thinking_mode="off"` 前置布尔误弃权）
- **决策**：
  1. **JSON Schema 重排与层 1 `minItems: 1`**：在 `output_schemas.py` 中，将 `build_photo_play_schema` 的 `properties` 顺序调整为 `clarity` → `lens_label` → `headline` → `content_text` → `extra` → `skip_play`（层 1 `photo_plays` 项同理将 `skip_play` 移至末尾，并为 `diary_analysis_vision.photo_plays` 声明 `minItems: 1, maxItems: 4`）。让模型先完成画面观察与正文撰写，最后再决定 `skip_play`，从自回归因果顺序上消除“未看先弃权”和“长 JSON 末尾空数组偷懒”（当 `response_mode == "comfort"` 时仍由 `normalize_diary_photo_plays` 静默丢弃搞笑彩蛋）。
  2. **提示词对称契约与场景泛化**：在 `prompt_defaults.toml` 铁律第 6 条中删去误伤《桌面非常的乱》等日常照的“杂乱无主体”字样，显式规定“当 `clarity` 为 `clear` 或 `partial` 时，`skip_play` 必须为 `false`；仅整图全黑/全白/重度模糊连任何物体轮廓都无法辨认时才设 `clarity="unclear", skip_play=true`”；将 `PLAY_MODE_LABELS["encyclopedia"]` 由 `"恐龙博物图鉴"` 改为全题材兼容的 `"恐龙图鉴卡"`（当 `extra.card_type` 在 6 类标准卡型内时优先作为 `lens_label` 落库）。
  3. **后端容错采信**：在 `photo_play_service.py` 与 `analyzer_normalizer.py` 中，只要本地 `prepare_vision_image` 非 `unreadable`，且模型返回 `clarity in ("clear", "partial")` 且清洗后的正文非空（且非照抄示范原句），**即便 `skip_play == true` 也直接采信正文**；仅当 `clarity == "unclear"` 或清洗后正文为空时才判为模型弃权。

### 3. 防假盲队列自动换作家重试与真实脱敏指标记账
- **决策**：区分 **“本地物理废片（`local_unreadable`）”** 与 **“清晰图上的模型弃权（`model_abstain`）”**：
  - 本地 `prepare_vision_image` 直接判为 `unreadable` 的极端纯黑/纯白废片：不调用大模型，直接返回 `unreadable=True` 终态，不计失败重试；
  - 本地预检通过（`clear` 或 `low_clarity_warn`）而大模型返回 `clarity == "unclear"` 或空正文时：`record_ai_run_metric` 如实记为 `success=False, error_category="model_abstain"`（告别虚假 100% 成功率）；在 `generate_or_get_photo_play` 返回体（或内部标记）中携带 `model_abstain` 信号，由 `execute_single_photo_play_task` 在 `retry_count < max_retries` 时自动把当前随机模板记入 `failed_template_ids` 并置 `pending`（1~2 秒短延迟）自动换一位更契合的作家重试；仅当重试耗尽仍一致弃权时，才将任务终态置为 `unreadable` 并写入温和提示。

### 4. 零硬编码“作家风格无痕化用”双防线（Prompt 隐身铁律 + `persona_guard.py` 拦截重采样）
- **决策**：
  1. **TOML 数据层**：在 `literary_templates_defaults.toml` 与 `literary_templates_extended.toml` 的 33 套 `[[templates]]` 中：① 清理 `photo_style_rule` / `diary_style_rule` 中诱导点名书名的表述（如《俗世奇人》《飞鸟集》），并为法布尔、梭罗、柳宗元、冯骥才等补充室内人像/学习场景观察迁移指引；② 为每位作家配置 `persona_leak_terms`（逗号分隔的字号、别称、尊称、高频代表作与招牌原句，如 `su_shi` 配置 `"苏轼,苏东坡,东坡,苏子,子瞻,苏老夫子,苏仙,东坡居士,一蓑烟雨任平生,大江东去,把酒问青天"`），Python 源码中保持**零硬编码任何作家姓名**以 100% 通过 `test_08_zero_hardcoding_gate`。
  2. **提示词层**：在 `diary.base_rules`、`photo.shared_rules` 及 `_build_literary_style_block` / `_build_photo_literary_block` 中强注入【无痕化用铁律】，严禁在任何输出文本中提及所借用作家姓名、字号、尊称（如“×老夫子”“×先生”“××式”）、代表作书名或背诵原诗原词。
  3. **代码后置硬拦截与自愈**：`detect_author_persona_leak(template, generated_texts, child_raw_text)` 动态提取该模板的 `badge_label`、`name` 前缀、常见中文姓氏尊称派生词（如 `{姓}老夫子`、`{名}式`）及 TOML `persona_leak_terms`，剔除 `child_raw_text`（日记标题+正文+悄悄话+照片备注）中原本就已出现的词汇后扫描模型输出文本：
     - 若检出穿帮：`record_ai_run_metric(..., success=False, error_category="persona_leak")`，并在当前推理调用内**立即附加一条强纠偏提醒进行 1 次快速重采样**（直接告诉模型“上一次草稿误提了禁词 `{leaked_term}`，请立即删除一切作家名号与原诗引用重写”）；若重采样后仍穿帮，则交由异步队列计入 `failed_template_ids` 自动换其他作家模板重试，确保 0 条穿帮文案落入 `ai_diary_feedbacks` 或 `ai_photo_plays`。

### 5. 基于 `builtin_spec_hash` 的存量内置模板无损自动升级
- **决策**：在 `ai_prompt_templates` 新增 `builtin_spec_hash = Column(String(64), nullable=False, default="")`（由 `ai_database.py` 启动幂等 `ALTER TABLE` 补齐）：
  - 计算函数 `compute_builtin_spec_hash` 对 `_BUILTIN_SYNC_FIELDS` 规范化 JSON 取 SHA-256；
  - 新插入或管理员点击「恢复出厂默认」时，写入最新 `toml_hash`；
  - 启动执行 `seed_builtin_templates` 时，对每条已存在 `is_builtin=True` 记录：
    1. 先执行既有 `realign_old_cats` 与 `legacy_cat_map` 分类迁移；
    2. 若 `row.builtin_spec_hash` 非空：比对当前数据库行计算的 `row_hash` 与 `row.builtin_spec_hash`——若相等（说明管理员未曾手动修改过该模板），且 `row.builtin_spec_hash != toml_hash`，则自动应用最新 TOML 字段并更新 `builtin_spec_hash = toml_hash`；若不相等（说明已被管理员或测试定制修改过），则完全保留现值不覆盖；
    3. 若 `row.builtin_spec_hash` 为空（如玩客云 / `186` 升级前的存量库）：只要 `row.category` 属于内置标准分类集（非管理员自建的外部自定义分类），自动升级同步为最新 TOML 规格并盖上 `builtin_spec_hash = toml_hash`。

## Risks / Trade-offs

- **[Risk] 孩子日记本身就在写某位作家（如读后感《读〈昆虫记〉》或背古诗《水调歌头》）被误判穿帮** → **Mitigation**：`detect_author_persona_leak` 强制传入 `child_raw_text`（标题 + 正文 + 悄悄话 + 照片备注），凡在孩子原文中已出现的词条自动加入本次豁免白名单，绝不误伤正常呼应。
- **[Risk] `186` 测试服全量拷入玩客云正式数据重跑 150+ 篇日记耗时较长或影响线上** → **Mitigation**：严格单向从玩客云只读拉取 `dinoroar.db`、`dinoroar_ai.db`（保留模型连接配置与白名单策略，仅清空已分析派生表 `ai_diary_feedbacks`、`ai_essay_materials`、`ai_essay_materials_fts`、`ai_golden_phrases`、`ai_photo_plays`、`ai_tasks`、`ai_photo_play_tasks`、`ai_notifications`）及 `uploads/attachments/` 至 `186` 测试目录；在 `186` 调短补跑冷却间隔加速消化并全程监控进度，玩客云生产环境保持绝对只读零触碰。

## Migration Plan

1. 完成后端代码与 TOML 升级，通过本地全套单元测试（含零硬编码门禁、假性 `skip_play` 采信、作家穿帮拦截重试、存量模板平滑升级）；
2. 使用标准脚本 `.\venv\Scripts\python.exe deploy_186.py` 增量部署至 `186` 测试服（不推送阿里云）；
3. 从玩客云（`192.168.7.52`）只读备份正式 `dinoroar.db`、附件图片目录及 AI 连接配置替换到 `186`（`192.168.7.186`），在 `186` 上全量清空已分析 AI 内容后触发全量日记重分析与重点照片（含《背单词》4 花样）实测，逐项核查层 1 拍立得彩蛋生成率、层 2 四花样成功率及零作家名号穿帮。


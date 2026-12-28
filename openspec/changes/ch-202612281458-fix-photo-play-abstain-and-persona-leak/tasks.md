# Tasks

## 1. 数据库平滑迁移、内置模板指纹同步与零硬编码穿帮底座

- [x] 1.1 在 `backend/app/models_ai.py` 与 `backend/app/ai_database.py` 中为 `ai_prompt_templates` 新增 `builtin_spec_hash`（`VARCHAR(64) NOT NULL DEFAULT ''`）及启动幂等加列迁移，运行数据库初始化检查确认旧库无损扩列
- [x] 1.2 新建共享辅助模块 `backend/app/services/ai/persona_guard.py`（控制在 ≤ 250 行），实现零硬编码作家名号/尊称/代表作穿帮检测（支持孩子日记原文词汇豁免）、受控解码尾部碎字符与双重书名号清洗、提示词示范原句照抄识别，以及内置模板 `builtin_spec_hash` 指纹计算与未定制内置模板自动升级同步函数，并在 `docs/reusable_modules_guide.md` 同步登记该模块
- [x] 1.3 重构 `backend/app/services/ai/prompt_template_service.py`（降至 ≤ 460 行）接入 `persona_guard.py` 的指纹升级同步与恢复出厂默认指纹写回逻辑，在 `backend/tests/test_ai_prompt_workshop.py` 补充存量旧版模板自动升级、管理员定制保护及 `test_08_zero_hardcoding_gate` 零硬编码门禁测试并验证通过

## 2. 提示词无痕化用铁律、33 套作家模板调优与 JSON Schema 重构

- [x] 2.1 更新 `backend/app/services/ai/prompt_defaults.toml`、`prompts.py` 与 `photo_prompts.py`：注入【风格无痕化用铁律】（严禁输出作家姓名/字号/尊称/书名/背诵原诗）、修正铁律第 6 条对称弃权契约（删除误伤日常桌面照的“杂乱无主体”，明确 `clarity` 为 `clear|partial` 时禁设 `skip_play=true`）、去除示范占位词 `"简短俏皮回应"`，并将 `PLAY_MODE_LABELS["encyclopedia"]` 统一为 `"恐龙图鉴卡"`
- [x] 2.2 升级 `backend/app/services/ai/literary_templates_defaults.toml` 与 `literary_templates_extended.toml`：去除 33 套内置模板中诱导点名书名的表述（如《俗世奇人》《飞鸟集》等），为法布尔、梭罗、柳宗元、冯骥才等补充室内人像与学习场景观察迁移指引，并补齐每套模板的 `persona_leak_terms` 元数据
- [x] 2.3 更新 `backend/app/services/ai/output_schemas.py`：将 `build_photo_play_schema` 与 `build_diary_analysis_schema` 中看图条目的观察与正文字段排在 `skip_play` 之前，并为带图日记 `diary_analysis_vision.photo_plays` 设置 `minItems: 1`；运行 `backend/tests/test_ai_native_schema_and_observability.py` 验证 Schema 结构与上限约束通过

## 3. 层 1/层 2 清晰度主导采信、穿帮自动纠偏重采样与队列防假盲重试

- [x] 3.1 更新 `backend/app/services/ai/analyzer_normalizer.py` 与 `analyzer.py`（保持单文件 ≤ 500 行）：当本地预检通过且 `clarity in ("clear", "partial")` 且 `bubble` 非空非照抄示范时采信拍立得彩蛋（不受误置 `skip_play=true` 误杀）；接入 `detect_author_persona_leak` 对总评/回信/建议/彩蛋执行穿帮检测（命中时记录 `persona_leak` 脱敏指标并触发 1 次纠偏重采样或队列排除该模板重试），运行 `backend/tests/test_ai_comfort_and_photo_play.py` 验证通过
- [x] 3.2 更新 `backend/app/services/ai/photo_play_helpers.py`、`photo_play_service.py` 与 `photo_play_queue.py`（保持单文件 ≤ 500 行）：修复 `collect_avoid_repeat_texts` 双重书名号 `《《...》》`；`clarity in ("clear", "partial")` 且正文有效时直接采信并优先采用合法 `extra.card_type` 作为图鉴镜头名；接入作家穿帮纠偏重采样；当本地预检非 `unreadable` 而模型返回 `unclear`/空正文（`model_abstain`）或穿帮未消除时，`ai_run_metrics` 记 `success=False` 并在随机模式下写入 `failed_template_ids` 自动换作家重试（仅物理废片或重试耗尽才置 `unreadable` 终态），运行 `backend/tests/test_ai_photo_play_queue.py` 验证通过
- [x] 3.3 执行全量后端 AI 测试套件与三端源码 500 行硬性上限扫描，确认全部单元测试 100% 通过且无任何在用手写源码文件超过 500 行

## 4. 186 测试服部署、玩客云正式数据全量替换与清零全量重跑核查

- [x] 4.1 使用标准增量脚本 `.\venv\Scripts\python.exe deploy_186.py` 将最新后端代码部署至 `186` 测试服务器（`192.168.7.186:8081`，严禁推送阿里云），检查容器启动日志确认 `ai_prompt_templates.builtin_spec_hash` 平滑扩列与 33 套内置模板升级同步生效
- [x] 4.2 从玩客云（`192.168.7.52`）只读拉取全量正式数据（`dinoroar.db`、`dinoroar_ai.db` 连接/白名单配置及 `/mnt/usb/dinoroar/uploads` 附件文件）完整替换至 `186` 测试服务器持久化目录（玩客云全程保持只读零改动），并在 `186` 上全量清空所有已分析的 AI 派生内容（`ai_diary_feedbacks`、`ai_essay_materials`、`ai_essay_materials_fts`、`ai_golden_phrases`、`ai_photo_plays`、`ai_tasks`、`ai_photo_play_tasks`、`ai_notifications`、`ai_run_metrics`）后校验上述表记录数均为 `0` 且 33 套最新内置模板完整就绪
- [x] 4.3 在 `186` 测试服触发启用账号全部存活日记的全量重新分析，并对《背单词》等代表性照片触发层 2「逗一逗小恐龙」全部 4 个花样（`配台词` / `大侦探` / `图鉴卡` / `3句小番外`）生成，等待队列全部消化完毕
- [x] 4.4 对 `186` 重新分析后的全库结果执行自动化质量审计并输出核查报告：验证 ① 原先漏生成彩蛋的 18 篇常规带图日记层 1 拍立得彩蛋生成覆盖情况；② 层 2 四个花样（尤其「图鉴卡」）一次通过率与假性 `unreadable` 消除情况；③ 全库日记建议卡、暖心回信与看图互动文本中作家名号/“苏老夫子”穿帮数为 `0`、照抄提示词示范数为 `0`、`ai_run_metrics` 指标统计真实准确


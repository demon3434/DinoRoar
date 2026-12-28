## 1. 后端数据模型与平滑迁移

- [x] 1.1 扩展 `backend/app/models_ai.py` 与 `backend/app/ai_database.py`：新增 `AiPromptTemplate`（`18001` 起步，`AI_TABLE_SEQ_SEEDS["ai_prompt_templates"] = 18000`）与 `AiPromptOverride`（`19001` 起步，`AI_TABLE_SEQ_SEEDS["ai_prompt_overrides"] = 19000`）；为 `AiServiceConfig`（含 `default_template_mode`、`default_template_id`、`allow_child_template_switch`）、`AiUserPolicy`（家长覆盖 `template_mode_override`、`template_id_override` + 孩子记忆 `child_last_template_mode`、`child_last_template_id`）、`AiTask`（含 `requested_template_mode`、`requested_template_id`）、`AiDiaryFeedback`、`AiPhotoPlay` 增补模式、模板 ID 与真实快照列（含 `template_intro_snapshot` 一句话文学特色快照，严禁 `-1` 魔法数字）并编写启动幂等 `ALTER TABLE` 迁移。通过单测验证存量 `dinoroar_ai.db` 无损升级及首条主键 ID 落在 `18001` / `19001`。

## 2. TOML 默认配置、14 套名家风格模板与热加载底座

- [x] 2.1 创建 `backend/app/services/ai/prompt_defaults.toml` 与 `backend/app/services/ai/literary_templates_defaults.toml`：完整录入全部 12+ 项基础提示词（含中文名、`used_in` 使用位置说明与必需占位符）及全场景看图升级内容（`voice` 动态主角池、`encyclopedia` 6 类自适应卡、`detective` 防无中生有、`mini_story` 更名 `3句日记小番外`、均衡多场景 Few-shot）；录入 **14 套**内置文学风格模板（默认伙伴 + 黄蓓佳/汪曾祺/鲁迅/丰子恺/法布尔/林清玄/老舍/欧·亨利/马克·吐温/朱自清/冰心/沈从文/郑渊洁，**作家名与印章一律不带「风」字**），每套均含 `comfort_guardrail` 情绪熔断温柔护栏与代表预览句（郑渊洁模板显式约束紧扣原文事实不瞎编）。
- [x] 2.2 新增 `backend/app/services/ai/prompt_registry.py`（基于标准库 `tomllib` 实现 L1 内置 → L2 宿主机 `/workspace/data/ai_prompts_override.toml` 按 mtime 热重载 → L3 DB `ai_prompt_overrides` 三层热解析、占位符强校验与坏配置自动回退）与 `backend/app/services/ai/prompt_template_service.py`（14 套内置模板幂等播种、**4 级优先级解析**、`child_last_template_*` 记忆读写与清空重置、**智能防连抽随机算法 `pick_random_template`**、CRUD/克隆/恢复默认与删除引用安全回退）。通过单测验证热生效、占位符缺失拦截、TOML 损坏自愈、记忆延续/重置/失败不脏写、防连抽不重复上一次模板及删除引用安全回退。

## 3. 后端提示词组装重构、Admin 工坊路由与孩子端接口扩充

- [x] 3.1 重构 `backend/app/services/ai/prompts.py` 与 `backend/app/services/ai/photo_prompts.py`：改为从 `prompt_registry` 读取基础提示词并正交叠加文学模板（`core_persona` / `diary_style_rule` / `photo_style_rule` / `comfort_guardrail` / `avoid_words` / 三档采样温度），锁死 JSON Schema、槽位 `photo_index` 与合法弃权硬层。
- [x] 3.2 新增 `backend/app/schemas/ai_prompts.py` 与 `backend/app/routers/admin_ai_prompts.py`（全路由 `Depends(get_current_admin)`），更新 `backend/app/schemas/ai.py`、`schemas/ai_photo.py`、`schemas/__init__.py`、`config_service.py`、`analyzer.py`、`photo_play_service.py`、`task_queue.py`、`routers/ai_child.py` 与 `routers/ai_photo_play.py`：支持管理端基础提示词与模板 CRUD、全局默认模式与模板（`fixed | random`）/家长单账号覆盖/孩子记忆只读字段/`allow_child_template_switch` 开关，以及孩子端 `/api/ai/status`（含 `active_template_mode`、`style_preference_source`、`default_template_badge`）、`/rerun` 与 `/photos/{uuid}/play`（均接受 `template_mode: "default" | "fixed" | "random" | "follow_default"` + `template_id`、入队或推理成功后更新/清空孩子记忆、返回最新偏好状态、落盘真实抽中作家快照、失败保旧缓存且不脏写记忆）。
- [x] 3.3 编写后端全面单元测试（覆盖 14 套无「风」字模板播种与不覆盖自定义、全场景看图提示词、情绪熔断护栏叠加、4 级优先级解析、`child_last_template_*` 记住作家与随机选择延续至新日记/看图互动、`follow_default` 清空记忆、智能防连抽随机算法 ≥2 启用模板排除上一次 + 快照落盘真实作家、关闭开关暂停记忆并忽略越权指定、记忆模板停用安全回退、`force_refresh` 与换风格失败保旧不脏写记忆、越权 403 拦截与脱敏零泄露）。

## 4. Vue 3 管理端「📝 提示词与模板」工坊与策略配置

- [x] 4.1 新增 `frontend/src/api/aiPrompts.ts` 并更新 `frontend/src/api/aiAdmin.ts`：对齐全部提示词、模板、`fixed | random` 模式、孩子记忆只读字段与开关 DTO。
- [x] 4.2 新增 `frontend/src/views/ai/components/{AiPromptWorkshopTab,AiTemplateManagerCard,AiTemplateEditModal,AiBasePromptListCard}.vue` 并更新 `AiAssistantView.vue`、`AiPolicyStyleCard.vue`、`AiScheduleBackfillCard.vue`：提供第 5 个 Tab「📝 提示词与模板」（全景 `used_in` 清单、在线编辑热生效、一键恢复默认、14+ 模板卡片网格与新建/克隆/编辑/启停/删除弹窗，复用 `BaseModal`/`showConfirm`/`showToast`），在「风格与白名单」加入全局默认模式（支持选择 `🎲 随机风格` 或固定指定模板）、家长单账号模式/模板覆盖（跟随默认 / `🎲 随机风格` / 指定模板）、只读轻提示展示孩子当前自选记忆状态与孩子自选开关，并在「调度与补跑」新增 `force_all` 全量强制重跑选项。执行 `cd frontend && npm run build` 确认构建零报错。

## 5. 孩子端 Web 与 Android 全量对齐（Room v23）

- [x] 5.1 新增 `backend/app/static/js/shared/companion_style_picker.js` 并更新孩子端 Web `templates/diary_detail.html`、`static/js/{companion_detail,companion_photo_play}.js` 与 `static/css/companion_photo_play.css`：对照设计矩阵实现建议卡与大图互动卡无「风」字可点击风格小印章（点击原地展开「📖 作家小档案 / 风格小贴条」展示 `template_name` 与 `template_intro` 快照）；当 `allow_child_template_switch = true` 且启用模板 ≥ 2 时在「再看看」自定义弹窗与大图「🎨 换风格」折叠行提供完全一致的 `[跟随默认（...）]`、`[🎲 随机风格]` 及 14 套启用作家纯点选胶囊（点选同步预览一句话特色），**打开时自动高亮上次选中项**（含随机），并支持 `[跟随默认]` 清空记忆与响应即时同步（含 `3句日记小番外` 默认标签、关闭开关/策略 B 只读隐藏入口、失败保旧缓存且不脏写），遵守防拖拽误触与 ESC LIFO 关闭、无原生弹窗与无“AI”字样。
- [x] 5.2 升级 Android Room（`DinoDatabase.kt` `v22 → v23`，在 `AiRoomMigrations.kt` 新增 `MIGRATION_22_23` 含 `templateIntro` 列），新增共享组件 `ui/common/AiStyleBadgeComponents.kt` 并更新 `AiEntities.kt`、`AiDtos.kt`、`CompanionApiService.kt`、`AiEntityMappers.kt`、`AiRepository.kt`、`AiPhotoPlayStore.kt`、`AiFeedbackSection.kt`、`AiFeedbackStatusUi.kt`、`PhotoCompanionPlayOverlay.kt`：对照设计矩阵实现与 Web 端 100% 对齐的无「风」字可点击风格小印章与「📖 作家小档案」折叠卡片、重跑弹窗与大图预览「🎨 换风格」纯点选胶囊（首排 `[跟随默认（...）]` + `[🎲 随机风格]` + 启用作家列表、点选预览一句话特色、**打开时自动高亮上次选中项**、通过服务端 `/api/ai/status` 跨端同步记忆、`3句日记小番外` 默认标签、开关关闭/策略 B 隐藏入口、断网友好拦截与失败保旧不脏写、语音灵动岛保持隐藏、L3 清库联动重置）。运行 `gradlew.bat testDebugUnitTest` 与打包验证编译通过。

## 6. 全栈验证、500 行门禁、文档同步与 186 测试服部署

- [x] 6.1 运行全量后端 AI pytest 回归测试与 Android 单元测试，并逐项核对 `design.md` 的「Web 与 Android 双端 UI/交互对齐矩阵」（无「风」字印章位置与快照、重跑弹窗与大图换风格首排 `[跟随默认（...）]` + `[🎲 随机风格]`、上次记忆自动高亮与跨端同步、策略 B / 关闭开关只读态、失败保旧不脏写、无原生弹窗/无“AI”字样/语音灵动岛隐藏），确认全部通过。
- [x] 6.2 扫描本次全部新增与修改的三端手写源码物理行数（确认全部严格 ≤ 500 行、零死代码、零 `window.alert/confirm/prompt`、孩子端零硬编码“AI”）。
- [x] 6.3 同步更新 `docs/reusable_modules_guide.md` 与撰写中文 Android 接口对接文档 `docs/android/写作伙伴提示词工坊与文学风格模板对接文档.md`。
- [x] 6.4 默认部署至 186 测试服（`deploy_186.py`）校验平滑迁移与健康状态（不推阿里云、不动玩客云）。

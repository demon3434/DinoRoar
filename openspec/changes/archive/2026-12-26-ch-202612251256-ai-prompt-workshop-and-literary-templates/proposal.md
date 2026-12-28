## Why

当前写作伙伴与看图互动的提示词仍直接硬编码在 Python 源码中（`prompts.py` 与 `photo_prompts.py`），带来四个突出问题：
1. **调优成本高**：哪怕调整两句措辞或采样温度，都必须改代码、重新构建推送三架构 Docker 镜像并重启玩客云容器；
2. **缺乏全景维护清单**：缺少统一记录“每一条提示词到底用在哪个页面、哪个按钮、支持哪些占位符”的配置台账；
3. **看图互动场景偏科**：现有示范与卡片类型偏重室内静物、宠物与美食，面对景色照片、运动瞬间、舞台表演及学习日常时容易显得生硬或违和；
4. **文学审美维度单一**：目前仅有一种轻快幽默伙伴口吻，无法在孩子长期写日记、看照片的过程中，以润物细无声的方式拓展对黄蓓佳、汪曾祺、鲁迅、老舍、欧·亨利、马克·吐温等中外名家写法与文学审美的欣赏能力。

## What Changes

- **提示词配置化热加载与「软硬分离」工坊（方案 2）**：
  - 引入 Python 3.11 标准库 `tomllib`（零新增依赖）承载仓库内置默认文件 `prompt_defaults.toml` 与 `literary_templates_defaults.toml`，并支持宿主机挂载覆盖文件 `/workspace/data/ai_prompts_override.toml` 与 `dinoroar_ai.db` 在线编辑覆盖层（`ai_prompt_overrides`，自增主键 `19001+`）；
  - 每项提示词自带中文名、`used_in` 使用位置说明与必需占位符清单；JSON 输出 Schema、多图槽位 `photo_index` 映射、合法弃权校验等硬约束锁死在 Python 代码中，坏配置或缺少占位符时自动回退内置默认；
  - Vue 3 管理端新增第 5 个 Tab **「📝 提示词与模板」**，支持按使用位置浏览、在线编辑热生效、校验占位符与一键恢复默认。
- **14 套内置中外文学名家风格模板库 + 自由自定义克隆**：
  - 新增 `ai_prompt_templates` 表（自增主键 `18001+`），内置默认「🦕 轻快幽默伙伴」+ 13 位中外名家风格模板（覆盖细腻成长、人间烟火、白描童真、简笔温情、博物观察、清朗散文、比喻拟人、暖心反转、机智反语，以及新增的**朱自清、冰心、沈从文、郑渊洁**，作家模板名与印章均**不带「风」字**）；
  - 文学风格模板与既有 `L1_ENLIGHTEN`~`L4_MATURE` 成长阶段档位**纵横正交叠加**，每套模板自带 `comfort` 情绪熔断专属温柔护栏（如讽刺大师绝不在低落委屈时讽刺，童话脑洞不偏离原文瞎编）；
  - 支持管理端自由新建、克隆、编辑、启停自定义模板与删除非内置模板。
- **全场景看图互动提示词升级**：
  - 扩充 `voice` 动态主角池（风景/运动/舞台/学习/静物全覆盖）、`encyclopedia` 六类自适应纪念/战报卡、`detective` 风景防无中生有规则，将 `mini_story` 默认标签统一为 `3句日记小番外`，并平衡多场景 Few-shot 示范。
- **全栈风格模式（默认 / 指定 / 随机风格）、记住孩子上次选择与双端完全对齐（Web & Android 同步）**：
  - 支持三种风格生效模式：**默认风格**（`fixed`，按全局默认模板固定生成）、**指定风格**（单账号覆盖 `template_id_override`，或孩子本次重跑/换风格显式指定具体模板 ID）、**随机风格**（`random`，从当前已启用的模板池中智能防连抽随机抽取一位作家，并在结果中落盘记录真实抽中作家快照）；
  - **服务端跨端记住孩子上次选择的风格**：在 `ai_user_policies` 独立拆出孩子记忆层（`child_last_template_mode` / `child_last_template_id`，不覆盖家长配置层）。孩子选择某位作家或选择**随机风格**成功后即持久化记忆，下次新写日记、看图互动、点「🔄 换一句」均自动沿用（若上次选择随机，下次默认也继续走智能防连抽随机）；点选 `[跟随默认（...）]` 可清除记忆恢复家长/全局默认；
  - 管理端支持配置全局默认模式与模板（`default_template_mode` / `default_template_id`）、按孩子账号覆盖模式与模板（`template_mode_override` / `template_id_override`）、只读查看孩子当前记忆状态，以及控制 `allow_child_template_switch` 孩子端自选切换总开关；
  - **生成结果永久记住作家快照与感性认识展示**：`ai_diary_feedbacks`、`ai_photo_plays` 与 Android Room `v23` 同步落盘 `template_id`、`template_name_snapshot`、`template_badge_snapshot` 与 **`template_intro_snapshot`**（生成当下该作家的一句话文学特色）；孩子端双端卡片小印章均支持**点击展开「📖 作家小档案 / 风格小贴条」**（展示作家名、类别、一句话特色，帮助孩子建立对名家文风的感性认知），选择器点选胶囊时也同步预览一句话特色；
  - **管理端批量全量强制重跑**：`BackfillScope` 新增 `force_all`（「全量强制重跑（按当前风格刷新全部日记）」），支持切换为 `🎲 随机风格` 或指定作家后低优先级全量重跑历史日记（不弹历史通知、不重复发蛋能量）；
  - 孩子端 Web 与 Android（Room `v22 → v23`）**视觉与交互 100% 对齐**：在建议卡与看图互动卡上展示无「风」字可点击风格小印章（如「🍵 汪曾祺」「🪷 朱自清」），并在开启自选开关时允许在「请{伙伴名}再看看」弹窗或大图页「逗一逗{伙伴名}」的「🎨 换风格」折叠行中点选 `[跟随默认（...）]`、`[🎲 随机风格]` 或任意启用作家胶囊并自动高亮上次选择（不破坏既有层 1/层 2 默认缓存体验，且不覆盖家长配置）。
- **Android 语音灵动岛评估**：本次 Android 新增或修改的交互均为风格小印章、纯点选式风格选择胶囊与确认弹层，**无新增文本输入框或搜索框**，按规范保持语音灵动岛隐藏。

### Non-goals
- 不新增第三方 Python/前端依赖（TOML 解析直接复用 Python 3.11 内置 `tomllib`）；
- 不暴露 JSON Schema 硬约束字段至管理端自由编辑，防止误删字段破坏解析；
- 不改变既有蛋能量阅读奖励上限规则（同一篇日记换风格重跑绝不重复发放阅读奖励）；
- 不触碰核心主库 `dinoroar.db` 中任何原始日记与附件数据，严禁在管理端泄露日记正文或互动文案。

## Capabilities

### New Capabilities

### Modified Capabilities
- `ai-writing-companion-core`: 新增提示词配置化热加载（软硬分离与坏配置自愈）、14 套内置文学名家风格模板（无「风」字，新增朱自清/冰心/沈从文/郑渊洁）与 `comfort` 情绪护栏、`fixed | random` 4 级解析与孩子上次选择持久化记忆（含智能防连抽随机算法），以及全场景看图互动提示词升级要求。
- `ai-admin-console`: 新增管理端「📝 提示词与模板」工坊（含使用位置全景清单、基础提示词热编辑与恢复默认、自定义作家模板 CRUD）以及全局默认模式与模板（含 `🎲 随机风格`）/家长单账号覆盖/孩子自选记忆只读展示/孩子端自选切换开关管控。
- `ai-child-experience`: 新增孩子端 Web 与 Android **100% 对齐**的无「风」字风格小印章展示，以及在权限开启时跨端记住上次选择（上次选随机则下次默认也随机）、按需点选 `[跟随默认（...）]` / `[🎲 随机风格]` / 指定作家风格赏析的体验与缓存隔离规则。

## Impact
- **数据库（`dinoroar_ai.db`）**：新增 `ai_prompt_templates`（`18001+`）、`ai_prompt_overrides`（`19001+`）；平滑扩列 `ai_service_configs`（`default_template_mode`、`default_template_id`、`allow_child_template_switch`）、`ai_user_policies`（家长覆盖 `template_mode_override`、`template_id_override` + 孩子记忆 `child_last_template_mode`、`child_last_template_id`）、`ai_tasks`（`requested_template_mode`、`requested_template_id`）、`ai_diary_feedbacks` 与 `ai_photo_plays`（`template_id`、`template_name_snapshot`、`template_badge_snapshot`、`template_intro_snapshot`）。
- **后端（`backend/app/`）**：新增 `services/ai/prompt_defaults.toml`、`services/ai/literary_templates_defaults.toml`、`services/ai/prompt_registry.py`、`services/ai/prompt_template_service.py`、`schemas/ai_prompts.py`、`routers/admin_ai_prompts.py`；更新 `models_ai.py`、`ai_database.py`、`config_service.py`、`prompts.py`、`photo_prompts.py`、`analyzer.py`、`photo_play_service.py`、`task_queue.py`、`ai_child.py`、`ai_photo_play.py`。
- **Vue 3 管理端（`frontend/src/`）**：新增 `api/aiPrompts.ts` 及 `views/ai/components/{AiPromptWorkshopTab,AiTemplateManagerCard,AiTemplateEditModal,AiBasePromptListCard}.vue`；更新 `AiAssistantView.vue`、`AiPolicyStyleCard.vue` 与 `api/aiAdmin.ts`。
- **孩子端 Web（`backend/app/static/`）**：更新 `companion_detail.js`、`companion_photo_play.js`、`companion_photo_play.css`、`companion.css`。
- **Android（`android/app/src/main/java/`）**：Room 升至 `v23`（`AiRoomMigrations.kt` 增 `MIGRATION_22_23`），更新 `AiEntities.kt`、`AiDaos.kt`、`AiDtos.kt`、`CompanionApiService.kt`、`AiEntityMappers.kt`、`AiRepository.kt`、`AiPhotoPlayStore.kt`、`AiFeedbackSection.kt`、`AiFeedbackStatusUi.kt`、`PhotoCompanionPlayOverlay.kt`。
- **文档与门禁**：同步更新 `docs/reusable_modules_guide.md` 与 `docs/android/` 中文对接文档；全部三端在用手写源码严格控制在 500 行以内。

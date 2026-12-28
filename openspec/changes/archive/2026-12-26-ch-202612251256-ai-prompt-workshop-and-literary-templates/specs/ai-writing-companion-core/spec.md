## ADDED Requirements

### Requirement: 提示词配置化热加载、软硬分离与坏配置自动回退
系统 MUST 将写作伙伴与看图互动的全部可调提示词文本与采样温度外置至配置体系（严禁再硬编码于业务逻辑函数内），同时遵循「软硬分离」原则：JSON 输出 Schema、多图槽位 `photo_index` 映射、合法弃权判断（`clarity` / `skip_play`）与隐私礼仪校验 MUST 锁死在 Python 代码中不可被外部配置破坏。提示词加载 MUST 采用零新增依赖的三层覆盖机制（基于 Python 标准库 `tomllib`）：① 仓库内置默认 TOML 文件（`prompt_defaults.toml` 与 `literary_templates_defaults.toml`，每项均携带中文标题、`used_in` 使用位置说明与必需占位符清单）；② 宿主机数据目录可选覆盖文件 `/workspace/data/ai_prompts_override.toml`（按文件修改时间热重载）；③ `dinoroar_ai.db` 独立覆盖表 `ai_prompt_overrides`（主键自 `19001` 起步，最高优先级，保存即刷新内存缓存免重启生效）。当覆盖层出现 TOML 语法错误、为空或缺失必需占位符时，系统 MUST 自动记录告警并安全回退至内置默认层，确保服务零中断。

#### Scenario: 修改 DB 覆盖层或宿主机 TOML 后免重启热生效
- **WHEN** 管理员通过管理端 API 更新某条基础提示词（如 `photo.mode_voice`）的覆盖文本或修改宿主机 `ai_prompts_override.toml` 后，紧接着发起一次看图互动或日记分析请求时
- **THEN** 系统 SHALL 在不重启服务容器、不重新构建镜像的前提下立即读取最新提示词并拼入模型消息。

#### Scenario: 缺失必需占位符或 TOML 语法损坏时安全拦截或自动回退
- **WHEN** 管理员尝试保存删除了 `{companion_name}` 占位符的 `photo.shared_rules` 覆盖内容，或宿主机 `ai_prompts_override.toml` 存在语法错误时
- **THEN** 管理端保存接口 SHALL 返回 HTTP `400` 并明确提示缺失的占位符；宿主机 TOML 语法错误时运行期加载器 SHALL 记录日志并自动回退至内置默认提示词而不抛出未捕获异常。

#### Scenario: 锁死 JSON Schema 硬层防止提示词调整破坏解析
- **WHEN** 管理员将某条看图模式提示词改写为任意口吻的中文描述并触发单图互动时
- **THEN** 后端拼装的最终 System Prompt SHALL 仍由代码强附加合法 JSON 结构约束与弃权出口说明，确保模型响应解析逻辑不被外部文案改动破坏。

### Requirement: 14 套内置文学名家风格模板库、全场景看图升级、记忆偏好与情绪熔断风格护栏
系统 MUST 在 `dinoroar_ai.db` 中维护独立纯自增数字主键表 `ai_prompt_templates`（主键自 `18001` 起步），并幂等播种 **14 套**内置模板（**作家模板名称与孩子端印章一律不带人名后面的「风」字**）：默认「🦕 轻快幽默伙伴」（`humor_default`）及 **13 位**中外名家风格模板（🌿 黄蓓佳·细腻成长、🍵 汪曾祺·人间烟火、🖋️ 鲁迅·百草园白描、🎨 丰子恺·简笔童真、🪲 法布尔·博物观察、🌤️ 林清玄·清朗散文、🏮 老舍·比喻拟人大师、🎭 欧·亨利·暖心反转大师、🎩 马克·吐温·机智反语大师、🪷 朱自清·荷塘清润、⭐ 冰心·繁星母爱、⛵ 沈从文·边城诗画、🚀 郑渊洁·童话奇想）。文学风格模板 MUST 与既有成长阶段档位（`L1_ENLIGHTEN`~`L4_MATURE`）正交叠加，且每套模板 MUST 内置 `comfort_guardrail` 情绪熔断温柔护栏——当触发 `response_mode = "comfort"` 时情绪共情优先级绝对高于作家技法，鲁迅严禁阴郁刻薄、马克·吐温在低落态 MUST 关闭反语与讽刺、欧·亨利在低落态 MUST 关闭戏剧反转玩笑、郑渊洁 MUST 紧扣日记/照片事实严禁偏离原文瞎编且低落态护短倾听。看图互动 4 个模式提示词 MUST 升级覆盖全生活学习场景（景色、运动瞬间、舞台表演、学习日常、宠物、涂鸦手工与美食），其中 `voice` 具备动态主角池、`encyclopedia` 支持 6 类自适应纪念/战报卡、`detective` 禁止在风景照里无中生有、`mini_story` 默认标签统一为 `3句日记小番外` 并平衡多场景 Few-shot 示范。`ai_service_configs`、`ai_user_policies` 与 `ai_tasks` MUST 使用独立的 `*_template_mode`（`fixed | random`，严禁使用 `-1` 等魔法数字）与 `*_template_id` 字段，并在 `ai_user_policies` 中将家长配置层（`template_mode_override` / `template_id_override`）与孩子自选记忆层（`child_last_template_mode` / `child_last_template_id`）严格拆分；解析按 **4 级优先级**执行（① 本次显式请求 > ② 孩子上次自选记忆层 > ③ 家长单账号覆盖层 > ④ 全局默认层）。孩子在 `allow_child_template_switch = true` 时成功选择 `"fixed"` 或 `"random"` 后，服务端 MUST 持久化更新 `child_last_template_*` 使其后续新写日记、看图互动与「🔄 换一句」默认沿用上次选择（若上次选择随机，下一次默认也继续走智能防连抽随机）；选择 `"follow_default"` 则清空记忆恢复家长/全局默认；推理失败或主机离线保旧缓存时严禁脏写记忆。处于 `random` 模式时系统 MUST 从启用模板池中执行**智能防连抽随机算法**（当启用模板 ≥ 2 时排除当前记录/上一次同场景使用的 `template_id`），并将**真实抽中**的 `template_id`、`template_name_snapshot`、`template_badge_snapshot` 与 `template_intro_snapshot`（生成当下该作家的一句话文学特色快照）落盘至 `ai_diary_feedbacks` / `ai_photo_plays`，且绝不因切换风格重复发放阅读蛋能量。

#### Scenario: 启动幂等播种 14 套无「风」字内置模板且不覆盖管理员自定义修改
- **WHEN** 服务在存量 `dinoroar_ai.db` 上启动初始化，或管理员编辑了内置「汪曾祺」模板后再次重启服务时
- **THEN** 系统 SHALL 确保 `ai_prompt_templates` 首条主键自 `18001` 起步并完整包含 14 套内置模板（含朱自清、冰心、沈从文、郑渊洁，作家名与印章不含「风」字），且重启时 SHALL 保留管理员已修改的内容不被内置默认覆盖。

#### Scenario: 作家风格与成长阶段正交叠加且低落情绪强制启用温柔护栏
- **WHEN** 某高年级孩子启用 `L3_TEEN` 档位并选用「马克·吐温」提交一篇倾诉委屈低落的日记时
- **THEN** 拼装的系统提示词 SHALL 同时包含 `L3_TEEN` 去低龄约束与该模板的 `comfort_guardrail`，明确禁止在 `comfort` 模式下使用反语、挖苦或玩笑。

#### Scenario: 孩子在大图页指定作家风格切换赏析且失败保留旧缓存与原记忆
- **WHEN** `allow_child_template_switch = true`，孩子对已缓存默认风格 `voice` 的照片发起 `POST /api/ai/photos/{uuid}/play` 并传入 `template_mode = "fixed"` 与已启用的「老舍」`template_id` 时
- **THEN** 后端 SHALL 按「老舍」提示词与采样温度重新推理，成功后更新该花样缓存及 `template_badge_snapshot` 为 `🏮 老舍` 并同步更新 `child_last_template_*` 记忆；若模型超时或主机离线，SHALL 保留原有缓存、原徽标与原 `child_last_template_*` 记忆不被覆盖或脏写。

#### Scenario: 记住孩子上次选择的指定作家或随机风格并应用于后续新日记与看图互动
- **WHEN** `allow_child_template_switch = true`，孩子先在某篇日记重跑或大图互动中成功选择了 `🎲 随机风格`（`template_mode = "random"`）或指定了「郑渊洁」，随后又新写一篇日记或点开一张新照片互动时
- **THEN** 服务端 SHALL 已将选择持久化至 `ai_user_policies.child_last_template_*`；后续未显式传新模式的新日记自动分析与新图看图互动 SHALL 自动沿用该记忆（上次选了「郑渊洁」则继续用「郑渊洁」，上次选了随机则默认继续走智能防连抽随机风格）；当孩子请求 `template_mode = "follow_default"` 时清空记忆恢复家长/全局默认。

#### Scenario: 随机风格模式下智能防连抽并落盘真实抽中作家快照
- **WHEN** 全局默认、家长覆盖、孩子记忆或单次请求（开启自选开关时）解析为 `"random"`，且当前存在 ≥ 2 套启用模板（上一次同场景使用的是「汪曾祺」）时
- **THEN** 系统 SHALL 自动排除「汪曾祺」从其余启用模板中等概率抽取一位新作家执行推理，并将该次**实际抽中**的模板 ID、名称与无「风」字徽标快照写入 `ai_diary_feedbacks` 或 `ai_photo_plays`（绝不写入空值或笼统的“随机”文本）。

#### Scenario: 景色、运动、舞台与学习场景提示词全覆盖
- **WHEN** 系统构建层 2 的 `voice`、`detective`、`encyclopedia`、`mini_story` 看图提示词时
- **THEN** `voice` 提示词 SHALL 包含景色/运动/舞台/学习动态主角池，`encyclopedia` SHALL 包含展品铭牌/博物卡/风景纪念卡/运动高光卡/舞台星光卡/学习战报卡 6 类自适应卡型，`mini_story` SHALL 使用「3句日记小番外」且不含诱发跑偏的「奇幻/悬疑」标签。

#### Scenario: 关闭孩子端自选开关或记忆模板停用时安全回退
- **WHEN** 管理员将 `allow_child_template_switch` 设为 `false`（而孩子请求仍携带临时 `template_mode` / `template_id` 且账号存在 `child_last_template_*` 记忆），或孩子上次记忆的模板已被管理员停用/删除时
- **THEN** 开关关闭时后端 SHALL 忽略临时请求参数并暂停应用 `child_last_template_*`（保留历史值不丢），回退至家长单账号覆盖层或全局默认层；记忆模板被停用/删除时 SHALL 自动安全回退至家长覆盖层、全局默认层或 `humor_default`。

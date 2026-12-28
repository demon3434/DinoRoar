## Context

当前 `dinoroar_ai.db` 已有 9 张独立数字主键表（`10001`~`17001`），所有 AI 提示词硬编码于 `backend/app/services/ai/prompts.py` 与 `photo_prompts.py`。本设计在零新增外部依赖、不破坏存量历史记录的前提下，引入「配置化提示词工坊 + 14 套中外文学名家风格模板（无「风」字） + 服务端跨端记住孩子上次选择（含随机风格） + 全场景看图互动升级 + 双端风格印章与自选切换」全栈方案。

## Goals / Non-Goals

- **Goals**：
  1. **热生效零重启**：修改基础提示词或作家模板后无需重新构建镜像或重启容器即可生效；
  2. **软硬分离防写坏**：可调话术、示范与温度外置配置；JSON 结构、槽位映射与安全弃权锁死代码；
  3. **全景使用位置台账**：每条基础提示词均标注中文名、精确触发页面/按钮路径（`used_in`）与必需占位符；
  4. **14 套内置名家风格 + 正交分龄 + 情绪护栏**：覆盖 13 位中外名家（去掉人名后「风」字，新增朱自清/冰心/沈从文/郑渊洁），与既有 `L1`~`L4` 成长阶段档位正交组合，既拓宽文学眼界又确保孩子低落时绝不被讽刺或冷幽默伤害；
  5. **跨端记住孩子上次风格（含随机默认延续）**：孩子在 Web 或 Android 任一端选定作家或 `🎲 随机风格` 后，服务端独立记忆且下次新日记/看图互动自动沿用，不覆盖家长配置；
  6. **全场景看图升级**：覆盖景色、运动、舞台表演、学习日常、宠物、涂鸦手工、美食等全类生活照片；
  7. **Web 与 Android 全量对齐**：风格小印章与自选切换行为双端一致，且所有新建/修改源码严格 ≤ 500 行。
- **Non-Goals**：
  - 不允许管理端直接编辑底层 JSON Schema 或 API 安全字段；
  - 不开放孩子端自行创建或修改模板正文；
  - 不因切换作家风格而重复发放阅读蛋能量，也不自动批量重跑历史日记。

## Decisions

### 1. 数据模型与纯数字独立号段（`dinoroar_ai.db`）

严格遵循《数据库主键规范化与双端数据一致性约定》，新增 2 张独立数字主键表并平滑扩列既有表：

- **新表 `ai_prompt_templates`（主键自 `18001` 起步，`AI_TABLE_SEQ_SEEDS["ai_prompt_templates"] = 18000`）**：
  - `id`（Integer PK 自增）
  - `template_key`（String(48) UNIQUE，仅内部语义标识如 `humor_default`、`wang_zengqi`，绝不作为关系外键）
  - `name`（String(48)，如 `汪曾祺 · 人间烟火`，作家名后**不带「风」字**）
  - `badge_emoji`（String(16)，如 `🍵`）
  - `badge_label`（String(24)，孩子端印章短名如 `汪曾祺`，**不带「风」字**）
  - `category`（String(24)，如 `默认伙伴` / `细腻抒情` / `白描童真` / `修辞大师` / `结构反转` / `机智讽刺`）
  - `author_intro`（String(160)，一句话文学特色与适用场景说明）
  - `core_persona`（Text，作家技法与核心语言质感提示词）
  - `diary_style_rule`（Text，日记批改/鉴赏引导侧重点）
  - `photo_style_rule`（Text，看图互动表达侧重点）
  - `comfort_guardrail`（Text，**`comfort` 情绪熔断专属温柔护栏**）
  - `sample_preview`（Text，管理端与孩子端卡片预览短句）
  - `avoid_words`（String(255)，该风格专属禁用套话/越界词）
  - `temp_diary`（Float，默认 `0.35`）、`temp_photo`（Float，默认 `0.35`）、`temp_photo_refresh`（Float，默认 `0.50`）
  - `is_builtin`（Boolean，内置模板禁止删除但可编辑/恢复默认）、`is_enabled`（Boolean，控制孩子端可选列表）、`sort_order`（Integer）
  - `created_at` / `updated_at`
- **新表 `ai_prompt_overrides`（主键自 `19001` 起步，`AI_TABLE_SEQ_SEEDS["ai_prompt_overrides"] = 19000`）**：
  - `id`（Integer PK 自增）
  - `prompt_key`（String(64) UNIQUE，如 `photo.shared_rules`、`photo.mode.voice`）
  - `override_content`（Text，覆盖后的提示词文本）
  - `temperature_override`（Float, nullable，仅温度可调项使用）
  - `updated_at`
- **存量表幂等 `ALTER TABLE` 扩列**（严禁使用 `-1` 等魔法数字代表随机模式，统一以独立的 `*_template_mode` 字段表达模式语义）：
  - `ai_service_configs`：`default_template_mode`（String(16), default `"fixed"`，可选 `"fixed" | "random"`）、`default_template_id`（Integer, nullable，空时在 `fixed` 模式下回退 `humor_default` 对应 ID）、`allow_child_template_switch`（Boolean, default `True`）；
  - `ai_user_policies`（**严格拆分家长配置层与孩子记忆层，严禁相互覆盖**）：
    - 家长/管理员覆盖列：`template_mode_override`（String(16), nullable，可选 `null | "fixed" | "random"`，空时跟随全局默认）、`template_id_override`（Integer, nullable，当 `template_mode_override = "fixed"` 时生效）；
    - 孩子上次自选记忆列：`child_last_template_mode`（String(16), nullable，可选 `null | "fixed" | "random"`，初始为 `null` 表示跟随家长/全局默认）、`child_last_template_id`（Integer, nullable，当 `child_last_template_mode = "fixed"` 时生效）；
  - `ai_tasks`：`requested_template_mode`（String(16), nullable，可选 `null | "fixed" | "random" | "follow_default"`）、`requested_template_id`（Integer, nullable，记录孩子本次请求携带的一次性模式/模板 ID）；
  - `ai_diary_feedbacks`：`template_id`（Integer, nullable，记录**实际生效/随机抽中**的模板 ID）、`template_name_snapshot`（String(48), default `""`）、`template_badge_snapshot`（String(32), default `""`）、`template_intro_snapshot`（String(160), default `""`，记录生成当下该作家的一句话文学特色，日后修改/删除模板亦永久保留）；
  - `ai_photo_plays`：`template_id`（Integer, nullable，记录**实际生效/随机抽中**的模板 ID）、`template_name_snapshot`（String(48), default `""`）、`template_badge_snapshot`（String(32), default `""`）、`template_intro_snapshot`（String(160), default `""`）。
  - *缓存策略权衡*：维持 `ai_photo_plays` 的 `UNIQUE(user_id, attachment_uuid, play_mode)` 不变——同一张图每种花样保留 1 份当前结果，孩子在「换风格 / 换一句」时传入 `template_mode` / `template_id` 即以新（或新抽中）作家风格覆盖更新该花样缓存并同步刷新 `template_badge_snapshot`（若主机离线或超时则保留原旧缓存不被顶掉）。这样零膨胀、兼容存量 Android Room 唯一索引，且无需孩子手动清理旧缓存。

#### 4 级模式解析优先级、记忆自动保存与智能防连抽随机算法

风格模式解析优先级（从高到低）：
1. **本次显式请求**（仅当 `allow_child_template_switch = true` 且请求传 `template_mode` 为 `"fixed"` / `"random"` / `"follow_default"`）：
   - `"fixed"` 且 `template_id` 对应已启用模板 → 使用该指定模板；
   - `"random"` → 执行下方智能防连抽随机算法；
   - `"follow_default"` → 忽略孩子记忆层，直接按第 3、4 层（家长单账号覆盖 → 全局默认）解析；
   - 若开关为 `false` 或指定模板无效/已停用 → 服务端权威忽略并按第 3 层起解析。
2. **孩子上次自选记忆层**（仅当 `allow_child_template_switch = true` 且 `ai_user_policies.child_last_template_mode` 非空）：
   - `"random"` → 执行智能防连抽随机算法；
   - `"fixed"` → 取 `child_last_template_id`（若模板已被删除或停用，自动安全回退第 3 层）；
   - 当家长关闭 `allow_child_template_switch` 时，孩子记忆层暂停生效但保留历史值，待开关重新打开后恢复或按需覆盖。
3. **家长单账号覆盖层**（`ai_user_policies.template_mode_override` 非空）：
   - `"random"` → 执行智能防连抽；
   - `"fixed"` → 取 `template_id_override`（若空或已停用，回退全局默认模板或 `humor_default`）。
4. **全局默认层**（`ai_service_configs.default_template_mode`）：
   - `"random"` → 执行智能防连抽；
   - `"fixed"` → 取 `default_template_id`（若空或已停用，回退内置 `humor_default`）。

**记忆自动保存与重置规则（服务端持久化，跨 Web 与 Android 漫游同步）**：
- **日记重跑 `POST /api/ai/feedback/{log_uuid}/rerun`**：当 `allow_child_template_switch = true` 且任务校验通过、成功入队时：
  - `template_mode = "fixed"`（且模板启用）或 `"random"` → 同步写入 `child_last_template_mode` 与 `child_last_template_id`（`"random"` 时 `child_last_template_id` 置空）；
  - `template_mode = "follow_default"` → 清空 `child_last_template_mode` 与 `child_last_template_id` 恢复家长/全局默认；
  - `template_mode = "default"`（缺省值）→ 按当前生效偏好执行且**不修改**记忆。
- **单图互动 `POST /api/ai/photos/{attachment_uuid}/play`**：当 `allow_child_template_switch = true` 且推理/切换**成功后**（主机离线、限流或推理失败保旧缓存时**绝不脏写记忆**）：
  - `template_mode = "fixed"`（且模板启用）或 `"random"` → 更新 `child_last_template_mode` 与 `child_last_template_id`；
  - `template_mode = "follow_default"` → 清空两列恢复家长/全局默认；
  - `template_mode = "default"` → 按当前生效偏好执行且不修改记忆。
- **自动延续效果**：孩子下次**新写日记自动分析**、**点开新图看图互动**、**大图点「🔄 换一句」**时，若上次选的是某位作家，自动继续沿用该作家；若上次选的是 **`🎲 随机风格`**，下一次默认也继续走智能防连抽随机风格！
- **跨端同步**：Web 与 Android 均通过 `GET /api/ai/status` 读取服务端持久化记忆（并在 `rerun`/`play` 成功后依据返回字段即时刷新本地状态，不依赖易漂移的独立本地存盘，且随 L3 会话清理自动重置不串号）。

**智能防连抽随机算法**（`pick_random_template`）：
- 查询当前 `ai_prompt_templates` 中所有 `is_enabled = True` 的启用模板作为候选池 `pool`（若异常为空则回退内置 `humor_default`）；
- 当 `len(pool) >= 2` 时，排除**“上一次同场景使用的模板 ID”**（`exclude_template_id`）：
  - **日记分析 / 重跑**：优先取本篇日记已有 `ai_diary_feedbacks.template_id`；若本篇尚无记录，则取该孩子最近一篇已完成 `ai_diary_feedbacks.template_id`；
  - **单图看图互动**：取当前 `(user_id, attachment_uuid, play_mode)` 既有 `ai_photo_plays.template_id`；
- 从过滤后的候选集合中等概率使用 `random.choice()` 抽取 1 套模板（若过滤后为空则回退全量 `pool`），并将**真实抽中的模板 ID、`name` 与 `{badge_emoji} {badge_label}`** 落盘至 `ai_diary_feedbacks` / `ai_photo_plays` 的快照字段，绝不把 `template_id` 留空或写为“随机”字样，让孩子明确知道今天是哪位作家来给自己回信。

### 2. 三层零依赖提示词热加载机制（软硬分离）

采用 Python 3.11 标准库 `tomllib` 解析，加载优先级从低到高：
1. **L1 内置默认层（随仓库版本控制）**：
   - `backend/app/services/ai/prompt_defaults.toml`：全部基础提示词段落，每段自带 `title`、`used_in`、`required_placeholders`、`editable`、`default_content`、`default_temperature`（可选）。
   - `backend/app/services/ai/literary_templates_defaults.toml`：14 套内置文学风格模板完整出厂正文（启动时幂等播种缺失的内置 `template_key`；已存在的内置模板不被覆盖，保留管理员修改，仅「恢复默认」时回读 TOML 还原）。
2. **L2 宿主机可选 TOML 覆盖层**：
   - `/workspace/data/ai_prompts_override.toml`（仅当文件存在时读取，按 `(mtime_ns, size)` 缓存热重载），方便高级用户 SSH 批量调试或导出备份。
3. **L3 DB 在线覆盖层（最高优先级）**：
   - `ai_prompt_overrides`（由 Vue 3 Admin「📝 提示词与模板」实时写入与清空，带轻量内存版本号 `prompt_registry_version` 递增即刻失效缓存）。

**全景基础提示词登记清单（`prompt_defaults.toml`）**：
| `prompt_key` | 中文名称 | 用在哪里（`used_in`） | 必需占位符 |
| :--- | :--- | :--- | :--- |
| `diary.base_rules` | 日记分析核心铁律 | 写/改日记异步分析、单篇「再看看」、批量补跑（System 规则） | `{companion_name}` |
| `diary.style_l1` ~ `diary.style_l4` | L1~L4 成长阶段口吻 | 按账号成长档位注入日记分析（与作家模板正交叠加） | （无） |
| `diary.comfort_rule` | 情绪熔断与暖心回信规则 | 低落委屈日记触发 `comfort` 模式判定与回信引导 | （无） |
| `photo.shared_rules` | 看图互动 8 条公共铁律与多场景示范 | 层 1 自动拍立得彩蛋 & 层 2 大图 4 按钮共用 | `{companion_name}`, `{tone}` |
| `photo.tone_l1` ~ `photo.tone_l4` | 看图分龄口吻细则 | 嵌入 `{tone}` 控制 L1~L4 去低龄叠词 | （无） |
| `photo.layer1_strip` | 层 1 自动高光彩蛋引导 | 日记详情页建议卡顶部 1~2 张拍立得彩蛋 | （无） |
| `photo.mode_voice` | 大图按钮 · 💬 配台词 | 大图预览「逗一逗」第 1 钮（含全场景动态主角池） | （无） |
| `photo.mode_detective` | 大图按钮 · 🔍 大侦探 | 大图预览「逗一逗」第 2 钮（含风景防无中生有） | （无） |
| `photo.mode_encyclopedia` | 大图按钮 · 🏛️ 图鉴卡 | 大图预览「逗一逗」第 3 钮（6 类自适应纪念/战报卡） | （无） |
| `photo.mode_mini_story` | 大图按钮 · 📖 3句日记小番外 | 大图预览「逗一逗」第 4 钮（全场景日常 3 句小花絮） | `{companion_name}` |
| `photo.avoid_repeat_hint` | 克制换表达防跑偏提示 | 点击「🔄 换一句」或已有同图旧缓存时注入 | `{joined}` |
| `material.deep_search` | 素材淘金深度检索提示词 | 孩子端「素材淘金」右侧深度分析检索按钮 | `{companion_name}` |

**防改坏校验与自愈**：
- 编辑保存时强制校验：非空、长度上限（≤ 6000 字符）、全部 `required_placeholders` 完整存在、温度范围 `[0.0, 1.2]`；不通过直接返回 HTTP `400` 并指出缺失占位符；
- 运行期读取 L2/L3 发生 TOML 语法损坏或占位符缺失时，自动记录 warning 并静默回退到 L1 内置默认，绝不导致推理中断。

### 3. 14 套内置中外文学名家风格模板矩阵

> **纵横正交与命名约定**：`成长阶段 L1~L4` 决定“认知深度与是否禁用叠词/哄劝腔”，`文学风格模板` 决定“观察视角、修辞技法与表达气质”。两者叠加后，高年级不会因选了丰子恺而变幼稚，低年级也不会因选了鲁迅而晦涩难懂。所有作家模板名与孩子端印章**一律不带人名后面的「风」字**。

| # | `template_key` | 模板名称 | 孩子端印章 | 类别 | 核心文学技法与表达定位 | `comfort` 情绪熔断护栏 |
| :-: | :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | `humor_default` | 轻快幽默伙伴 | `🦕 轻快伙伴` | 默认伙伴 | 接地气、好奇俏皮、不套路、轻盈接梗 | 切回真诚温暖朋友安慰，暂停搞笑吐槽 |
| 2 | `huang_beijia` | 黄蓓佳 · 细腻成长 | `🌿 黄蓓佳` | 细腻抒情 | 聚焦细微心理褶皱、眼神动作与温暖成长余韵 | 最契合安慰：轻声接纳委屈，陪伴寻找微光 |
| 3 | `wang_zengqi` | 汪曾祺 · 人间烟火 | `🍵 汪曾祺` | 白描烟火 | 短句留白、平淡见真味，爱写一蔬一饭、光影草木与生活闲趣 | 冲淡焦躁，以慢下来的一杯温水/小事安抚心绪 |
| 4 | `lu_xun` | 鲁迅 · 百草园白描 | `🖋️ 鲁迅` | 白描童真 | 取《从百草园到三味书屋》《社戏》的精准动词、感官白描与倔强童心（严禁阴郁刻薄） | 放下冷峻，真诚肯定孩子的敏感与真实感受 |
| 5 | `feng_zikai` | 丰子恺 · 简笔童真 | `🎨 丰子恺` | 简笔童真 | 几笔勾出神韵、温柔珍视孩子气与日常小欢喜，留白不啰嗦 | 温柔守护童心，用轻简宽慰托住情绪 |
| 6 | `fabre` | 法布尔 · 博物观察 | `🪲 法布尔` | 博物观察 | 蹲下来细致入微地看世界，充满耐心、惊叹与科学求知趣味（风景/虫草/运动细节皆宜） | 暂停观察任务，先温柔抱住心情再陪着慢慢看 |
| 7 | `lin_qingxuan` | 林清玄 · 清朗散文 | `🌤️ 林清玄` | 清朗散文 | 清透意象、从寻常琐事里照见一点明亮与豁达，点到为止不说教 | 柔和宽解，给焦虑留出透气的空隙 |
| 8 | `lao_she` | 老舍 · 比喻拟人大师 | `🏮 老舍` | 修辞大师 | 鲜活比喻、把物件/天气/动静写活的拟人功夫，语言脆生、幽默接地气 | 暂收夸张俏皮，用踏实直白的暖话陪伴 |
| 9 | `o_henry` | 欧·亨利 · 暖心反转大师 | `🎭 欧·亨利` | 结构反转 | 善于抓住意料之外情理之中的生活小反转，收尾带一抹温暖微光 | 禁用戏剧反转玩笑，保持平实真诚的善意宽慰 |
| 10 | `mark_twain` | 马克·吐温 · 机智反语大师 | `🎩 马克·吐温` | 机智反语 | 善用温和自嘲、俏皮夸张与点到即止的幽默反语（严禁尖酸挖苦或贬低孩子自尊） | **强护栏**：低落委屈态完全关闭反语与讽刺，切为坦诚护短的伙伴安慰 |
| 11 | `zhu_ziqing` | 朱自清 · 荷塘清润 | `🪷 朱自清` | 抒情散文 | 善用清雅韵律、通感与层次感写景抒情，捕捉光影、背影与真挚亲情友情（高年级保持雅致节奏，不落入低幼叠词） | 用温柔细腻的目光陪伴情绪，像一束落进窗台的柔光，不催促不评判 |
| 12 | `bing_xin` | 冰心 · 繁星母爱 | `⭐ 冰心` | 温柔哲思 | 晶莹温柔的短章诗意，歌颂童心、母爱、自然星海与微小的善意，干净澄澈 | 最贴近心灵抚慰：像星光与轻拥般接住委屈，温柔告诉孩子你的感受值得被珍视 |
| 13 | `shen_congwen` | 沈从文 · 边城诗画 | `⛵ 沈从文` | 乡土诗画 | 水墨般的乡土风物与自然生命力，清澈克制的白描叙事，把山川溪水、街巷市集与少年心事写得如画流动 | 以辽阔宁静的山水气息托住烦恼，轻柔陪伴孩子慢慢平复 |
| 14 | `zheng_yuanjie` | 郑渊洁 · 童话奇想 | `🚀 郑渊洁` | 童话脑洞 | 极具孩子视角、尊重儿童独立人格与天马行空的生活童话感（仍严格紧扣日记/照片事实，严禁偏离原文瞎编），带俏皮比喻与小机灵 | 坚决站在孩子这一边护短共情，暂停天马行空脑洞，先认真倾听并肯定孩子的委屈与主见 |

### 4. 全场景看图互动提示词升级要点

- **`photo.mode_voice`（动态主角池）**：按画面自动选角——静物/宠物/美食选主体；**景色**选云朵/晚风/路灯/水面；**运动**选球鞋/球拍/跑道/水花/计分牌；**舞台表演**选话筒/聚光灯/琴键/演出服/幕布；**学习生活**选草稿纸/钢笔/错题本/实验器材。
- **`photo.mode_encyclopedia`（6 类自适应卡）**：画作手工 → **展品铭牌**；自然美食 → **博物卡**；风景出行 → **风景纪念卡**；运动比赛 → **运动高光卡**；舞台演出 → **舞台星光卡**；学习实验 → **学习战报卡**。
- **`photo.mode_detective`**：补充风景/运动/舞台/学习的真实线索切入点，并严禁在远景照片里凭空编造小物体。
- **`photo.mode_mini_story`**：默认 `lens_label` 统一为 `3句日记小番外`，明确适配风景留念、运动瞬间、舞台幕后与学习日常，杜绝 `奇幻/悬疑` 跑偏。
- **均衡 Few-shot**：`photo.shared_rules` 示范覆盖「景色 / 运动或舞台 / 学习日常 / 宠物或手工」4 类代表场景。

### 5. 全栈接口与模块拆解（严守单文件 ≤ 500 行）

- **Backend 新增/拆解**：
  - `services/ai/prompt_defaults.toml` & `services/ai/literary_templates_defaults.toml`
  - `services/ai/prompt_registry.py`（TOML 三层热加载、占位符校验、缓存失效、`used_in` 清单输出）
  - `services/ai/prompt_template_service.py`（模板播种、解析生效模板、CRUD、克隆与恢复默认）
  - `schemas/ai_prompts.py`（Admin/Child 模板与提示词覆盖 DTO）
  - `routers/admin_ai_prompts.py`（全路由强制 `Depends(get_current_admin)`）：
    - `GET /api/admin/ai/prompts`（全部基础提示词 + 生效源 `builtin|file|db` + `used_in`）
    - `PUT /api/admin/ai/prompts/{prompt_key}`（校验占位符并写入 DB 覆盖）
    - `DELETE /api/admin/ai/prompts/{prompt_key}`（清空 DB 覆盖恢复默认/文件层）
    - `GET /api/admin/ai/templates`、`POST /api/admin/ai/templates`、`PUT /api/admin/ai/templates/{id}`、`POST /api/admin/ai/templates/{id}/clone`、`POST /api/admin/ai/templates/{id}/reset`、`DELETE /api/admin/ai/templates/{id}`
  - **既有接口向后兼容扩充**：
    - `GET /api/ai/status`：新增 `allow_child_template_switch: bool`、`active_template_mode: "fixed" | "random"`、`active_template_id: Optional[int]`、`active_template_badge: str`（当 `active_template_mode = "random"` 时固定展示 `🎲 随机风格`）、`style_preference_source: "child_memory" | "user_override" | "global_default"`、`default_template_badge: str`（家长单账号覆盖或全局默认徽标，如 `🦕 轻快伙伴` 或 `🎲 随机风格`，供 `[跟随默认（...）]` 展示）、`available_templates: List[AiChildTemplateOptionDto]`（仅含启用的轻量字段 `id/badge_emoji/badge_label/name/author_intro/category`，绝不暴露内部提示词正文）；
    - `GET /api/ai/feedback/{log_uuid}` & `sync`：新增 `template_id`、`template_name`、`template_badge`、`template_intro`（真实生效/抽中作家快照与一句话特色）；
    - `POST /api/ai/feedback/{log_uuid}/rerun`：新增可选请求体 `{"template_mode": "default" | "fixed" | "random" | "follow_default", "template_id": int | null}`（默认 `"default"`；仅在 `allow_child_template_switch=true` 时生效并同步更新/清空 `child_last_template_*` 记忆）；响应附带最新 `active_template_mode`、`active_template_id`、`active_template_badge`、`style_preference_source`；
    - `POST /api/ai/photos/{attachment_uuid}/play`：新增可选 `template_mode: "default" | "fixed" | "random" | "follow_default"`、`template_id: int | null`（传入 `"random"`、或 `"fixed"` 且与缓存模板不同、或 `"follow_default"` 且与缓存模板不同、或 `force_refresh=true` 时按新/新抽中风格重算覆盖，**成功后**才更新 `child_last_template_*` 记忆；默认 `"default"` 时优先命中缓存）；响应附带最新 `active_template_mode`、`active_template_id`、`active_template_badge`、`style_preference_source`；
    - `GET /api/ai/photos/{uuid}/plays` & `sync`：条目新增 `template_id`、`template_name`、`template_badge`、`template_intro`（真实生效/抽中作家快照与一句话特色）；
    - `POST /api/admin/ai/backfill/start`：`BackfillScope` 新增 `"force_all"`（按当前全局/账号风格全量低优先级强制重跑全部活跃日记，仍不弹历史通知、不重复发蛋能量）。
- **Vue 3 管理端（新增第 5 个 Tab `prompts`「📝 提示词与模板」）**：
  - `api/aiPrompts.ts`
  - `views/ai/components/AiPromptWorkshopTab.vue`（编排容器）
  - `views/ai/components/AiTemplateManagerCard.vue`（14+ 模板卡片网格、新建/克隆/启停/编辑/恢复默认/删除，接入 `showConfirm`/`showToast`）
  - `views/ai/components/AiTemplateEditModal.vue`（复用 `BaseModal.vue`，防拖拽误触 + ESC LIFO 关闭）
  - `views/ai/components/AiBasePromptListCard.vue`（带 `used_in` 标签、生效来源徽章、占位符提示与行内编辑保存/恢复默认）
  - `AiPolicyStyleCard.vue` 增加全局默认文学模式（含 `🎲 随机风格` 与指定固定模板下拉）、`allow_child_template_switch` 开关、每孩子家长模式/模板覆盖列，以及**只读轻提示**展示孩子当前自选记忆状态（绝不泄露任何日记/互动内容）。
- **孩子端 Web & Android 双端 UI/交互逐项对齐矩阵（Room `v22 → v23`）**：

| 交互区域 / 状态 | 孩子端 Web（`companion_detail.js` / `companion_photo_play.js`） | Android 端（Compose + Room `v23`） | 对齐约束与边界 |
| :--- | :--- | :--- | :--- |
| **建议卡 / 暖心回信卡印章** | 标题旁轻量圆角徽标展示无「风」字 `template_badge`（如 `🍵 汪曾祺`、`🪷 朱自清`）；**支持点击展开「📖 作家小档案 / 风格小贴条」**（展示 `template_name`、`category`、`template_intro` 与示例笔调）；空值时不显示 | 卡片标题栏相同位置展示可点击 `template_badge` 徽标与折叠「📖 作家小档案」小卡片；空值时不显示 | 展示**实际生效或随机抽中**的作家快照与特色，让孩子形成感性认识；绝不出现“AI”字样 |
| **「请`{companionName}`再看看」弹窗** | 自定义弹层；当 `allow_child_template_switch=true` 且启用模板 ≥ 2 时展示纯点选胶囊：首排 `[跟随默认（...）]` + `[🎲 随机风格]`，下方为 14 套启用作家胶囊（无「风」字），**点选作家胶囊同步展示一句话特色预览**；**打开时自动高亮上次选中项**（若上次选随机则直接高亮 `[🎲 随机风格]`，若上次未自选/已重置则高亮 `[跟随默认（...）]`） | 同款自定义确认弹层；首排 `[跟随默认（...）]` + `[🎲 随机风格]`，下方为启用作家 `FlowRow` 胶囊（无「风」字），**点选作家同步预览一句话特色**；**打开时自动高亮上次选中项** | 提交 `"fixed"` / `"random"` 时持久化记住选择（下次新日记/看图默认沿用）；提交 `"follow_default"` 清除记忆恢复家长/全局默认；纯点选，Android 语音灵动岛保持隐藏 |
| **大图互动结果卡印章** | 结果卡顶栏花样标签旁展示无「风」字可点击 `template_badge` 小印章，点击展开轻量风格小贴条（`template_name` + `template_intro`） | 结果卡顶栏花样标签旁展示无「风」字可点击 `template_badge` 小印章，点击展开轻量风格小贴条 | 历史缓存与新生成结果均显示真实作家快照；`mini_story` 默认文案统一为 `3句日记小番外` |
| **大图「🔄 换一句」与「🎨 换风格」** | 「🔄 换一句」按当前生效偏好再抽一句（若孩子上次选了随机或默认随机，继续智能防连抽换风格）；右侧紧邻「🎨 换风格」按钮，点击展开紧凑胶囊行：首排 `[跟随默认（...）]` + `[🎲 随机风格]`，下方为启用作家，**默认高亮上次选中项** | 完全一致的「🔄 换一句」+「🎨 换风格」按钮与展开胶囊行（`FlowRow`），文案、顺序、上次记忆高亮态与 Web 完全一致 | 点选即触发 `POST /api/ai/photos/{uuid}/play` 并保留轻提示 `{companionName}正在换笔端详中…`；**成功后**才更新记忆并跨端同步；无新增输入框 |
| **跨端偏好漫游同步** | 通过 `GET /api/ai/status` 拉取 `active_template_*` / `style_preference_source` / `default_template_badge`，并在 `rerun`/`play` 返回后即时刷新状态 | 同样从服务端 `GET /api/ai/status` 与响应字段同步，不维护易漂移的独立本地偏好 | 在手机选完 `🎲 随机风格` 或 `🚀 郑渊洁`，切到 Web 端同样自动高亮并延续 |
| **开关关闭 / 策略 B 只读态** | 当 `allow_child_template_switch=false` 或账号停用策略 B 时，隐藏弹窗风格胶囊与「🎨 换风格」按钮，保留历史印章只读展示 | 同上，完全一致 | 孩子记忆暂停生效但保留历史值；服务端同步兜底忽略关闭状态下的越权指定 |
| **断网 / 推理超时 / 失败** | 保留旧缓存内容、原风格印章与**原记忆偏好**，通过统一 Toast 轻提示失败原因（严禁 `window.alert/confirm/prompt`） | 保留 Room 旧缓存内容、原风格印章与**原记忆偏好**，温和 Snackbar/文字轻提示失败原因 | 失败绝不清空缓存，也**绝不脏写** `child_last_template_*` |
| **弹窗关闭与防误触** | 严格遵循 `mousedown+click` 双事件遮罩守卫与 `Escape` LIFO 逐层关闭 | 弹层支持点击外部遮罩与系统返回/取消按钮关闭；不触发锁屏误判 | L3 Room 数据随 `SessionResetCoordinator` 一并清空 |
| **语音灵动岛策略** | （Web 不适用） | 本次全部新增控件均为纯点选徽章/胶囊/弹层，零新增文本输入，**语音灵动岛保持隐藏** | 符合 AGENTS.md 语音灵动岛按需显隐规范 |

## Risks / Trade-offs

- **风险：孩子端频繁点「换风格」触发多次内网推理** → 沿用既有单用户 `asyncio.Lock` + 全局并发上限保护，并明确提示“{伙伴名}正在换笔端详中…”，失败或忙碌时保留旧缓存且不脏写记忆。
- **风险：讽刺/冷幽默/奇想模板（鲁迅/马克·吐温/郑渊洁）在孩子难过时伤自尊或偏离日记原文** → 所有模板强制内置 `comfort_guardrail` 字段且 `comfort` 情绪熔断优先级高于文学风格；郑渊洁模板显式约束紧扣日记/照片事实严禁瞎编，提示词双层约束禁止刻薄/挖苦/低落态反语。

## 6. 交互重构增补（真机体验优化：2026-12-25）

- **5 大标准分类归拢**：14 套内置模板统一归入 `轻快趣谈`（轻快伙伴/老舍/欧·亨利/马克·吐温/郑渊洁）、`细腻温情`（黄蓓佳/林清玄/冰心）、`烟火白描`（汪曾祺/鲁迅/丰子恺）、`写景诗画`（朱自清/沈从文）、`博物奇观`（法布尔），启动时自动幂等归一化旧细分标签（不动管理员自定义类别）。
- **默认风格兜底印章**：序列化层（`feedback_serializer.py` / `photo_play_helpers.py`）与双端 UI 统一将空快照/默认风格兜底展示为 `🦕 轻快伙伴`。
- **简介与正文解耦 + 状态栏防遮挡**：
  - 全屏预览 `ZoomableImagePreviewDialog` 与 `PhotoCompanionPlayOverlay` 补齐 `.statusBarsPadding()` 且展开体限高 `44%` 屏高内部滚动（Web `.lb-play-result` 限高 `36vh`）。
  - 正文区印章点击弹出轻量居中「📖 作家小名片」（去重流派标签、无无关静态范例句、附快捷「🎨 换别的作家」按钮）。
  - 选风格统一收口至独立半屏抽屉（置顶 `🎲 随机盲盒` 横条 + 顶栏条件 `恢复默认` + 5 大分类横向 Tab + 2 列书签卡片及 `ⓘ` 代表例句预览）；模板总数 `> 15` 套时自动出现搜索框并按需接入 Android 同窗语音灵动岛。
- **风险：孩子记忆了某位模板后，管理员将其停用或删除** → 4 级解析自动检测启用状态并安全回退第 3 层（家长覆盖）→ 第 4 层（全局默认）→ `humor_default`，不报错不中断。
- **风险：管理员编辑基础提示词时误删 `{companion_name}` 等变量** → 保存前置强校验 + 运行期自动回退 L1 内置默认双保险。
- **风险：存量老数据 `template_id` 为空** → 前后端全部兼容 `null`/空字符串，旧记录不显示错误印章或优雅回退默认展示。
- **风险：多端文件体积逼近 500 行上限** → 拆出独立 `prompt_registry.py`、`prompt_template_service.py`、`admin_ai_prompts.py`、`schemas/ai_prompts.py` 与 Vue/Compose 子组件，实现前严格检查既有大文件（`ai_child.py`、`photo_play_service.py`、`AiRepository.kt`）必要时做轻量切片。

# ai-writing-companion-core Delta Specification

## MODIFIED Requirements

### Requirement: 数据入参边界与单次调用双档案（批改卡 + 十维素材档案 + 好词好句）
AI 分析入参 MUST 允许读取日记的全部文字内容（含标题、正文、私密悄悄话、日期、关联人物姓名及关系）、当天心情恐龙的情绪参考信号（`mood_score` / `mood_label`，仅用于情绪熔断语境判定，服务端对好词好句保留内置恐龙与心情术语违禁词过滤，防止系统词混入好词好句本）以及图片附件留念备注（`Attachment.title`）；视频与音频附件 MUST NOT 送入 AI；图片附件 MUST 受配置开关控制（默认关闭，开启时单篇送入模型的图片设安全保护上限默认 `4` 张且可配置，超出时优先取前 `4` 张，编码前 MUST 执行 EXIF 方向自动摆正、统一按默认长边 `768px` 缩略压缩并按配置推理选项执行以兼顾耗时与读图精度），并在送入模型前执行纯本地像素清晰度预检（零额外依赖拦截捂镜头纯黑/纯白/极度过曝/无纹理废片，对偏模糊或偏暗图附带谨慎提示）；多图入参 MUST 使用极简槽位编号（`图1..图N`）由模型仅返回 `photo_index` 并由服务端确定性映射回真实 `attachment_uuid`（严禁让模型手抄 36 位 UUID 防抄错或串台），且层 1 `photo_plays` MUST 执行“看全但精选”——仅挑最清晰出彩的 `1~2` 张高光图产出彩蛋以防复读与长 JSON 截断；严禁接触 Admin 管理数据或商城商品数据，且内网大模型网关 HTTP 请求 MUST 禁用环境代理透传（`trust_env=False`）以防本地代理劫持返回 502。单次 AI 调用 MUST 同步产出写作批改卡（含 `response_mode`、`comfort_letter` 与可选 `photo_plays`）、好词好句与十维作文素材档案；当一篇日记去贴纸纯文字不足 `25` 字、带有效图片且非低落情绪时，系统 MUST 视为“轻晒图卡”——主打看图彩蛋与轻松好奇追问，豁免 `issues` 纠错与“流水账/太简短”批评；素材档案 MUST 采用「前台受控主标签 + 后台开放扩展检索词库」双层索引（`index_version = 2`），开启图片分析时 MUST 将画面真实可见的 `visual_tags` 并入扩展检索词库与全文索引；提示词与后端归一化校验 MUST 内置反套路禁词约束（禁止“哇”开头及反复复读“尾巴/恐龙蛋”等低龄套话，过滤原样照抄提示词示范句与占位回应词）、禁虚假彩虹屁（作业本/凌乱桌面/杂物/搞怪图接地气实话实说，不得将日常凌乱桌面误判为无主体弃权）、分龄去低龄叠词约束（`L2_GUIDED` 及以上禁用幼儿园叠词与哄劝腔）、人物称呼防穿帮铁律（仅在图文唯一明确对应时使用关系/姓名，存在歧义时严禁胡猜亲属或人物身份）、**文学风格无痕化用防作家穿帮铁律**（唯一身份始终为写作伙伴名称，仅借用作家笔法神韵，严禁在总评、回信、纠错建议、探讨追问或看图彩蛋中提及所借用作家本人姓名、字号、尊称、代表作书名或直接背诵原诗原词；若孩子日记原文未出现该词而模型输出发生作家名号穿帮，服务端 MUST 拦截记为 `persona_leak` 并自动纠偏重跑或换模板重试，绝不将穿帮文本落库）、防视觉幻觉与清晰度主导弃权规则（以 `clarity: "clear" | "partial" | "unclear"` 为主导：仅当整图全黑/全白/重度失焦完全无法辨认任何物体时判 `unclear` 静默跳过；当本地预检通过且模型返回 `clarity` 为 `"clear"` 或 `"partial"` 并已产出非空有效台词时，即使 `skip_play` 被误置 `true` 服务端亦 MUST 采信有效彩蛋而不误杀；对真正 `unclear` 或空台词照片静默跳过不落彩蛋、不写入 `visual_tags`）以及居家私密照礼仪红线（绝不评价身材或衣着隐私细节）。

#### Scenario: 单次模型推理同步落盘写作批改卡、十维素材档案与好词好句
- **WHEN** 调度器将一篇含私密悄悄话、图片附件及备注 `Attachment.title`（开关已启用）的日记发送至内网大模型完成结构化推理且通过 CAS 指纹与无作家穿帮校验后
- **THEN** 系统 SHALL 在单次提交内将 `response_mode`、`comfort_letter`、`photo_plays`、`analyzed_image_count` 与写作建议写入 `ai_diary_feedbacks`、好词好句写入 `ai_golden_phrases`（过滤误混入的系统内置恐龙/心情术语），并将十维含金量、归一化后的受控情绪弧线与受控题材大类，以及合并 `visual_tags` 后的后台扩展检索词库写入 `ai_essay_materials` 并同步更新全文索引与脱敏运维指标。

#### Scenario: 存量旧版素材索引库启动时平滑加列不丢数据
- **WHEN** 后端服务在包含旧版 `ai_essay_materials` 表的存量 `dinoroar_ai.db` 上启动初始化时
- **THEN** 系统 SHALL 幂等补齐扩展检索词库新列及 `index_version` 列（存量旧记录保持默认值 `1`），不清空或破坏任何已有日记分析档案。

#### Scenario: 检测到思考模式耗尽 max_tokens 导致正文为空时触发告警与兜底
- **WHEN** 模型返回 HTTP 200 但响应正文为空且存在思考内容时
- **THEN** 系统 SHALL 在 `ai_run_metrics` 中标记 `is_truncated = true` 供管理端看板告警，不覆盖已有有效批改卡，并按重试策略标记任务异常或提示调大 `max_tokens`。

#### Scenario: 图片缩略 768px、送图上限保护且内网网关绕过系统代理
- **WHEN** 后端启用图片分析、单篇附带 `6` 张图片且宿主环境中存在 `HTTP_PROXY` / `HTTPS_PROXY` 环境变量时
- **THEN** 系统 SHALL 仅截取前 `4` 张（按配置默认上限）按最大边 `768px` 等比压缩为 JPEG 送入模型，网关请求 SHALL 绕过环境变量代理直连内网服务地址避免 502 错误；其余图片仍可在大图页按需单张互动。

#### Scenario: 人物称呼防穿帮铁律避免合照或未提及人物误称呼
- **WHEN** 一张照片包含多名人物或日记正文未明确对应画面人物身份时
- **THEN** 提示词 SHALL 要求模型禁止猜测亲属或人物姓名，转而围绕表情、动作、道具或俏皮反问展开互动；仅当图文线索唯一对应时才允许自然称呼关系或姓名。

#### Scenario: 极端暗糊废片本地拦截或模型诚实弃权不硬编四不像
- **WHEN** 场景一：日记包含捂镜头纯黑/纯白/极度过曝等极端废片，或模型判定某张照片 `clarity = "unclear"`；场景二：本地清晰度预检通过的日常桌面/半遮脸照片，模型返回 `clarity = "partial"`（或 `"clear"`）且生成了非空有效 `bubble`，但误输出 `skip_play = true` 时
- **THEN** 场景一中极端废片 SHALL 在本地预检阶段直接跳过不送入模型以节省算力，模型判 `unclear` 的照片 SHALL 静默跳过不写入 `photo_plays` 与 `visual_tags`；场景二 SHALL 以 `clarity` 与有效台词为准正常采信落盘拍立得彩蛋（同时过滤照抄提示词示范句与占位回应词），避免常规带图日记无故丢失看图彩蛋。

#### Scenario: 拦截作家名号穿帮并豁免孩子日记原文自带词汇
- **WHEN** 场景一：孩子日记原文未提“苏轼”，系统抽中「苏轼」模板分析后总评出现“很有苏轼那种豁达劲儿”或“苏老夫子”；场景二：孩子日记原文亲笔写了“今天读了法布尔的《昆虫记》”，系统抽中「法布尔」模板并在回应中呼应《昆虫记》时
- **THEN** 场景一 SHALL 被识别为 `persona_leak`（记录脱敏指标并在随机模式下排除该模板或注入纠偏提示自动重跑），绝不将含作家名号穿帮的文本落库；场景二因该词源自孩子原文 SHALL 正常放行落盘。

#### Scenario: 槽位编号映射多图且超短带图轻晒图卡豁免流水账批评
- **WHEN** 孩子提交包含 `4` 张竖拍带 EXIF 旋转标记的照片且去贴纸正文不足 `25` 字、非低落情绪的游玩晒图日记时
- **THEN** 图片编码前 SHALL 先按 EXIF 自动摆正，多图通过 `图1..图4` 槽位映射 `photo_index` 至真实 `attachment_uuid`（越界丢弃），层 1 精选 `1~2` 张最清晰高光图生成彩蛋，且 SHALL 豁免 `issues` 纠错与“流水账/太简短”批评，仅保留轻松互动与好奇追问。

### Requirement: 单图按需多花样看图互动接口、持久化缓存与主机离线降级
系统 MUST 提供面向孩子的单图按需互动接口：`POST /api/ai/photos/{attachment_uuid}/play`（入参 `play_mode` 取值 `voice | detective | encyclopedia | mini_story`，可选 `force_refresh: bool = false`、`template_mode: 'default' | 'random' | 'fixed'`、`template_id: int?`）、`GET /api/ai/photos/{attachment_uuid}/plays`、全量只读同步接口 `GET /api/ai/photos/sync` 及三级取消接口。全部接口 MUST 严格按当前 `user_id` 校验附件与记录归属（越权或非图片附件返回 `404`/`400`）。`POST .../play` 在未传 `force_refresh = true` 且 `template_mode = "default"` 并命中已缓存 `(user_id, attachment_uuid, play_mode)` 记录时 MUST 零模型调用直接返回 `cached = true`；其余需要新生成或重刷的请求 MUST 经账号开关、白名单与按日记去重限流校验后幂等写入 `ai_photo_play_tasks` 并立即返回 `queued = true, task_id, task_status`（同 `(attachment_uuid, play_mode)` 已有活跃任务时幂等返回现有任务而不重复入队），绝不阻塞 HTTP 请求等待模型推理。`GET .../plays` 除返回 `items`（含每条 `preferred_template_mode` 与 `preferred_template_id`）外，MUST 同步返回 `tasks`（该图各花样的活跃任务态以及最新 `unreadable`/`failed` 终态提示与对应 `notification_id`）。队列 Worker 执行推理时 MUST 继续执行纯本地像素清晰度预检、EXIF 摆正 + `768px` 缩略图、注入所属日记轻量上下文与清洗去重书名号后的 `avoid_repeat_texts`（防止 `《《...》》` 双重书名号），将 `encyclopedia` 默认镜头名统一为全场景兼容的 `恐龙图鉴卡`（当 `extra.card_type` 命中合法 6 类卡名时优先采用具体卡名），遵守反套路禁词、分龄口吻、防人物误称呼、**文学风格无痕化用防作家穿帮铁律**与清晰度主导采信规则：当本地预检通过且模型返回 `clarity in ("clear", "partial")` 并产出非空有效 `content_text`（自动剥离受控解码尾部残留碎字符）时，即使 `skip_play = true` 亦 MUST 采信有效正文；若检出所选模板作家名号/别称/代表作穿帮（且非孩子原文自带），MUST 拦截记为 `persona_leak` 并触发纠偏或换模板重试；当本地像素预检并非 `unreadable` 而模型却返回 `clarity = "unclear"` 或空正文（`model_abstain`）且任务仍有剩余重试次数时，队列 MUST 记录 `ai_run_metrics(success=false, error_category="model_abstain")`、在随机模式下将该模板追加至 `failed_template_ids` 并自动换模板重试，仅在本地预检本身即为 `unreadable` 废片或重试耗尽后仍无法辨认时才将任务终态置为 `unreadable`（不写脏缓存、不发推送通知）；对于失败或主机离线，MUST 保留原有旧缓存与旧偏好不被覆盖；`GET .../plays` 与 `GET /api/ai/photos/sync` MUST 对停用白名单账号（策略 B）保持历史只读放行。

#### Scenario: 首次触发单图花样生成并注入日记上下文，再次点击秒返
- **WHEN** 白名单内孩子对本人某张未解锁花样照片请求 `POST /api/ai/photos/{attachment_uuid}/play`（`play_mode = "detective"`），随后在队列完成并落盘缓存后再次以默认模式请求同一花样时
- **THEN** 首次请求 SHALL 立即幂等入队 `ai_photo_play_tasks` 并返回 `queued = true`、`task_status = "pending"` 与 `task_id`（不阻塞等待模型耗时）；后台 Worker SHALL 以 `768px` 结合日记标题、关联人物、照片备注与梗概摘要调用模型落盘 `ai_photo_plays` 与 `ai_run_metrics`；完成后再次默认请求 SHALL 直接返回 `cached = true` 与完整结果项（含 `preferred_template_mode/id`）。

#### Scenario: 孩子点击「换一句」显式刷新已有缓存花样
- **WHEN** 孩子在已缓存标题为 `《天花板下的观测站》` 的照片上提交 `force_refresh = true` 或新风格 `POST .../play` 请求，或后端执行时遇到模型超时、主机离线或被用户取消时
- **THEN** `avoid_repeat_texts` 拼接提示词时 SHALL 先剥离首尾已有书名号保证仅单层 `《天花板下的观测站》`；成功后覆盖缓存并更新 `preferred_template_*` 与通知；失败、超时、离线或取消时 SHALL 完整保留旧缓存与旧偏好记忆。

#### Scenario: 同一用户并发重复点击单图互动时执行互斥拦截
- **WHEN** 同一孩子账号对同一个尚未完成的 `(attachment_uuid, play_mode)` 再次提交 `POST /api/ai/photos/{attachment_uuid}/play` 请求时
- **THEN** 后端 SHALL 幂等复用既有活跃任务并返回 `queued = true` 与当前 `task_id`/`task_status`（绝不重复入队挤爆内网显卡）；若对同图其他花样发起请求则允许有序排入队列。

#### Scenario: 主机关机或账号未启用时优雅降级且不污染缓存
- **WHEN** 孩子对未缓存花样发起请求而账号已被移出分析白名单，或主机关机期间排队后通过 `GET .../plays` 查看状态，或通过 `GET /api/ai/photos/sync` 同步历史数据时
- **THEN** 账号未启用时 SHALL 温和返回不可用提示且不入队；主机关机时已入队任务 SHALL 返回 `task_status = "sleeping"` 等待醒来补完且不污染 `ai_photo_plays`；策略 B 停用账号调用 `GET .../plays` 与 `GET /api/ai/photos/sync` SHALL 正常只读返回历史缓存记录。

#### Scenario: 清晰照片遇假性 skip_play 直接采信正文，遇假性弃权或作家穿帮自动换模板重试
- **WHEN** 本地像素预检通过的照片在执行 `encyclopedia`（`恐龙图鉴卡`）时，情况 A：模型返回 `clarity = "partial"`、`skip_play = true` 但 `content_text` 非空有效且无作家穿帮；情况 B：模型因当前随机抽中的作家题材冲突返回 `clarity = "unclear"`（或正文中出现“苏老夫子”穿帮字样）且任务 `retry_count < max_retries`
- **THEN** 情况 A SHALL 正常采信正文并落库完成（绝不误报看不清）；情况 B SHALL 在 `ai_run_metrics` 如实记录 `success = false`（`error_category = "model_abstain"` 或 `"persona_leak"`），将该模板加入 `failed_template_ids` 并自动重抽另一位作家模板完成重试，无需孩子手动二次点击。

#### Scenario: 模糊或无法解析照片在大图页诚实反馈不硬编
- **WHEN** 队列执行一张本地像素预检直接判定为 `unreadable`（纯黑/纯白/严重失焦）的照片，或模型连续重试耗尽仍一致判定 `clarity = "unclear"` 时
- **THEN** 任务终态 SHALL 标记为 `unreadable` 并写入诚实俏皮的 `result_message`（不含“AI”字样），不向 `ai_photo_plays` 写入脏记录、不污染检索标签且不创建 `photo_play` 通知。

### Requirement: AI 专属库平滑扩列与新表迁移
系统启动初始化 `dinoroar_ai.db` 时 MUST 幂等完成 schema 平滑升级，确保不丢失或破坏任何存量记录：为 `ai_diary_feedbacks` 补齐 `response_mode`、`comfort_letter`、`photo_plays_json` 与 `analyzed_image_count`；幂等创建 `ai_photo_plays` 表（主键自 `17001` 起步，`UNIQUE(user_id, attachment_uuid, play_mode)`）并幂等补齐 `preferred_template_mode`（默认 `'random'`）与 `preferred_template_id`（可空）；幂等创建 `ai_photo_play_tasks` 表（主键自 `20001` 起步，并建 `(status, next_run_at)`、`(user_id, status, log_uuid)`、`(attachment_uuid, play_mode, status)` 索引）；为 `ai_notifications` 幂等补齐 `notif_type`（默认 `'diary_feedback'`）、`attachment_uuid`（可空）与 `play_mode`（可空）；为 `ai_service_configs` 幂等补齐 `max_queued_photo_play_logs`（默认 `5`）；为 `ai_prompt_templates` 幂等补齐 `builtin_spec_hash`（`VARCHAR(64) NOT NULL DEFAULT ''`，用于追踪内置模板上次同步的默认规格指纹）。

#### Scenario: 存量 dinoroar_ai.db 启动后无损升级新列与新表
- **WHEN** 后端服务挂载已含历史建议卡、看图互动、通知、内置模板与配置数据的存量 `dinoroar_ai.db` 启动时
- **THEN** 系统 SHALL 自动创建 `ai_photo_play_tasks`（起始主键号段 `20001`）并幂等补齐 `ai_photo_plays`、`ai_notifications`、`ai_service_configs` 与 `ai_prompt_templates.builtin_spec_hash` 新增列，所有历史数据零丢失。

### Requirement: 7 大纯文学分类 33 位真实中外文豪模板库、全场景看图升级、默认随机与零硬编码架构
系统 MUST 在 `dinoroar_ai.db` 中维护独立纯自增数字主键表 `ai_prompt_templates`（主键自 `18001` 起步），并由双 TOML 分片幂等播种 **7 大纯文学分类 · 33 位真实中外文豪**（零虚构角色、零硬凑、作家名与印章一律不含人名后「风」字、徽标 Emoji 互不重复）：`幽默机趣`（6 位：契诃夫、老舍、欧·亨利、马克·吐温、钱钟书、郑渊洁）、`豪放浪漫`（7 位：李白、苏轼、辛弃疾、庄子、屈原、陆游、雨果）、`哲思叩心`（5 位：史铁生、鲁迅、杨绛、海明威、泰戈尔）、`烟火白描`（4 位：汪曾祺、丰子恺、梁实秋、冯骥才）、`细腻温情`（5 位：黄蓓佳、冰心、曹文轩、林清玄、梁晓声）、`写景诗画`（4 位：朱自清、沈从文、王维、柳宗元）、`自然博物`（2 位：法布尔、梭罗）。启动播种时 MUST 按 `[migration]` 规则平滑迁移旧分类、自动退场已下线的历史内置模板（如 `humor_default`、`wu_chengen`），并通过 `builtin_spec_hash` 指纹比对**将未经管理员手动定制的存量内置模板自动升级同步至最新 TOML 规格**（同时绝对保留管理员自定义模板与已手动定制修改的内置模板字段不被覆盖；管理员调用「恢复出厂默认」时同步重置 `builtin_spec_hash`）。全部内置模板规则 MUST 消除诱导模型在正文中点名代表作书名或作家本名的表述，为偏自然风物/市井奇人的模板补齐室内人物与日常学习场景观察迁移指引，并在 TOML 元数据中维护各作家的 `persona_leak_terms` 供零硬编码穿帮校验调用。文学风格模板 MUST 与既有成长阶段档位（`L1_ENLIGHTEN`~`L4_MATURE`）正交叠加，且每套模板 MUST 内置 `comfort_guardrail` 情绪熔断温柔护栏——当触发 `response_mode = "comfort"` 时情绪共情优先级绝对高于作家技法。看图互动 4 个模式提示词 MUST 升级覆盖全生活学习场景（景色、运动瞬间、舞台表演、学习日常、宠物、涂鸦手工与美食），`encyclopedia` 默认标签为 `恐龙图鉴卡` 并支持 6 类自适应纪念/战报卡、`mini_story` 默认标签统一为 `3句日记小番外`。**默认随机与全栈零硬编码约束**：`ai_service_configs.default_template_mode` 默认一律为 `"random"`（`default_template_id = None`），严禁在代码或 UI 中硬编码任何具体默认作家；`ai_user_policies` 严格拆分家长覆盖层与孩子自选记忆层，解析按 **4 级优先级**执行（① 本次显式请求/`force_requested` > ② 孩子上次自选记忆层 > ③ 家长单账号覆盖层 > ④ 全局默认层，未指定则走 `random`）；孩子选择 `"fixed"` 或 `"random"` 成功后持久化记忆，选择 `"follow_default"` 清空记忆，失败保旧缓存且不脏写记忆；`random` 模式执行**智能防连抽随机算法**（启用模板 ≥ 2 时排除同场景上一次使用的 `template_id`），并将**真实抽中**的模板四元组快照（`template_id`、`template_name_snapshot`、`template_badge_snapshot`、`template_intro_snapshot`）落盘至 `ai_diary_feedbacks` / `ai_photo_plays`（空快照历史记录中性兜底为 `📖 经典文风`），绝不因切换风格重复发放阅读蛋能量。服务端 Admin 与 Child DTO MUST 动态下发 `category_icon`（Admin 另附 `category_desc`），使 Python 服务层、Vue 3 管理端、孩子端 Web 与 Android 四处源码均保持**零硬编码分类/作家清单**（由自动化静态门禁校验）。

#### Scenario: 启动幂等播种 33 位真实文豪、退场旧模板且不覆盖管理员自定义修改
- **WHEN** 服务在存量 `dinoroar_ai.db`（含早期旧版文案且 `builtin_spec_hash` 为空的内置模板，或 `builtin_spec_hash` 等于上一版默认指纹的未改写内置模板）上启动初始化，或管理员定制修改了内置「汪曾祺」模板的 `author_intro` / 自定义分类后再次重启服务时
- **THEN** 系统 SHALL 确保 `ai_prompt_templates` 主键自 `18001` 起步并完整包含 7 大分类 33 位真实中外文豪（退场旧模板自动清除并安全回退 `random`）；未经管理员定制的存量内置模板 SHALL 自动更新为最新 TOML 文案与规则并刷新 `builtin_spec_hash`，而已被管理员手动定制修改的内置模板（当前行指纹异于已存 `builtin_spec_hash` 或处于自定义分类）与自定义模板 SHALL 保持管理员修改不被覆盖。

#### Scenario: 作家风格与成长阶段正交叠加且低落情绪强制启用温柔护栏
- **WHEN** 某高年级孩子启用 `L3_TEEN` 档位并选用「马克·吐温」提交一篇倾诉委屈低落的日记时
- **THEN** 拼装的系统提示词 SHALL 同时包含 `L3_TEEN` 去低龄约束、无痕化用防点名约束与该模板的 `comfort_guardrail`，明确禁止在 `comfort` 模式下使用反语、挖苦或玩笑。

#### Scenario: 孩子在大图页指定作家风格切换赏析且失败保留旧缓存与原记忆
- **WHEN** `allow_child_template_switch = true`，孩子对已缓存 `voice` 的照片发起 `POST /api/ai/photos/{uuid}/play` 并传入 `template_mode = "fixed"` 与已启用的「老舍」`template_id` 时
- **THEN** 后端 SHALL 按「老舍」提示词与采样温度重新推理，成功后更新该花样缓存及 `template_badge_snapshot` 为 `🏮 老舍` 并同步更新该单图单花样 `preferred_template_*` 记忆；若模型超时或主机离线，SHALL 保留原有缓存、原徽标与原记忆不被覆盖或脏写。

#### Scenario: 记住孩子上次选择的指定作家或随机风格并智能防连抽落盘真实快照
- **WHEN** `allow_child_template_switch = true`，孩子选择 `🎲 随机风格`（或新建默认配置账号直接走全局 `random`），且启用模板 ≥ 2（上一次同场景使用的是「汪曾祺」）时
- **THEN** 系统 SHALL 自动排除「汪曾祺」从其余启用模板中等概率抽取一位新作家执行推理，并将真实抽中的模板四元组快照写入 `ai_diary_feedbacks` 或 `ai_photo_plays`；孩子请求 `template_mode = "follow_default"` 时清空记忆恢复家长/全局默认。

#### Scenario: 景色、运动、舞台与学习场景提示词全覆盖
- **WHEN** 系统构建层 2 的 `voice`、`detective`、`encyclopedia`、`mini_story` 看图提示词并叠加任意内置作家模板时
- **THEN** `voice` 提示词 SHALL 包含景色/运动/舞台/学习动态主角池，`encyclopedia` SHALL 使用「恐龙图鉴卡」并包含展品铭牌/博物卡/风景纪念卡/运动高光卡/舞台星光卡/学习战报卡 6 类自适应卡型，`mini_story` SHALL 使用「3句日记小番外」，且自然/市井类模板（如梭罗、法布尔、冯骥才）SHALL 具备向室内光影、器物与人物微神态迁移观察的指引且不诱导点名书名。

#### Scenario: 全栈零硬编码门禁与 DTO 元数据一致性校验
- **WHEN** 客户端请求 `/api/admin/ai/templates` 或 `/api/ai/status`，或自动化测试执行 `test_08_zero_hardcoding_gate` 静态扫描时
- **THEN** 接口 SHALL 返回与 `literary_templates_defaults.toml` `[[categories]]` 100% 一致的 `category_icon`（及 Admin `category_desc`）；被扫描的 Python、Vue、JS 与 Kotlin 源码 SHALL 不含任何硬编码默认作家键、作家别名词表、分类列表常量或分类图标映射字典。

### Requirement: 原生带上限 JSON Schema 单一事实源（覆盖日记分析、素材精排与看图互动）
系统 MUST 在服务端集中维护三类业务任务的标准 JSON Schema（`diary_analysis_text`、`diary_analysis_vision`、`material_search` 及按 `play_mode` 区分的 `photo_play`）。全部数组 MUST 声明 `maxItems`（放宽于服务端归一化裁剪上限；其中带有效图片时的 `diary_analysis_vision.photo_plays` MUST 声明 `minItems: 1` 防止常规带图日记在长 JSON 末尾空数组漏生成，`comfort` 模式下由服务端归一化器静默清空），全部字符串 MUST 声明 `maxLength`，全部对象 MUST 声明 `additionalProperties: false`；看图 Schema 字段定义顺序 MUST 优先排列 `clarity` 与观察内容字段（`lens_label`/`lens`、`headline`、`content_text`/`bubble`、`extra`），避免在生成正文前因前置布尔字段受控解码抖动诱发误弃权，确保在 `json_output_mode="json_schema"` 时兼容 `llama.cpp` GBNF 约束与 OpenAI/vLLM Structured Outputs，并与外部透传代理零冲突共存。

#### Scenario: 日记分析按是否含有效图片自动切换纯文本与带图 Schema
- **WHEN** `json_output_mode="json_schema"` 下调度器分别分析无有效图片的纯文本日记与携带有效图片槽位的日记时
- **THEN** 纯文本任务 SHALL 注入不含 `photo_plays` 必填项的 `diary_analysis_text` Schema；带图任务 SHALL 注入包含 `photo_plays`（`minItems: 1, maxItems: 4`）的 `diary_analysis_vision` Schema，其中 `deep_discussion` 允许 `object | null`，且所有数组与字符串均携带明确 `maxItems` 与 `maxLength`。

#### Scenario: 层 2 单图看图互动按 play_mode 精确约束 extra 子对象
- **WHEN** 孩子触发 `voice`、`detective`、`encyclopedia` 或 `mini_story` 单图互动且当前模型启用 `json_output_mode="json_schema"` 时
- **THEN** 请求体注入的 `photo_play` Schema SHALL 依据本次实际 `play_mode` 为 `extra` 生成精确属性定义、`maxItems`/`maxLength` 与 `additionalProperties: false`，并将观察标题与正文字段置于布尔弃权位之前以防未构思先误弃权。

#### Scenario: 作文素材精排注入带上限 material_search Schema 且兼容外部代理
- **WHEN** 孩子以 `search_kind="prompt"` 发起深度素材检索且当前模型启用 `json_output_mode="json_schema"` 时
- **THEN** 网关 SHALL 注入含 `matches`、`outline` 与 `writing_tips` 长度上限的 `material_search` Schema；无论直连裸 `llama-server` 还是经由检测到已有 `response_format` 即原样透传的外部代理，请求均 SHALL 正常完成约束解码而不产生冲突。

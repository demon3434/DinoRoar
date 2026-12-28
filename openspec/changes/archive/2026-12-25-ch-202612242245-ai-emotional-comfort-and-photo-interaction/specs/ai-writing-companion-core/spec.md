## MODIFIED Requirements

### Requirement: 双 SQLite 物理分库与跨库一致性保障
系统 MUST 将 AI 相关派生数据持久化存储于独立的 SQLite 数据库文件（`dinoroar_ai.db`），与承载日记、用户、商城与蛋能量账本的核心业务主库（`dinoroar.db`）物理隔离，并统一使用纯自增整数独立主键号段（`10001`~`17001`，其中新增 `ai_photo_plays` 表自 `17001` 起步），严禁使用文本字符串主键。当核心业务主库中的日记被软删除或硬删除时，系统 MUST 同步清理 AI 专属库中关联该日记的任务、批改卡、素材档案、好词好句、看图互动缓存与未读通知；当单个图片附件被删除或同 UUID 覆盖替换（内容 MD5 变更）时，系统 MUST 同步清理 `ai_photo_plays` 中对应 `attachment_uuid` 的互动缓存并从 `ai_diary_feedbacks.photo_plays_json` 剔除对应条目；原始日记正文（`title`、`content`、`own_thoughts`）与原始图片附件 MUST 保持绝对只读不可变。

#### Scenario: 后台 AI 队列高频写入不阻塞孩子写日记与商城兑换
- **WHEN** 后端 AI 异步队列正在写入批改结果、十维素材档案、看图互动缓存与运维指标，同时孩子端在核心主库提交新日记或进行手账商城兑换时
- **THEN** 两类写事务 SHALL 分别落盘于 `dinoroar_ai.db` 与 `dinoroar.db` 的独立 WAL 连接，互不争抢写锁且主业务请求零阻塞返回。

#### Scenario: 删除日记后同步清理 AI 衍生数据且原日记永不被 AI 篡改
- **WHEN** 孩子删除一篇已生成批改卡、素材档案与看图互动缓存的日记，或在 AI 分析完成回写结果时
- **THEN** AI 分析结果 SHALL 仅写入 `dinoroar_ai.db` 而绝不修改 `dinoroar.db` 中 `logs` 与 `attachments` 表的任何字段；删除该日记时应用层 SHALL 同步清除 `dinoroar_ai.db` 中对应 `log_uuid` 的全部记录（含 `ai_photo_plays`）。

#### Scenario: 删除或覆写单个图片附件后同步清理关联看图互动缓存与彩蛋
- **WHEN** 孩子从一篇保留的日记中删除某张图片附件，或以相同 `attachment_uuid` 覆盖上传了 MD5 不同的新图片时
- **THEN** 应用层 SHALL 同步清除 `dinoroar_ai.db` 中 `ai_photo_plays` 对应该 `attachment_uuid` 的互动缓存，并从 `ai_diary_feedbacks.photo_plays_json` 剔除该图条目（同时按需更新计数），不触碰其他存活图片缓存与原始日记正文。

### Requirement: 适配非 7×24 开机内网 AI 主机的单并发持久化异步队列
后端 MUST 通过独立代理网关调用内网 OpenAI 兼容模型服务（API Key 仅存于后端 `dinoroar_ai.db`，严禁下发至客户端），并在 `dinoroar_ai.db` 中维护持久化待处理任务队列。任务队列 MUST 满足：
1. **白名单与动态综合指纹守卫**：仅对在 Admin 启用白名单中的孩子账号自动入队；当 `image_analysis_enabled = false` 时对 `title + content + own_thoughts` 计算纯文字指纹；当 `image_analysis_enabled = true` 时计算综合内容指纹 `SHA256(文字规范串 + 全部未删除 image/* 附件有序列表[(uuid, md5, title)])`（追踪全部图片而非仅前 2 张）；贴纸排版、背景画布、日期与音视频附件变更 MUST NOT 触发 AI 重跑；
2. **提交即探、滑动防抖与定时巡检**：关闭图片分析时日记提交瞬间立刻唤醒探测 `/health` 并调度；开启图片分析时采用短滑动防抖窗口（默认 `30` 秒）合并连续上传/增删改，调度器按队列最早到期任务动态收敛睡眠上限，到期在线空闲即单并发执行；同时后台按配置周期定时巡检；
3. **关机/加载中优雅休眠**：当检测到 AI 主机关机、连接超时或模型重载中（`loaded != true`）时，任务 MUST 保持待处理休眠状态且不消耗失败重试次数，待主机恢复在线后自动按优先级逐篇消化并出队；
4. **严格限流、优先级与运行中接力**：默认并发度锁定为 `1`，任务间执行可配置的冷却间隔（Cooldown）；新写日记、文字/图片修改与孩子端单篇手动补跑为高优先级，Admin 历史老日记补跑为低优先级且随时可被高优先级任务插队；推理运行中若最新指纹变化，MUST NOT 中断当前推理，而是挂入新的接力 `pending` 任务并在旧任务落盘前执行 CAS 校验丢弃过期结果。

#### Scenario: 日记提交瞬间 AI 主机在线立即触发单并发分析
- **WHEN** 白名单内的孩子账号提交一篇新日记并同步到服务端，且内网 AI 主机 `/health` 返回 `loaded: true` 并空闲时
- **THEN** 服务端 SHALL 在保存日记成功后零阻塞返回客户端并入队高优先级任务；关闭图片分析时立刻唤醒调度器执行单并发推理，开启图片分析时经滑动防抖窗口（默认 `30` 秒）合并随后到达的图片附件后立即执行，完成后任务出队并生成未读通知。

#### Scenario: AI 主机关机时任务不丢失并在开机后自动消化
- **WHEN** 孩子提交日记时内网 AI 主机处于关机或重启加载状态（`/health` 不可达或 `loaded: false`）
- **THEN** 队列 SHALL 将该任务保留在持久化队列中进入休眠等待状态且不计入失败重试次数；当定时巡检探测到 AI 主机重新开机且 `loaded: true` 时，调度器 SHALL 按优先级与冷却间隔逐篇完成分析并出队。

#### Scenario: 仅变更贴纸、画布或多媒体附件不触发重复分析
- **WHEN** 孩子打开已有日记并仅调整贴纸排版、更换背景画布、修改日期，或增删视频/音频附件（以及关闭图片分析开关时增删图片附件）后重新保存同步时
- **THEN** 服务端比对当前模式下的内容指纹无变化后 SHALL 直接跳过入队，不消耗 AI 主机算力。

### Requirement: 数据入参边界与单次调用双档案（批改卡 + 十维素材档案 + 好词好句）
AI 分析入参 MUST 允许读取日记的全部文字内容（含标题、正文、私密悄悄话、日期、关联人物姓名及关系）、当天心情恐龙的情绪参考信号（`mood_score` / `mood_label`，仅用于情绪熔断语境判定，服务端对好词好句保留内置恐龙与心情术语违禁词过滤，防止系统词混入好词好句本）以及图片附件留念备注（`Attachment.title`）；视频与音频附件 MUST NOT 送入 AI；图片附件 MUST 受配置开关控制（默认关闭，开启时单篇送入模型的图片设安全保护上限默认 `4` 张且可配置，超出时优先取前 `4` 张，编码前 MUST 执行 EXIF 方向自动摆正、统一按默认长边 `768px` 缩略压缩并保持思考模式开启以兼顾耗时与读图精度），并在送入模型前执行纯本地像素清晰度预检（零额外依赖拦截捂镜头纯黑/纯白/极度过曝/无纹理废片，对偏模糊或偏暗图附带谨慎提示）；多图入参 MUST 使用极简槽位编号（`图1..图N`）由模型仅返回 `photo_index` 并由服务端确定性映射回真实 `attachment_uuid`（严禁让模型手抄 36 位 UUID 防抄错或串台），且层 1 `photo_plays` MUST 执行“看全但精选”——仅挑最清晰出彩的 `1~2` 张高光图产出彩蛋以防复读与长 JSON 截断；严禁接触 Admin 管理数据或商城商品数据，且内网大模型网关 HTTP 请求 MUST 禁用环境代理透传（`trust_env=False`）以防本地代理劫持返回 502。单次 AI 调用 MUST 同步产出写作批改卡（含 `response_mode`、`comfort_letter` 与可选 `photo_plays`）、好词好句与十维作文素材档案；当一篇日记去贴纸纯文字不足 `25` 字、带有效图片且非低落情绪时，系统 MUST 视为“轻晒图卡”——主打看图彩蛋与轻松好奇追问，豁免 `issues` 纠错与“流水账/太简短”批评；素材档案 MUST 采用「前台受控主标签 + 后台开放扩展检索词库」双层索引（`index_version = 2`），开启图片分析时 MUST 将画面真实可见的 `visual_tags` 并入扩展检索词库与全文索引；提示词 MUST 内置反套路禁词约束（禁止“哇”开头及反复复读“尾巴/恐龙蛋”等低龄套话）、禁虚假彩虹屁（作业本/杂物/搞怪图接地气实话实说）、分龄去低龄叠词约束（`L2_GUIDED` 及以上禁用幼儿园叠词与哄劝腔）、人物称呼防穿帮铁律（仅在图文唯一明确对应时使用关系/姓名，存在歧义时严禁胡猜亲属或人物身份）、防视觉幻觉与合法弃权出口（要求输出 `clarity: "clear" | "partial" | "unclear"` 与 `skip_play: bool`；只要拍糊、太暗、主体不可辨或没把握 MUST 置 `skip_play = true` 弃权，严禁强行编造；层 1 对本地拦截废片或 `skip_play = true` / `unclear` 的照片 MUST 静默跳过不落彩蛋、不写入 `visual_tags`）以及居家私密照礼仪红线（绝不评价身材或衣着隐私细节）。

#### Scenario: 单次模型推理同步落盘写作批改卡、十维素材档案与好词好句
- **WHEN** 调度器将一篇含私密悄悄话、图片附件及备注 `Attachment.title`（开关已启用）的日记发送至内网大模型完成结构化推理且通过 CAS 指纹校验后
- **THEN** 系统 SHALL 在单次提交内将 `response_mode`、`comfort_letter`、`photo_plays`、`analyzed_image_count` 与写作建议写入 `ai_diary_feedbacks`、好词好句写入 `ai_golden_phrases`（过滤误混入的系统内置恐龙/心情术语），并将十维含金量、归一化后的受控情绪弧线与受控题材大类，以及合并 `visual_tags` 后的后台扩展检索词库写入 `ai_essay_materials` 并同步更新全文索引与脱敏运维指标。

#### Scenario: 存量旧版素材索引库启动时平滑加列不丢数据
- **WHEN** 后端服务在包含旧版 `ai_essay_materials` 表的存量 `dinoroar_ai.db` 上启动初始化时
- **THEN** 系统 SHALL 幂等补齐扩展检索词库新列及 `index_version` 列（存量旧记录保持默认值 `1`），不清空或破坏任何已有日记分析档案。

#### Scenario: 检测到思考模式耗尽 max_tokens 导致正文为空时触发告警与兜底
- **WHEN** 模型返回 HTTP 200 但响应正文为空且存在思考内容时
- **THEN** 系统 SHALL 在 `ai_run_metrics` 中标记 `is_truncated = true` 供管理端看板告警，不覆盖已有有效批改卡，并按重试策略标记任务异常或提示调大 `max_tokens`。

#### Scenario: 图片缩略 768px、送图上限保护且内网网关绕过系统代理
- **WHEN** 后端启用图片分析、单篇附带 `6` 张图片且宿主环境中存在 `HTTP_PROXY` / `HTTPS_PROXY` 环境变量时
- **THEN** 系统 SHALL 仅截取前 `4` 张（按配置默认上限）按最大边 `768px` 等比压缩为 JPEG 送入模型（保持思考模式开启，不强制关闭思考参数），网关请求 SHALL 绕过环境变量代理直连内网服务地址避免 502 错误；其余图片仍可在大图页按需单张互动。

#### Scenario: 人物称呼防穿帮铁律避免合照或未提及人物误称呼
- **WHEN** 一张照片包含多名人物或日记正文未明确对应画面人物身份时
- **THEN** 提示词 SHALL 要求模型禁止猜测亲属或人物姓名，转而围绕表情、动作、道具或俏皮反问展开互动；仅当图文线索唯一对应时才允许自然称呼关系或姓名。

#### Scenario: 极端暗糊废片本地拦截或模型诚实弃权不硬编四不像
- **WHEN** 日记包含捂镜头纯黑/纯白/极度过曝等极端废片，或模型判定某张照片 `clarity = "unclear"` / `skip_play = true` 时
- **THEN** 极端废片 SHALL 在本地预检阶段直接跳过不送入模型以节省算力；被拦截或模型弃权的照片 SHALL 静默跳过，不写入 `photo_plays` 彩蛋、不向 `visual_tags` 与全文索引写入任何猜测词，同时日记文字建议与暖心回信正常落盘。

#### Scenario: 槽位编号映射多图且超短带图轻晒图卡豁免流水账批评
- **WHEN** 孩子提交包含 `4` 张竖拍带 EXIF 旋转标记的照片且去贴纸正文不足 `25` 字、非低落情绪的游玩晒图日记时
- **THEN** 图片编码前 SHALL 先按 EXIF 自动摆正，多图通过 `图1..图4` 槽位映射 `photo_index` 至真实 `attachment_uuid`（越界丢弃），层 1 精选 `1~2` 张最清晰高光图生成彩蛋，且 SHALL 豁免 `issues` 纠错与“流水账/太简短”批评，仅保留轻松互动与好奇追问。

## ADDED Requirements

### Requirement: 情绪熔断判定、跨时空历史治愈记忆呼应与隐私安全护栏
系统 MUST 在单次日记分析中结合当天心情恐龙情绪信号（`mood_score` / `mood_label`）、日记正文与私密悄悄话判定 `response_mode`（`comfort` 或 `normal`），并 MUST 区分真实负面情绪与搞笑夸张/身体劳累（如“跑完累死啦哈哈哈”不得误判为 `comfort`）。当识别到明显委屈、难过、生气、挫败、孤独或强烈自我否定时，系统 MUST 触发 `comfort` 情绪熔断并产出纯共情的 `comfort_letter`（严禁说教、催促坚强或直接以纠错开篇），同时抑制该篇日记的搞笑看图吐槽彩蛋；服务端 SHOULD 仅通过本地检索零额外模型调用地从本人历史 `ai_essay_materials` 中挑选最多 `2` 条“波折转释然 / 先抑后扬 / 克服困难”的过往素材摘要作为可选上下文，且 MUST 先校验与当前日记在题材、人物或核心词上存在相关性交集（相关性为 `0` 时不注入，提示词明令不自然契合时严禁硬提无关历史事件）；若出现重度痛苦或危险倾向信号，回信 MUST 温和诚恳地鼓励孩子向信任的现实大人求助，同时严守零内容泄露红线，绝不向管理后台暴露单篇日记的情绪判断或原文。

#### Scenario: 低落委屈日记触发情绪熔断并呼应历史释然经历
- **WHEN** 白名单内的孩子提交一篇选中低分心情恐龙、且悄悄话倾诉学校委屈的日记，而其历史素材档案中存在曾克服类似挫折的日记摘要时
- **THEN** 后端 SHALL 在不增加额外大模型调用的前提下将最多 `2` 条脱敏过往摘要作为语境注入提示词，模型返回 `response_mode = "comfort"`、真诚共情的 `comfort_letter`（按账号成长风格档位 `L1`~`L4` 拿捏语气）且 `photo_plays` 不含搞笑吐槽；写作纠错 `issues` 仍保留在结构化字段中供前端默认折叠收纳。

#### Scenario: 检测到重度痛苦信号时温和引导求助现实大人且不破隐私红线
- **WHEN** 日记或悄悄话中出现强烈无助、长期自我否定或极端伤害风险表达时
- **THEN** `comfort_letter` SHALL 避免扮演专业医生或替代现实关系，温和建议孩子把感受告诉身边信任的家长、老师或好友；同时管理后台看板与接口 MUST NOT 展示触发该提醒的具体日记、标题或正文内容。

#### Scenario: 开心或平淡日记保持常规模式并产出看图趣味彩蛋
- **WHEN** 孩子提交一篇心情愉悦、好奇或日常记录且带照片（图片开关已启用）的日记时
- **THEN** 后端 SHALL 返回 `response_mode = "normal"`、`comfort_letter` 为空，并结合反套路约束与图文上下文为送入模型的照片生成鲜活不复读的 `photo_plays` 彩蛋与 `visual_tags`。

#### Scenario: 搞笑夸张表述不误触暖心熔断且无关历史记忆不强行注入
- **WHEN** 孩子提交“体育课跑完累死啦哈哈”并选中开心心情恐龙，或提交难过日记但历史素材档案无任何题材/人物/关键词交集时
- **THEN** 搞笑夸张表述 SHALL 维持 `response_mode = "normal"` 避免尬安慰；无相关性交集的历史释然素材 SHALL 不被注入提示词，避免生硬乱提无关往事。

### Requirement: 全图片变动综合指纹、滑动防抖合并与运行中 CAS 防脏写接力
当管理端开启 `image_analysis_enabled = true` 时，系统 MUST 将全部未删除 `image/*` 附件的 `(uuid, md5, title)` 有序列表并入日记综合内容指纹，通过“滑动防抖 + 运行中接力 + 落盘前 CAS 校验”统一解决新日记首图上传迟到与后期不定时增删改图片引发的竞态问题：
1. **滑动防抖合并**：`new_log`、`edited_log` 与图片变动（`edited_media`：新增、删除、同 UUID 换图或修改备注 `title`）在已有 `pending`/`sleeping` 任务时 MUST 原地刷新 `content_hash` 并顺延 `next_run_at = now + debounce_seconds`（默认 `30` 秒），将短时间连续操作合并为 1 次推理；
2. **运行中 CAS 防脏写接力**：推理进行中（`status = "running"`）若再次发生图片或文字变动导致最新综合指纹变化，系统 MUST NOT 中断当前推理，而是自动挂入带防抖的新 `pending` 接力任务；旧推理返回准备写库前 MUST 重算主库当前最新指纹做 CAS 校验，若 `latest_hash != snapshot_hash` 则 MUST 直接丢弃过期结果不落盘、不发过期通知并将该旧任务终态记为 `superseded`，随后按冷却接力执行最新任务；
3. **重跑缓存保护与防扰民**：整篇日记重跑覆盖 `ai_diary_feedbacks` 时 MUST 保留仍存活图片已生成的层 2 `ai_photo_plays` 缓存及原 `is_read` / `reward_claimed` 状态（绝不重复发阅读蛋能量）；对于已生成并推送过通知的老日记后续因换图触发的重跑（`edited_media`），完成时默认静默刷新不反复弹出手机系统通知。

#### Scenario: 短时间内连续上传或替换多张照片合并为单次推理
- **WHEN** 管理员开启图片分析，孩子提交新日记并在 30 秒防抖窗口内陆续上传 3 张图片或替换其中 1 张照片时
- **THEN** 队列中 SHALL 仅维持 1 条活跃 `pending` 任务并随每次变动刷新综合指纹与顺延到期时间，窗口到期后一次性携带最新文字与图片执行 1 次推理。

#### Scenario: 旧图正在推理中孩子又换了新图时触发 CAS 丢弃与接力重跑
- **WHEN** 某篇日记的旧图分析任务正处于 `running` 状态，孩子在推理未完成前删除旧图并上传了新图（`latest_hash != snapshot_hash`）时
- **THEN** 系统 SHALL 不中断当前单并发推理而挂入新的带防抖 `pending` 接力任务；旧推理返回写库前检测到指纹已过期 SHALL 丢弃旧结果、不写入 `ai_diary_feedbacks`、不发送旧结果通知并将旧任务标记为 `superseded`，随后自动接力执行新图任务。

#### Scenario: 已推送老日记后期更换图片后静默更新且保留存活图片层 2 缓存与领奖状态
- **WHEN** 一篇已推送过通知且已领取阅读蛋能量奖励的老日记新增或替换了其中 1 张照片（另一张旧照片保留未改）并完成接力重跑时
- **THEN** 系统 SHALL 静默刷新 `ai_diary_feedbacks` 中的彩蛋与素材档案而不重复推送手机系统通知、不重复发放阅读蛋能量，并完整保留那张未变更存活照片已缓存的 `ai_photo_plays` 记录。

### Requirement: 单图按需多花样看图互动接口、持久化缓存与主机离线降级
系统 MUST 提供面向孩子的单图按需互动接口：`POST /api/ai/photos/{attachment_uuid}/play`（入参 `play_mode` 取值 `voice | detective | encyclopedia | mini_story`，可选 `force_refresh: bool = false`）、`GET /api/ai/photos/{attachment_uuid}/plays` 与全量只读同步接口 `GET /api/ai/photos/sync`。全部接口 MUST 严格按当前 `user_id` 校验附件与记录归属（越权或非图片附件返回 `404`/`400`）。`POST .../play` 在未传 `force_refresh=true` 且命中已缓存 `(user_id, attachment_uuid, play_mode)` 记录时 MUST 零模型调用直接返回；未命中或显式要求 `force_refresh=true` 刷新时 MUST 校验全局开关与白名单、执行同用户并发互斥防重，先做纯本地像素清晰度预检，再按 EXIF 摆正 + `768px` 缩略图与保留思考模式调用内网大模型，并 MUST 注入所属日记轻量上下文（标题、关联人物、该照片备注 `Attachment.title` 与素材一句话梗概/正文精简摘录）以及该图已生成旧文案摘要 `avoid_repeat_texts`（汇集层 1 彩蛋、其他已缓存花样及重刷前原句，≤ `150` 字，强制避开旧梗换全新角度；`force_refresh=true` 时适度提高采样温度至约 `0.65`），同时遵守反套路禁词、禁虚假彩虹屁、分龄去低龄叠词、人物称呼防穿帮铁律、防视觉幻觉、合法弃权（`clarity` / `skip_play`）与礼仪红线，完成后持久化覆盖落盘 `ai_photo_plays` 与脱敏指标（`task_type = "photo_play"`）；若照片命中本地废片拦截或模型返回 `skip_play = true` / `clarity = "unclear"`，MUST 返回 `unreadable = true` 与诚实可爱的“没看清”文案，严禁硬编内容且不污染标签；若内网主机关机、加载中或超时，MUST 返回温和拟人化的“{companionName}正在打盹”状态提示（不写入脏缓存且保留原有旧缓存）；`GET .../plays` 与 `GET /api/ai/photos/sync` MUST 对停用白名单账号（策略 B）保持历史只读放行。

#### Scenario: 首次触发单图花样生成并注入日记上下文，再次点击秒返
- **WHEN** 白名单内的孩子对本人某张日记照片首次请求 `POST /api/ai/photos/{attachment_uuid}/play`（如 `play_mode = "voice"`），随后再次请求相同照片与模式（未传 `force_refresh`）时
- **THEN** 首次请求 SHALL 以 `768px + 思考` 结合该照片所属日记的标题、关联人物、照片备注与梗概摘要调用内网模型生成鲜活台词与互动选项，落盘 `ai_photo_plays` 与 `ai_run_metrics`（`task_type = "photo_play"`）并返回 `cached = false`；二次请求 SHALL 跳过模型直接返回缓存内容且 `cached = true`。

#### Scenario: 孩子点击「换一句」显式刷新已有缓存花样
- **WHEN** 白名单内的孩子在已缓存某花样的照片上请求 `POST /api/ai/photos/{attachment_uuid}/play` 且传入 `force_refresh = true` 时
- **THEN** 后端 SHALL 读取最新日记关联人物、照片备注与 `avoid_repeat_texts`（≤ `150` 字旧梗去重摘要），以适度提高的采样温度（约 `0.65`）重新调用内网模型生成新角度内容；成功时覆盖更新 `ai_photo_plays` 对应记录并返回 `cached = false`，失败或主机离线时 SHALL 保留原旧缓存不被空数据覆盖。

#### Scenario: 同一用户并发重复点击单图互动时执行互斥拦截
- **WHEN** 同一孩子账号在上一次单图互动推理尚未完成前再次提交新的 `POST /api/ai/photos/{attachment_uuid}/play` 请求时
- **THEN** 后端 SHALL 拦截重复并发请求并温和提示“正在端详照片中，请稍候”，避免挤爆内网显卡。

#### Scenario: 主机关机或账号未启用时优雅降级且不污染缓存
- **WHEN** 孩子请求未缓存的单图互动花样，而内网主机处于离线/加载中，或该账号已被移出分析白名单时
- **THEN** 后端 SHALL 返回结构化不可用状态与不含“AI”字样的温和提示（如“{companionName}正在打盹，醒来就能陪你玩啦”），不向 `ai_photo_plays` 写入空或错误记录；若请求已缓存历史花样或调用 `GET .../plays`、`GET /api/ai/photos/sync` 则 SHALL 正常只读返回。

#### Scenario: 模糊或无法解析照片在大图页诚实反馈不硬编
- **WHEN** 孩子在大图页对一张捂镜头纯黑/纯白、严重失焦或模型判定 `skip_play = true` 的照片触发互动花样时
- **THEN** 后端 SHALL 返回 `unreadable = true` 与不含“AI”字样的诚实俏皮提示（如“把放大镜贴到鼻尖上啦，但这张照片有点糊/太暗，没看清藏着啥宝藏～”），严禁胡编不存在的物品或文字。

### Requirement: AI 专属库平滑扩列与新表迁移
系统启动初始化 `dinoroar_ai.db` 时 MUST 幂等完成 schema 平滑升级，确保不丢失或破坏任何存量记录：为 `ai_diary_feedbacks` 补齐 `response_mode`（默认 `'normal'`）、`comfort_letter`（可空）、`photo_plays_json`（默认 `'[]'`）与 `analyzed_image_count`（默认 `0`）；幂等创建 `ai_photo_plays` 表（主键自 `17001` 起步，`UNIQUE(user_id, attachment_uuid, play_mode)`，并建 `log_uuid` 与 `attachment_uuid` 索引）。

#### Scenario: 存量 dinoroar_ai.db 启动后无损升级新列与新表
- **WHEN** 后端服务挂载包含历史建议卡、素材档案与好词好句的存量 `dinoroar_ai.db` 启动时
- **THEN** 系统 SHALL 自动补齐 `ai_diary_feedbacks` 新增 4 列并创建 `ai_photo_plays` 表（起始主键号段 `17001`），所有历史建议卡默认值自动落为 `response_mode = 'normal'`、`photo_plays_json = '[]'`、`analyzed_image_count = 0`，历史数据零丢失。

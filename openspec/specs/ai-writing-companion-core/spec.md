# ai-writing-companion-core Specification

## Purpose

为 DinoRoar 建立与核心业务主库物理隔离的 AI 专属库（`dinoroar_ai.db`）、OpenAI 兼容内网大模型网关、适配非 7×24 开机家庭主机的单并发异步任务队列、单次调用双档案（写作批改卡与十维作文素材档案）及作文命题淘金检索与离线降级引擎。

## Requirements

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

### Requirement: 动态真实标签分面聚合与多选交集联动
系统 MUST 提供动态标签分面聚合接口 `POST /api/ai/materials/facets`（严格按当前孩子 `user_id` 隔离，仅统计未删除日记素材），返回「情绪弧线」「题材方向」「场景地点」「人物角色」「主题关键词」五组真实标签（关键词上限支持 `500` 以承接数百标签）。每组仅返回命中 `≥ 1` 篇的标签及总篇数与交集篇数；停用分析但有历史数据的账号 MUST 仍可查询分面。

#### Scenario: 仅返回当前孩子日记实际命中的五组真实标签
- **WHEN** 孩子打开「素材淘金」进入「按标签找」模式并请求 `POST /api/ai/materials/facets`（无已选标签）时
- **THEN** 后端 SHALL 仅统计该账号未删除日记关联的 `AiEssayMaterial`，返回 `emotion_arcs`、`themes`、`scenes`、`characters` 与 `keywords` 五组列表（及 `total_tag_count` 与 `total_keywords_count`），过滤掉篇数为 `0` 的空标签，支持 `max_keywords` 最大至 `500`，并按 `count` 降序返回每项 `tag`、`count` 与 `matched_count`。

#### Scenario: 多选标签后其余标签实时重算交集篇数
- **WHEN** 孩子已选中情绪标签「先抑后扬」或场景标签「操场」并请求分面联动（或在标签检索响应中携带联动分面）时
- **THEN** 后端 SHALL 以已选五维标签的交集日记集合为基数，实时计算并更新其余未选标签的 `matched_count`；交集为 `0` 的标签保留展示但标记 `matched_count = 0` 供前端灰显禁点，防止孩子点出 0 篇死胡同。

#### Scenario: 无历史素材档案或停用账号访问分面接口
- **WHEN** 从未分析过日记的新账号或曾启用后被移出白名单的账号调用 `POST /api/ai/materials/facets` 时
- **THEN** 新账号 SHALL 返回五组空数组与 `total_materials = 0`、`total_tag_count = 0`；停用但有历史素材的账号 SHALL 正常返回其真实历史标签分布与篇数，不触发任何大模型调用。

### Requirement: 作文命题淘金检索与 AI 主机关机降级
系统 MUST 提供仅限当前孩子未删除日记的三模式检索接口 `POST /api/ai/materials/search`，支持 `search_kind: "tags" | "keyword" | "prompt"`（向后兼容旧 `mode` 与单标签字段），并返回 `search_mode`、`source_type`、`matched_terms`、联动分面与线路状态。`tags` 与 `keyword` 模式完全跳过主机探活毫秒返回；`keyword` 模式 MUST 兜底命中未分析日记原文；`prompt` 模式支持最长 `600` 字需求描述（含作文要求）并严格按白名单调用大模型。

#### Scenario: 在线模式下输入作文需求获得精准选材理由与写作提纲
- **WHEN** 孩子以 `search_kind="prompt"`（或兼容旧 `mode="ai"`）输入整段需求描述 / 作文要求（最长 600 字）且内网主机在线并启用白名单时
- **THEN** 后端 SHALL 融合切词命中与含金量/时间多样性构建最多 15 篇候选池交给大模型精排，返回 `search_mode: "ai"` 以及带选材理由、段落分工、跳过流水账建议、写作提纲与关联好词好句的完整结果。

#### Scenario: AI 主机关机时作文检索优雅降级为本地多维标签筛选
- **WHEN** 孩子发起 `prompt` 深度检索（或兼容旧 `mode="auto"`）时内网主机处于关机或未加载状态
- **THEN** 后端 SHALL 复用短期健康缓存快速回退至本地词库与原文检索，返回 `degraded: true`、`search_mode: "local"` 及严格相关性过滤后的候选日记列表与温和打盹提示。

#### Scenario: 本地标签词库速查跳过主机探活并融合原文与同义词精准匹配
- **WHEN** 孩子以 `search_kind="keyword"`（或兼容旧 `mode="local"`）输入“疲劳”发起检索，且某篇老日记写有“累得腿软”或扩展词库含“疲惫”时
- **THEN** 后端 SHALL 完全跳过主机探活并在毫秒级返回 `search_mode: "local"` 的匹配结果及 `matched_terms` 命中提示，且不叠加任何隐形标签条件。

#### Scenario: 关键词模式兜底命中尚未分析的新日记或未启用账号原文
- **WHEN** 孩子在 `search_kind="keyword"` 下输入关键词，且某篇未删除日记尚未生成 `AiEssayMaterial` 但其标题、去贴纸正文或悄悄话命中该词（或其同义词）时
- **THEN** 后端 SHALL 优先排列已分析素材（`source_type: "analyzed"`），随后补充未分析日记并标记 `source_type: "raw_diary"`、返回标题、日期、命中摘要与 `matched_terms`，严禁伪造含金量评级或写作提纲。

#### Scenario: 按多标签组合筛选并返回联动分面
- **WHEN** 孩子以 `search_kind="tags"` 提交一个或多个已选标签（`emotion_arcs` / `themes` / `keywords`）时
- **THEN** 后端 SHALL 按组内/跨组交集规则毫秒级筛选本人未删除已分析日记并按含金量与时间排序，同时在响应中附带最新联动 `facets`（或在 `include_facets=true` 时返回），且完全跳过主机探活。

#### Scenario: 输入关键词零命中时严格过滤绝不混入无关高分日记
- **WHEN** 孩子输入与任何日记原文、摘要、标签及扩展词库均无命中的关键词发起检索时
- **THEN** 后端 SHALL 返回空匹配列表 `matches: []` 与友好未命中提示，MUST NOT 因含金量高而回填无关宝藏日记。

#### Scenario: 无关键词时仅按受控主标签筛选素材
- **WHEN** 孩子未输入文字关键词、仅选择情绪弧线或题材大类标签发起检索时
- **THEN** 后端 SHALL 直接返回命中对应标签的本人未删除日记并按含金量与时间排序。

#### Scenario: 深度分析模式允许空返回且禁止强行回填无关日记
- **WHEN** 孩子以 `search_kind="prompt"` 发起深度分析检索，内网大模型判断候选日记均不契合并返回 `matches: []` 时
- **THEN** 后端 SHALL 透传 `search_mode: "ai"` 与空 `matches: []` 及温和提示，MUST NOT 强行用本地高分列表覆盖回填。

#### Scenario: 同一用户并发重复触发深度分析时执行互斥防重保护
- **WHEN** 同一孩子账号在上一次深度检索尚未返回前再次发送 `prompt` 深度检索请求时
- **THEN** 后端 SHALL 拦截重复并发请求并返回“正在翻找中请稍候”提示，避免重复占用内网主机算力。

#### Scenario: 健康状态探活短缓存与离线快速感知
- **WHEN** 孩子端查询状态接口（支持 `refresh_host=true` 手动刷新）或后台调度器完成探活后短期内再次检测线路状态时
- **THEN** 后端 SHALL 复用短期内存缓存（默认 15~20 秒）并压紧单次连接超时（≤ 1.5 秒），准确返回 `ai_search_available`、`host_online`、`host_loaded` 与拟人化 `ai_unavailable_hint`；主机离线或未启用时 `ai_search_available` SHALL 为 `false`。

### Requirement: 旧版素材索引老日记静默升级重跑与终身单次阅读奖励红线
系统 MUST 支持管理端对已分析但 `index_version < 2`（缺失新版多维检索词库）的老日记发起低优先级静默重跑以补齐扩展词库。任何重跑覆盖（含老日记升级、孩子手动补跑或文本修改重跑）MUST 严格保留既有已读与领奖状态，确保每篇日记终身最多发放 1 次仔细阅读蛋能量奖励，且静默升级重跑 MUST NOT 向孩子端生成历史通知。

#### Scenario: 旧版索引老日记静默重跑补齐扩展词库且不打扰孩子
- **WHEN** 管理员触发旧版素材索引静默升级任务并由后台调度器处理完一篇 `index_version = 1` 的已分析老日记时
- **THEN** 系统 SHALL 更新该日记的受控主标签、扩展检索词库与 `index_version = 2` 并同步刷新全文索引，且 MUST NOT 写入新的 `ai_notifications` 通知记录。

#### Scenario: 同一篇日记多次重新分析与重复阅读绝不重复奖励蛋能量
- **WHEN** 一篇已领取过仔细阅读蛋能量奖励的日记经历再次重跑更新后，孩子再次打开并满足停留与滑到底部条件时
- **THEN** 重跑覆盖 SHALL 保留原 `is_read`、`reward_claimed`、`reward_amount` 与 `reward_request_uuid`，主账本 `request_uuid = "ai_read:{user_id}:{log_uuid}"` 幂等守卫 SHALL 拒绝二次入账并返回已领取提示。

### Requirement: 账号移出白名单时的任务暂停隔离与历史资产保权边界
服务端状态接口 `GET /api/ai/status` MUST 返回 `has_history_data` 标识账号是否存在历史建议、素材、好词好句或提醒记录。当管理员将账号移出分析白名单时，系统 MUST 自动暂停该账号名下所有 `pending` / `sleeping` 积压任务，后台调度器 MUST 二次校验白名单仅调度有效账号；素材检索接口 MUST 对所有账号放行 `mode="local"` 历史只读速查，同时对未启用账号（全局关闭或不在白名单）严格拦截 `mode="ai"` 深度大模型调用并温和降级返回本地结果。

#### Scenario: 账号移出白名单后积压任务暂停且禁止触发大模型深度检索
- **WHEN** 管理员将拥有历史素材与排队任务的孩子账号从白名单移除后，后台调度器执行巡检且该账号请求 `mode="local"` 与 `mode="ai"` 检索时
- **THEN** 该账号原 `pending` / `sleeping` 任务 SHALL 自动转为 `paused` 且调度器返回 `idle` 不再调用大模型；`GET /api/ai/status` 返回 `enabled: false, has_history_data: true, ai_search_available: false`；`mode="local"` 正常命中历史素材，`mode="ai"` 严格不调用大模型并降级返回本地结果；历史好词好句与历史建议卡保持完整可读。

### Requirement: 好词好句受控写法归类、四维深度联动检索、收藏标星与防重跑保护
系统 MUST 为 `dinoroar_ai.db` 中的好词好句表提供收藏标星（`is_favorite`、`favorited_at`）与软移除（`is_hidden`）能力，并在不要求重跑存量日记大模型的前提下，关联本人未删除日记（标题与真实日记发生日期 `incident_date`）及素材档案（受控题材与情绪弧线），支持 7 大受控写法归类、词/句形态识别、儿童同义词检索、动态交集分面聚合、全量同步以及重跑合并保护；所有读写接口 MUST 严格按 `user_id` 隔离，并保障停用白名单账号（策略 B）可继续查阅、筛选、收藏与整理自身历史好词好句。

#### Scenario: 存量 AI 专属库平滑加列零丢失与自由分类零重跑归类
- **WHEN** 后端在包含旧版 `ai_golden_phrases` 表的存量 `dinoroar_ai.db` 上启动初始化并查询历史好词好句时
- **THEN** 系统 SHALL 幂等补齐 `is_favorite`（默认 `false`）、`favorited_at`（可空）与 `is_hidden`（默认 `false`）列而不丢失任何存量记录，并将历史自由 `category` 通过受控同义别名规则自动归并至 7 大标准写法主分类（`精炼好词`、`画面景物`、`动作神态`、`心理感受`、`修辞比喻`、`对话金句`、`表达润色`），同时自动判定每条记录的词/句形态（`word` / `sentence`）。

#### Scenario: 四维深度联动筛选、真实日记出处拼接与儿童同义词检索
- **WHEN** 孩子请求 `GET /api/ai/golden-phrases` 并传入关键词、来源/收藏筛选（`all` / `favorite` / `child_original` / `companion_suggested`）、写法主分类、词/句形态、原日记题材、原日记情绪或排序方式（`diary_date_desc` / `favorite_first` / `diary_date_asc`）时
- **THEN** 接口 SHALL 保持向后兼容既有查询参数，自动过滤 `is_hidden = true` 及原日记已删除的词句，拼装真实原日记标题与发生日期 `incident_date`（默认按日记发生日期倒序而非批改入库日）；关键词与儿童高频同义词检索 SHALL 仅匹配展示给孩子的可见字段（词句正文、赏析说明、归一化标准分类名与原日记标题），严禁检索隐藏的旧版自由分类原文本，并对高频多义单字（如「累」与「积累/累计/连累」等词组）执行语义边界防误伤过滤并下发命中词列表 `matched_terms`；响应 SHALL 附带基于本人真实未隐藏记录统计的分面摘要（`facets`），其中写法主分类、题材与情绪维度均按受控标准枚举固定稳定顺序返回（仅返回命中 `≥ 1` 条的真实分面及实时交集 `matched_count`，避免多选时标签顺序跳变）。

#### Scenario: 全量同步接口突破百条截断完整下发
- **WHEN** 客户端调用 `GET /api/ai/golden-phrases/sync` 拉取当前孩子账号的好词好句本地缓存时
- **THEN** 后端 SHALL 按 `user_id` 完整返回本人全部未隐藏且原日记未删除的好词好句条目（不受单页 100 条截断限制），每条包含 `id`、`log_uuid`、`phrase`、`category`、`canonical_category`、`phrase_kind`、`source_type`、`explanation`、`diary_title`、`incident_date`、`diary_themes`、`diary_emotions`、`is_favorite`、`favorited_at` 与 `created_at`。

#### Scenario: 收藏标星与软移除严格隔离并联动素材淘金关联区
- **WHEN** 孩子调用 `PATCH /api/ai/golden-phrases/{phrase_id}/favorite` 切换收藏状态，或调用 `DELETE /api/ai/golden-phrases/{phrase_id}` 移除某条不喜欢的词句时
- **THEN** 后端 SHALL 严格校验记录归属当前 `user_id`（越权或不存在返回 `404`）；收藏更新持久化 `is_favorite` 与 `favorited_at` 并返回最新条目；移除将 `is_hidden` 置为 `true`（不触碰原日记正文），随后该词句 SHALL 不再出现在好词好句列表、全量同步与「素材淘金」结果底部的关联好词好句汇总区中。

#### Scenario: 日记重新分析或旧索引静默升级重跑时保留收藏且不令移除复现
- **WHEN** 一篇包含已收藏词句与已移除词句的日记触发重新分析（孩子手动补跑、文字修改重跑或管理端旧版索引静默升级重跑）时
- **THEN** 系统在刷新该篇 `log_uuid` 的好词好句前 SHALL 按归一化文本保留全部既有 `is_favorite = true` 的词句及其 `favorited_at`（新结果命中同句时继承星标而不产生重复），并对新结果中命中的既有 `is_hidden = true` 词句维持软隐藏不重新打扰；仅当原日记本身被删除时，才随日记清理流程物理清除该篇全部词句。

#### Scenario: 停用白名单账号仍可查阅、筛选、收藏与整理历史好词好句
- **WHEN** 曾产生好词好句但已被管理员移出分析白名单（或全局总开关关闭）的孩子账号调用好词好句分页查询、全量同步、收藏标星或软移除接口时
- **THEN** 后端 SHALL 全部正常放行并仅操作该账号自身的 `dinoroar_ai.db` 历史记录，绝不触发任何大模型调用或入队新的分析任务。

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
系统 MUST 提供面向孩子的单图按需互动接口：`POST /api/ai/photos/{attachment_uuid}/play`（入参 `play_mode` 取值 `voice | detective | encyclopedia | mini_story`，可选 `force_refresh: bool = false`、`template_mode: 'default' | 'random' | 'fixed'`、`template_id: int?`）、`GET /api/ai/photos/{attachment_uuid}/plays`、全量只读同步接口 `GET /api/ai/photos/sync` 及三级取消接口。全部接口 MUST 严格按当前 `user_id` 校验附件与记录归属（越权或非图片附件返回 `404`/`400`）。`POST .../play` 在未传 `force_refresh = true` 且 `template_mode = "default"` 并命中已缓存 `(user_id, attachment_uuid, play_mode)` 记录时 MUST 零模型调用直接返回 `cached = true`；其余需要新生成或重刷的请求 MUST 经账号开关、白名单与按日记去重限流校验后幂等写入 `ai_photo_play_tasks` 并立即返回 `queued = true, task_id, task_status`（同 `(attachment_uuid, play_mode)` 已有活跃任务时幂等返回现有任务而不重复入队），绝不阻塞 HTTP 请求等待模型推理。`GET .../plays` 除返回 `items`（含每条 `preferred_template_mode` 与 `preferred_template_id`）外，MUST 同步返回 `tasks`（该图各花样的活跃任务态以及最新 `unreadable`/`failed` 终态提示与对应 `notification_id`）。队列 Worker 执行推理时 MUST 继续执行纯本地像素清晰度预检、EXIF 摆正 + `768px` 缩略图、注入所属日记轻量上下文与旧文案去重摘要 `avoid_repeat_texts`，遵守反套路禁词、分龄口吻、防穿帮与合法弃权（`clarity` / `skip_play`）铁律；对于 `unreadable` 废片或模型弃权返回终态 `unreadable` 与诚实提示（不写脏缓存、不发推送通知）；对于失败或主机离线，MUST 保留原有旧缓存与旧偏好不被覆盖；`GET .../plays` 与 `GET /api/ai/photos/sync` MUST 对停用白名单账号（策略 B）保持历史只读放行。

#### Scenario: 首次触发单图花样生成并注入日记上下文，再次点击秒返
- **WHEN** 白名单内孩子对本人某张未解锁花样照片请求 `POST /api/ai/photos/{attachment_uuid}/play`（`play_mode = "detective"`），随后在队列完成并落盘缓存后再次以默认模式请求同一花样时
- **THEN** 首次请求 SHALL 立即幂等入队 `ai_photo_play_tasks` 并返回 `queued = true`、`task_status = "pending"` 与 `task_id`（不阻塞等待模型耗时）；后台 Worker SHALL 以 `768px` 结合日记标题、关联人物、照片备注与梗概摘要调用模型落盘 `ai_photo_plays` 与 `ai_run_metrics`；完成后再次默认请求 SHALL 直接返回 `cached = true` 与完整结果项（含 `preferred_template_mode/id`）。

#### Scenario: 孩子点击「换一句」显式刷新已有缓存花样
- **WHEN** 孩子在已缓存某花样的照片上提交 `force_refresh = true` 或新风格 `POST .../play` 请求，且后端执行时遇到模型超时、主机离线或被用户取消时
- **THEN** 请求 SHALL 立即返回排队状态（`queued = true`）交由后台 Worker 按最新上下文与 `avoid_repeat_texts` 推理；成功后覆盖缓存并更新 `preferred_template_*` 与通知；失败、超时、离线或取消时 SHALL 完整保留旧缓存与旧偏好记忆。

#### Scenario: 同一用户并发重复点击单图互动时执行互斥拦截
- **WHEN** 同一孩子账号对同一个尚未完成的 `(attachment_uuid, play_mode)` 再次提交 `POST /api/ai/photos/{attachment_uuid}/play` 请求时
- **THEN** 后端 SHALL 幂等复用既有活跃任务并返回 `queued = true` 与当前 `task_id`/`task_status`（绝不重复入队挤爆内网显卡）；若对同图其他花样发起请求则允许有序排入队列。

#### Scenario: 主机关机或账号未启用时优雅降级且不污染缓存
- **WHEN** 孩子对未缓存花样发起请求而账号已被移出分析白名单，或主机关机期间排队后通过 `GET .../plays` 查看状态，或通过 `GET /api/ai/photos/sync` 同步历史数据时
- **THEN** 账号未启用时 SHALL 温和返回不可用提示且不入队；主机关机时已入队任务 SHALL 返回 `task_status = "sleeping"` 等待醒来补完且不污染 `ai_photo_plays`；策略 B 停用账号调用 `GET .../plays` 与 `GET /api/ai/photos/sync` SHALL 正常只读返回历史缓存记录。

#### Scenario: 模糊或无法解析照片在大图页诚实反馈不硬编
- **WHEN** 队列执行一张纯黑/纯白、严重失焦或模型判定 `skip_play = true` 的看图互动任务时
- **THEN** 任务终态 SHALL 标记为 `unreadable` 并写入诚实俏皮的 `result_message`（不含“AI”字样），不向 `ai_photo_plays` 写入脏记录、不污染检索标签且不创建 `photo_play` 通知。

### Requirement: AI 专属库平滑扩列与新表迁移
系统启动初始化 `dinoroar_ai.db` 时 MUST 幂等完成 schema 平滑升级，确保不丢失或破坏任何存量记录：为 `ai_diary_feedbacks` 补齐 `response_mode`、`comfort_letter`、`photo_plays_json` 与 `analyzed_image_count`；幂等创建 `ai_photo_plays` 表（主键自 `17001` 起步，`UNIQUE(user_id, attachment_uuid, play_mode)`）并幂等补齐 `preferred_template_mode`（默认 `'random'`）与 `preferred_template_id`（可空）；幂等创建 `ai_photo_play_tasks` 表（主键自 `20001` 起步，并建 `(status, next_run_at)`、`(user_id, status, log_uuid)`、`(attachment_uuid, play_mode, status)` 索引）；为 `ai_notifications` 幂等补齐 `notif_type`（默认 `'diary_feedback'`）、`attachment_uuid`（可空）与 `play_mode`（可空）；为 `ai_service_configs` 幂等补齐 `max_queued_photo_play_logs`（默认 `5`）。

#### Scenario: 存量 dinoroar_ai.db 启动后无损升级新列与新表
- **WHEN** 后端服务挂载已含历史建议卡、看图互动、通知与配置数据的存量 `dinoroar_ai.db` 启动时
- **THEN** 系统 SHALL 自动创建 `ai_photo_play_tasks`（起始主键号段 `20001`）并补齐 `ai_photo_plays`（默认 `preferred_template_mode = 'random'`）、`ai_notifications`（默认 `notif_type = 'diary_feedback'`）与 `ai_service_configs`（默认 `max_queued_photo_play_logs = 5`）新增列，所有历史数据零丢失。


### Requirement: 提示词与文学分类单一配置源热加载、软硬分离与坏配置自动回退
系统 MUST 将写作伙伴与看图互动的全部可调提示词文本、采样温度、文学分类元数据及历史迁移映射统一外置至配置体系（严禁硬编码于业务逻辑或客户端代码中），同时遵循「软硬分离」原则：JSON 输出 Schema、多图槽位 `photo_index` 映射、合法弃权判断（`clarity` / `skip_play`）与隐私礼仪校验 MUST 锁死在 Python 代码中不可被外部配置破坏。提示词加载 MUST 采用零新增依赖的三层覆盖机制（基于 Python 标准库 `tomllib`）：① 仓库内置默认 TOML 文件（`prompt_defaults.toml` 与双分片合并的 `literary_templates_defaults.toml` / `literary_templates_extended.toml`，其中 `[[categories]]` 定义分类顺序、`icon` 与管理端 `description`，`[migration]` 定义历史分类迁移映射表，构成全栈单一配置事实源）；② 宿主机数据目录可选覆盖文件 `/workspace/data/ai_prompts_override.toml`（按文件修改时间热重载）；③ `dinoroar_ai.db` 独立覆盖表 `ai_prompt_overrides`（主键自 `19001` 起步，最高优先级，保存即刷新内存缓存免重启生效）。当覆盖层出现 TOML 语法错误、为空或缺失必需占位符时，系统 MUST 自动记录告警并安全回退至内置默认层，确保服务零中断。

#### Scenario: 修改 DB 覆盖层或宿主机 TOML 后免重启热生效
- **WHEN** 管理员通过管理端 API 更新某条基础提示词（如 `photo.mode_voice`）的覆盖文本或修改宿主机 `ai_prompts_override.toml` 后，紧接着发起一次看图互动或日记分析请求时
- **THEN** 系统 SHALL 在不重启服务容器、不重新构建镜像的前提下立即读取最新提示词并拼入模型消息。

#### Scenario: 缺失必需占位符或 TOML 语法损坏时安全拦截或自动回退
- **WHEN** 管理员尝试保存删除了 `{companion_name}` 占位符的 `photo.shared_rules` 覆盖内容，或宿主机 `ai_prompts_override.toml` 存在语法错误时
- **THEN** 管理端保存接口 SHALL 返回 HTTP `400` 并明确提示缺失的占位符；宿主机 TOML 语法错误时运行期加载器 SHALL 记录日志并自动回退至内置默认提示词而不抛出未捕获异常。

#### Scenario: 锁死 JSON Schema 硬层防止提示词调整破坏解析
- **WHEN** 管理员将某条看图模式提示词改写为任意口吻的中文描述并触发单图互动时
- **THEN** 后端拼装的最终 System Prompt SHALL 仍由代码强附加合法 JSON 结构约束与弃权出口说明，确保模型响应解析逻辑不被外部文案改动破坏。

### Requirement: 7 大纯文学分类 33 位真实中外文豪模板库、全场景看图升级、默认随机与零硬编码架构
系统 MUST 在 `dinoroar_ai.db` 中维护独立纯自增数字主键表 `ai_prompt_templates`（主键自 `18001` 起步），并由双 TOML 分片幂等播种 **7 大纯文学分类 · 33 位真实中外文豪**（零虚构角色、零硬凑、作家名与印章一律不含人名后「风」字、徽标 Emoji 互不重复）：`幽默机趣`（6 位：契诃夫、老舍、欧·亨利、马克·吐温、钱钟书、郑渊洁）、`豪放浪漫`（7 位：李白、苏轼、辛弃疾、庄子、屈原、陆游、雨果）、`哲思叩心`（5 位：史铁生、鲁迅、杨绛、海明威、泰戈尔）、`烟火白描`（4 位：汪曾祺、丰子恺、梁实秋、冯骥才）、`细腻温情`（5 位：黄蓓佳、冰心、曹文轩、林清玄、梁晓声）、`写景诗画`（4 位：朱自清、沈从文、王维、柳宗元）、`自然博物`（2 位：法布尔、梭罗）。启动播种时 MUST 按 `[migration]` 规则平滑迁移旧分类并自动退场已下线的历史内置模板（如 `humor_default`、`wu_chengen`），同时绝不覆盖或删除管理员已修改的内置模板或自定义模板。文学风格模板 MUST 与既有成长阶段档位（`L1_ENLIGHTEN`~`L4_MATURE`）正交叠加，且每套模板 MUST 内置 `comfort_guardrail` 情绪熔断温柔护栏——当触发 `response_mode = "comfort"` 时情绪共情优先级绝对高于作家技法。看图互动 4 个模式提示词 MUST 升级覆盖全生活学习场景（景色、运动瞬间、舞台表演、学习日常、宠物、涂鸦手工与美食），`encyclopedia` 支持 6 类自适应纪念/战报卡、`mini_story` 默认标签统一为 `3句日记小番外`。**默认随机与全栈零硬编码约束**：`ai_service_configs.default_template_mode` 默认一律为 `"random"`（`default_template_id = None`），严禁在代码或 UI 中硬编码任何具体默认作家；`ai_user_policies` 严格拆分家长覆盖层与孩子自选记忆层，解析按 **4 级优先级**执行（① 本次显式请求/`force_requested` > ② 孩子上次自选记忆层 > ③ 家长单账号覆盖层 > ④ 全局默认层，未指定则走 `random`）；孩子选择 `"fixed"` 或 `"random"` 成功后持久化记忆，选择 `"follow_default"` 清空记忆，失败保旧缓存且不脏写记忆；`random` 模式执行**智能防连抽随机算法**（启用模板 ≥ 2 时排除同场景上一次使用的 `template_id`），并将**真实抽中**的模板四元组快照（`template_id`、`template_name_snapshot`、`template_badge_snapshot`、`template_intro_snapshot`）落盘至 `ai_diary_feedbacks` / `ai_photo_plays`（空快照历史记录中性兜底为 `📖 经典文风`），绝不因切换风格重复发放阅读蛋能量。服务端 Admin 与 Child DTO MUST 动态下发 `category_icon`（Admin 另附 `category_desc`），使 Python 服务层、Vue 3 管理端、孩子端 Web 与 Android 四处源码均保持**零硬编码分类/作家清单**（由自动化静态门禁校验）。

#### Scenario: 启动幂等播种 33 位真实文豪、退场旧模板且不覆盖管理员自定义修改
- **WHEN** 服务在存量 `dinoroar_ai.db` 上启动初始化，或管理员编辑了内置「汪曾祺」模板后再次重启服务时
- **THEN** 系统 SHALL 确保 `ai_prompt_templates` 主键自 `18001` 起步并完整包含 7 大分类 33 位真实中外文豪（含 `chekhov`，已退场 `humor_default` 与 `wu_chengen` 自动清除且若被默认引用则置为 `default_template_mode = "random"`、`default_template_id = None`），同时保留管理员自定义模板与已修改字段不被覆盖。

#### Scenario: 作家风格与成长阶段正交叠加且低落情绪强制启用温柔护栏
- **WHEN** 某高年级孩子启用 `L3_TEEN` 档位并选用「马克·吐温」提交一篇倾诉委屈低落的日记时
- **THEN** 拼装的系统提示词 SHALL 同时包含 `L3_TEEN` 去低龄约束与该模板的 `comfort_guardrail`，明确禁止在 `comfort` 模式下使用反语、挖苦或玩笑。

#### Scenario: 孩子在大图页指定作家风格切换赏析且失败保留旧缓存与原记忆
- **WHEN** `allow_child_template_switch = true`，孩子对已缓存 `voice` 的照片发起 `POST /api/ai/photos/{uuid}/play` 并传入 `template_mode = "fixed"` 与已启用的「老舍」`template_id` 时
- **THEN** 后端 SHALL 按「老舍」提示词与采样温度重新推理，成功后更新该花样缓存及 `template_badge_snapshot` 为 `🏮 老舍` 并同步更新 `child_last_template_*` 记忆；若模型超时或主机离线，SHALL 保留原有缓存、原徽标与原记忆不被覆盖或脏写。

#### Scenario: 记住孩子上次选择的指定作家或随机风格并智能防连抽落盘真实快照
- **WHEN** `allow_child_template_switch = true`，孩子选择 `🎲 随机风格`（或新建默认配置账号直接走全局 `random`），且启用模板 ≥ 2（上一次同场景使用的是「汪曾祺」）时
- **THEN** 系统 SHALL 自动排除「汪曾祺」从其余启用模板中等概率抽取一位新作家执行推理，并将真实抽中的模板四元组快照写入 `ai_diary_feedbacks` 或 `ai_photo_plays`；孩子请求 `template_mode = "follow_default"` 时清空记忆恢复家长/全局默认。

#### Scenario: 景色、运动、舞台与学习场景提示词全覆盖
- **WHEN** 系统构建层 2 的 `voice`、`detective`、`encyclopedia`、`mini_story` 看图提示词时
- **THEN** `voice` 提示词 SHALL 包含景色/运动/舞台/学习动态主角池，`encyclopedia` SHALL 包含展品铭牌/博物卡/风景纪念卡/运动高光卡/舞台星光卡/学习战报卡 6 类自适应卡型，`mini_story` SHALL 使用「3句日记小番外」且不含诱发跑偏的「奇幻/悬疑」标签。

#### Scenario: 全栈零硬编码门禁与 DTO 元数据一致性校验
- **WHEN** 客户端请求 `/api/admin/ai/templates` 或 `/api/ai/status`，或自动化测试执行 `test_08_zero_hardcoding_gate` 静态扫描时
- **THEN** 接口 SHALL 返回与 `literary_templates_defaults.toml` `[[categories]]` 100% 一致的 `category_icon`（及 Admin `category_desc`）；被扫描的 Python、Vue、JS 与 Kotlin 源码 SHALL 不含任何硬编码默认作家键、分类列表常量或分类图标映射字典。

### Requirement: 运行态模型推理适配参数持久化与平滑扩列迁移
`dinoroar_ai.db` 的 `ai_service_configs` 表 MUST 幂等平滑补齐 `active_profile_key`、`thinking_mode`（默认 `'default'`）、`use_json_format`（默认 `false`）、`json_output_mode`（`VARCHAR(16) NOT NULL DEFAULT ''`，读取为空时自动由旧 `use_json_format` 推导为 `'json_object'` 或 `'off'`，写入时双向同步 `use_json_format = (json_output_mode != 'off')`）、`temperature_min`（可空）与 `extra_body_json`（默认 `'{}'`）六列；`ai_run_metrics` 表 MUST 幂等平滑补齐 6 个可空脱敏归因列：`template_id`、`template_name`、`model_name`、`temperature`、`finish_reason`、`content_len`；`ai_tasks` 表 MUST 幂等平滑补齐可空列 `failed_template_ids`（`TEXT`，JSON 数组字符串）。上述迁移均 MUST 确保旧版数据库升级零数据丢失且默认行为向后兼容。

#### Scenario: 存量 dinoroar_ai.db 启动后无损补齐 5 列
- **WHEN** 服务挂载不包含 `active_profile_key`、`thinking_mode`、`use_json_format`、`temperature_min`、`extra_body_json`、`json_output_mode`、`ai_run_metrics` 归因列或 `ai_tasks.failed_template_ids` 的旧版 `dinoroar_ai.db` 启动初始化时
- **THEN** 系统 SHALL 自动执行幂等加列迁移，保留全部历史配置、任务与指标记录，新增字段安全落为向后兼容默认值或 `NULL`，`ai_service_configs.json_output_mode` 在读取时按旧 `use_json_format` 自动推导兼容值。

#### Scenario: 旧布尔开关 use_json_format 与新三态 json_output_mode 双向同步
- **WHEN** 存量配置行仅设置 `use_json_format = true` 且 `json_output_mode` 为空，或新请求显式更新 `json_output_mode = "json_schema"` / `"off"` 时
- **THEN** 读取配置时前者 SHALL 自动推导为 `json_output_mode = "json_object"`；后者写入时 SHALL 同步将 `use_json_format` 更新为 `true` / `false`，保证旧字段口径一致。

### Requirement: 网关推理适配选项透传、保留键拦截与 llama-server 兼容性
大模型网关 `call_chat_completion` MUST 支持按配置或模板透传 `thinking_mode`（`low` 注入 `{"enable_thinking": true, "reasoning_effort": "low"}`、`off` 注入 `{"enable_thinking": false}`、`default` 不注入）、三态 `json_output_mode`（`off | json_object | json_schema`，向后兼容旧 `use_json_format`）、`temperature_min`（启用保底时抬高温度下限）与 `extra_body`（强校验 JSON 对象、≤ `4096` 字符、禁止覆盖 `model`/`messages`/`stream`）。`expect_json=false` 时 MUST NOT 注入 `response_format`；`expect_json=true` 时 `off` 不注入，`json_object` 注入 `{"type":"json_object"}`，`json_schema` 在提供 `response_schema` 时注入标准 `{"type":"json_schema","json_schema":{...}}`（未提供则回退 `json_object`），且若 `extra_body` 显式携带 `response_format` 则尊重其覆盖（`setdefault` 语义）。当 `apply_temp_floor=false`（如最小连通自检）时，网关 MUST 忽略 `extra_body` 中的 `temperature` 覆盖并保留调用方基准温度；`GatewayChatResult` MUST 回传实际发送给网关的 `effective_temperature` 与 `finish_reason`。网关 MUST 兼容 `llama-server` 模型加载期的 `HTTP 503`（含 `Loading model` / `model is loading` / `unavailable_error`）：`probe_health` 映射为 `online=true, loaded=false`，`call_chat_completion` 映射为 `error_category="loading"`，且后台调度器遇到 `loading` 时 MUST 与 `offline` 一样进入 `sleeping` 休眠态而不消耗失败重试次数。

#### Scenario: 推理适配参数按业务类型精确生效并拦截保留键
- **WHEN** 配置 `thinking_mode="off"`、`json_output_mode="json_schema"`、`temperature_min=0.7` 与自定义 `extra_body`（含 `{"temperature": 0.9, "repeat_penalty": 1.05}`）分别调用带 Schema 的日记分析（`expect_json=true, apply_temp_floor=true`）与连通自检（`expect_json=false, apply_temp_floor=false, temperature=0.0`）时
- **THEN** 日记分析请求体 SHALL 注入 `chat_template_kwargs`、`response_format: {"type": "json_schema", ...}`、生效温度并透传 `repeat_penalty`；连通自检请求体 SHALL 不注入 `response_format` 且保持 `temperature=0.0` 不被 `extra_body.temperature` 覆盖；若尝试保存含 `model`/`messages`/`stream` 的 `extra_body` 则返回 HTTP `400`。

#### Scenario: json_output_mode 三态切换与 extra_body 显式覆盖
- **WHEN** 在 `expect_json=true` 条件下分别设置 `json_output_mode` 为 `"off"`、`"json_object"` 与 `"json_schema"`（带/不带 `response_schema`），或在 `extra_body` 中显式指定自定义 `response_format` 时
- **THEN** `"off"` SHALL 不注入 `response_format`，`"json_object"` SHALL 注入 `{"type": "json_object"}`，`"json_schema"` 带 Schema 时 SHALL 注入完整 `json_schema` 对象（缺省回退 `json_object`）；若 `extra_body` 已含 `response_format` 则 SHALL 保留该显式定义。

#### Scenario: llama-server 503 加载中优雅休眠且不消耗重试次数
- **WHEN** `/health` 或 `/v1/chat/completions` 返回 `HTTP 503` 且响应体包含 `"Loading model"` 时
- **THEN** 探活 SHALL 返回 `online=true, loaded=false`，聊天调用 SHALL 返回 `error_category="loading"`，调度器 SHALL 将任务置为 `sleeping` 且保持 `retry_count` 不变。

#### Scenario: 区分思考结束未闭合标签与真正撞满 max_tokens 截断并输出脱敏诊断
- **WHEN** 模型返回 `content=""` 且 `reasoning_content` 非空，同时 `finish_reason="stop"` 或 `finish_reason="length"` 时
- **THEN** `finish_reason="stop"` 时网关 SHALL 返回 `error_category="empty_content"`、`is_truncated=false` 并提示可能未闭合 `</think>`；`finish_reason="length"` 时 SHALL 返回 `error_category="truncated"`、`is_truncated=true`；若日记分析 JSON 解析失败，日志 SHALL 仅输出脱敏结构诊断（`finish_reason`、长度、token 数与是否含花括号），严禁打印任何模型正文片段。

#### Scenario: 日记分析有正文但撞满 max_tokens 导致 JSON 未闭合时细分为 truncated_json
- **WHEN** 日记分析返回非空正文、`finish_reason="length"`（`is_truncated=true`）且 JSON 解析失败时
- **THEN** 系统 SHALL 返回 `error_category="truncated_json"`、`is_truncated=true` 与中性重试提示文案（不再断言思考过长或引导盲目调大 `max_tokens`），并记录纯脱敏诊断摘要。

### Requirement: 原生带上限 JSON Schema 单一事实源（覆盖日记分析、素材精排与看图互动）
系统 MUST 在服务端集中维护三类业务任务的标准 JSON Schema（`diary_analysis_text`、`diary_analysis_vision`、`material_search` 及按 `play_mode` 区分的 `photo_play`）。全部数组 MUST 声明 `maxItems`（放宽于服务端归一化裁剪上限），全部字符串 MUST 声明 `maxLength`，全部对象 MUST 声明 `additionalProperties: false`，确保在 `json_output_mode="json_schema"` 时兼容 `llama.cpp` GBNF 约束与 OpenAI/vLLM Structured Outputs，并与外部透传代理零冲突共存。

#### Scenario: 日记分析按是否含有效图片自动切换纯文本与带图 Schema
- **WHEN** `json_output_mode="json_schema"` 下调度器分别分析无有效图片的纯文本日记与携带有效图片槽位的日记时
- **THEN** 纯文本任务 SHALL 注入不含 `photo_plays` 必填项的 `diary_analysis_text` Schema；带图任务 SHALL 注入强制包含 `photo_plays` 的 `diary_analysis_vision` Schema，其中 `deep_discussion` 允许 `object | null`，且所有数组与字符串均携带明确 `maxItems` 与 `maxLength`。

#### Scenario: 层 2 单图看图互动按 play_mode 精确约束 extra 子对象
- **WHEN** 孩子触发 `voice`、`detective`、`encyclopedia` 或 `mini_story` 单图互动且当前模型启用 `json_output_mode="json_schema"` 时
- **THEN** 请求体注入的 `photo_play` Schema SHALL 依据本次实际 `play_mode` 为 `extra` 生成精确属性定义、`maxItems`/`maxLength` 与 `additionalProperties: false`，消除自由对象无上限退化隐患。

#### Scenario: 作文素材精排注入带上限 material_search Schema 且兼容外部代理
- **WHEN** 孩子以 `search_kind="prompt"` 发起深度素材检索且当前模型启用 `json_output_mode="json_schema"` 时
- **THEN** 网关 SHALL 注入含 `matches`、`outline` 与 `writing_tips` 长度上限的 `material_search` Schema；无论直连裸 `llama-server` 还是经由检测到已有 `response_format` 即原样透传的外部代理，请求均 SHALL 正常完成约束解码而不产生冲突。

### Requirement: 脱敏运维指标归因补全
`diary_analysis`、`photo_play` 与 `material_search`（调用大模型分支）在写入 `ai_run_metrics` 时 MUST 记录本次调用的纯脱敏归因字段：`template_id`、`template_name`、`model_name`、`temperature`（实际发送给网关的有效温度）、`finish_reason` 与 `content_len`。严禁将任何日记正文、标题、悄悄话或模型输出文本片段写入指标表。

#### Scenario: 日记分析截断或失败后可按行追溯完整脱敏归因信息
- **WHEN** 某次日记分析或单图看图互动出现 `truncated_json`、`json_parse_error` 或成功返回并落库 `ai_run_metrics` 时
- **THEN** 该条指标行 SHALL 可准确查出对应的 `template_id`、`template_name`、`model_name`、实际生效 `temperature`、`finish_reason` 及输出字符长度 `content_len`，且不含任何敏感正文内容。

### Requirement: 随机模式重试避开本任务已失败模板集合
当随机模板模式下某日记分析任务因模型输出错误、解析失败或超时（排除 `offline`、`loading`、`superseded`）进入重试时，系统 MUST 将本次 `effective_template.id` 追加持久化至 `ai_tasks.failed_template_ids`；后续重试解析随机模板时 MUST 联合排除上次成功反馈模板与本任务已失败模板集合（防止 A→B→A 乒乓）。若排除后无可用启用模板则安全回退全池，固定模板模式（`fixed`）MUST 保持原指定模板不受影响。

#### Scenario: 随机模式连续失败重试不重复抽中已失败模板
- **WHEN** 启用模板池至少包含 3 张模板，某随机模式任务第 1 次使用模板 A 失败、第 2 次使用模板 B 失败，进入第 3 次重试时
- **THEN** 系统在 `ai_tasks.failed_template_ids` 中 SHALL 记录 `[A, B]`，第 3 次抽取模板时 SHALL 同时排除 A 与 B（以及上次成功反馈模板），避免再次抽中已失败模板。

#### Scenario: 固定模板模式与池耗尽安全回退
- **WHEN** 任务显式处于固定模板模式（`fixed`），或随机模式下所有启用模板均已出现在排除集合中（如仅启用 1~2 张模板且均已失败）时
- **THEN** 固定模板模式 SHALL 继续使用原指定模板而不受 `failed_template_ids` 干扰；随机模式池耗尽时 SHALL 安全回退至当前全部启用模板中抽取而不抛异常。

### Requirement: 模型输出关键词与徽章顿号粘连清洗
系统对模型返回的检索扩展词表（`search_keywords`、`scenes`、`characters`、`writing_points`）及 `feedback.badges` 执行归一化时，MUST 对数组元素内夹杂的中文顿号、中英文逗号与分号（`[、,，;；]`）执行二次拆分、去除首尾 `#` 与空白、保序去重，并继续受既有单条最大长度与最大条目数上限约束，防止粘连长串污染标签筛选分面与建议卡徽章展示。

#### Scenario: 单条顿号拼接关键词被自动拆分为独立词条
- **WHEN** 模型返回 `search_keywords: ["操场、接力赛，紧张;释放", "操场"]` 时
- **THEN** 归一化结果 SHALL 拆解并去重为 `["操场", "接力赛", "紧张", "释放"]`，且仍受 `max_items` 与 `max_len` 约束。

#### Scenario: 单条合并徽章被自动拆分为独立短徽章并按上限截断
- **WHEN** 模型返回 `badges: ["细节捕手、真实情感、画面感小达人、故事大王"]` 时
- **THEN** `feedback.badges` 归一化结果 SHALL 拆分为独立徽章词条并按既有上限（如最多 `3` 条）截断为 `["细节捕手", "真实情感", "画面感小达人"]`。

### Requirement: 单图看图互动独立持久化异步队列、优先插队、随时停止与按日记限流
系统 MUST 在 `dinoroar_ai.db` 维护独立的 `ai_photo_play_tasks` 队列（主键自 `20001` 起步，与 `ai_tasks` 物理隔离），由现有唯一单并发调度器 `AiTaskWorker` 最优先调度并打断低优补跑冷却，连续看图冷却缩短至 `min(1, normal_cooldown_seconds)` 秒；推理须接入 `request_interactive_priority()`、`asyncio.to_thread` 图片编码、维持 `768px` 分辨率与 `system` 玩法指令，且在全局 `thinking_mode = "default"` 时自动降档 `low`、`max_tokens` 封顶 `1536`。系统 MUST 提供单花样、整张图、整篇日记三级 `DELETE` 取消接口（`running` 取消协程并在写库前二次校验状态非 `cancelled`），并按账号 `DISTINCT log_uuid` 统计活跃态（`pending | running | sleeping`）实施上限 `max_queued_photo_play_logs`（默认 `5`，撞限返回 `queued_logs` 摘要）；完成写入 `ai_notifications(notif_type="photo_play")`，主机离线/503 转 `sleeping` 不扣重试，重启自愈僵尸 `running`，删图/删日记级联清理。

#### Scenario: 看图互动任务优先于历史补跑并打断补跑冷却插队
- **WHEN** 后台正处于低优先级历史补跑冷却等待期，孩子提交了某张照片的看图互动入队请求时
- **THEN** 调度器 SHALL 立即打断补跑冷却并在当前空闲槽位最优先执行该 `ai_photo_play_tasks` 任务；连续多个看图任务之间冷却间隔 SHALL 不超过 `1` 秒。

#### Scenario: 同篇日记多图多花样合算 1 篇且第 6 篇不同日记触发限流与解堵摘要
- **WHEN** 服务端 `max_queued_photo_play_logs = 5`，同一孩子账号已在 5 篇不同日记中各排入 1 个或多个照片花样（同篇多图多花样活跃任务并存），随后该账号在第 5 篇日记内再排新花样，并尝试对第 6 篇新日记发起看图互动时
- **THEN** 第 5 篇日记内追加新花样 SHALL 正常放行入队；第 6 篇新日记入队请求 SHALL 返回 `quota_exceeded = true`、`active_queued_log_count = 5`、`max_queued_photo_play_logs = 5` 及包含 5 篇在队日记 `log_uuid`、短标题与活跃花样数的 `queued_logs`；调用 `DELETE /api/ai/photos/logs/{log_uuid}/play-tasks` 停止其中 1 篇后，第 6 篇日记入队 SHALL 立即恢复放行。

#### Scenario: 停止排队中或运行中任务且写库前二次校验杜绝脏写
- **WHEN** 孩子对某张照片的 `pending`、`sleeping` 或 `running` 状态看图互动任务调用 `DELETE /api/ai/photos/{attachment_uuid}/play-tasks/{play_mode}`（此前该花样已有旧缓存文案与偏好）时
- **THEN** 任务状态 SHALL 立即更新为 `cancelled`（`running` 任务同时触发在途协程取消），即使远端响应在临界时刻返回也不得写入 `ai_photo_plays`、不得修改该花样偏好记忆、不得创建 `photo_play` 通知，原有旧缓存文案与旧偏好 SHALL 完整保留。

#### Scenario: 主机关机休眠、启动自愈与删图级联清理
- **WHEN** 看图任务执行时内网主机离线返回 503/超时，或容器在任务 `running` 期间重启，或孩子删除了正在排队中的某张照片时
- **THEN** 主机离线/503 时任务 SHALL 进入 `sleeping` 且 `retry_count` 不递增，主机恢复后自动补完并写入 `photo_play` 通知；容器重启后僵尸 `running` 任务 SHALL 复位为 `pending`；删图后该 `attachment_uuid` 关联的 `ai_photo_play_tasks` 与 `photo_play` 通知 SHALL 被一并清理。

### Requirement: 单图单花样独立风格记忆（默认随机、记住直到改回随机与同图防连抽）
系统 MUST 在 `ai_photo_plays` 按 `(user_id, attachment_uuid, play_mode)` 持久化 `preferred_template_mode`（默认 `'random'`）与 `preferred_template_id`，彻底解耦日记级 `child_last_template_*` 记忆。未解锁或偏好为 `'random'` 的花样默认一律随机抽取；显式选择 `'fixed'` 并成功完成后仅该 `(attachment_uuid, play_mode)` 记住直到手动改回 `'random'`（固定模板停用/删除时自动回退随机）。随机抽签 MUST 联合排除本任务失败模板、当前花样旧作家与同图其他已解锁花样已用作家。

#### Scenario: 日记选过固定作家时新图新花样仍默认随机且同图多花样不重样
- **WHEN** 某孩子账号在日记分析中曾选定固定作家「汪曾祺」，随后在某张新照片上依次对 `voice`、`detective`、`encyclopedia`、`mini_story` 发起默认生成（未显式指定作家）时
- **THEN** 4 个花样 SHALL 全部无视日记级记忆按随机模式抽取，且在启用模板足够（`≥ 4` 套）的情况下 4 个花样真实抽中的 `template_id` SHALL 互不重复。

#### Scenario: 单图单花样记住指定作家直到改回随机且失败不脏写
- **WHEN** 孩子为照片 A 的 `detective` 显式选定「老舍」生成成功，随后点「🔄 换一句」（传 `template_mode = "default"`），再对照片 A 的 `voice` 发起默认生成，最后对 `detective` 显式切回 `random` 时
- **THEN** `detective` 点「换一句」SHALL 继续沿用「老舍」；照片 A 的 `voice` SHALL 仍默认走随机盲盒且不受 `detective` 影响；若切换过程中断网、取消或失败，原偏好记忆 SHALL 不被脏写；显式切回 `random` 成功后 `preferred_template_mode` 恢复 `'random'` 且 `preferred_template_id` 置空。

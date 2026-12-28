# Spec Delta

## MODIFIED Requirements

### Requirement: 数据入参边界与单次调用双档案（批改卡 + 十维素材档案 + 好词好句）
AI 分析入参 MUST 允许读取日记的全部文字内容（含标题、正文、私密悄悄话、日期、心情恐龙标签与关联人物姓名及关系）；视频与音频附件 MUST NOT 送入 AI；图片附件 MUST 受配置开关控制（默认关闭，开启时经压缩并限制张数），严禁接触 Admin 管理数据或商城商品数据。单次 AI 调用 MUST 同步产出写作批改卡（含好词好句）与十维作文素材档案；素材档案 MUST 采用「前台受控主标签 + 后台开放扩展检索词库」双层索引（`index_version = 2`），并通过幂等平滑迁移兼容存量库，且 MUST 持续检测思考模式 `max_tokens` 截断告警。

#### Scenario: 单次模型推理同步落盘写作批改卡、十维素材档案与好词好句
- **WHEN** 调度器将一篇含私密悄悄话的日记发送至内网大模型完成结构化推理后
- **THEN** 系统 SHALL 在单次提交内将批改卡写入 `ai_diary_feedbacks`、好词好句写入 `ai_golden_phrases`，并将十维含金量、归一化后的受控情绪弧线（标准枚举）与受控题材大类（标准枚举），以及后台扩展检索词库（10~20 个近义触发词/口语表达、场景地点、涉及人物角色、冲突与立意要点，`index_version = 2`）写入 `ai_essay_materials` 并同步更新全文索引与脱敏运维指标。

#### Scenario: 存量旧版素材索引库启动时平滑加列不丢数据
- **WHEN** 后端服务在包含旧版 `ai_essay_materials` 表的存量 `dinoroar_ai.db` 上启动初始化时
- **THEN** 系统 SHALL 幂等补齐扩展检索词库新列及 `index_version` 列（存量旧记录保持默认值 `1`），不清空或破坏任何已有日记分析档案。

#### Scenario: 检测到思考模式耗尽 max_tokens 导致正文为空时触发告警与兜底
- **WHEN** 模型返回 HTTP 200 但响应正文为空且存在思考内容时
- **THEN** 系统 SHALL 在 `ai_run_metrics` 中标记 `is_truncated = true` 供管理端看板告警，不覆盖已有有效批改卡，并按重试策略标记任务异常或提示调大 `max_tokens`。

### Requirement: 作文命题淘金检索与 AI 主机关机降级
系统 MUST 为已启用写作伙伴的孩子账号提供仅限本人未删除日记的两段式精准素材检索接口，支持显式 `mode: "local" | "ai"`（兼容旧客户端缺省参数），并返回实际执行通道 `search_mode`、命中词提示 `matched_terms` 与线路状态；检索接口 MUST 允许 `query` 为空但至少提供关键词或受控主标签之一。系统 MUST 维护短期内存健康探活缓存并与后台调度器共享快照，在孩子端状态接口中暴露 `ai_search_available`、`host_online`、`host_loaded` 与 `ai_unavailable_hint`（支持强制刷新）。

#### Scenario: 在线模式下输入作文需求获得精准选材理由与写作提纲
- **WHEN** 孩子以 `mode="ai"` 输入“写一个心情跌宕起伏的故事”发起素材检索，且内网 AI 主机在线时
- **THEN** 后端 SHALL 初筛受控主标签、扩展词库与原文匹配的候选日记，调用 Qwen4 返回 `search_mode: "ai"` 以及带选材理由、段落安排、跳过流水账建议、写作提纲与关联好词好句的完整结果。

#### Scenario: AI 主机关机时作文检索优雅降级为本地多维标签筛选
- **WHEN** 孩子发起作文素材检索时内网 AI 主机处于关机状态（未指定 `mode="local"` 或在深度线路离线时请求）
- **THEN** 后端 SHALL 通过短缓存健康态在超时内快速回退至本地多维标签、扩展词库与日记原文融合检索，返回 `degraded: true`、`search_mode: "local"` 及严格相关性过滤后的基础候选日记列表与事件梗概，提示小恐龙正在打盹、开机后可生成深度提纲。

#### Scenario: 本地标签词库速查跳过主机探活并融合原文与同义词精准匹配
- **WHEN** 孩子以 `mode="local"` 输入“疲劳”发起检索，且某篇老日记标题/正文/悄悄话写有“累得腿软”或新索引包含近义词“疲惫”时
- **THEN** 后端 SHALL 完全跳过 AI 主机探活并在毫秒级返回 `search_mode: "local"` 的匹配结果及 `matched_terms` 命中提示；即使内网 AI 主机关机，也 MUST NOT 阻塞超时。

#### Scenario: 输入关键词零命中时严格过滤绝不混入无关高分日记
- **WHEN** 孩子输入与任何日记原文、摘要、标签及扩展词库均无命中的关键词（含自然语言长句切词后仍无命中）发起 `mode="local"` 检索时
- **THEN** 后端 SHALL 返回空匹配列表 `matches: []` 与友好未命中提示，MUST NOT 因含金量高而回填不相关的宝藏日记。

#### Scenario: 无关键词时仅按受控主标签筛选素材
- **WHEN** 孩子未输入文字关键词、仅选择受控情绪弧线或题材大类发起 `mode="local"` 检索时
- **THEN** 后端 SHALL 直接返回命中对应受控主标签的本人未删除日记并按含金量与时间排序。

#### Scenario: 深度分析模式允许空返回且禁止强行回填无关日记
- **WHEN** 孩子以 `mode="ai"` 发起深度分析检索，内网大模型判断候选日记均不契合并返回 `matches: []` 时
- **THEN** 后端 SHALL 透传 `search_mode: "ai"` 与空 `matches: []` 及温和提示，MUST NOT 强行用本地高分列表覆盖回填。

#### Scenario: 同一用户并发重复触发深度分析时执行互斥防重保护
- **WHEN** 同一孩子账号在上一次 `mode="ai"` 深度检索尚未返回前再次发送 `mode="ai"` 请求时
- **THEN** 后端 SHALL 拦截重复并发请求并返回清晰的“正在翻找中请稍候”提示，避免重复占用内网大模型算力。

#### Scenario: 健康状态探活短缓存与离线快速感知
- **WHEN** 孩子端查询状态接口（支持 `refresh_host=true` 手动刷新）或后台调度器完成探活后短期内再次检测线路状态时
- **THEN** 后端 SHALL 复用短期内存缓存（默认 15~20 秒）并压紧单次连接超时（≤ 1.5 秒），准确返回 `ai_search_available`、`host_online`、`host_loaded` 与拟人化 `ai_unavailable_hint`；主机离线或未启用时 `ai_search_available` SHALL 为 `false`。

## ADDED Requirements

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

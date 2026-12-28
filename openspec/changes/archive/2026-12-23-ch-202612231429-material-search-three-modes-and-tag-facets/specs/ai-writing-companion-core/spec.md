# Spec Delta

## ADDED Requirements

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

## MODIFIED Requirements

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

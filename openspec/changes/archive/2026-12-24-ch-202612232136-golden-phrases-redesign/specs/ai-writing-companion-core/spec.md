# Spec Delta

## ADDED Requirements

### Requirement: 好词好句受控写法归类、四维深度联动检索、收藏标星与防重跑保护
系统 MUST 为 `dinoroar_ai.db` 中的好词好句表提供收藏标星（`is_favorite`、`favorited_at`）与软移除（`is_hidden`）能力，并在不要求重跑存量日记大模型的前提下，关联本人未删除日记（标题与真实日记发生日期 `incident_date`）及素材档案（受控题材与情绪弧线），支持 7 大受控写法归类、词/句形态识别、儿童同义词检索、动态交集分面聚合、全量同步以及重跑合并保护；所有读写接口 MUST 严格按 `user_id` 隔离，并保障停用白名单账号（策略 B）可继续查阅、筛选、收藏与整理自身历史好词好句。

#### Scenario: 存量 AI 专属库平滑加列零丢失与自由分类零重跑归类
- **WHEN** 后端在包含旧版 `ai_golden_phrases` 表的存量 `dinoroar_ai.db` 上启动初始化并查询历史好词好句时
- **THEN** 系统 SHALL 幂等补齐 `is_favorite`（默认 `false`）、`favorited_at`（可空）与 `is_hidden`（默认 `false`）列而不丢失任何存量记录，并将历史自由 `category` 通过受控同义别名规则自动归并至 7 大标准写法主分类（`精炼好词`、`画面景物`、`动作神态`、`心理感受`、`修辞比喻`、`对话金句`、`表达润色`），同时自动判定每条记录的词/句形态（`word` / `sentence`）。

#### Scenario: 四维深度联动筛选、真实日记出处拼接与儿童同义词检索
- **WHEN** 孩子请求 `GET /api/ai/golden-phrases` 并传入关键词、来源/收藏筛选（`all` / `favorite` / `child_original` / `companion_suggested`）、写法主分类、词/句形态、原日记题材、原日记情绪或排序方式（`diary_date_desc` / `favorite_first` / `diary_date_asc`）时
- **THEN** 接口 SHALL 保持向后兼容既有查询参数，自动过滤 `is_hidden = true` 及原日记已删除的词句，拼装真实原日记标题与发生日期 `incident_date`（默认按日记发生日期倒序而非批改入库日），复用轻量切词与儿童高频同义词群同时匹配词句正文、赏析说明、分类名与原日记标题并下发命中词列表 `matched_terms`；响应 SHALL 附带基于本人真实未隐藏记录统计的各维度计数与交集 `matched_count` 分面摘要（`facets`）。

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


# Android 写作伙伴与作文素材检索对接指南

> 本文档是 **DinoRoar Android 客户端** 对接服务端写作伙伴体系（`ADR-0005` / `ch-202612221807-ai-writing-companion`）的单一事实参考文档。所有接口字段均遵循 **双端零转换直传** 原则。

---

## 1. 领域术语与去“AI”拟人化规范

为了保持儿童手账软件温暖、有趣的陪伴感，面向孩子的所有 Android 界面标题、按钮、提示文案与系统通知**严禁出现生硬的“AI”字样**，必须动态读取服务端下发的 `companion_name`（默认初始化为 **`"小恐龙"`**）：

| 场景 | 推荐展示文案（以默认“小恐龙”为例） | 严禁出现 |
| :--- | :--- | :--- |
| 日记详情建议卡标题 | `{companion_name}的建议`（小恐龙的建议） | AI 批改 / AI 建议 |
| 单篇手动触发补跑按钮 | `请{companion_name}看看` | AI 重新分析 |
| 排队中状态 | `{companion_name}思考中...` | AI 排队中 |
| 主机关机降级提示 | `{companion_name}正在打盹，已先为你按标签找到这些相关日记` | AI 离线 / LLM 不可达 |
| 通知渠道名称 | `写作伙伴提醒` | AI 消息通知 |

---

## 2. 孩子端全量 API 接口契约（`/api/ai/*`）

所有接口均需携带 `Authorization: Bearer <JWT>`，服务端严格按 `current_user.id` 做数据隔离。

| 方法与路径 | 说明 | 请求 / 查询参数 | 响应结构 |
| :--- | :--- | :--- | :--- |
| `GET /api/ai/status` | 获取当前账号启用态、动态伙伴名、激励配置、未读通知数、历史数据标志与深度线路状态 | Query: `refresh_host=false` | `AiChildStatusDto`（含 `has_history_data`、`ai_search_available`、`host_online`、`host_loaded`、`ai_unavailable_hint`） |
| `GET /api/ai/feedback/{log_uuid}` | 获取单篇日记的伙伴建议卡与素材摘要 | Path: `log_uuid` | `AiDiaryFeedbackDto` |
| `GET /api/ai/feedbacks/sync` | 全量同步当前孩子账号的伙伴建议卡（写入 Room L3 缓存） | 无 | `AiFeedbackSyncResponseDto` |
| `POST /api/ai/feedback/{log_uuid}/rerun` | 单篇手动触发高优先级补跑/重跑 | Path: `log_uuid` | `AiManualRerunResponseDto` |
| `POST /api/ai/feedback/{log_uuid}/claim-read-reward` | 提交仔细阅读时长与触底状态，幂等领取蛋能量 | `{ read_seconds, scrolled_to_bottom }` | `AiClaimReadRewardResponseDto` |
| `GET /api/ai/notifications` | 获取内部通知列表与未读计数 | Query: `only_unread=false&limit=30` | `AiNotificationListResponseDto` |
| `POST /api/ai/notifications/ack` | 批量标记已读或已弹出本地系统通知 | `{ notification_ids, mark_read, mark_pushed }` | `{ updated: Int }` |
| `GET /api/ai/golden-phrases` | 分页浏览、四维联动筛选与同义词检索好词好句本（返回 `facets` 动态分面计数与 `matched_terms`） | Query: `page=1&limit=20&query=&category=&canonical_category=&source_type=&phrase_kind=&theme=&emotion_arc=&sort=diary_date_desc` | `AiGoldenPhrasePageResponseDto`（含 `facets` 动态分面与真实日记出处 `diary_title` / `incident_date`） |
| `GET /api/ai/golden-phrases/sync` | 全量同步本人未隐藏且原日记未删除的好词好句（突破百条截断，供 Android L3 与灵感盲盒使用） | 无 | `AiGoldenPhraseSyncResponseDto`（`companion_name`、`total`、`items`） |
| `PATCH /api/ai/golden-phrases/{phrase_id}/favorite` | 切换单条好词好句收藏星标状态（严格按 `user_id` 隔离，策略 B 停用账号放行） | Path: `phrase_id`；Body: `{ is_favorite: Boolean }` | `AiGoldenPhraseItemDto` |
| `DELETE /api/ai/golden-phrases/{phrase_id}` | 软移除单条不喜欢的词句（置 `is_hidden=true` 防重跑复现，同步在素材淘金关联区隐藏，不影响原日记） | Path: `phrase_id` | `{ removed: Boolean, id: Int }` |
| `POST /api/ai/materials/facets` | 动态 5 维真实标签分面聚合与多选交集联动（`emotion_arcs`/`themes`/`scenes`/`characters`/`keywords`） | `{ selected_emotion_arcs, selected_themes, selected_scenes, selected_characters, selected_keywords, tag_query="", max_keywords=300 }` | `AiMaterialFacetsResponseDto`（含 `total_materials`、`filtered_count`、`total_tag_count`、`total_keywords_count` 与 5 组 `tag/count/matched_count/selected`） |
| `POST /api/ai/materials/search` | 三模式素材淘金检索（`tags` 交集筛选 / `keyword` 关键词速查+原文兜底 / `prompt` 600字长段深度精选；兼容旧 `mode` 与单标签入参） | `{ query="", search_kind?="tags"|"keyword"|"prompt", emotion_arcs?, themes?, scenes?, characters?, keywords?, include_facets=false, include_raw_logs=true, limit=12, mode="auto" }` | `AiMaterialSearchResponseDto`（含 `search_kind`、`search_mode`、`raw_match_count`、`facets?` 及每条 `source_type="analyzed"|"raw_diary"`、`excerpt`、`matched_terms`） |

> **长超时说明**：`POST /api/ai/materials/search` 涉及大模型精排与提纲生成，Android 端独立构造 `CompanionApiService`（复用 `AuthInterceptor` 与 `LanBypassProxySelector`，将 `readTimeout` 放宽至 **90 秒**），防止默认 15 秒误判超时。

---

## 3. 核心字段与零转换规则

- **成长式批改风格枚举 (`style_level`)**：`L1_ENLIGHTEN`（启蒙童趣） / `L2_GUIDED`（进阶引导） / `L3_TEEN`（少年思辨） / `L4_MATURE`（成熟精炼）。
- **素材含金量评级 (`richness_grade`)**：`TREASURE`（宝藏素材） / `NORMAL`（一般素材） / `PLAIN`（纯流水账）。UI 面向孩子展示正向亮点徽章，不直接渲染冷冰冰的低分。
- **好词好句来源 (`source_type`)**：`child_original`（`✍️ 我的原句`） / `companion_suggested`（`💡 {companion_name}示范`）；查询参数 `source_type` 额外支持 `favorite`（仅看已收藏）。
- **受控 7 大写法主分类 (`canonical_category`)**：`精炼好词`、`画面景物`、`动作神态`、`心理感受`、`修辞比喻`、`对话金句`、`表达润色`（纯中文无 Emoji，双端零转换直传，图标由客户端渲染层挂载）。
- **词 / 句形态 (`phrase_kind`)**：`word`（短词好词） / `sentence`（精彩整句）。
- **好词好句排序 (`sort`)**：`diary_date_desc`（默认，真实日记发生日期倒序） / `favorite_first`（收藏优先） / `diary_date_asc`（最早记录）。
- **蛋能量奖励幂等键**：服务端基于 `request_uuid = ai_read:{user_id}:{log_uuid}` 与事件类型 `202`（`AI_FEEDBACK_READ`，“仔细阅读建议奖励”）保证每篇日记终身最多领取 1 次。

---

## 4. Android L3 存储分层（遵循 ADR-0003）

Room 数据库升级至 **version 21**（`MIGRATION_20_21` 在 `MIGRATION_19_20` 基础上无损扩列），包含 3 张 **L3 会话临时区** 缓存表：

1. `ai_feedbacks`（主键 `logUuid`）：缓存伙伴建议卡（`summary`、`issuesJson`、`promptsJson`、`deepDiscussionJson`、`badgesJson`）与素材摘要、领奖状态。
2. `ai_golden_phrases`（主键 `id`，索引 `logUuid`）：全量缓存好词好句本词条（含 `canonicalCategory`、`phraseKind`、`diaryTitle`、`incidentDate`、`diaryThemesJson`、`diaryEmotionsJson`、`isFavorite`、`favoritedAt`，彻底突破 100 条截断）。
3. `ai_notifications`（主键 `id`，索引 `logUuid`）：缓存内部通知板块条目与本地推送标记。

**清理与隔离红线**：
- 退出登录、同服换号、切换服务器或断连时，`SessionResetCoordinator` 在整库 `clearAllTables()` 中自动清空上述 3 张表，同时调用 `AiNotificationCoordinator.resetForSessionChange()` 取消短轮询协程与周期 `WorkManager`、清空内存 `statusFlow` / `pendingNotificationLogUuid` 及通知栏残留。
- **禁止**把 `pendingNotificationLogUuid` 或任何业务状态写入 `SharedPreferences`。
- 离线状态允许正常查看已缓存的建议卡与好词好句；**手动补跑、领取阅读奖励、实时作文命题检索**必须联网执行，断网给出温和提示，严禁本地伪造蛋能量入账。

---

## 5. 双通道通知送达与安全锁屏防御

由于 DinoRoar 为家庭纯内网自托管（无 FCM/厂商云推送），Android 端采用 **“即时段 + 常态段”** 两级拉取机制：

1. **即时段**：`AiNotificationCoordinator` 监听 `SyncManager.syncState`；每次日记同步成功（`SyncState.Success`）或孩子手动点击「请小恐龙看看」后，先立即拉取 1 次通知，若已启用写作伙伴则启动渐进退避短轮询（`5s → 10s → 15s → 20s → 30s → 45s → 60s × 4`，共覆盖约 6 分钟），一旦命中新通知立即弹出本地系统通知、回执 `mark_pushed = true` 并中止本轮轮询。
2. **常态段**：注册周期 `WorkManager` 任务 `AiNotificationWorker`（每 15 分钟、需联网），并在 `MainActivity.onResume()` 时静默拉取一次，兜底主机数小时后才开机完成分析的场景。
3. **权限与安全锁屏**：
   - 在 `AndroidManifest.xml` 声明 `POST_NOTIFICATIONS`；Android 13+ 发送通知前先校验运行时权限，未授权时安静跳过绝不崩溃。
   - 点击系统通知携带 `EXTRA_COMPANION_LOG_UUID` 唤起 `MainActivity`，仅写入内存级 `pendingNotificationLogUuid`，**严格保留现有恐龙九宫格/伪装游戏锁屏启动流**，待用户完成安全解锁后再由主导航消费跳转对应日记详情。

---

## 6. 阶段五 UI 与语音灵动岛接入规范

- **常规浏览态隐藏**：伙伴建议卡阅读区、内部通知板块 `AiNotificationSheet`、好词好句默认浏览态（未展开搜索）与「按标签找」主界面浏览态**严禁常驻显示语音胶囊**。
- **素材淘金三模式差异化语音灵动岛**：`EssayMaterialSearchScreen`（标题统一为「{companion_name}素材淘金」）采用「🏷️ 按标签找 / 🔎 搜关键词 / 🦕 作文要求」三段式切换：
  - **按标签找**：主界面浏览态隐藏语音胶囊；点击「全部标签 (N) / 在标签中查找」打开 `MaterialTagBrowserSheet`（复用 `VoiceEnabledBottomSheetOverlay`）时自动浮现（`isSearchField = true`，自动去句号，支持语音说标签名秒定位），关闭抽屉立即隐藏并调用 `cancelSession()` 终止录音；抽屉列表底部预留 `88.dp`。
  - **搜关键词**：顶部常驻纯关键词框，`DinoVoiceIslandOverlay(visible = !isDrawerOpen, isSearchField = true)` 常驻显示，自动去句号。
  - **作文要求**：顶部常驻 600 字多行大框，`DinoVoiceIslandOverlay(visible = !isDrawerOpen, isSearchField = false)` 常驻显示并保留标点断句方便长段口述。
- **同窗防 IME 遮挡**：输入框、抽屉与灵动岛须置于同一窗口根 `Box` 内并叠加 `.navigationBarsPadding().imePadding()`，下方结果列表预留 `bottom ≥ 96.dp` 避让悬浮气泡（`bottom = 72.dp`）与语音胶囊。


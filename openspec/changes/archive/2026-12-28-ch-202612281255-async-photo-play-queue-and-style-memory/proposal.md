# Proposal

## Why

当前手机端（Android）与孩子端 Web 的大图「逗一逗小恐龙」存在四类明显体验短板：点击未解锁花样会误触直发同步 HTTP 请求（90s 读取超时）并锁死全部 4 个按钮；请求期间切去看同篇其他照片或退出页面会直接取消在途任务且完成后无提醒；默认沿用账号级 `child_last_template_*` 记忆导致容易被日记分析选过的固定作家锁定，且发起前看不到风格也不能提前更换；同时，若允许并发排队而不设防堵上限，孩子连续点击多篇日记可能挤占内网单并发显卡造成堵塞。

基于 186 测试服两轮真实日记照片的只读基准评测，实测结论明确了本次优化的真实边界：
- **8081 非思考模型（`qwen38-zh-writing`）**：`768px + json_schema` 单图看图互动耗时 **`5.6s ~ 9.1s`**（均值 `7.2s`，输出 `218 ~ 286 tokens`）。
- **历史 8080 思考模型（`qwen4-35b-a3b-balanced`）**：近 14 天 `ai_run_metrics` 显示单图耗时均值 **`13.6s`**（最慢 **`51.5s`**），平均 `724` 输出 Token 中 **`558`（77%）为隐藏思考 Token**。
- **已验证不可取的“假优化”**：将分辨率由 `768px` 降至 `512px` 仅快 `0.5s ~ 1.5s`，却导致书名与包装文字糊化引发幻觉及误判 `skip_play = true`；将玩法规则从 `system` 挪至 `user` 尾部赌 KV 缓存会导致示范标题串台。

因此，真正治本且不牺牲画质与文案质量的方案是：**引入防误触「准备卡」（操作方式 A）+ 独立持久化高优异步队列 + 思考模型自动降档 `low` / `max_tokens` 封顶 `1536` + 连续看图冷却 `1s` + 通知精准直达 + 随时停止清队 + 按日记去重防堵限流**，并把默认风格解耦为单图单花样独立随机记忆。

## What Changes

- **独立看图互动异步队列与最高优先级调度（Backend）**：
  - 在 `dinoroar_ai.db` 新增独立任务表 `ai_photo_play_tasks`（号段 `20001+`），由现有唯一单并发 `AiTaskWorker` 最高优优先调度（优先于日记分析与历史补跑，并在补跑冷却窗口内立即打断插队）；
  - 支持单花样取消（`DELETE /api/ai/photos/{attachment_uuid}/play-tasks/{play_mode}`）、整张图全部取消（`DELETE /api/ai/photos/{attachment_uuid}/play-tasks`）及整篇日记全部看图排队取消（`DELETE /api/ai/photos/logs/{log_uuid}/play-tasks`），覆盖 `pending/sleeping` 立即清队与 `running` 在途协程取消 + 写库前二次校验（绝不覆盖旧缓存与原偏好，绝不发脏通知）；
  - 容器重启自愈复位僵尸 `running` 任务；删图/删日记级联清理对应队列任务与 `photo_play` 通知。
- **单图单花样独立风格记忆（Backend + 双端）**：
  - `ai_photo_plays` 新增 `preferred_template_mode`（默认 `'random'`）与 `preferred_template_id`，完全解耦日记级 `ai_user_policies.child_last_template_*`；
  - 任意未解锁或未显式指定过的 `(attachment_uuid, play_mode)` 一律默认 `🎲 随机风格`；随机抽取时**联合排除当前花样旧作家与同图其他已解锁花样用过的作家**；
  - 孩子为某张图的某个花样指定作家后，仅记住该 `(attachment_uuid, play_mode)` 直到孩子手动改回 `🎲 随机盲盒`，不影响同图其他花样与日记分析。
- **单账号按日记去重防堵限流与管理端热配置（Backend + Vue 3 Admin）**：
  - `ai_service_configs` 新增 `max_queued_photo_play_logs`（默认 `5`，范围 `1 ~ 50`），在 Vue 3 管理端「任务调度与限流策略」卡片支持热生效配置；
  - 限流仅统计本账号 `ai_photo_play_tasks` 活跃态（`pending | running | sleeping`）的 `DISTINCT log_uuid`（同一篇日记的不同图片、不同花样合算 1 篇）；日记自动分析与历史补跑不计入此配额；
  - 超限时在拦截响应内直接返回当前排队中的日记摘要列表（含 `log_uuid`、短标题、排队花样数），双端在提示卡下方就地支持一键停止某篇日记的排队任务以即时释放额度。
- **底层稳妥提速（Backend）**：
  - 保持 `768px` 分辨率不降画质、保持玩法规则位于 `system` 不串台；
  - 将 `prepare_vision_image` 编码移入 `asyncio.to_thread` 避免阻塞事件循环；
  - 当全局 `thinking_mode == "default"` 时，对 `photo_play` 自动降一档为 `low` 且将 `max_tokens` 封顶至 `1536`（非思考模型不受影响）；
  - 连续执行看图任务时冷却间隔压缩至 `1s`（不超过 `normal_cooldown_seconds`），并接入 `request_interactive_priority()` 让路护栏。
- **双端孩子端对齐升级为操作方式 A（Android + 孩子端 Web）**：
  - 点击未解锁花样不再直接请求 AI，而是在浮层内就地展示「准备卡」（玩法简介 + 可点击风格条默认 `🎲 随机风格` + 主按钮召唤）；
  - 支持同图多花样连续排队、按钮独立状态角标（`✓` / `⏳` / `🌙`）、不锁死其余花样浏览与 0 延迟微互动；
  - 等待态展示分阶段趣味拟人播报与已等待秒数，卡片内提供「⏹ 停止」按钮；同图有 `≥ 2` 个活跃排队花样时顶栏额外浮现「⏹ 全部停止」；重刷（`🔄 换一句` / `🎨 换风格`）期间底部保留旧文案可读，失败/取消不覆盖旧结果。
- **通知闭环与精准直达（Backend + Android + 孩子端 Web）**：
  - `ai_notifications` 扩展 `notif_type`（`'diary_feedback' | 'photo_play'`）、`attachment_uuid` 与 `play_mode`；
  - 孩子仍停留在当前大图时，前台轻轮询（`2~3s`）命中完成后原地展开结果卡并静默将该条通知标为已读（不重复弹系统通知打扰）；
  - 孩子离开大图或退后台后，经既有双通道协调器（入队时采用紧凑前段退避）或 Web 小铃铛提醒；点击通知/铃铛卡片经锁屏安全 DeepLink 直达对应日记详情、自动打开对应照片大图并展开定位到该 `play_mode`。
- **Android 语音灵动岛显隐策略说明**：
  - 本次大图互动准备卡、等待态、配额拦截一键解堵列表及通知跳转入口均为纯点选与阅读态，**不新增任何自然语言文本输入框或搜索框**，故不挂载 `DinoVoiceIslandOverlay`，保持清爽的赏图与阅读视野；
  - 孩子点击风格条唤起既有 `AiStylePickerSheetDialog` 时，继续沿用既定规范（启用模板 `> 15` 套时展开搜索框并同窗挂载语音灵动岛 + `.imePadding()` 防遮挡；`≤ 15` 套保持零输入框纯点选并隐藏语音灵动岛）。
- **Non-goals（明确不做）**：
  - 不将视觉压缩分辨率降至 `512px`，不将玩法指令移出 `system` 消息；
  - 不修改核心业务主库 `dinoroar.db`；
  - 不引入 SSE 流式输出、Redis、WebSocket 等额外基础设施或第三方依赖；
  - 不将自动日记分析、手动日记重跑或后台历史补跑计入 `max_queued_photo_play_logs` 配额。

## Capabilities

### New Capabilities
<!-- 本次为既有写作伙伴核心、孩子端体验与管理端控制台的增量升级，不新增顶层 Capability。 -->

### Modified Capabilities
- `ai-writing-companion-core`: 扩展 `dinoroar_ai.db` 平滑迁移（新增 `ai_photo_play_tasks` 号段 `20001+`，扩列 `ai_photo_plays`、`ai_notifications`、`ai_service_configs`）；将看图互动升级为独立持久化异步队列（最高优先插队、单花样/整图/整篇随时停止、启动自愈、级联清理）；引入按日记去重排队限流（默认 `5` 篇）与拦截响应内解堵摘要；落地单图单花样独立风格记忆（默认随机、同图去重、记住直到改回随机）与 `photo_play` 稳妥提速参数。
- `ai-child-experience`: 将 Android（Room `v23 → v24`）与孩子端 Web「逗一逗」浮层对齐升级为操作方式 A（防误触准备卡 + 默认随机 + 提前选风格 + 独立花样偏好记忆）；支持多花样连续排队、按钮独立状态、分阶段播报、停止/全部停止、重刷保旧、撞限一键解堵以及前台静默展卡已读与后台通知/铃铛精准直达大图对应花样。
- `ai-admin-console`: 在「任务调度与限流策略」区块新增 `max_queued_photo_play_logs`（单账号看图排队日记上限，默认 `5`，范围 `1 ~ 50`）热生效配置项与校验提示。

## Impact

- **后端数据库（`dinoroar_ai.db`）**：`models_ai.py`、`ai_database.py` 幂等建表与加列，存量库升级零数据丢失。
- **后端服务与接口**：新增 `backend/app/services/ai/photo_play_queue.py`；修改 `schemas/ai.py`、`schemas/ai_photo.py`、`services/ai/config_service.py`、`services/ai/photo_play_helpers.py`、`services/ai/photo_play_service.py`、`services/ai/prompt_template_service.py`、`services/ai/task_queue.py`、`services/ai/worker.py`、`routers/ai_photo_play.py`、`routers/ai_child.py`。
- **Vue 3 管理端**：修改 `frontend/src/api/aiAdmin.ts`、`frontend/src/views/ai/components/AiScheduleBackfillCard.vue`。
- **孩子端 Web**：新增 `backend/app/static/js/companion_photo_play_ui.js`；修改 `companion_photo_play.js`、`companion_photo_play.css`、`shared/companion_nav.js`、`diary_detail.js`、`templates/diary_detail.html`。
- **Android 客户端**：新增 `ui/common/PhotoPlayOverlayCards.kt`；修改 `AiEntities.kt`、`AiDaos.kt`、`AiRoomMigrations.kt`、`DinoDatabase.kt`、`AiDtos.kt`、`CompanionApiService.kt`、`AiEntityMappers.kt`、`AiPhotoPlayStore.kt`、`AiRepository.kt`、`AiNotificationCoordinator.kt`、`AiLocalNotifier.kt`、`AiNotificationsScreen.kt`、`MainActivity.kt`、`Navigation.kt`、`LogDetailViewModel.kt`、`LogDetailScreen.kt`、`PhotoCompanionPlayOverlay.kt`；并同步编写中文对接文档至 `docs/android/` 及更新 `docs/reusable_modules_guide.md`。
- **工程约束**：所有新增与修改源码文件严格控制单文件 `≤ 500` 行；Web 端禁用原生弹窗并严格遵循 `mousedown+click` 与 `Escape` LIFO 关闭约定；Android 端所有新增表/列归属 L3 会话临时区。

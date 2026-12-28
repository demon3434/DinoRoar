# Design

## Context

背景动机、痛点及 186 测试服两轮真实日记照片基准评测数据详见 [proposal.md](./proposal.md)。当前系统已具备：
- 独立 `dinoroar_ai.db`（WAL 模式，`10001`~`19001` 自增主键号段）；
- 单并发调度器 `backend/app/services/ai/worker.py`（已实现 `cancel_running_tasks` 取消指定协程与 `has_interactive_priority_waiters()` 让路机制，当前 489 行逼近 500 行上限）；
- 层 2 单图互动服务 `photo_play_service.py`（同步直调模型，复用账号级 `child_last_template_*` 记忆且未接 `request_interactive_priority()`）；
- Android Room `v23`（`AiRoomMigrations.kt` 承载 `MIGRATION_21_22` / `MIGRATION_22_23`）、`AiRepository.kt`（495 行）、`AiPhotoPlayStore.kt`（168 行）、`PhotoCompanionPlayOverlay.kt`（430 行）、`AiNotificationCoordinator.kt`、`AiLocalNotifier.kt`、`AiNotificationsScreen.kt`；
- 孩子端 Web `companion_photo_play.js`（361 行）、`shared/companion_nav.js`、`diary_detail.js`。

## Goals / Non-Goals

**Goals:**
- 在不引入 Redis/WebSocket/SSE 等新基础设施的前提下，复用现有唯一单并发 `AiTaskWorker` 实现最高优先级看图互动异步队列，彻底解耦「请求发起」与「页面停留」。
- 实现单图单花样独立风格偏好记忆（默认 `🎲 随机风格`，指定作家仅对该 `(attachment_uuid, play_mode)` 记住直到手动改回随机），与日记分析记忆完全隔离。
- 实现单花样、整张图、整篇日记三级安全取消出队（含 `running` 协程取消与写库前二次校验保旧）及按账号 `DISTINCT log_uuid` 防堵限流（默认 `5` 篇，撞限响应内置解堵摘要）。
- 实现 Android 与孩子端 Web 100% 交互与协议对齐（操作方式 A 准备卡、多花样并发排队、分阶段播报、前台静默展卡已读与后台通知/铃铛精准直达）。
- 全程严守三端单文件 `≤ 500` 行上限与零硬编码规范。

**Non-Goals:**
- 不降分辨率至 `512px`，不将玩法规则从 `system` 挪至 `user` 尾部（实测均会显著损伤质量）。
- 不把 `ai_photo_play_tasks` 混入 `ai_tasks`，防止日记状态查询、CAS 指纹与看板未解决失败统计相互串扰。
- 不修改核心主库 `dinoroar.db`。

## Decisions

### 1. 数据模型与平滑迁移（`dinoroar_ai.db` + Android Room `v23 → v24`）

- **`dinoroar_ai.db`（`models_ai.py` + `ai_database.py`）**：
  - **新表 `ai_photo_play_tasks`**（`AI_TABLE_SEQ_SEEDS["ai_photo_play_tasks"] = 20000`，首条 ID `20001`）：
    - 列：`id`（PK 自增）、`user_id`、`log_uuid`、`attachment_uuid`、`play_mode`（`voice | detective | encyclopedia | mini_story`）、`force_refresh`（Boolean）、`requested_template_mode`（`random | fixed`）、`requested_template_id`（Integer nullable）、`failed_template_ids`（Text nullable，防重试乒乓）、`status`（`pending | running | sleeping | completed | unreadable | failed | cancelled`）、`result_message`（Text nullable，终态如 `unreadable`/`failed` 文案）、`retry_count`（Integer default `0`）、`max_retries`（Integer default `2`）、`next_run_at`（DateTime nullable）、`created_at`、`started_at`、`finished_at`。
    - 索引：`(status, next_run_at)`、`(user_id, status, log_uuid)`、`(attachment_uuid, play_mode, status)`。
  - **`ai_photo_plays` 幂等补列**：
    - `preferred_template_mode VARCHAR(16) NOT NULL DEFAULT 'random'`（历史已有记录升级后默认为 `'random'`，除非孩子后续显式切换固定作家）
    - `preferred_template_id INTEGER NULL`
  - **`ai_notifications` 幂等补列**：
    - `notif_type VARCHAR(24) NOT NULL DEFAULT 'diary_feedback'`（取值 `'diary_feedback' | 'photo_play'`）
    - `attachment_uuid VARCHAR(64) NULL`
    - `play_mode VARCHAR(24) NULL`
  - **`ai_service_configs` 幂等补列**：
    - `max_queued_photo_play_logs INTEGER NOT NULL DEFAULT 5`（管理端校验范围 `1 ~ 50`）
- **Android Room `DinoDatabase`（`v23 → v24`，写入 `AiRoomMigrations.MIGRATION_23_24`）**：
  - `ai_photo_plays` 补 `preferredTemplateMode TEXT NOT NULL DEFAULT 'random'`、`preferredTemplateId INTEGER`；
  - `ai_notifications` 补 `notifType TEXT NOT NULL DEFAULT 'diary_feedback'`、`attachmentUuid TEXT`、`playMode TEXT`；
  - 全部归入 L3 会话临时区，退登/换号/切服随 `SessionResetCoordinator` 整库清空；`ai_photo_plays` 与 `ai_notifications` 现有主键与索引保持不变。

### 2. API 契约设计（零转换直传）

| 方法与路径 | 说明 | 核心入参 / 出参变更 |
| :--- | :--- | :--- |
| `POST /api/ai/photos/{attachment_uuid}/play` | 幂等入队（已缓存且 `force_refresh=false` 且 `template_mode="default"` 时零模型秒返） | 入参：`play_mode`, `force_refresh`, `template_mode`（`default \| random \| fixed`）, `template_id`；出参扩展：`queued: bool`, `task_id: int?`, `task_status: str?`, `quota_exceeded: bool`, `active_queued_log_count: int`, `max_queued_photo_play_logs: int`, `queued_logs: List[AiPhotoPlayQueuedLogSummaryDto]`（撞限时返回当前排队日记 `{log_uuid, title, active_task_count}`） |
| `GET /api/ai/photos/{attachment_uuid}/plays` | 查询单图已解锁结果 + 该图最新任务态 | 出参扩展：`tasks: List[AiPhotoPlayTaskStatusDto]`（含 `task_id`, `play_mode`, `status`, `requested_template_mode`, `requested_template_id`, `result_message`, `notification_id`, `updated_at`）；`items` 每项新增 `preferred_template_mode`, `preferred_template_id` |
| `DELETE /api/ai/photos/{attachment_uuid}/play-tasks/{play_mode}` | 单花样停止取消 | 取消该 `(user_id, attachment_uuid, play_mode)` 当前活跃任务；返回 `{cancelled_count, active_queued_log_count, max_queued_photo_play_logs}` |
| `DELETE /api/ai/photos/{attachment_uuid}/play-tasks` | 整张图全部停止取消 | 取消该图全部活跃任务；返回同上汇总 |
| `DELETE /api/ai/photos/logs/{log_uuid}/play-tasks` | 整篇日记看图排队停止取消 | 专供配额拦截卡片一键解堵，取消该篇日记下本账号全部活跃看图任务；返回同上汇总 |

- **语义一致性校验**：
  - `POST .../play` 若传入 `template_mode == "default"`：若该 `(attachment_uuid, play_mode)` 已有 `ai_photo_plays` 缓存记录且 `preferred_template_mode == "fixed"`（且模板仍启用），则沿用其 `preferred_template_id`；其余所有情况（含未解锁新花样、旧偏好为 `"random"` 或固定模板已停用）一律解析为 **`"random"`**，**彻底不再读取 `ai_user_policies.child_last_template_*`**。
  - `POST .../play` 若传入 `template_mode == "fixed"` 且模板已启用，则将该任务 `requested_template_mode="fixed"`、`requested_template_id=tid`；仅当推理**成功完成且未被取消**时，才写入 `ai_photo_plays.preferred_template_mode/id`（同样适用于传入 `"random"` 切回随机）。
  - `random` 抽签时：`exclude_template_ids` 联合传入**本任务历次失败模板 ID + 当前花样旧 `template_id` + 同张照片其它已解锁花样的 `template_id` 集合**，确保 4 个花样像开 4 次不重样盲盒（若启用模板不足导致过滤为空，既有 `pick_random_template` 自动安全回退）。

### 3. 单花样状态机、最高优调度与停止防脏写

```text
  [未解锁] ─点胶囊─► [准备卡: 默认🎲随机风格, 可先换作家]
                           │ 点「召唤」
                           ▼
                    POST .../play 入队
         ├─ 同 (att, mode) 已有活跃任务 ──► 幂等返回现有任务
         ├─ 新 log_uuid 且活跃日记数 ≥ 上限 ──► quota_exceeded=true + queued_logs 解堵列表
         └─ 放行入队 ──► pending ──(notify_ai_worker)──► Worker 最高优抢占执行
                           │                                   │
                    点「⏹ 停止」                        ┌──────┴──────┐
                 (DB 置 cancelled)                   主机离线/503   推理成功 / unreadable / failed
                           │                            │             │
            若 running 则 exec_task.cancel()        sleeping     写库前二次 refresh 校验
            绝不覆盖旧缓存、偏好或发通知          (不扣重试次数)   status != 'cancelled'
                                                                ├─ completed: upsert ai_photo_plays
                                                                │             + 写 ai_notifications(photo_play)
                                                                ├─ unreadable: 不改缓存不弹推送
                                                                └─ failed: 重试(≤2)，耗尽记 failed
```

- **调度优先级与冷却（`worker.py` + `photo_play_queue.py`）**：
  - `AiTaskWorker.process_once()` 先查到期 `ai_photo_play_tasks`（`ORDER BY id ASC`），有任务则优先执行单图任务并直接返回状态 `"photo_completed" / "photo_sleeping" / ...`；无到期看图任务再走原有 `ai_tasks` 逻辑。
  - `_cooldown_backfill_interruptible` 同时感知到期 `ai_photo_play_tasks`，一旦收到看图排队请求立即打断历史补跑冷却插队。
  - 连续执行看图任务后冷却压缩至 `min(1, normal_cooldown_seconds)` 秒，避免连点 4 个花样白等 20 秒。
  - `recover_interrupted_running_tasks` 启动时同步将 `ai_photo_play_tasks` 中的僵尸 `running` 复位为 `pending`（不扣重试次数）。
  - 删图 `cleanup_attachment_photo_plays` 同步删除该 `attachment_uuid` 对应的 `ai_photo_play_tasks` 及 `ai_notifications`；删日记 `cleanup_deleted_logs_ai_data` 同步删除对应 `ai_photo_play_tasks`。
- **稳妥提速参数（基于 186 实测）**：
  - 图片分辨率维持 `max_side=768, quality=80`（严禁降至 512px）；玩法指令维持在 `system` 消息内（严禁移出 `system`）。
  - `prepare_vision_image` 包裹 `asyncio.to_thread(...)`，防止 Pillow 缩放阻塞 FastAPI 事件循环。
  - 当全局 `cfg.thinking_mode == "default"` 时，对 `photo_play` 单独构建降档 `InferenceOptions(thinking_mode="low")`；`max_tokens` 封顶至 `min(1536, max(512, int(cfg.max_tokens or 1536)))`（非思考模型 `off` 保持原样）。
  - `photo_play` 执行体包裹 `request_interactive_priority()` 让路护栏。

### 4. 通知闭环与双端精准直达

- **去重复打扰策略**：
  - 后端任务 `completed` 时写入一条 `ai_notifications`（`notif_type="photo_play"`, `attachment_uuid`, `play_mode`, `title="{companion_name}看懂照片啦"`, `preview_text="「{headline}」写好啦，点开看看～"`）。
  - 孩子仍停留在对应大图浮层时，浮层前台 `2.5s` 轮询 `GET .../plays` 命中新完成结果与 `notification_id` 后，**立即原地展开结果卡片并调用 `/api/ai/notifications/ack` 静默标为已读**，绝不重复弹本地系统通知栏打扰。
  - 孩子离开大图或退后台后，`AiNotificationCoordinator`（入队时触发紧凑退避 `3s, 4s, 5s, 8s, 12s, 20s, 30s...`）拉取到未读 `photo_play` 通知时，自动静默同步 `ai_photo_plays` 并弹出系统通知；通知 Intent 携带 `log_uuid`、`attachment_uuid`、`play_mode`（纯内存 `pendingPhotoTarget` 暂存，经既有安全锁屏完成后才消费导航至 `LogDetail`，自动打开该 `attachment_uuid` 大图并展开选中 `play_mode`）。
  - 孩子端 Web 小铃铛（`companion_nav.js`）点击 `photo_play` 通知时跳转 `/diary/detail?uuid=...&photo_uuid=...&play_mode=...`，`diary_detail.js` 加载完附件后自动呼出对应 Lightbox 并展开定位到该 `play_mode`。

### 5. 三端模块拆分与 500 行硬上限控制

| 端 | 动作 | 文件路径 | 行数控制策略 |
| :--- | :--- | :--- | :--- |
| Backend | 扩展 | `models_ai.py`、`ai_database.py`、`schemas/ai.py`、`schemas/ai_photo.py`、`services/ai/config_service.py`、`services/ai/task_queue.py`、`services/ai/photo_play_helpers.py`、`services/ai/photo_play_service.py`、`services/ai/prompt_template_service.py`、`routers/ai_photo_play.py`、`routers/ai_child.py` | `models_ai.py` (~425)、`ai_database.py` (~445)、`photo_play_service.py` 复用 `photo_play_helpers.py` 维持 ≤ 420 行 |
| Backend | 新增 | `services/ai/photo_play_queue.py` | 承载 `ai_photo_play_tasks` 入队、限流校验与解堵摘要、单花样/整图/整篇取消、单步执行、通知写入与启动自愈（约 320~420 行） |
| Backend | 精简扩展 | `services/ai/worker.py` | 原 489 行；新增看图任务优先分派与协程取消仅用薄委托（≤ 495 行，必要时将 `_cooldown_backfill_interruptible` 辅助抽至 `photo_play_queue.py`） |
| Vue 3 Admin | 扩展 | `frontend/src/api/aiAdmin.ts`、`frontend/src/views/ai/components/AiScheduleBackfillCard.vue` | `AiScheduleBackfillCard.vue` 原 450 行，加 1 项配置后 ≤ 475 行 |
| 孩子端 Web | 新增 | `backend/app/static/js/companion_photo_play_ui.js` | 拆出准备卡、等待态（分阶段播报 + 已用秒数 + 停止）、旧文保底重刷条与撞限解堵列表渲染（约 220 行） |
| 孩子端 Web | 扩展 | `companion_photo_play.js`、`companion_photo_play.css`、`shared/companion_nav.js`、`diary_detail.js`、`templates/diary_detail.html` | 均 ≤ 420 行；严格禁用原生弹窗、保留 `mousedown+click` 与 `Escape` LIFO 逐层关闭 |
| Android | 新增 | `ui/common/PhotoPlayOverlayCards.kt` | 承载准备卡、分阶段等待卡、重刷状态条、配额拦截解堵卡与结果卡渲染（约 280 行） |
| Android | 扩展 | `data/local/{AiEntities,AiDaos,AiRoomMigrations,DinoDatabase}.kt`、`network/{AiDtos,CompanionApiService}.kt`、`data/repository/{AiEntityMappers,AiPhotoPlayStore,AiRepository}.kt`、`data/sync/AiNotificationCoordinator.kt`、`ui/common/{AiLocalNotifier,PhotoCompanionPlayOverlay}.kt`、`ui/ai/AiNotificationsScreen.kt`、`ui/diary/{LogDetailViewModel,LogDetailScreen}.kt`、`MainActivity.kt`、`Navigation.kt` | `AiRepository.kt` 原 495 行，**严禁扩写业务逻辑**，仅保留极薄或直接经 `AiPhotoPlayStore` 暴露（必要时直接注入 `AiPhotoPlayStore` 保证 `AiRepository.kt` ≤ 498 行）；`PhotoCompanionPlayOverlay.kt` 拆出子卡后降至 ~280 行 |
| 文档 | 新增/更新 | `docs/android/看图互动异步队列与独立风格记忆对接说明.md`、`docs/reusable_modules_guide.md` | 同步登记 `photo_play_queue.py`、`companion_photo_play_ui.js`、`PhotoPlayOverlayCards.kt` 与最新接口协议 |

### 6. Android 语音灵动岛、Web 弹窗与存储分层合规

- **语音灵动岛**：本次所有新增卡片（准备卡、等待卡、配额拦截解堵卡）均为纯点选与阅读态，不新增文本输入框或搜索框，保持语音灵动岛隐藏；唤起既有 `AiStylePickerSheetDialog` 时沿用模板 `> 15` 套动态显隐与同窗 `imePadding()` 规范。
- **Web 弹窗**：全部提示与停止操作就地完成或使用 Toast，严禁 `window.alert/confirm/prompt`；Lightbox 与 `DinoStylePicker` 继续保持 `mousedown + click` 防误触与 `Escape` LIFO 关闭。
- **ADR-0003 存储分层**：Android Room `ai_photo_plays` / `ai_notifications` 新增列与 `AiPhotoPlayStore` 内存活跃任务流全部属于 L3 会话临时区，退登/换号/切服自动全清；`pendingPhotoTarget` 仅驻留内存，绝不写 `SharedPreferences`。

## Risks / Trade-offs

- **[Risk] 取消 `running` 任务时远端模型推理可能仍占几秒显卡** → **Mitigation**: 取消会立即断开 `httpx` 请求并置 DB 为 `cancelled`（写库前二次 `refresh` 阻止脏写）；多数 `llama.cpp`/代理在连接断开后也会中止生成，即使偶有短尾，单并发保护与 `1s` 冷却确保不崩显存。
- **[Risk] 前台轮询完成与后台通知拉取之间存在毫秒级竞态，偶发多弹一条系统通知** → **Mitigation**: 前台打开大图且轮询到 `completed` 时立即调用 `ack(mark_read=true)`；`AiNotificationCoordinator` 拉取时只弹 `is_read == false && is_pushed == false` 的条目，并在同一大图前台活跃态抑制对当前 `(attachmentUuid, playMode)` 弹系统通知。
- **[Risk] 孩子选定某图某花样固定作家后若该模板被管理员停用或删除** → **Mitigation**: `_get_enabled_by_id` 返回 `None` 时自动安全回退至 `random` 并保留历史已生成文案的作家快照四元组。
- **[Risk] `worker.py`（489 行）与 `AiRepository.kt`（495 行）已贴近 500 行红线** → **Mitigation**: 实现前先执行职责外提（后端队列放 `photo_play_queue.py`，Android 队列放 `AiPhotoPlayStore.kt`），验证阶段跑三端 500 行扫描门禁。

## Migration Plan

1. **后端先行发布**：启动幂等创建 `ai_photo_play_tasks`（`20001+`）并为 `ai_photo_plays`、`ai_notifications`、`ai_service_configs` 补列；存量 `ai_photo_plays` 默认 `preferred_template_mode='random'`、`ai_notifications` 默认 `notif_type='diary_feedback'`、`max_queued_photo_play_logs=5`；旧客户端调用 `POST .../play` 若仍期待同步结果，可在联调窗口内同步升级孩子端 Web 与 Android APK。
2. **管理端与孩子端 Web 同步更新**：`npm run build` 更新管理后台「任务调度与限流策略」卡片与静态 JS/CSS（更新 `?v=` 版本查询串防浏览器缓存）。
3. **Android 客户端升级**：通过 Room `MIGRATION_23_24` 无损升级至 `v24`，历史建议卡、好词好句、通知与看图缓存零丢失。
4. **回滚策略**：管理端可将 `max_queued_photo_play_logs` 调低至 `1` 或关闭图片分析开关快速止损；所有新增表与列均为只增不毁，无需删表回滚。

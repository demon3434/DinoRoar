# Tasks

## 1. 后端数据库模型与平滑迁移（`dinoroar_ai.db`）

- [x] 1.1 在 `backend/app/models_ai.py` 新增 `AiPhotoPlayTask`（号段 `20001+`，含 `(status, next_run_at)`、`(user_id, status, log_uuid)`、`(attachment_uuid, play_mode, status)` 索引），并为 `AiPhotoPlay` 补充 `preferred_template_mode`（默认 `'random'`）与 `preferred_template_id`、为 `AiNotification` 补充 `notif_type`（默认 `'diary_feedback'`）/`attachment_uuid`/`play_mode`、为 `AiServiceConfig` 补充 `max_queued_photo_play_logs`（默认 `5`）；运行 `python -m py_compile backend/app/models_ai.py` 确认无语法错误。
- [x] 1.2 在 `backend/app/ai_database.py` 的 `AI_TABLE_SEQ_SEEDS` 注册 `"ai_photo_play_tasks": 20000` 并补齐幂等 `ALTER TABLE` 迁移逻辑；编写迁移单元测试验证存量旧库启动后零数据丢失且默认列值正确。

## 2. 后端看图异步队列、限流、停止取消、提速与独立风格记忆

- [x] 2.1 新建 `backend/app/services/ai/photo_play_queue.py`，实现 `ai_photo_play_tasks` 入队幂等防重、按账号 `DISTINCT log_uuid` 限流判定与撞限 `queued_logs` 解堵摘要组装、单花样/整张图/整篇日记三级停止取消（含 DB 置 `cancelled` 与协程取消句柄）、单步推理执行（含写库前二次 `refresh` 防脏写、主机离线/503 转 `sleeping` 不扣重试、`unreadable` 终态不落脏缓存不弹推送、完成后写入 `ai_notifications(notif_type='photo_play')`）、启动僵尸 `running` 自愈及按附件/日记级联清理；补充对应单元测试覆盖上述全分支。
- [x] 2.2 更新 `backend/app/services/ai/prompt_template_service.py`、`photo_play_helpers.py` 与 `photo_play_service.py`：解耦日记级 `child_last_template_*`，按 `(attachment_uuid, play_mode)` 维护 `preferred_template_mode/id`（未解锁默认 `'random'`，固定作家仅在推理成功且未被取消后持久化）；随机抽签联合排除本任务失败模板、当前花样旧作家及同图其他已解锁花样已用作家；落地稳妥提速（保持 `768px` 与 `system` 规则不变、`asyncio.to_thread` 编码图片、接入 `request_interactive_priority()`、全局 `thinking_mode="default"` 时对 `photo_play` 自动降档 `low` 且 `max_tokens` 封顶 `1536`）；补充单元测试验证独立记忆、同图 4 花样不重样与提速参数构造。
- [x] 2.3 改造 `backend/app/services/ai/worker.py`（严格保持 `≤ 500` 行）：启动自愈同步复位 `ai_photo_play_tasks`；`process_once()` 最优先调度到期 `ai_photo_play_tasks`；`_cooldown_backfill_interruptible` 同步感知看图任务立即打断补跑冷却插队；连续看图任务冷却缩短至 `min(1, normal_cooldown_seconds)` 秒；暴露 `cancel_running_photo_play_task(task_id)`；并在 `task_queue.py` 与 `photo_play_helpers.py` 接入删图/删日记级联清理；编写调度器测试验证优先插队、冷却打断与取消不脏写。

## 3. 后端 Schema、路由与配置接口

- [x] 3.1 更新 `backend/app/schemas/ai.py`、`schemas/ai_photo.py`、`services/ai/config_service.py` 与 `routers/ai_child.py`：为 `AiServiceConfigResponse/UpdateRequest` 增加 `max_queued_photo_play_logs`（`1 ~ 50` 校验）；扩展 `AiNotificationItemDto` 输出 `notif_type`、`attachment_uuid`、`play_mode`；扩展 `AiPhotoPlayItemDto` 输出 `preferred_template_mode/id`；新增 `AiPhotoPlayTaskStatusDto`、`AiPhotoPlayQueuedLogSummaryDto` 与取消响应 DTO。
- [x] 3.2 更新 `backend/app/routers/ai_photo_play.py`：`POST .../play` 改为缓存秒返或异步入队秒返（含 `quota_exceeded` 与 `queued_logs`）；`GET .../plays` 同步返回 `items` 与 `tasks`（含最新 `unreadable`/`failed` 提示及 `notification_id`）；新增 `DELETE .../play-tasks/{play_mode}`、`DELETE .../play-tasks`、`DELETE /photos/logs/{log_uuid}/play-tasks` 三级取消路由；同步撰写 `backend/tests/test_ai_photo_play_queue.py` 并运行 pytest 确认全绿（含权限隔离、限流放行/拦截/解堵、停止防脏写、策略 B 历史只读）。

## 4. Vue 3 管理端配置项

- [x] 4.1 更新 `frontend/src/api/aiAdmin.ts` 与 `frontend/src/views/ai/components/AiScheduleBackfillCard.vue`（保持 `≤ 500` 行），在「任务调度与限流策略」区块新增「单账号看图排队日记上限（默认 5，范围 1~50）」数值输入框、前端范围校验与保存提示，复用 `showToast` 严禁原生弹窗；运行 `cd frontend && npm run build` 确认类型检查与打包通过。

## 5. 孩子端 Web 对齐改造

- [x] 5.1 新建 `backend/app/static/js/companion_photo_play_ui.js` 并重构 `companion_photo_play.js`、`companion_photo_play.css`（单文件均 `≤ 500` 行）：落地操作方式 A 防误触准备卡（默认 `🎲 随机风格`、可提前选风格再召唤）、按钮独立角标（`✓` / `⏳` / `🌙`）、多花样并发排队不锁死其它花样、分阶段拟人播报 + 已等秒数、单花样「⏹ 停止」与多任务（`≥ 2`）顶栏「⏹ 全部停止」、重刷保旧、撞限 `queued_logs` 就地一键停止解堵、前台 `2.5s` 轻轮询命中完成原地展卡并静默 `ack(mark_read=true)`；更新 `templates/diary_detail.html` 脚本引用与 `?v=` 版本串；确认无原生弹窗且严格保留 `mousedown+click` 与 `Escape` LIFO 关闭。
- [x] 5.2 更新 `backend/app/static/js/shared/companion_nav.js` 与 `backend/app/static/js/diary_detail.js`：小铃铛点击 `photo_play` 通知跳转 `/diary/detail?uuid=...&photo_uuid=...&play_mode=...`；详情页加载附件后自动拉起对应 `attachmentUuid` 的 Lightbox 并展开定位到该 `play_mode`；用 `node --check` 校验改动 JS 语法无误。

## 6. Android 端 Room 迁移、仓储、通知直达与 UI 改造

- [x] 6.1 扩展 `AiEntities.kt`、`AiDaos.kt`、`AiRoomMigrations.kt`（新增 `MIGRATION_23_24` 无损迁移至 `v24`）、`DinoDatabase.kt`、`AiDtos.kt`、`CompanionApiService.kt` 与 `AiEntityMappers.kt`：补齐 `preferredTemplateMode/Id` 与通知 `notifType`/`attachmentUuid`/`playMode` 字段（均属 L3 会话区），新增看图任务查询与三级取消 Retrofit 接口；同步在 `docs/android/` 新增中文对接文档 `docs/android/看图互动异步队列与独立风格记忆对接说明.md`（说明接口契约、状态机、独立风格记忆、限流解堵与语音灵动岛显隐策略）。
- [x] 6.2 扩展 `data/repository/AiPhotoPlayStore.kt` 并精简 `AiRepository.kt`（严格控制 `AiRepository.kt` `≤ 500` 行）：下沉活跃任务状态流、入队（含 `quota_exceeded` 透传）、三级取消、前台按图轻轮询、完成静默标已读与单花样风格偏好映射。
- [x] 6.3 扩展 `AiNotificationCoordinator.kt`、`AiLocalNotifier.kt`、`AiNotificationsScreen.kt`、`MainActivity.kt`、`Navigation.kt`：入队后触发紧凑前段退避轮询；支持纯内存 `pendingPhotoTarget(logUuid, attachmentUuid, playMode)`（锁屏安全消费后直达对应日记并打开对应大图与花样，随登出/切号/切服清空）；前台正处于对应大图预览时抑制对该 `(attachmentUuid, playMode)` 重复弹系统通知。
- [x] 6.4 新建 `ui/common/PhotoPlayOverlayCards.kt` 并重构 `ui/common/PhotoCompanionPlayOverlay.kt`、`ui/diary/LogDetailViewModel.kt`、`ui/diary/LogDetailScreen.kt`（均 `≤ 500` 行）：实现操作方式 A 准备卡、独立角标、分阶段拟人播报 + 已等秒数、单停/全部停止、重刷保旧、撞限 `queued_logs` 就地一键释放额度、按单图单花样独立偏好打开 `AiStylePickerSheetDialog` 及从通知精准定位大图与花样；确认大图浮层不新增文本输入框并保持语音灵动岛隐藏。

## 7. 全栈集成验证、文档登记与 500 行门禁

- [x] 7.1 更新 `docs/reusable_modules_guide.md`，登记新增/变更的可复用模块（`services/ai/photo_play_queue.py`、`static/js/companion_photo_play_ui.js`、`ui/common/PhotoPlayOverlayCards.kt` 以及扩展后的 `AiPhotoPlayStore`、`PhotoCompanionPlayOverlay`）。
- [x] 7.2 执行全栈验证与门禁检查：① 后端 `.\venv\Scripts\pytest.exe backend/tests/test_ai_photo_play_queue.py` 及既有 AI 核心测试回归全绿；② 前端 `cd frontend && npm run build` 成功；③ Android 本地打包 `scripts/build_apk.bat`（或 `android/` 下 `.\gradlew.bat assembleDebug`）成功输出 APK；④ 全仓扫描本次新增与修改的 `.py`、`.vue`、`.ts`、`.js`、`.css`、`.html`、`.kt` 文件物理行数，确保均 `≤ 500` 行且零死代码。

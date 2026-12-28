## ADDED Requirements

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

## MODIFIED Requirements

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

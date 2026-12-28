## Context

背景动机与 8 张真实日记照片内网盲测实测数据详见 [proposal.md](./proposal.md)。当前系统已具备：
- 物理隔离双 SQLite 库（`dinoroar.db` + `dinoroar_ai.db`），主键号段 `10001`~`16001`（`backend/app/ai_database.py`、`models_ai.py`）；
- 单并发异步调度器（`backend/app/services/ai/worker.py`），`encode_image_for_vision` 图片编码管线已就绪（默认 `max_side=1024`，但 `prompts.py` 尚无视觉互动输出字段）；
- 现有 Android `SyncManager.kt` 按「阶段 2 日记同步 → 阶段 3 附件上传」顺序执行，且孩子常在提交若干分钟后删除/更换/补充照片；
- 现有多个后端文件已逼近 500 行红线：`analyzer.py`（444 行）、`gateway.py`（441 行）、`ai_child.py`（441 行）、`AiFeedbackSection.kt`（389 行）、`AiMetricsDashboardCard.vue`（373 行），本次必须先拆再扩，严禁突破 500 行。

## Goals / Non-Goals

**Goals:**
- 在不增加新基础设施与第三方依赖的前提下，于现有 `dinoroar_ai.db` + Room L3 + 单并发队列上优雅落地「情绪熔断与暖心回信」与「路线 C 双层看图互动」；
- 通过方案 A（图文深度融合 + 人物称呼防穿帮铁律）化解无脸库限制；
- 通过策略 5B（全图片综合指纹 + `30s` 滑动防抖合并 + 运行中 CAS `superseded` 防脏写接力）统一处理首图上传时序与后期不定时增删改图片；
- 全程严格遵守三端 500 行上限、复用 `docs/reusable_modules_guide.md` 既有底座、Web 弹窗防误触/LIFO 规范、Admin 零内容泄露红线与 Android L3 离线隔离原则。

**Non-Goals:**
- 不引入独立向量库、人脸识别库、参考头像库、消息队列中间件、WebSocket 推送或外部云端视觉 API；
- 不在推理运行中强行中断 2080Ti 请求（改为 CAS 丢弃过期结果 + 挂接力任务）；
- 不改变既有纯文字写作批改、十维素材评估、好词好句本与素材淘金的核心交互逻辑。

## Decisions

### 1. 数据模型与平滑迁移设计（`dinoroar_ai.db` + Android Room v21→v22）
- **`dinoroar_ai.db`（`ai_database.py` & `models_ai.py`）**：
  - `ai_diary_feedbacks` 幂等 `ALTER TABLE` 扩列（启动时检查 `PRAGMA table_info`）：
    - `response_mode` `VARCHAR(16) NOT NULL DEFAULT 'normal'`（`'normal' | 'comfort'`）
    - `comfort_letter` `TEXT NULL`（暖心回信正文）
    - `photo_plays_json` `TEXT NOT NULL DEFAULT '[]'`（层 1 自动彩蛋数组，含 `attachment_uuid`、`lens`、`headline`、`bubble`、`reactions`、`visual_tags`）
    - `analyzed_image_count` `INTEGER NOT NULL DEFAULT 0`（记录本轮分析实际带入模型处理的图片张数）
  - `ai_tasks.status` 枚举新增终态 `superseded`（已由更新内容替代，不计入失败重试与运维看板未解决失败告警）；`source` 新增 `edited_media`。
  - 新增 `ai_photo_plays` 表（`AI_TABLE_SEQ_SEEDS["ai_photo_plays"] = 17000`，首条 ID `17001`）：
    - 字段：`id`、`user_id`、`log_uuid`、`attachment_uuid`、`play_mode`（`voice | detective | encyclopedia | mini_story`）、`lens_label`、`headline`、`content_text`、`extra_json`、`companion_name_snapshot`、`created_at`；
    - 唯一约束：`UNIQUE(user_id, attachment_uuid, play_mode)`；索引：`(log_uuid)`、`(attachment_uuid)`。
- **Android Room `DinoDatabase`（v21 → v22，`MIGRATION_21_22`）**：
  - `ai_feedbacks` 扩列：`responseMode`、`comfortLetter`、`photoPlaysJson`、`analyzedImageCount`；
  - 新增 `AiPhotoPlayEntity`（沿用服务端自增 `id` 为 `@PrimaryKey`，并建 `(attachmentUuid, playMode)` 唯一索引）与 `AiPhotoPlayDao`，统一归入 L3 会话临时区，退登/换号/切服随 `clearAllTables()` 全清。

### 2. 视觉分辨率、耗时预算、送图上限与内网代理穿透决策
- **统一采用 `max_side=768`（JPEG quality=80）+ 保留思考模式**：基于 8 图真机实测，`768px + 思考` 单图耗时 `13~16s`（比 `1024px` 快约 `35~40%`）、输入 Token 从 `~1100` 降至 `~750` 且主体识别几乎无损；关闭思考（3.6s）会显著增加空间姿态与镜像中文幻觉，因此**不关闭思考模式**。
- **单篇送图安全上限（`max_vision_images = 4`，可配置）**：综合指纹覆盖**全部**未删除图片（确保任意一张图片增删改都能触发更新），但单次送入 2080Ti 模型的图片张数设保护上限默认 `4` 张（优先取前 `4` 张），防止 9~10 张大图撑爆上下文或超时；1~4 张预估耗时约 `15s` / `25~35s` / `35~50s` / `45~65s`，超出 `4` 张的照片在大图页（层 2）仍可随时单张按需玩。
- **网关 `trust_env=False`**：`services/ai/gateway.py` 创建 `httpx.AsyncClient` 时显式传 `trust_env=False`，避免运行环境存在 `HTTP_PROXY`/`HTTPS_PROXY` 时将内网流量劫持导致 502。
- **单图互动并发保护**：新增轻量化进程内 `asyncio.Lock`（按 `user_id` 防重 + 全局单槽检查），调用前探测 `probe_health_cached` 若 `online=False`、`loaded=False` 或 `busy=True` 立刻温和返回打盹/忙碌提示，绝不拖死主卡显存或阻塞 FastAPI 事件循环。

### 3. 方案 A（图文深度融合 + 防乱认人铁律）、反套路提示词与情绪熔断
- **层 1 图文上下文**：`analyzer.py` 传入日记标题、正文、悄悄话、关联人物（姓名+关系）、心情恐龙 `mood_score`/`mood_label`（保留 `_collect_builtin_mood_terms` 好词好句过滤）及每张图片的留念备注 `Attachment.title`。
- **层 2 轻量日记上下文注入（`photo_play_service.py`）**：严禁孤立裸读单图，每次生成时顺手拼入 ≤ 120 Token 超短上下文（所属日记标题、关联人物列表、当前照片备注 `Attachment.title`、素材一句话梗概或正文前 80 字摘录，耗时几乎 +0 秒），并支持 `force_refresh: true`（「🔄 换一句」按钮，失败保留原缓存）。
- **人物称呼防穿帮铁律（`photo_prompts.py`）**：层 1 与层 2 提示词统一要求——仅当图文线索唯一明确对应时才自然称呼关系或姓名；多人歧义、正文未提及或不确定时，严禁胡猜亲属或人物身份，改聚焦动作、表情、道具或俏皮反问。
- **反套路、防幻觉与礼仪红线（`photo_prompts.py`）**：禁词表（禁“哇/哇塞”开头、禁复读“尾巴/恐龙蛋”等陈旧套话）、Few-shot 鲜活示范、镜像汉字/模糊小物看不清就跳过或发问、绝不评价人体身材或衣着隐私细节；层 1 `visual_tags` 合并写入 `AiEssayMaterial.search_keywords_json` 与 FTS5。
- **7 条“稳字当先、防 AI 显傻”实战护栏**：
  1. **EXIF 方向自动摆正（`gateway.py`）**：`encode_image_for_vision` 打开图片后、早于 `convert("RGB")` 与缩略之前强制执行 `ImageOps.exif_transpose(img)`，根治手机竖拍图横躺/倒挂送给模型的现网隐患；
  2. **多图槽位编号映射（防抄错 UUID 串台）**：输入给模型的图片仅标记为 `图1..图N`，模型只输出 `photo_index: 1..N`（严禁让模型手抄 36 位 UUID），由后端 `analyzer_normalizer.py` 100% 确定性映射回真实 `attachment_uuid`（越界直接丢弃）；
  3. **看全但精选（防复读 + 防 `max_tokens` 截断）**：单篇最多送 `4` 张图看全语境并提 `visual_tags`，但层 1 `photo_plays` 仅要求模型挑最清晰出彩的 `1~2` 张高光图生成拍立得彩蛋，其余照片仍可在层 2 大图页单独玩；
  4. **搞笑夸张过滤与轻晒图豁免**：情绪熔断明确区分“身体累/搞笑夸张（累死啦哈哈）”与真实负面情绪防尬安慰；去贴纸纯文字 `< 25` 字且带有效图片、非低落情绪的日记按“轻晒图卡”处理，豁免 `issues` 纠错与“流水账/太简短”批评；
  5. **历史治愈记忆相关性门控（`comfort_context.py`）**：轻捞历史释然素材前校验与当前日记在题材、人物或核心词上的交集，相关性为 `0` 时直接不注入；提示词明令不自然契合时严禁硬提无关往事；
  6. **层 2 跨花样与「🔄 换一句」防复读去重（`photo_play_service.py`）**：调用层 2 时注入 `avoid_repeat_texts`（汇集层 1 彩蛋 + 该图其他已缓存花样 + 重刷前原句，≤ `150` 字）强制换新角度；`force_refresh=true` 适度将 `temperature` 抬高至 `0.65`；
  7. **禁虚假彩虹屁与分龄去低龄叠词（`photo_prompts.py`）**：禁止对作业本/杂物/搞怪图尬吹“稀世珍宝”，要求接地气接梗；`L2_GUIDED` 及以上档位明文禁用幼儿园叠词与哄小孩口吻。
- **三层图像清晰度预检与诚实弃权闸门（破除“被迫交卷”硬编四不像）**：
  1. **第一道闸（发前 0ms 纯 Pillow 像素预检，`gateway.py`）**：零新依赖，利用 `PIL.ImageStat` 与 `ImageFilter.FIND_EDGES` 计算亮度均值、标准差与边缘锐度；极端废片（捂镜头纯黑/纯白/极度过曝/几乎无纹理）直接判为 `unreadable` 跳过送入模型（省去 ~15s 算力）；明显失焦/偏暗图（如糊书桌照）不粗暴拦截，但在提示词附加预警“该图偏模糊/偏暗，看不清主体请直接弃权”；
  2. **第二道闸（合法弃权出口，`photo_prompts.py`）**：层 1 与层 2 JSON Schema 显式加入 `clarity: "clear" | "partial" | "unclear"` 与 `skip_play: bool`，明确授权模型：只要拍糊、太暗、主体不可辨或没把握必须设 `skip_play = true` 严禁硬编，`partial` 仅准聊 100% 确信的大场景、禁猜模糊小物；
  3. **第三道闸（双层优雅兜底）**：层 1 遇到 `unreadable` 或 `skip_play = true` / `clarity = "unclear"` 静默跳过（不落彩蛋卡、不写 `visual_tags` 防污染检索词库）；层 2 大图页返回 `unreadable = true` 与诚实可爱的“揉眼睛认怂”台词（如“把放大镜贴到鼻尖上啦，但这张照片有点糊/太暗，实在没看清藏着啥宝藏～你能偷偷告诉我拍的是什么吗？”）。
- **跨时空治愈记忆零额外算力（`comfort_context.py`）**：本地预判低落情绪时，轻捞本人历史 `ai_essay_materials` 最多 `2` 条“波折转释然/先抑后扬/克服困难”摘要附入提示词，零额外模型调用；前端在 `comfort` 且折叠区未展开时不启动阅读奖励计时器与进度条，展开后恢复既有幂等领奖。

### 4. 策略 5B：综合指纹、30s 滑动防抖与 Running CAS 接力状态机

```text
文字/图片发生变更（new_log / edited_log / edited_media）
   │
   ▼  重算综合指纹 latest_hash = SHA256(文字 + 全部未删除图片 [(uuid, md5, title)])
   │
   ├─ 已有 pending/sleeping 任务？──► 原地更新 content_hash 并顺延 next_run_at = now + 30s（合并连续改图）
   │
   ├─ 已有 running 任务？
   │     ├─ 指纹相同 ──► 忽略
   │     └─ 指纹不同 ──► 不中断当前推理，挂入新 pending 接力任务（next_run_at = now + 30s）
   │
   └─ 无活跃任务 ──► 入队新 pending（开启图片分析时 next_run_at = now + 30s，否则立即）

worker.py 执行 running 任务：
   1. 发送请求前锁定 snapshot_hash（本次内存读取图文对应的最新指纹）
   2. 推理返回写库前重算主库最新指纹 current_hash 做 CAS 校验：
        ├─ current_hash == snapshot_hash ──► 正常落盘（保留存活照片层 2 缓存与已读/领奖状态）
        │                                     （若 source=="edited_media" 且已通知过则静默不重推）
        └─ current_hash != snapshot_hash ──► 丢弃过期结果！不写库、不发旧通知，任务标记 superseded
                                              队列按冷却自动接力执行最新的 pending 任务
```

- **删图与同 UUID 覆盖替换即时清理**：
  - 在 `routers/attachments.py` 的 `DELETE /api/attachments/{uuid}` 及 `upload`（若 `existing_attachment` 且 `new_md5 != old_md5`）中，立即物理删除该 `attachment_uuid` 的 `ai_photo_plays` 并从 `ai_diary_feedbacks.photo_plays_json` 剔除对应条目（双端前端渲染层同步过滤不存在附件，双重防裂图、防张冠李戴）；
  - 仅变更 `title` 备注时同样重算综合指纹触发 `edited_media` 防抖接力。
- **动态睡眠唤醒**：`worker.py` 在 `idle` 分支查询最早到期 `pending`/`sleeping` 任务的剩余秒数并夹在 `[2s, 30s]`，避免防抖到期后再盲睡 30s。

### 5. 三端模块拆分与 500 行硬上限控制（复用 `docs/reusable_modules_guide.md`）

| 端 | 动作 | 文件路径 | 预估行数与拆分边界 |
| :--- | :--- | :--- | :--- |
| Backend | 扩列/建表 | `backend/app/ai_database.py`、`backend/app/models_ai.py` | 现有 ~283 / ~246 行，扩充后 ≤ 360 行；新增 `ai_photo_plays`（17001+） |
| Backend | 拆出 | `backend/app/services/ai/analyzer_normalizer.py`（新） | 剥离自 `analyzer.py` 的归一化/违禁词/JSON 校验工具（~210 行），使 `analyzer.py` 降至 ~310 行 |
| Backend | 新增 | `backend/app/services/ai/comfort_context.py`（新） | 低落信号预筛 + 历史治愈素材轻捞取（~120 行） |
| Backend | 新增 | `backend/app/services/ai/photo_prompts.py`（新） | 反套路禁词表、Few-shot、人物防穿帮铁律、6 镜头/4 花样提示词（~220 行） |
| Backend | 新增 | `backend/app/services/ai/photo_play_service.py`（新） | 层 2 互斥锁、缓存读写、`force_refresh`、轻量日记上下文注入、删/换图级联剔除与指标（~290 行） |
| Backend | 新增 | `backend/app/schemas/ai_photo.py`（新） | 单图互动请求/响应/同步 DTO，经 `schemas/__init__.py` 聚合导出（~100 行） |
| Backend | 新增 | `backend/app/routers/ai_photo_play.py`（新） | `/api/ai/photos/{attachment_uuid}/play`、`/plays` 与 `/sync`，挂载于 `ai_child.py`（~150 行） |
| Backend | 扩展 | `gateway.py`、`prompts.py`、`task_queue.py`、`worker.py`、`metrics_service.py`、`attachments.py`、`log_service.py` | 综合指纹、滑动防抖、CAS 接力钩子均简洁小改（均 ≤ 470 行） |
| Android | 扩展 | `data/local/{AiEntities.kt,AiDaos.kt,DinoDatabase.kt}`、`network/{AiDtos.kt,CompanionApiService.kt}` | `DinoDatabase.kt` 新增 `MIGRATION_21_22` 若超 480 行则拆出 `AiRoomMigrations.kt` |
| Android | 新增 | `data/repository/AiPhotoPlayStore.kt`（新） | 单图互动请求、缓存优先与 `force_refresh`、L3 Room 同步（~190 行） |
| Android | 新增 | `ui/diary/components/AiComfortLetterCard.kt`（新） | 暖心回信柔和卡 + 底部极淡默认收起折叠入口（~150 行） |
| Android | 新增 | `ui/diary/components/AiPhotoPlayStrip.kt`（新） | 拍立得缩略图彩蛋卡（过滤已删附件防裂图）+ 0 延迟微互动胶囊（~190 行） |
| Android | 新增 | `ui/common/PhotoCompanionPlayOverlay.kt`（新） | `ZoomableImagePreviewDialog` 底部可折叠 4 花样 + 「🔄 换一句」浮层（~230 行） |
| Android | 扩展 | `ui/diary/components/AiFeedbackSection.kt`、`ui/common/ZoomableImagePreviewDialog.kt` | 薄编排委托子组件，分别 ≤ 440 / ≤ 230 行 |
| 孩子端 Web | 新增 | `static/js/companion_photo_play.js`、`static/css/companion_photo_play.css` | 拍立得彩蛋（防裂图过滤）+ 复用 `lightbox.js` 的 4 花样与「🔄 换一句」浮层（~280 / ~190 行） |
| 孩子端 Web | 扩展 | `static/js/companion_detail.js`、`static/js/shared/lightbox.js`、`templates/diary_detail.html` | 暖心回信分流与折叠开关（≤ 440 行），`lightbox.js` 暴露可选 `attachmentUuid` 挂点（≤ 160 行） |
| Vue 3 Admin | 扩展 | `api/aiAdmin.ts`、`views/ai/components/AiMetricsDashboardCard.vue`、`AiConnectionCard.vue` | 脱敏统计与 768px 耗时/上限/隐私说明（均 ≤ 420 行） |

### 6. Android 语音灵动岛显隐与 IME 方案
本次所有新增与变更 Android 界面（`AiComfortLetterCard`、`AiPhotoPlayStrip`、`PhotoCompanionPlayOverlay`）均为纯阅读与点选态，不包含任何自然语言文本输入框或搜索框，故不挂载 `DinoVoiceIslandOverlay`，保持清爽的回信阅读与赏图视野。

### 7. 可复用模块对接
直接复用 `docs/reusable_modules_guide.md` 中已登记的 `ai_database.py`、`services/ai/*`、`ZoomableImagePreviewDialog`、`static/js/shared/lightbox.js`、`static/js/shared/companion_nav.js`、`AiPhraseStore` 同款协作者模式与 `EnergyEngineService.apply_transaction` 幂等账本；新抽离模块在实现阶段同步登记回手册。

## Risks / Trade-offs

- **[Risk] 全图片变动触发重跑在反复整理多张老图时算力消耗偏高** → **Mitigation**: `30s` 滑动防抖合并连续操作 + 单篇送图上限默认 `4` 张 + `superseded` CAS 丢弃过期写入 + 已推老日记静默更新不弹通知。
- **[Risk] 推理中途换图导致旧推理白跑了一次 2080Ti 算力（最长 15~65s）** → **Mitigation**: 可接受的家庭单并发折中，比强行中断模型请求引发显卡显存异常或半截连接更安全稳妥，且 CAS 保证绝不写入脏结果。
- **[Risk] 无脸库仍可能出现极少数多人合照误指** → **Mitigation**: 方案 A 注入日记文字/关联人物/`Attachment.title` + 硬性防穿帮铁律 + 层 2 「🔄 换一句」与「猜错咯」本地幽默反馈化解。
- **[Risk] `qwen4-35b-a3b-balanced` 在 2080Ti 上单并发运行，后台排队期间点大图可能等待** → **Mitigation**: 前置 `/health` 忙碌态检测与进程内单槽互斥锁，忙时温和提示稍后再试，且结果永久缓存秒开。
- **[Risk] `DinoDatabase.kt` 已达 449 行，直接内联迁移可能越过 500 行** → **Mitigation**: 实现阶段如超 480 行，立即把 AI 迁移拆至 `data/local/AiRoomMigrations.kt`。

## Migration Plan

1. **后端先上线（向后完全兼容）**：启动即幂等为 `ai_diary_feedbacks` 加列并创建 `ai_photo_plays`（17001+），存量记录默认 `response_mode='normal'`、`photo_plays_json='[]'`、`analyzed_image_count=0`，老客户端忽略新增 JSON 字段仍可正常运行。
2. **管理端与孩子端 Web 同步更新**：`npm run build` 更新管理后台脱敏指标与开关提示；孩子端同步上线暖心回信、防裂图拍立得彩蛋与 Lightbox 逗小恐龙。
3. **Android 客户端升级**：通过 `MIGRATION_21_22` 无损迁移 Room，安装新 APK 即可启用双层看图互动、暖心回信与 L3 离线缓存。
4. **回滚策略**：关闭管理端「图片附件分析」开关即可立刻退回纯文字指纹与纯文字分析；新增数据库列与新表只增不毁，无需删表回滚。

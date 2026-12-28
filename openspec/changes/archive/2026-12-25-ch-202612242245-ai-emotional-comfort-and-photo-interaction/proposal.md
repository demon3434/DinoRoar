## Why

当前 DinoRoar 的内网写作伙伴（`qwen4-35b-a3b-balanced`，128K 上下文，`images: true`）在真实家庭使用中暴露出两个明确体验短板：
1. **娱乐粘性与互动感偏弱**：孩子现阶段对单向的文字批改评语仅停留在好奇，“看完就完了”，缺少能让她主动打开秘密基地玩起来的趣味钩子。
2. **情绪优先级倒置**：当孩子受委屈、难过、生气或挫败，在日记与私密悄悄话里倾诉时，如果系统照常抛出“错别字/流水账”批改，甚至弹出“+5 蛋能量”提示，会直接破坏秘密基地的安全感与信任感。

我们已完成 8 张玩客云真实日记照片的内网 `qwen4-35b-a3b-balanced` 盲测（未改动任何业务代码，临时副本已清理），验证结果如下：
- 客观读图硬实力达 **75~80 分可用**（清晰场景与印刷英文 OCR 可达 90+ 分，8 张图 0 截断）；
- 分辨率与思考模式对比：`1024px + 思考` 约 21~24s，`768px + 思考` 单图约 13~16s 且主体几乎无损（多图随张数叠加，1~4 张约 15s / 25~35s / 35~50s / 45~65s）；关闭思考虽仅需 3.6s，但空间关系与镜像中文幻觉明显飙升，不宜用于正式互动；
- 文风模板化问题突出（8/8 以“哇”开头、反复复读“比我尾巴还高/亮”），且对镜像汉字/毛笔字及严重失焦冷门小物识别偏弱，必须通过反套路禁词约束、防视觉幻觉规则与 Few-shot 示范加以约束；
- 内网模型不具备人脸识别库，单看照片分不清孩子本人、亲属与同学，必须采纳**图文上下文融合 + 人物称呼防穿帮铁律**；
- 真实同步与后期改图均存在时序竞态：Android `SyncManager` 阶段 2（日记正文同步）早于阶段 3（附件上传），且孩子常在提交若干分钟后补拍或替换不清楚的照片，需要**全图片综合指纹 + 滑动防抖合并 + 运行中 CAS 防脏写接力**机制兜底。

因此现在需要一次完整变更，将写作伙伴升级为**“平时好玩（路线 C 看图互动），难过时暖心（情绪熔断与暖心回信）”**的双态体验，同时守住内网隐私、单并发保护与原文只读红线。

## What Changes

- **情绪熔断与暖心回信**：
  - 重新将当天心情恐龙（`mood_score` / `mood_label`）作为情绪语境信号送入模型（保留好词好句内置术语违禁词过滤），结合正文与 `own_thoughts` 判定 `response_mode: "comfort" | "normal"`；
  - `comfort` 模式下卡片切换为「💛 {companionName}的回信」（柔和暖色卡片），可零额外模型调用地从 `ai_essay_materials` 轻捞 1~2 条历史“波折转释然”素材作跨时空温柔呼应，并同步抑制顶部搞笑看图吐槽；
  - 在暖心回信最底部仅保留极不起眼、默认收起的低对比度折叠入口「▸ 顺便看看文字小建议」，把选择权温柔交还孩子；
  - 纯看暖心回信时不展示阅读奖励进度且不弹出蛋能量 Toast，避免出戏与情绪功利化；仅当孩子主动展开文字建议并满足仔细阅读条件时，才沿用既有幂等领奖机制。
- **看图互动 · 路线 C（双层玩法）与方案 A（图文深度融合 + 防乱认人）**：
  - **层 1（日记自动彩蛋）**：启用图片分析时，单次异步推理按 `max_side=768` + 保留思考模式，带上日记文字、`mood` 信号、关联人物及每张图片的留念备注 `Attachment.title` 顺带分析（单篇送入模型安全上限默认 `4` 张、可配置，其余照片仍可在层 2 单独玩），动态择优 6 种趣味镜头（万物开口说 / 恐龙美术馆 / 恐龙博物图鉴 / 恐龙干饭雷达 / 大侦探猜谜 / 脑洞小剧场），产出拍立得缩略图彩蛋卡与 2~3 个纯本地 0 延迟微互动胶囊；同时将识别出的真实 `visual_tags` 并入素材扩展检索词库与 FTS5，支持后续在素材淘金里按画面内容检索；
  - **层 2（照片大图页主动逗小恐龙）**：在 Android `ZoomableImagePreviewDialog` 与孩子端 Web `lightbox.js` 底部增加可折叠互动浮层，支持一键切换 4 种花样（`💬 配台词` / `🔍 恐龙大侦探` / `🏛️ 颁图鉴卡` / `📖 编3句剧场`），固定采用 `768px + 思考` 防幻觉，并注入超短轻量日记上下文（标题/关联人物/`Attachment.title`/素材梗概，约 ≤ 120 Token、耗时几乎 +0 秒）；支持 `force_refresh: true`（「🔄 换一句」按钮）供改完备注/人物或想换台词时按需重刷；结果按 `(user_id, attachment_uuid, play_mode)` 持久化缓存于 `dinoroar_ai.db` 新表 `ai_photo_plays`（独立主键 `17001` 起步）及 Android Room L3（离线秒开）。
  - **人物称呼防穿帮铁律**：层 1 与层 2 统一约束——仅当图文线索唯一明确对应时才自然称呼关系/姓名；存在多人歧义、未提及或不确定时，严禁胡猜亲属或身份，改聚焦动作、神情、道具或俏皮反问。
- **反套路提示词、视觉礼仪红线与内网直连加固**：
  - 提示词明确禁词表（禁止“哇”开头、禁止复读“尾巴/恐龙蛋”等低龄套话）、Few-shot 鲜活示范、防视觉幻觉规则（看不清镜像汉字或糊图小物直接跳过或俏皮发问，严禁瞎编）与居家私密照礼仪红线（绝不评论身材/衣着细节）；
  - 为内网大模型 `httpx` 客户端设置 `trust_env=False`，避免本机或宿主机存在系统代理时内网请求被劫持返回 502。
- **全图片变动统一防抖与运行中 CAS 防脏写接力（策略 5B）**：
  - 当 `image_analysis_enabled = true` 时，将全部未删除 `image/*` 附件的有序列表 `[(uuid, md5, title)]` 并入综合内容指纹（追踪**全部**图片，而非仅前 2 张）；关闭图片分析时退回纯文字指纹；贴纸、背景画布、日期与音视频附件变更仍不触发重跑；
  - 新日记、改文字或全图片变动统一使用 `30` 秒滑动防抖合并（队列已有 `pending`/`sleeping` 任务则原地刷新指纹并顺延 `next_run_at`）；
  - 若推理运行中（`running`）图片又发生增删改，**不中断当前单并发推理**，而是挂入新接力 `pending` 任务，待旧推理返回写库前做 CAS 校验：若 `latest_hash != snapshot_hash`，则丢弃过期旧结果、不发过期通知并将旧任务记为 `superseded`，随后队列按冷却接力执行最新任务；
  - 删除图片或同 UUID 覆盖上传且 `new_md5 != old_md5` 时立即清理该 `attachment_uuid` 的 `ai_photo_plays` 缓存并同步从 `photo_plays_json` 剔除对应条目（前端渲染层同步过滤不存在附件，双重防裂图）；整篇重跑保留仍存活图片的层 2 缓存与已读/领奖状态，对已推过通知的老日记后续换图重跑默认静默刷新不反复弹手机系统通知。
- **管理端脱敏统计补充与说明**：
  - 在「AI 写作助手」脱敏运维看板补充看图互动调用频次（总计与近 7 天）与暖心回信触发汇总次数，严禁展示具体触发日记、图片或任何回信/互动文本；
  - 在图片附件分析开关旁补充 `768px` 单/多图耗时预期、单篇送图上限、结果缓存与内网零出网隐私说明。

### Non-goals（明确不做）

- 不做 7×24 实时自由聊天机器人，也不做独立树洞多轮聊天界面；
- 不将孩子日记或私密照片发送至任何公网云端多模态 API；
- 不做独立人脸识别库或参考头像跨图认人（已选定方案 A：图文上下文消歧 + 防乱认人铁律）；
- 不为追求 3.6 秒响应而关闭模型思考模式（避免空间与镜像文字幻觉）；
- 不做 AI 生图、修图或自动篡改原始日记正文；
- 不向家长或管理后台暴露任何单篇日记的情绪判定结果、具体照片、暖心回信或看图互动正文。

### Android 语音灵动岛显隐评估

本次所有新增与改造的 Android 界面（暖心回信卡、底部折叠开关、拍立得彩蛋与纯本地反应胶囊、全屏大图底部可折叠 4 花样与「🔄 换一句」浮层）**均为纯阅读与点选态，不新增或变更任何自然语言文本输入框或搜索框**，严格保持语音灵动岛隐藏，避免遮挡回信阅读与照片观赏视野。

## Capabilities

### New Capabilities

（无新增独立 capability，全部收敛至既有 AI 三域规格中。）

### Modified Capabilities

- `ai-writing-companion-core`: 扩展双库独立主键号段（新增 `ai_photo_plays` `17001` 起步）及删/覆写附件联动清理；将异步队列升级为支持全图片综合指纹、`30` 秒滑动防抖与运行中 CAS `superseded` 接力；允许 `mood_score`/`mood_label` 与 `Attachment.title` 入参、单篇送图默认上限 `4` 张、`visual_tags` 入 FTS5 与人物称呼防穿帮铁律；新增情绪熔断与跨时空治愈记忆呼应、单图按需多花样互动缓存接口（含层 2 轻量上下文注入、`force_refresh`、策略 B 与离线降级）及平滑迁移要求；将图片压缩默认值收敛至 `768px`（保持思考模式）并配置网关 `trust_env=False`。
- `ai-child-experience`: 新增暖心回信形态与底部极轻折叠建议开关（含阅读奖励防出戏门控）、路线 C 双层看图互动体验（日记拍立得彩蛋防裂图过滤 + 大图页主动逗小恐龙与「🔄 换一句」，纯点选态保持语音灵动岛隐藏）及 Android Room v21→v22 L3 离线缓存要求。
- `ai-admin-console`: 在脱敏运维简易看板中新增看图互动调用频次与暖心回信触发汇总计数（严守零隐私泄露红线），并在图片分析开关旁补充耗时、上限、缓存与隐私说明。

## Impact

- **后端（`backend/app/`）**：`ai_database.py`、`models_ai.py`、`schemas/{ai.py,ai_photo.py,__init__.py}`、`services/ai/{gateway.py,prompts.py,photo_prompts.py,comfort_context.py,analyzer_normalizer.py,analyzer.py,task_queue.py,worker.py,photo_play_service.py,metrics_service.py}`、`routers/{attachments.py,ai_child.py,ai_photo_play.py}`、`services/log_service.py`、`static/js/{companion_detail.js,companion_photo_play.js,shared/lightbox.js}`、`static/css/companion_photo_play.css` 及对应 Jinja 模板。
- **Android（`android/app/src/main/java/com/example/dinoroar/`）**：`data/local/{AiEntities.kt,AiDaos.kt,DinoDatabase.kt}`（v21→v22）、`network/{AiDtos.kt,CompanionApiService.kt}`、`data/repository/{AiRepository.kt,AiPhotoPlayStore.kt}`、`ui/diary/components/{AiFeedbackSection.kt,AiComfortLetterCard.kt,AiPhotoPlayStrip.kt}`、`ui/common/{ZoomableImagePreviewDialog.kt,PhotoCompanionPlayOverlay.kt}`。
- **Vue 3 管理端（`frontend/src/`）**：`api/aiAdmin.ts`、`views/ai/AiAssistantView.vue` 及其既有子组件（严格 ≤ 500 行）。
- **API 兼容与依赖**：零新增第三方依赖；既有接口响应字段全部向后兼容扩充；新增 `/api/ai/photos/{attachment_uuid}/play`（支持 `force_refresh`）、`/api/ai/photos/{attachment_uuid}/plays`、`/api/ai/photos/sync` 端点。
- **文档与测试**：需同步更新 `docs/reusable_modules_guide.md`、新增中文 `docs/android/写作伙伴心灵回信与看图互动接口对接文档.md`，并补充后端单测、前端构建、Android 编译/单测与三端 500 行门禁验证。

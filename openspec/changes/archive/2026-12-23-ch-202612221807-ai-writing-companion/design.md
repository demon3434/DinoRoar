## Context

参见 [proposal.md](./proposal.md) 的背景动机与 [ADR-0005](file:///e:/code/DinoRoar/docs/adr/0005-ai-writing-companion-and-essay-material-system.md) 的 8 项已确认架构决策。

当前系统客观约束：
- **生产部署环境**：玩客云（`192.168.7.52`，ARMv7、低内存、6.9G eMMC + USB 数据盘 `/mnt/usb/dinoroar/data`），后端采用 Python FastAPI + SQLAlchemy + SQLite（WAL 模式）。
- **AI 推理节点**：家庭内网主机 `192.168.4.30:8080`（`2600X + 2080Ti-22GB + 32GB 内存`），运行 Strata（`qwen4-35b-a3b-balanced`，128K 上下文，OpenAI 兼容，默认开启思考模式 `thinking: on`，`images: true`，重启加载需 90~110 秒，**非 7×24 开机**且可能同时处理内网其他任务）。玩客云与 186 测试服均已实测内网直通 `/health`。
- **全栈工程红线**：所有新增/修改源码文件严格 ≤ 500 行；优先复用 [docs/reusable_modules_guide.md](file:///e:/code/DinoRoar/docs/reusable_modules_guide.md)；Web 端严禁原生 `alert/confirm/prompt`；Android 端严格遵循 ADR-0003 三层存储、安全锁屏防御及 `ui/common/voice/` 语音灵动岛同窗防 IME 遮挡规范。

## Goals / Non-Goals

**Goals:**
- 建立物理隔离的 `dinoroar_ai.db` 数据库引擎与独立数字主键表（`10001`~`16001`），与 `dinoroar.db` 写锁零干扰、支持独立清空重建。
- 构建适配非 7×24 开机内网主机的持久化单并发异步任务队列（提交即探 + 定时巡检 + 休眠等待 + 冷却间隔 + 高低优先级插队）。
- 通过单次 Qwen4 结构化 JSON 推理同时生成写作批改卡、十维作文素材档案（含 FTS5 索引）与好词好句，降低 2080Ti 算力消耗。
- 交付零隐私泄露的 Web Admin「AI 写作助手」配置页与脱敏运维简易看板。
- 分阶段交付孩子端完整体验（阶段一后端 + Admin + Android 孩子端；阶段二孩子端 Web），实现写后双通道通知、仔细阅读防刷蛋能量奖励、单篇弹窗确认补跑与语音/文字作文命题淘金检索。

**Non-Goals:**
- 不引入 PostgreSQL、MySQL、Redis、Celery 或外部向量数据库（避免撑爆玩客云内存与运维复杂度）。
- 不允许 AI 写回或覆盖 `dinoroar.db` 中 `logs` 表任何原文内容；不构建 APP 内写作文/强制订正流程。
- 不依赖公网 FCM/厂商推送；不分析视频/音频附件；不触碰 Admin 管理数据与手账商城商品。

## Decisions

### 1. 双 SQLite 物理分库引擎与跨库事务协调
- **方案**：新增 `backend/app/ai_database.py`（独立 `AIBase`、`ai_engine`、`AISessionLocal`，指向 `data_dir/dinoroar_ai.db`，同样开启 `WAL`、`busy_timeout=5000`、`synchronous=NORMAL`）。应用启动在 `main.py` `lifespan` 中初始化表结构、`ai_service_configs (id=1)` 默认配置、独立数字主键序列锚点（`10001`~`16001`）以及 SQLite `FTS5` 虚拟表 `ai_essay_materials_fts`。
- **跨库协调**：
  - `services/log_service.py` 在日记同步提交后，按白名单检查与 `sha256(title + content + own_thoughts)` 指纹比对，调用 `ai/task_queue.py` 异步入队并触发调度器即时唤醒；日记删除时同步清理 `dinoroar_ai.db` 关联记录。
  - 仔细阅读领蛋能量：先在 `dinoroar.db` 中复用 `EnergyEngineService.apply_transaction`（新增事件类型 `AI_FEEDBACK_READ`，传入确定性 `request_uuid = f"ai_read:{user_id}:{log_uuid}"` 保证终身幂等），扣账/入账成功后再更新 `dinoroar_ai.db` 中 `ai_diary_feedbacks.reward_claimed = True`。
- **备选方案与取舍**：单库合表可利用外键级联，但后台批量补跑与高频状态更新会和主库争写锁，且 AI 派生数据污染家庭核心备份，故选用物理双库。

### 2. 后端模块化拆分边界（确保单文件 ≤ 500 行）
将 AI 后端按职责拆为细粒度包，避免单文件膨胀：
- `backend/app/ai_database.py`（~90 行）：`dinoroar_ai.db` 引擎、WAL 配置、FTS5 初始化与独立主键号段播种。
- `backend/app/models_ai.py`（~260 行）：8 张 AI 专属 ORM 表定义（`AiServiceConfig`、`AiUserPolicy`、`AiTask`、`AiDiaryFeedback`、`AiEssayMaterial`、`AiGoldenPhrase`、`AiNotification`、`AiRunMetric`）。
- `backend/app/schemas/ai.py`（~220 行，并在 `schemas/__init__.py` 聚合导出）：Admin 配置、脱敏看板、批改卡、素材检索、好词好句与通知 Pydantic DTO。
- `backend/app/services/ai/` 分域服务包（每个文件 150~350 行）：
  - `config_service.py`：配置读写、API Key 脱敏掩码与白名单策略管理；
  - `gateway.py`：OpenAI 兼容 HTTP 客户端（`httpx.AsyncClient`）、`/health` 探活、可选图片缩略压缩编码、`max_tokens` 思考截断检测与连通性自检；
  - `prompts.py`：4 档成长式批改风格提示词模板、单次双档案 JSON Schema 约束与作文命题精排/提纲提示词；
  - `task_queue.py`：文字指纹计算、高低优先级入队、单篇手动补跑、历史静默补跑批次入队与暂停；
  - `worker.py`：后台单并发 `asyncio` 调度器（`asyncio.Event` 提交即唤醒 + 定时巡检 + 主机关机静默休眠 + 常规/历史独立冷却间隔 + 脱敏指标落盘）；
  - `analyzer.py`：拉取日记完整上下文（含 `own_thoughts`、心情、人物）、调用 `gateway`、容错解析双档案 JSON 并原子写入批改卡/十维素材/FTS5/好词好句/通知；
  - `material_search.py`：作文命题检索（FTS5 + 十维评分/情绪弧线初筛 → 在线 Qwen4 精排与提纲生成；主机关机时自动降级本地候选列表）；
  - `reward_service.py`：仔细阅读领奖校验（白名单、单篇幂等、每日上限）与跨库调用 `EnergyEngineService`；
  - `metrics_service.py`：纯脱敏运维简易看板聚合（总数、覆盖率、平均/P95/近期耗时、Token、截断告警、阅读率、检索频次）。
- `backend/app/routers/admin_ai.py`（~220 行）：统一 `Depends(get_current_admin)` 鉴权，提供配置、测试连通、白名单、历史补跑控制与脱敏看板路由。
- `backend/app/routers/ai_child.py`（~240 行）：统一 `Depends(get_current_user)` 鉴权，提供孩子端能力开关探知、单篇批改卡、单篇手动补跑、通知列表与拉取、仔细阅读领奖、好词好句本与作文命题淘金检索路由。

### 3. Web Admin 模块化拆分与组件复用（单文件 ≤ 500 行）
- 导航注册：在 `frontend/src/constants/navMenu.ts` 新增「AI 写作助手」入口，路由指向 `/admin/ai`。
- 接口层：`frontend/src/api/aiAdmin.ts`（复用 `api/client.ts` 单次错误 Toast 拦截器）。
- 视图与组件拆分（`frontend/src/views/ai/`，单文件均 ≤ 350 行）：
  - `AiAssistantView.vue`：轻量 Tab/区块编排容器（复用语义化主题令牌，兼容全量 16 套亮暗主题）；
  - `components/AiMetricsDashboardCard.vue`：脱敏 AI 运维简易看板（含耗时趋势纯 SVG 折线、Token 与截断告警灯、在线状态与互动率）；
  - `components/AiConnectionCard.vue`：总开关、Base URL、API Key 脱敏编辑、Model ID、一键连通测试与图片分析开关；
  - `components/AiPolicyStyleCard.vue`：写作伙伴名称（`companion_name`，默认“小恐龙”）、适用孩子账号白名单勾选、4 档成长批改风格（含口吻预览与单账号覆盖）及阅读蛋能量规则；
  - `components/AiScheduleBackfillCard.vue`：「任务调度与限流策略」参数表单 + 历史老日记低优先级静默补跑控制台（触发前调用 `showConfirm()` 二次确认，严禁原生 `window.confirm`）。

### 4. Android 孩子端架构、通知闭环与语音灵动岛同窗防遮挡
- **三层存储与数据层**（遵循 ADR-0003）：
  - Room 新增 L3 会话缓存实体 `AiFeedbackEntity`、`AiGoldenPhraseEntity`、`AiNotificationEntity`（随 `clearAllTables()` 退登/换号自动清）；
  - 新增 `network/AiDtos.kt`、`data/repository/AiRepository.kt`、`data/worker/AiNotificationWorker.kt`（`WorkManager` 周期拉取）与 `ui/common/AiLocalNotifier.kt`（管理 `NotificationChannel`、`POST_NOTIFICATIONS` 权限与通知点击 DeepLink，严格经过 `MainActivity` 恐龙锁屏防御）。
  - **两级拉取策略**：日记同步成功后触发 10 分钟窗口内的轻量短间隔轮询（如 5s → 10s → 20s 渐进退避，检测到通知立即弹窗并停止），常态段由 `WorkManager` 周期拉取 + APP 切前台同步兜底。
- **UI 页面与复用拆分**（单文件 ≤ 450 行，复杂页面参照 `LogCreateUiContracts.kt` 聚合 `@Stable` 状态体）：
  - `ui/diary/components/AiFeedbackSection.kt`：挂载于 `LogDetailScreen.kt` 底部，展示只读批改卡、正向亮点徽章、精妙修正对照、深度探讨与「请 AI 帮我看看」单篇补跑按钮（复用自定义确认弹窗）；内置阅读计时器（前台可见且滚动触底 ≥ 配置秒数触发联网领奖）。
  - `ui/ai/AiNotificationSheet.kt`：APP 内部通知板块（首页顶栏未读红点入口，点击跳转对应日记批改卡；纯浏览态**不展示**语音灵动岛）。
  - `ui/ai/GoldenPhrasesScreen.kt` & `ui/ai/EssayMaterialSearchScreen.kt`（及 `AiSearchViewModel.kt`）：
    - **语音灵动岛与 IME 防遮挡方案**：两个页面的搜索/作文命题输入框统一置于同窗 `Box` 根容器内，使用 `rememberSingleFieldVoiceController` + `BoxScope.DinoVoiceIslandOverlay(visible = isSearchInputActive, isSearchField = true)`（复用 `LocalSttCoordinator`）；输入框容器叠加 `.navigationBarsPadding().imePadding()`，仅当用户进入检索页/聚焦搜索框时动态浮现语音胶囊，退出或收起输入态立即隐藏并调用 `cancelSession()`；下方 `LazyColumn` 结果列表强制预留 `contentPadding = PaddingValues(bottom = 96.dp)` 避让语音胶囊与底部栏。
- **Android 中文对接文档**：同步撰写 `docs/android/AI写作助手与作文素材检索对接指南.md`。

### 5. 孩子端 Web（阶段二）
- 复刻 Android 核心能力：在 `diary_detail.html` / `diary_detail.js` 增量挂载只读批改卡与单篇自定义确认弹窗补跑（遵循 `mousedown + click` 防拖拽误触 + `Escape` 关闭，严禁原生 `confirm/alert`）；新增大屏友好的作文命题淘金检索与好词好句页面（独立 JS/CSS 均 ≤ 500 行）。

## Risks / Trade-offs

- **[Risk] Qwen4 默认开启深度思考消耗全部 `max_tokens` 导致正文为空** → **Mitigation**: 默认 `max_tokens = 2048`（Admin 可调至 `4096`），解析层显式识别 `content == ""` 且存在 `reasoning_content` 的截断响应，记录运维看板告警并避免脏数据覆盖有效批改卡。
- **[Risk] 2080Ti 主机同时运行内网其他 AI 任务导致单次请求超时或排队变慢** → **Mitigation**: 后端队列严格单并发（`concurrency = 1`）+ 常规/历史独立冷却间隔 + 可配置长超时（默认 120 秒）；建议在 Strata `run-qwen4.json` 中通过 `api_keys` 具名块给 DinoRoar 单独配 `"max_concurrent": 1`。
- **[Risk] Android 厂商后台省电策略延迟 `WorkManager` 常态段拉取** → **Mitigation**: 写完日记提交后的“即时段”在前台/短窗口内快速探测确保 4.30 在线时秒级出通知；4.30 离线数小时后开机场景通过 `WorkManager` + 每次打开 APP 同步双保险，并由 APP 内部通知板块红点兜底。
- **[Risk] 跨库（`dinoroar.db` 与 `dinoroar_ai.db`）删日记或发奖极端崩溃导致短暂状态不一致** → **Mitigation**: 蛋能量发奖依赖 `EggEnergyTransaction.request_uuid` 唯一索引保证绝不重复发奖；删除日记清理失败时后台巡检可按孤儿 `log_uuid` 定期校验自愈。

## Migration Plan

1. **零停机平滑升级**：`dinoroar_ai.db` 为全新独立数据库文件，升级后端镜像启动时在 `/workspace/data/` 自动初始化建表、FTS5 索引与默认配置（默认 AI 总开关关闭、白名单为空，对现有日记与商城零影响）。
2. **主库增量播种**：`dinoroar.db` 仅在 `egg_energy_event_types` 幂等播种一条新事件字典 `AI_FEEDBACK_READ`（不改动任何现有表结构与历史流水）。
3. **Android Room 升级**：提供标准 Room `Migration` 新增 L3 AI 缓存表（不破坏现有离线日记与草稿数据）。
4. **回滚策略**：若需彻底停用或回滚 AI 模块，在 Admin 关闭总开关或直接移除 `dinoroar_ai.db` 即可，核心主库 `dinoroar.db` 零污染、零损失。


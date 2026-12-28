## 1. 阶段一：后端 AI 专属库（dinoroar_ai.db）与核心网关/队列底座

- [x] 1.1 新增 `backend/app/ai_database.py` 与 `backend/app/models_ai.py`，建立独立 WAL 连接池、8 张独立数字主键表（`10001`~`16001` 与单例 `id=1`）、`ai_essay_materials_fts` 全文虚拟表及默认配置初始化，并通过单元测试验证与 `dinoroar.db` 物理隔离及建表幂等性
- [x] 1.2 在 `backend/app/services/system_init.py` 幂等播种蛋能量事件类型 `AI_FEEDBACK_READ`（关联日记目标类型），并编写单元测试验证重复启动不产生重复记录
- [x] 1.3 新增 `backend/app/schemas/ai.py` 并在 `backend/app/schemas/__init__.py` 聚合导出，定义 Admin 配置、API Key 脱敏、账号白名单、脱敏运维看板、写作批改卡、十维素材档案、好词好句、通知与作文检索 Pydantic 模型，运行 `pytest` 验证序列化与字段校验
- [x] 1.4 新增 `backend/app/services/ai/config_service.py` 与 `backend/app/services/ai/gateway.py`，实现 OpenAI 兼容内网 Qwen4 客户端、`/health` 探活、API Key 脱敏掩码、可选图片压缩开关、`max_tokens` 思考截断识别与一键连通性自检，编写 Mock HTTP 单元测试覆盖 200/401/离线/思考截断场景
- [x] 1.5 新增 `backend/app/services/ai/prompts.py`、`task_queue.py` 与 `worker.py`，实现 4 档成长式批改风格提示词、纯文字内容指纹（SHA-256）计算、高低优先级任务入队、提交即唤醒（`asyncio.Event`）+ 定时巡检 + 关机休眠等待（不消耗重试次数）+ 严格单并发与冷却间隔调度，并在 `backend/app/main.py` `lifespan` 挂载启停，编写单元测试验证休眠恢复、高优插队与冷却逻辑

## 2. 阶段二：后端 AI 双档案分析、作文检索、阅读发奖与全量 API

- [x] 2.1 新增 `backend/app/services/ai/analyzer.py`，拉取日记完整文字上下文（含 `own_thoughts` 私密悄悄话、心情恐龙、关联人物），通过单次模型调用原子落盘写作批改卡（`ai_diary_feedbacks`）、十维含金量作文素材档案（`ai_essay_materials` + FTS5）、好词好句（`ai_golden_phrases`）、通知记录（`ai_notifications`，历史静默补跑不生成推送通知）与脱敏指标（`ai_run_metrics`），并编写单元测试验证原文绝对不被修改
- [x] 2.2 新增 `backend/app/services/ai/material_search.py`，实现基于十维评分/情绪弧线/题材标签与 FTS5 初筛 + 在线 Qwen4 精排输出选材理由、段落分工、跳过流水账建议与写作提纲，并在 AI 主机关机时自动降级返回本地基础候选清单，编写在线与降级双路径单元测试
- [x] 2.3 新增 `backend/app/services/ai/reward_service.py` 与 `metrics_service.py`，实现仔细阅读领蛋能量校验（复用 `EnergyEngineService.apply_transaction` + `request_uuid` 终身幂等 + 每日上限）与纯脱敏运维看板聚合（已分析数、覆盖率、平均/P95/近期耗时、Token、截断告警、阅读率、检索频次，断言零日记正文泄露），并通过单元测试验证
- [x] 2.4 在 `backend/app/services/log_service.py` 挂载白名单+文字指纹异步入队钩子（确认贴纸/画布/多媒体附件变更不触发入队）与删日记跨库同步清理钩子，新增 `backend/app/routers/admin_ai.py`（统一 `Depends(get_current_admin)`）与 `backend/app/routers/ai_child.py`（统一 `Depends(get_current_user)`）并在 `main.py` 注册，运行后端完整 `pytest` 套件验证权限隔离与端到端 API 行为

## 3. 阶段三：Web Admin「AI 写作助手」配置页与脱敏运维看板（Vue 3）

- [x] 3.1 新增 `frontend/src/api/aiAdmin.ts`，并在 `frontend/src/constants/navMenu.ts` 与前端路由表注册 `/admin/ai`「AI 写作助手」入口，验证路由激活与 16 套亮暗主题侧边栏高亮一致
- [x] 3.2 拆分实现 `frontend/src/views/ai/AiAssistantView.vue` 及 4 张子卡片组件（`AiMetricsDashboardCard.vue` 含纯 SVG 耗时趋势图、`AiConnectionCard.vue` 含一键连通测试、`AiPolicyStyleCard.vue` 含账号白名单/4 档风格预览/阅读奖励、`AiScheduleBackfillCard.vue` 含「任务调度与限流策略」与历史低优补跑控制台），全部弹窗复用 `BaseModal.vue`/`showConfirm()`/`showToast()` 且单文件严格 ≤ 500 行
- [x] 3.3 在 `frontend/` 执行 `npm run type-check`（或 `vue-tsc`）与 `npm run build` 验证构建产物同步至 `backend/app/static/dist/` 零报错，并通过 `deploy_186.py` 或本地联调验证管理端配置保存、脱敏回显、连通自检与看板渲染正常

## 4. 阶段四：Android 孩子端数据层、L3 缓存与双通道通知底座

- [x] 4.1 撰写中文对接文档 `docs/android/AI写作助手与作文素材检索对接指南.md`，明确接口契约、零转换字段、Room L3 缓存、两级拉取策略与语音灵动岛接入规范
- [x] 4.2 新增 `network/AiDtos.kt`、扩展 `DinoApiService.kt`、新增 Room L3 AI 缓存表（`AiFeedbackEntity`、`AiGoldenPhraseEntity`、`AiNotificationEntity` 及对应 DAO 与 DB Migration）与 `data/repository/AiRepository.kt`，验证退登/换号/切服时随 `clearAllTables()` 全清
- [x] 4.3 在 `AndroidManifest.xml` 声明 `POST_NOTIFICATIONS` 权限，新增 `ui/common/AiLocalNotifier.kt` 与 `data/worker/AiNotificationWorker.kt`，实现写日记同步成功后的“即时段（短窗口渐进轮询）+ 常态段（`WorkManager` 周期拉取与前台同步）”双通道通知送达，且点击系统通知唤醒 APP 时严格受恐龙锁屏保护，运行 `.\gradlew.bat testDebugUnitTest` 验证核心仓储与轮询状态机

## 5. 阶段五：Android 孩子端 UI 与语音灵动岛作文检索

- [x] 5.1 新增 `ui/diary/components/AiFeedbackSection.kt` 并挂载至 `LogDetailScreen.kt`（确保原文件均 ≤ 500 行），动态读取服务端 `companion_name`（默认“小恐龙”，孩子端严禁出现生硬“AI”字样），实现只读伙伴建议卡（「小恐龙的建议」）、正向亮点徽章、精妙修正对照、思想/故事深度探讨、「请小恐龙看看」单篇手动补跑自定义确认弹窗，以及前台停留满配置秒数 + 滚动触底自动联网触发仔细阅读蛋能量奖励（断网拦截并温和提示）
- [x] 5.2 新增 `ui/ai/AiNotificationSheet.kt`（APP 内部通知板块与首页未读红点入口，常规浏览态隐藏语音灵动岛）与 `ui/ai/GoldenPhrasesScreen.kt`（好词好句本，搜索框按需接入语音灵动岛并支持一键跳原日记）
- [x] 5.3 新增 `ui/ai/EssayMaterialSearchScreen.kt` 与 `AiSearchViewModel.kt`，实现作文命题淘金检索与提纲展示（支持主机关机降级基础标签筛选）；严格按规范在同窗根容器接入 `DinoVoiceIslandOverlay(visible = isSearchInputActive, isSearchField = true)` + `.navigationBarsPadding().imePadding()` 及底部留白 `≥ 84.dp`，离开输入上下文调用 `cancelSession()` 隐藏
- [x] 5.4 执行 `scripts/build_apk.bat`（或 `android/.\gradlew.bat assembleDebug`）完成 Android 全量编译打包，确认 `app-debug.apk` 构建成功无报错

## 6. 阶段六：孩子端 Web 补齐、500 行门禁扫描与底座文档收口

- [x] 6.1 扩展孩子端 Web 日记详情页（`diary_detail.html` / `diary_detail.js`）增加只读写作批改卡与单篇补跑自定义确认弹窗（遵循 `mousedown + click` 防误触与 `Escape` 关闭，严禁原生 `alert/confirm`），新增孩子端 Web「好词好句本」与大屏「作文命题淘金检索」页面及模块化 JS/CSS（单文件均 ≤ 500 行）
- [x] 6.2 对本次新增与改动的全部后端、前端、孩子端 Web、Android 源码执行物理行数扫描，确认所有在用手写源码文件均严格 ≤ 500 行且无遗留死代码或明文密钥
- [x] 6.3 同步更新 `docs/reusable_modules_guide.md` 登记新增可复用后端 AI 服务、前端组件与 Android 通知/AI 仓储模块，并运行全量后端测试、前端构建与 Android 编译做最终回归验证


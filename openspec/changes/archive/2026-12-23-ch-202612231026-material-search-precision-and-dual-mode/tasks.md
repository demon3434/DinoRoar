# Tasks

## 1. 后端数据模型平滑迁移、受控标签词典与扩展词库（空间换时间）

- [x] 1.1 在 `backend/app/models_ai.py` 的 `AiEssayMaterial` 中新增 `search_keywords_json`、`scenes_json`、`characters_json`、`writing_points_json` 与 `index_version`（默认 `1`），并在 `backend/app/ai_database.py` 的 `init_ai_database()` 中新增 `_ensure_ai_schema_migrations(conn)`（基于 `PRAGMA table_info` 幂等 `ALTER TABLE ADD COLUMN`）及更新 `upsert_material_fts()`；验证：编写并在 pytest 中通过“存量旧版 `dinoroar_ai.db` 重复启动平滑加列且保留旧数据”测试。
- [x] 1.2 新建 `backend/app/services/ai/material_taxonomy.py`（严格 ≤ 500 行），封装前台受控标准情绪弧线/题材大类枚举与归一化映射、儿童高频同义词双向词典（覆盖“疲劳↔累/疲惫/筋疲力尽/困/辛苦/累坏了/没力气”等词群）、轻量中文切词器（停用词过滤 + 2~3 字词元）以及多字段加权相关性评分器（有查询词强制 `relevance_score > 0` 硬门槛）；验证：编写单元测试覆盖切词、同义词扩展、受控标签归一化与零命中淘汰。
- [x] 1.3 更新 `backend/app/services/ai/prompts.py` 与 `backend/app/services/ai/analyzer.py`（严格 ≤ 500 行，辅助逻辑下沉 `material_taxonomy.py`），在单次双档案调用中约束受控主标签、提取 `search_keywords`/`scenes`/`characters`/`writing_points` 并写入 `index_version = 2`，同时更新 `build_material_search_messages` 明确允许大模型返回空 `matches: []` 禁止硬凑；验证：运行 `backend/tests/test_ai_companion_core.py` 并新增扩展词库入库与 `index_version = 2` 断言测试通过。

## 2. 后端两段式精准检索、探活短缓存、并发锁与旧索引静默补跑

- [x] 2.1 修改 `backend/app/services/ai/gateway.py` 与 `backend/app/services/ai/worker.py`，新增进程内短期健康态缓存 `probe_health_cached(base_url, ttl_seconds=15.0, timeout=1.2, force_refresh=False)` 与 `record_health_snapshot(...)`，并让后台 `worker` 每次探活刷新共享缓存；验证：单元测试验证缓存命中时不重复发起 HTTP 请求、`force_refresh=true` 强制重新探活且超时 ≤ 1.5s。
- [x] 2.2 更新 `backend/app/schemas/ai.py` 与 `backend/app/routers/ai_child.py`，在 `GET /api/ai/status` 支持 `refresh_host: bool = False` 并返回 `ai_search_available`、`host_online`、`host_loaded`、`ai_unavailable_hint`（动态使用 `companion_name`，严禁暴露“AI”字样）；在 `AiMaterialSearchRequest`/`Response` 新增 `mode`（`"local" | "ai"`）、`search_mode`、`matched_terms` 与线路状态字段，允许 `query` 为空但至少提供关键词或受控主标签之一；验证：接口单测验证缺省与显式入参均正常校验且返回符合契约。
- [x] 2.3 重构 `backend/app/services/ai/material_search.py` 实现两段式检索：`mode="local"` 完全跳过 `probe_health` 并融合 `AiEssayMaterial`（主标签/扩展词库/梗概/细节）与主库未删除 `Log` 原文（标题/去贴纸正文/私密悄悄话），严格零命中淘汰；`mode="ai"` 增加单用户内存并发互斥防重锁，且删除空返回时强行回填无关 `local_top` 的兜底；验证：pytest 专项用例覆盖“搜疲劳命中原文含累的老日记”、“零命中返回空不吐三花小猫”、“纯受控主标签浏览”、“LLM 返回空匹配不回填”与“并发深度请求互斥拦截”。
- [x] 2.4 扩展 `backend/app/services/ai/task_queue.py`、`backend/app/schemas/ai.py` 与 `backend/app/routers/admin_ai.py`，在 `BackfillScope` 新增 `outdated_index` 范围（仅低优先级静默入队 `index_version < 2` 或缺素材记录的已分析老日记）；验证：pytest 用例验证 `outdated_index` 只入队旧索引老日记、不生成 `ai_notifications`，且已领奖日记重跑覆盖后仍保留 `reward_claimed=True` 与主账本 `ai_read:{user_id}:{log_uuid}` 幂等锁不二次发奖。
- [x] 2.5 更新 `docs/reusable_modules_guide.md` 登记新增 `material_taxonomy.py` 及 `gateway.py` / `material_search.py` 扩展导出 API，并同步更新 `docs/android/AI写作助手与作文素材检索对接指南.md`（中文对接说明）。验证：检查文档路径、字段名与后端 schema 100% 一致。

## 3. Android 端菜单配色统一、纯图标双按钮、语音灵动岛常驻修复与组件拆分

- [x] 3.1 更新 `android/app/src/main/java/com/example/dinoroar/ui/main/components/MainDrawerContent.kt`：将「🔍 作文素材淘金」改为「🔍 素材淘金」，将「素材淘金」与「✨ 好词好句本」未选中文字色统一为 `appColors.textSecondary`，并补齐两项间 `Spacer(8.dp)`；验证：检查文件 diff 与行数 ≤ 500，无残留黄色/绿色硬编码。
- [x] 3.2 更新 `AiDtos.kt`、`CompanionApiService.kt`、`AiRepository.kt` 与 `AiSearchViewModel.kt`：零转换同步新增状态与检索字段，支持 `refreshStatus(refreshHost)`、协程互斥防重入、`activeSearchMode`（双按钮锁定与按钮级 loading）、`lastSearchMode`（结果渠道徽标），允许仅勾选受控主标签查询，并将 `EMOTION_OPTIONS`/`THEME_OPTIONS` 与后端受控枚举对齐；验证：新增或更新 ViewModel 单元测试验证防连点、离线禁用、纯标签查询与状态刷新逻辑。
- [x] 3.3 拆分新建 `android/app/src/main/java/com/example/dinoroar/ui/ai/components/MaterialSearchComponents.kt` 并重构瘦身 `EssayMaterialSearchScreen.kt`（两文件均 ≤ 500 行）：标题改为 `🔍 ${companionName}素材淘金`（去亮黄配色）+ 顶部可点击刷新线路状态图标；文本框下方并排放置纯组合图标双按钮（左「放大镜+字典」、右「放大镜+机器人」，无文字、配 `contentDescription`、深度不可用时置灰并展示温和提示、任一查询中双按钮同时锁定）；可折叠受控主标签行；结果区顶部渠道图标徽标与命中词标签；修复 `DinoVoiceIslandOverlay(controller = voiceController, visible = true)` 常驻可见（配合同窗 `.navigationBarsPadding().imePadding()` 与列表 `bottom = 96.dp` 留白防遮挡）；验证：运行 `android` 单元测试并确认 `.\gradlew.bat testDebugUnitTest` 通过。
- [x] 3.4 同步更新根目录 `AGENTS.md` 中的「Android 文本输入语音灵动岛默认接入与 IME 防遮挡约定」，补充“包含常驻自然语言搜索/输入文本框的页面，浏览态与结果态须保持语音灵动岛常驻可见，严禁因搜索完成失焦而隐藏”条款；验证：核查条款措辞清晰准确且与既有无常驻框按需显隐规则无冲突。

## 4. 孩子端 Web 与 Vue 3 管理端同步改造

- [x] 4.1 修改 `backend/app/templates/base.html` 侧边栏为「素材淘金」，更新 `backend/app/static/js/shared/companion_nav.js`（如需支持 `forceRefresh` 参数透传）；新建 `backend/app/static/css/companion_materials.css`（确保 `companion.css` 不超过 500 行），并重构 `backend/app/templates/companion_materials.html` 与 `backend/app/static/js/companion_materials.js`：统一「素材淘金」标题、对齐受控主标签下拉、文本框下方布置无文字 SVG 组合图标双按钮（「放大镜+字典」与「放大镜+机器人」，配 `title`/`aria-label`）、线路状态置灰与温和提示、点击状态灯重探、防连点锁、结果顶部渠道图标徽标与命中词展示；验证：更新并运行 `backend/tests/test_ai_child_web_pages.py` 断言模板文案、无原生弹窗与新静态资源引入正确。
- [x] 4.2 修改 `frontend/src/api/aiAdmin.ts` 与 `frontend/src/views/ai/components/AiScheduleBackfillCard.vue`：扩展 `BackfillScope` 增加 `'outdated_index'`（「补齐/升级旧素材检索词库」），并在 `showConfirm` 自定义确认弹窗中明确说明不弹孩子历史通知、不重复发放阅读蛋能量；验证：在 `frontend/` 下执行 `npm run build` 零报错通过。

## 5. 全栈集成校验与代码健康门禁

- [x] 5.1 运行完整后端 AI 相关测试集（`test_ai_companion_core.py`、`test_ai_companion_e2e.py`、`test_ai_child_web_pages.py` 及新增测试），验证 100% 通过。
- [x] 5.2 运行三端 500 行单文件行数扫描与引用死代码检查（覆盖本次所有新增与修改的 `.py`、`.vue`、`.ts`、`.js`、`.css`、`.html`、`.kt` 文件），确认均严格 ≤ 500 行且无遗留孤儿代码或孩子端生硬“AI”字样。

## 6. 186 测试服部署与 Android Release APK 打包

- [x] 6.1 执行标准部署命令 `.\venv\Scripts\python.exe deploy_186.py` 将后端、孩子端 Web 与 Vue 3 管理端部署至 186 测试服务器（严禁推送阿里云镜像仓库）；验证：检查容器启动日志平滑迁移 `dinoroar_ai.db` 成功、`GET http://192.168.7.186:8081/api/health` 正常、且对 `/api/ai/status` 与 `/api/ai/materials/search`（`mode="local"` 搜“疲劳”与不存在乱码词）实测返回正确。
- [x] 6.2 在 `android/app/build.gradle.kts` 中递增版本（`versionCode`: `35` → `36`，`versionName`: `"1.4.4"` → `"1.4.5"`），执行 `scripts\build_apk.bat release` 生成 Release APK；验证：确认 `android/app/build/outputs/apk/release/app-arm64-v8a-release.apk` 产物存在且体积正常，并向用户输出完整验收与安装路径说明。

## Workflow follow-up

- 在 186 实机与手机端完成验收确认后，执行 `/opsx-archive` 归档本变更并同步主规格。
<!--  -->
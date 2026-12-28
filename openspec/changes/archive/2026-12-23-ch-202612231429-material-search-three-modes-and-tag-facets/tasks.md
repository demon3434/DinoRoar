# Tasks

## 1. 后端动态分面聚合、未分析原文兜底与三模式检索重构

- [x] 1.1 在 `backend/app/schemas/ai.py` 扩展 `AiMaterialFacetItemDto`、`AiMaterialFacetsRequest`（含 5 维已选数组 `selected_emotion_arcs` / `selected_themes` / `selected_scenes` / `selected_characters` / `selected_keywords` 与 `max_keywords: 1..500` 默认 `300`）、`AiMaterialFacetsResponse`（含 5 组列表、`total_tag_count` 与 `total_keywords_count`）以及 `AiMaterialSearchRequest`（`query` 放宽至 `600`、`search_kind`、5 维多标签数组、`include_facets`）和 `AiMaterialSearchResponse` / `AiMaterialMatchItemDto`（`source_type`、`excerpt`、`raw_match_count`、`facets`），保持向后兼容旧 `mode` 与单标签字段；验证：Schema 校验与既有测试无回归。
- [x] 1.2 新建 `backend/app/services/ai/material_facets.py`（严格 ≤ 500 行），实现基于当前用户未删除日记关联素材的 5 维真实标签聚合（`emotion_arcs` / `themes` / `scenes` / `characters` / `keywords` 单篇去重计数、剔除跨组重复词、过滤 `count >= 1`）、多选交集 `matched_count` 联动重算、`max_keywords` 上限 `500` 及 `tag_query` 行内过滤；验证：在 pytest 中新增用例覆盖 5 维过滤、交集零项标记、空档案与停用历史账号场景。
- [x] 1.3 新建 `backend/app/services/ai/material_raw_search.py`（严格 ≤ 500 行），实现 `keyword` 模式下未分析未删除日记原文兜底检索（轻量 5 列投影、最多扫描最近 500 篇、复用 `extract_search_terms` 与同义词严格零命中淘汰、生成 `60~90` 字命中摘要 `excerpt`、`source_type="raw_diary"`）；验证：pytest 单测验证未分析新日记可命中并带摘要、零命中不返回无关日记。
- [x] 1.4 重构瘦身 `backend/app/services/ai/material_search.py`（≤ 400 行）并在 `backend/app/routers/ai_child.py` 注册 `POST /api/ai/materials/facets`：实现 `search_kind="tags" | "keyword" | "prompt"` 分流（`tags` 支持 5 维交集筛选并跳过探活、可选附带联动 `facets`；`keyword` 合并已分析与 `raw_diary`；`prompt` 600 字长段候选池融合词元命中与含金量/多样性补足 15 篇交给大模型，保留并发锁与白名单拦截）；验证：运行新增三模式端到端测试 `backend/tests/test_ai_material_three_modes.py` 并确认通过。
- [x] 1.5 同步更新 `docs/reusable_modules_guide.md`（登记 `material_facets.py` 与 `material_raw_search.py`）与 `docs/android/AI写作助手与作文素材检索对接指南.md`（补充 `/api/ai/materials/facets` 5 维契约与三模式说明）；验证：文档字段名与 `schemas/ai.py` 100% 一致。

## 2. 孩子端 Web 三模式重构与静态门禁

- [x] 2.1 新建 `backend/app/static/js/companion_materials_tags.js`（≤ 320 行）并重构 `companion_materials.html`、`companion_materials.css` 与 `companion_materials.js`（均严格 ≤ 500 行，清理旧双图标按钮与静态情绪/题材下拉框及冗余 CSS）：实现「🏷️ 按标签找 / 🔎 搜关键词 / 🦕 作文要求」三 Tab 切换、紧凑高频标签条 +「全部标签 (N)」全量标签定位弹层（5 维分组、热门/A~Z 字母排序与快跳条、关键词秒滤、多选交集联动、一键清除，且严格使用 `mousedown+click` 防拖拽误触与 `Escape` LIFO 关闭）、纯关键词速查（区分「原文命中」卡片与摘要）、600 字多行作文要求框（离线/停用温和引导与一键切回快捷按钮），保留主机状态图标与底部耗时/篇数悬浮气泡；验证：更新 `backend/tests/test_ai_child_web_pages.py` 将新 JS 加入零原生弹窗、防误触与零“AI”字样门禁并断言三模式 DOM 结构，运行 pytest 全部通过。

## 3. Android 端三模式拆分重构与语音灵动岛差异化适配

- [x] 3.1 更新 `network/AiDtos.kt`、`network/CompanionApiService.kt` 与 `data/repository/AiRepository.kt`：零转换新增 5 维分面与三模式 DTO 及 `fetchMaterialFacets(...)` 接口方法（确保单文件 ≤ 500 行）；验证：在 `AiCompanionDataLayerTest.kt` 新增 Facets 与 `raw_diary` 反序列化单测并通过。
- [x] 3.2 重构 `ui/ai/AiSearchViewModel.kt`（≤ 460 行）：管理 `activeTab`（`TAGS` / `KEYWORD` / `PROMPT`）、5 维分面与已选多标签集合、全量标签抽屉状态（`isTagBrowserOpen` / `tagSortMode` 热门或 A~Z / `tagCategoryFilter` / `tagFilterQuery`）、关键词与 600 字命题要求草稿独立保存、点击标签即查并联动刷新分面、各模式独立防重入锁与底部耗时/篇数悬浮气泡（有原文命中时展示 `含 Y 篇原文命中`）；验证：新增 ViewModel 单测覆盖三模式切换状态保留、5 维多选标签交集清空与防连点。
- [x] 3.3 拆分新建 `ui/ai/components/MaterialTagFilterPane.kt`（≤ 200 行）、`ui/ai/components/MaterialTagBrowserSheet.kt`（≤ 320 行，复用 `VoiceEnabledBottomSheetOverlay` 同窗语音灵动岛 + `PinyinUtils.getAbbreviation` 拼音首字母秒滤 + 5 维分类 + 热门/A~Z 字母快捷跳转条 + 滚动区底留白 `≥ 88.dp`）、`MaterialKeywordSearchPane.kt` 与 `MaterialPromptSearchPane.kt`，瘦身 `MaterialSearchComponents.kt`（新增「📝 原文命中」卡片态，**删除**废弃的 `MaterialDualSearchButtons` 与 `MaterialFilterChipsRow` 零死代码），重构 `EssayMaterialSearchScreen.kt` 实现三 Tab 切换与差异化 `DinoVoiceIslandOverlay`（`TAGS` 主界面隐藏语音胶囊、打开 `MaterialTagBrowserSheet` 时经 `VoiceEnabledBottomSheetOverlay` 动态浮现且关闭即调 `cancelSession()`、`KEYWORD` 常驻去句号、`PROMPT` 常驻保留标点断句；同窗 `.navigationBarsPadding().imePadding()` 与主列表底距 `≥ 96.dp` 避让悬浮气泡）；验证：将全部新建组件加入 `test_ai_child_web_pages.py` 静态门禁并运行 `.\gradlew.bat testDebugUnitTest` 全部通过。

## 4. 全栈集成校验、186 部署与 Release 打包

- [x] 4.1 运行全部后端 AI 测试集（含新增三模式与静态门禁）并执行本轮所有新增/修改源码文件 500 行上限扫描及旧组件零引用死代码检查；验证：pytest 100% 通过、全部源码文件 ≤ 500 行、全仓无 `MaterialDualSearchButtons` / `MaterialFilterChipsRow` / `#materialEmotionSelect` 残留引用。
- [x] 4.2 递增 `android/app/build.gradle.kts` 版本号（`versionCode`: `38` → `39`，`versionName`: `"1.4.7"` → `"1.4.8"`），执行 `.\scripts\build_apk.bat release` 打包新版 Release APK 并执行 `.\venv\Scripts\python.exe deploy_186.py --skip-build` 增量部署至 186 测试服（严禁推送阿里云镜像仓库）；验证：APK 产物存在且体积正常、186 `/api/health` 返回 `healthy`、实测 `POST /api/ai/materials/facets` 与三种 `search_kind` 均返回正确结果。

## 5. 孩子端 Web 与 Android 全量体验对齐（除语音灵动岛外）

- [x] 5.1 新建共享工具 `backend/app/static/js/shared/pinyin_initials.js`（零依赖 `Intl.Collator` 单例 + 按字缓存）并登记至 `docs/reusable_modules_guide.md`；升级 `companion_materials_tags.js` 接入拼音首字母秒滤、消除首屏空态闪烁、弹层标题动态总标签数、热门排序已选置顶、A~Z 分组计数及弹层内一键清空；验证：单文件均 `≤ 500` 行，拼音首字母可命中中文标签且无原生弹窗。
- [x] 5.2 升级 `companion_materials.html`、`companion_materials.css` 与 `companion_materials.js`：动态主标题 `🔍 {companionName}素材淘金`、三 Tab 高对比统一选中态（兼容亮/暗 12 套 Web 主题）、新增 `TAG_SVG` 渠道图标区分「标签筛选 / 关键词速查 / 深度精选」、首屏静默拉取不弹干扰气泡、关键词与长段输入框一键清空、离线/停用一体化引导卡与提交中旋转加载指示器，并递增静态资源 `?v=` 版本号防缓存；验证：双端文案与视觉层级一致。
- [x] 5.3 升级 Web 命中卡片与「✨ 以上日记里的好词好句」卡片：命中卡片整卡可点击跳 `/diary/detail?uuid=...`（内部按钮防冒泡）、原文命中卡加琥珀边框与温和说明、评级徽标仅突出展示「💎 宝藏素材」与「📝 原文命中」、情绪+题材标签上限 5 个；好词好句卡片整卡直达原日记，复制后复用底部悬浮气泡提示（2 秒自动收起）；验证：卡片交互与 Android 端完全对齐。
- [x] 5.4 更新 `backend/tests/test_ai_child_web_pages.py` 将 `static/js/shared/pinyin_initials.js` 纳入零原生弹窗、防误触与零独立 `AI` 字样静态门禁并补充新 DOM/文案断言；运行全量后端 AI pytest 与本轮改动文件 500 行上限扫描；验证：pytest 100% 通过、全部源码文件 `≤ 500` 行。
- [x] 5.5 增量部署至 186 测试服（`.\venv\Scripts\python.exe deploy_186.py --skip-build`，严禁推送阿里云或部署玩客云），校验 `/api/health` 返回 `healthy`、`/companion/materials` 与 `pinyin_initials.js` 等静态资源均返回 `200` 且含新版标记。

## Workflow follow-up

- 在 186 测试服与手机实机完成双端三模式与 Web 对齐验收后，由用户决定是否推送阿里云多架构镜像部署玩客云，并执行 `/opsx-archive` 归档本变更。

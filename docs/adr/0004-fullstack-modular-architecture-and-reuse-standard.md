# 0004-全栈模块化架构、代码拆分解耦与高复用工程标准

本架构决策文档（ADR）总结并固化全仓重构变更 `ch-202612031553-refactor-codebase-architecture` 的实践成果，将 **Frontend（Vue 3 管理端）**、**Backend（Python FastAPI + 孩子端 Web）** 与 **Android（Kotlin / Jetpack Compose）** 三端的拆分解耦、单文件行数红线、高复用底座建设、反模式禁区与活文档维护机制确立为长期全局工程标准，确保后续迭代从第一行代码起即具备清晰边界与可复用性，避免重复造轮子与巨型文件回潮。

---

## 1. 背景与动因

在全仓重构前，DinoRoar 曾面临三类典型架构腐化问题：
1. **巨型单文件堆积**：三端累计出现 25 个超过 500 行的在用核心文件（如样式总表、业务路由、日记与设置界面、导航与状态管理），UI 绘制、网络请求、数据库事务、坐标计算与工具函数高度混杂。
2. **跨模块拷贝与基础设施分散**：贴纸与画布模块在三端呈 1:1 镜像复制；管理端 24 个弹窗各自手写防拖拽误触与 `Escape` 监听；后端路由 34 处手写管理员权限判断；Android 多个子 Activity 重复实现防误锁屏、双栏布局与库存串解析。
3. **隐蔽缺陷与信息孤岛**：因代码未分层与历史文件未清理，全仓曾潜伏 Android 外部跳出写持久化标志导致误锁屏、`canvases.py` 缺失 `import os`、贴纸系列删除漏软删 `ShopItem`、Lightbox 缺少防误触以及侧边栏菜单高亮遗漏等缺陷，同时开发者缺乏统一索引，难以知晓既有可复用能力。

---

## 2. 架构决策

### 决策点 1：三端统一 500 行单文件硬性上限与前瞻拆分原则

- **适用范围与硬性上限**：全仓三端所有在用手写源码文件——涵盖 `frontend/src/`、`backend/app/` 与 `android/app/src/main/java/` 下的 `.py`、`.vue`、`.ts`、`.js`、`.css`、`.html`、`.kt` 文件——单文件物理行数**原则上严格控制在 500 行以内**。
- **明确豁免清单**：
  1. 自动生成的静态字体声明表（如 `backend/app/static/css/fonts.css`）；
  2. 第三方压缩库与构建产物目录（如 `backend/app/static/js/chart.umd.min.js`、`backend/app/static/dist/`、`__pycache__/`）；
  3. 经明确架构评审确认不宜拆分的底层音视频硬转码文件。
- **前瞻拆分铁律**：新增功能必须自设计阶段按职责拆分模块，严禁“先堆在一个文件跑通，日后再抽时间拆分”。接近 350~400 行时即应提前规划向同域子组件、`services/`、`composables/` 或 `UseCase` 拆解。

---

### 决策点 2：“先查后写”与“二次出现即抽离”复用判定树

任何新功能在落笔编写前，开发者与 AI 必须执行以下 **10 秒判定树**：

```
准备新增一个功能模块、UI 区块或工具逻辑时：

1. 是否已查阅《全栈可复用模块与工具开发手册》(docs/reusable_modules_guide.md)？
   ├── 否 ──▶ 立即先查手册；禁止凭记忆猜测或盲写实现
   └── 是 ──▶ 进入第 2 问

2. 手册中是否已存在同类底座或相近能力的公共组件 / 服务 / 工具？
   ├── 是 ──▶ 直接复用；若仅差少量配置项，向后兼容地扩展 Props / 可选参数
   └── 否 ──▶ 进入第 3 问

3. 该结构或逻辑是否已经在（或将在）≥ 2 个页面、接口或业务线中出现？
   ├── 是 ──▶ 当场抽离为公共模块（Composable / Base 类 / 公共 Service / Tool），
   │          并在同一次提交中登记进 docs/reusable_modules_guide.md
   └── 否 ──▶ 属于单页面私有内部切片，放置在页面局部 components/ 目录即可，
              不污染全局公共目录，也无需登记进手册
```

---

### 决策点 3：三端分层解耦守则与反模式红线对照表

#### 分层与目录落位标准

| 端别 | 表现 / 路由层（保持薄层编排） | 业务 / 领域逻辑层 | 公共底座与纯工具层 |
| :--- | :--- | :--- | :--- |
| **Frontend (Vue 3)** | `views/<domain>/*.vue` + 页面局部 `components/` | `api/*.ts`、`stores/*.ts`、`utils/*Simulator.ts` | `components/common/`、`composables/`、`utils/`、`constants/`、`styles/` |
| **Backend (Python)** | `routers/*.py`（建议按 C 端 / Admin CRUD / Admin IO 拆分） | `services/*.py`、`services/<domain>/`、`models.py` | `auth.py`、`schemas/`、`services/{sort_utils,pack_io_utils,cleanup,energy_display}.py` |
| **孩子端 Web** | `templates/*.html`、`static/js/*.js` | 页面域子脚本（如 `overview_{ledger,receipt}.js`） | `static/js/shared/`、`static/css/`（按主题/布局/组件/弹窗模块化） |
| **Android (Kotlin)** | `ui/<domain>/*Screen.kt` + `components/`（聚合 `UiState`/`Callbacks`） | `ViewModel`、`UseCase`、`data/repository/`、`data/sync/` | `ui/common/`、`utils/`、`theme/`、`data/local/{StorageDirs,StickerInventoryCodec,ActivityStateTracker}.kt` |

#### 反模式红线与标准替代对照表（从 `ch-202612031553` 血训中提炼）

| 反模式红线（严禁） | 典型风险 | 标准替代方案（必须遵守） |
| :--- | :--- | :--- |
| 前端各自手写弹窗遮罩 `mousedown+click` 与 `window.addEventListener('keydown')` | 多层弹窗按 `Escape` 一次性全关，或灯箱拖拽文本划出时误关闭 | 一律使用 `BaseModal.vue`（或 `useModalStack` + `useBackdropClose`）；确认用 `showConfirm()` |
| 业务 `catch` 块里重复调用 `showToast` 报告接口异常 | 接口报错连续弹出双份 Toast，体验割裂 | 由 `api/client.ts` 拦截器统一报错；需静默或自定义提示时传 `{ silentError: true }` |
| 在样式、导航组件内分别硬编码菜单与路由匹配 | 新增子路由遗漏前缀，导致侧边栏未展开或高亮丢失 | 统一维护单一配置源 `constants/navMenu.ts` |
| 在单个 `styles/*.css` 或模板内堆叠千行样式 | 主题层叠顺序脆弱、局部修改难以定位 | 按原层叠顺序拆分主题/基础/布局/组件样式，由 `styles/main.css` 或 `dashboard.css` 统一 `@import` |
| 后端路由内联 Pydantic Schema 与手写 `if not current_user.is_admin` | 鉴权口径易漏改，路由文件臃肿破千行 | Schema 统一入 `schemas/` 包，管理端接口统一使用 `Depends(get_current_admin)`，大路由按角色职责三分 |
| 贴纸 / 画布或新资产各自克隆 ZIP 导入导出与排序逻辑、循环查库（N+1） | 一侧修 Bug 另一侧遗漏（如级联删除漏删 `ShopItem`），列表接口慢 | 复用 `services/pack_io_utils.py`、`services/sort_utils.py`、`services/shop/items.py`（如 `get_shop_item_map`） |
| 在 Android Composable UI 层直接发起网络请求并删库重插 Room | 数据刷新瞬间列表闪空，状态与生命周期泄漏 | 下沉至 `Repository`（单事务 `database.withTransaction` 原子替换）+ `ViewModel` |
| 复杂 Android 屏幕组件散装透传几十个状态与回调参数 | 可读性与维护性极差，极易出现参数错位 | 参照 `LogCreateUiContracts.kt` 聚合 `@Stable` `UiState`、`Callbacks` 与 `Launchers` |
| 子 Activity 手写锁屏防退标志，或将外部跳转态写入 `SharedPreferences` | 跨生命周期异步时序互踩或强杀残留脏数据，导致锁屏失效或误弹 | 子 Activity 继承 `ExternalProtectedActivity`；系统跳出统一走内存级 `ActivityStateTracker` |

---

### 决策点 4：零死代码清理门禁与可复用模块文档同步治理

1. **零死代码清理门禁**：当新页面、新组件或新接口替代旧实现时，必须在同一次变更中对旧模板、旧样式、旧脚本、旧 API 封装与孤儿组件执行全仓关键字/路由/`import` 扫描，确认零引用后**立即删除**，严禁长期保留僵尸文件干扰 AI 与后续维护者检索。
2. **文档随代码同步更新（Doc-Code Sync）**：
   - 凡新增、重命名、签名调整或废弃任何可跨模块复用的工具、Composable、基类、公共组件、公共 Service 或 Repository，**必须在同一次开发/提交中同步更新 `docs/reusable_modules_guide.md`**；
   - 仅属于单页面内部的 UI 切片无需录入全局手册，保持活文档紧凑和高信噪比。
3. **合规自检**：重大特性交付或重构收尾时，应当运行三端 500 行上限静态扫描（命令见 `docs/reusable_modules_guide.md` 末尾），确保全仓在用手写源码 `0` 超限。


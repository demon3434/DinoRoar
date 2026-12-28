# DinoRoar 开发者与 AI 协同约定

- **语言规范**：本项目中所有技术文档、OpenSpec 规格说明书、设计方案、实现任务书以及代码注释，**必须**统一使用中文进行书写（OpenSpec 语法及解析所需的特定英文关键字如 `## ADDED Requirements` 和 `- **WHEN** / - **THEN**` 除外）。
- **Web 端弹窗禁用原生 API 约定**：Web 全端（Vue 3 管理端与孩子端 Web）所有页面中，**严禁**使用浏览器原生的 `window.alert()`、`window.confirm()`、`window.prompt()`。所有弹窗提示、操作确认、错误提醒，**必须**使用全站统一风格的自定义弹出层（Vue 3 管理端统一调用 `showConfirm()` / `composables/useConfirm.ts` 与 `showToast()` / `utils/toast.ts`；孩子端 Web 同样使用自定义弹层/Toast）。任何场景下出现的临时校验提示、删除确认、成功/失败反馈，均须遵循此约定，不得例外。
- **弹窗遮罩关闭防拖拽误触约定**：所有自定义弹出层（Modal）中，通过点击外部遮罩关闭弹窗的逻辑，**严禁**直接使用 `window.addEventListener('click', ...)` 或 `modal.onclick` 单一 click 事件实现。Vue 3 管理端**必须**直接复用 `BaseModal.vue`（或 `useModalStack` + `useBackdropClose`）；孩子端 Web 大图预览复用 `static/js/shared/lightbox.js`。底层原生实现**必须**使用 `mousedown` + `click` 双事件组合守卫：先在 `mousedown` 事件中记录鼠标按下时的 `e.target` 是否为遮罩本身（而非内容区子元素），只有当 `mousedown` 和 `click` 的 `e.target` 同时都指向遮罩层时，才执行关闭操作，防止弹窗内部文本拖拽滑出时误触发关闭。标准底层实现范式：
  ```js
  let mouseDownOnBackdrop = false;
  modal.addEventListener('mousedown', (e) => { mouseDownOnBackdrop = (e.target === modal); });
  modal.addEventListener('click', (e) => { if (e.target === modal && mouseDownOnBackdrop) closeModal(); mouseDownOnBackdrop = false; });
  ```
- **弹窗关闭交互完整性约定**：所有自定义弹出层（Modal）**必须**同时支持以下两种关闭方式，缺一不可：①点击层外空白遮罩区域（参照防拖拽误触范式实现）；②按键盘 `Escape` 键。Vue 3 管理端统一接入全局 LIFO 弹窗栈（`BaseModal.vue` / `useModalStack.ts`），严禁组件内部重复手写防误触与 ESC 监听器；原生实现存在多层弹窗嵌套时，**必须**按层级从最顶层依次关闭（如：先关确认层 → 再关选择器层 → 最后关主弹窗），不得一次性全部关闭。
- **变更命名规范**：今后在创建任何 OpenSpec 变更任务时，命名**必须**以字母开头且加上年月日时间，格式统一为 `ch-YYYYMMDDHHMM-kebab-case-description`（例如：`ch-202607052006-initialize-dinoroar`），以满足编译器必须以字母开头的要求，并便于后期按时间顺序查看和追溯。
- **Android端文档与单仓协同规范**：今后在服务端代码或接口发生修改时，若涉及到 Android 端也需要同步改造，**必须**同步撰写详细的 Android 端开发与接口对接文档。该文档的文件名和内容均**必须**统一使用中文。保存路径**必须**为统一文档中心 `docs/android/` 目录下（即：`docs/android/`），与代码仓库保持单一事实中心，以实现全栈协同开发的无缝对接。
- **Android 本地打包构建规范**：本项目已支持直接在当前仓库内免开 Android Studio 打包编译。需要为 Android 端编译打包时，直接执行根目录下的快捷脚本 `scripts/build_apk.bat`（或在 `android/` 目录下执行 `.\gradlew.bat assembleDebug`），产物将自动输出至 `android/app/build/outputs/apk/debug/app-debug.apk`。
- **全栈架构拆分解耦与 500 行上限规范**（架构原则与反模式红线详见 `docs/adr/0004-fullstack-modular-architecture-and-reuse-standard.md`，现有公共底座索引详见 `docs/reusable_modules_guide.md`）：
  - **三端统一 500 行硬性上限**：全仓三端所有在用手写源码文件（`frontend/src/`、`backend/app/`、`android/app/src/main/java/` 下的 `.py`、`.vue`、`.ts`、`.js`、`.css`、`.html`、`.kt`）单文件物理行数**原则上严格不超过 500 行**（仅豁免自动生成字体表 `backend/app/static/css/fonts.css`、第三方压缩库、构建产物目录 `static/dist/` 及经评审确认不宜拆分的底层音视频硬转码文件）。新建功能从设计阶段即按职责拆解文件，严禁“先写巨型单文件再事后拆分”。
  - **Frontend（Vue 3 管理端）**：视图只做轻量编排，通用状态与交互下沉 `composables/`、`utils/`、`api/`、`stores/`、`constants/` 与 `components/common/`；全局样式按层叠顺序模块化拆分并由 `styles/main.css` 统一 `@import`；接口错误由 `api/client.ts` 拦截器统一单次 Toast 报错（需静默或自定义提示时传 `silentError: true`），严禁业务 `catch` 重复弹出错误 Toast；侧边栏菜单与子路由激活由单一配置表 `constants/navMenu.ts` 驱动。
  - **Backend（Python + 孩子端 Web）**：路由按角色与职责拆解（参考 C 端 / Admin CRUD / Admin IO 三分范式），仅负责入参校验、权限校验与响应封装；Pydantic Schema 统一归口 `schemas/` 分域维护并通过 `schemas/__init__.py` 导出；管理端路由**一律**使用 `Depends(get_current_admin)` 鉴权，严禁手写 `is_admin` 判断；核心业务逻辑、事务、排序、ZIP 导入导出、统一商品联动与磁盘清理一律下沉 `services/` 并防范 N+1 查询；孩子端 Web 公共配置、灯箱与样式统一复用 `static/js/shared/` 与模块化 CSS（`dashboard.css`、`mall_common.css`、`lightbox.css`）。
  - **Android（Kotlin / Compose）**：严禁在 Composable UI 层直接发起网络请求或执行 Room 删库写库，统一经由 `Repository`（单事务 `database.withTransaction` 原子替换）、`UseCase` 与 `ViewModel` 驱动状态；复杂页面须参照 `LogCreateUiContracts.kt` 聚合 `@Stable` `UiState` 与 `Callbacks` 契约类，禁止几十个散装参数跨层透传；通用 UI 组件与纯工具按域沉淀于 `ui/common/`、`utils/`、`theme/` 与领域 `components/`。
- **先查后写、复用优先与零死代码约束**：
  - **先查后写**：任何新功能开发前，**必须先查阅 `docs/reusable_modules_guide.md`**，优先调用或向后兼容扩展既有底座；同类结构或工具逻辑在 **≥ 2 处**出现时必须当场抽离为共享模块，严禁整文件或整段复制粘贴。
  - **零死代码门禁**：重构替换或下线旧页面、旧路由、旧组件时，必须全仓检索引用并同步删除零路由、零 `import` 的废弃死代码与孤儿文件。
- **可复用模块文档同步登记约定**：凡新增、重构、签名调整或废弃可供多处复用的工具函数、Composable、基类、公共 UI 组件、公共 Service 或 Repository，**必须在同一次开发/提交中同步更新 `docs/reusable_modules_guide.md`**（注明相对路径、职责、核心导出 API 与使用要点），防止后续开发因信息盲区重复造轮子。（单页面私有的局部切片组件置于页面 `components/` 下，无需录入全局手册。）
- **数据库主键规范化与双端数据一致性约定**：
  - **主键 ID 数字规范**：任何数据库表**必须**声明独立的、自增整数或标准数字作为主键 ID 字段，**严禁**直接将包含拼音、英文或中文描述的“文本字符串标识”作为主键或关系外键存盘。
  - **解耦独立数字序列**：不同的业务体系（如贴纸、小卡片）**必须**分配自己独立的数字 ID 字段（如 `1001`、`1002` 起始的独立数段），**禁止**为了图省事直接挪用或深度依赖其他业务表（如心情表、用户表）的数字 ID，以实现真正的业务线完全解耦。
  - **双端数据最终对齐（零转换直传）**：移动端本地存储、数据交互接口（API Payload）以及云端数据库字段值，在数据类型 and 序列化内容上**必须 100% 保持最终一致性**。**严禁**在客户端或服务端接口编写脆弱的“双向 ID 转换映射转换器”来对冲两端命名差异，必须做到接口数据直传直收，从源头上斩断因时序、空覆盖和格式差异引发的逻辑 BUG。
- **手账贴纸上限约束**：为保证日记排版美观与系统渲染性能，每篇日记最多允许添加 **`12`** 张贴纸。Android 客户端的贴纸选择托盘（StickerPickerActivity）与编辑器（LogCreateScreen.kt）在交互点选和接收带回逻辑中，必须强制校验并以此 `12` 张上限进行上限控制和防超限提醒。
- **安全锁屏防返回绕过约定**：Android 客户端开发任何具有安全验证、锁屏保护、隐私屏蔽性质的页面（如伪装游戏 `CamouflageGameScreen`、九宫格恐龙序列解锁 `NineGridLockScreen` 等）时，其返回事件（`BackHandler`）**必须建立组件内部与全局路由双重死锁防御**：
  - **组件内部强制接管**：安全防御页面组件内部**必须**显式声明最高优先级 `BackHandler(enabled = true)`。无论处于冷启动独占屏还是压栈状态，当接收到手机物理返回按键或 Android 原生手势侧滑返回时，最外层/唯一安全防御页面**必须**直接调用 `Activity.finish()` 强行销毁进程退出应用，**严禁**任何形式的无条件退栈或将 `enabled` 设为 `backStack.size > 1` 这类易在单卡槽时失效的条件；二级/多级保护层按返回仅允许向内回退一级防御页面。
  - **全局路由兜底死锁**：根导航（如 `Navigation.kt`）的全局 `BackHandler` 必须全局启用（`enabled = true`），只要当前栈顶为安全防御页面或栈深度 `<= 1`，物理/手势返回一律直接调用 `Activity.finish()`，坚决斩断任何由原生系统侧滑引发的退栈泄露漏洞。
- **运行时状态内存隔离约定**：Android 客户端中所有涉及临时跳出（如调起系统相机 `isCameraActive`、打开外部 Activity 贴纸包 `isExternalActivityActive` 等）的运行时控制标志，**严禁**持久化存盘（如写入 `SharedPreferences` 或本地数据库）。该类状态必须定义为类单例生命周期下的内存级 `@Volatile` 变量，以保证应用强杀或冷启动时能安全初始化为默认的 `false` 状态，防止脏数据常驻导致锁屏逻辑永久失效。
- **Activity 生命周期与锁屏防御协同约定**：所有独立子 Activity（如 `StickerExchangeActivity`、`StickerPickerActivity`、`CanvasExchangeActivity`、`CanvasPickerActivity` 等）在启动和存活期间，其内存跳出标记（`ActivityStateTracker`）**必须严格遵循生命周期成对原则**：
  - **优先继承统一基类**：所有新建或重构的受保护独立子 Activity **必须优先继承 `ExternalProtectedActivity`**（`ui/common/ExternalProtectedActivity.kt`），自动成对托管 `ActivityStateTracker` 生命周期计数、`enableEdgeToEdge`、`DinoRoarTheme` 与 `DinoLockWrapper`；调起系统选择器/相机须使用 `ActivityStateTracker.onSystemExternalJumpStarted()` / `onSystemExternalJumpFinished()`，无回调的系统外部跳转（如 `ACTION_VIEW` 播视频）须使用 `markOneShotSystemExternalJump()`。
  - **严禁提前重置**：绝对禁止在子 Activity 的 `onCreate` 或 `onStop` 中将 `isExternalActivityActive` 提前置为 `false`，因为系统在启动子 Activity 时，主页面（`MainActivity`）的 `onStop()` 回调是在子 Activity `onCreate/onResume` 之后才异步触发的；若提前置为 `false` 会导致主页面误判为切至手机桌面而将锁屏压入栈顶。
  - **标准生命周期成对托管**：子 Activity **必须且只能**在 `onCreate()` 中调用 `ActivityStateTracker.onExternalActivityStarted()`，并在 `onDestroy()` 中调用 `ActivityStateTracker.onExternalActivityDestroyed()`，依托原子引用计数确保前台交互全流程内状态精准有效，彻底根绝返回时误唤起恐龙锁屏。
- **Android 三层存储隔离与公共素材接入约定**：每当在 Android 端新增本地存储（Room 实体表、Prefs 键值或磁盘缓存目录）、扩展公共素材商城（如背景音乐、页面装饰、字体等）或修改登录/登出/切服流程时，**必须**遵循以下分层落位规则（详细标准与接入清单参见 `docs/adr/0003-android-storage-tier-and-public-asset-standard.md`）：
  - **L1 设备级永久区**：仅限纯端侧无关环境的离线语音模型（`filesDir/stt_models/`）与 `dinoroar_device_prefs` 白名单（全局共享服务器地址及 STT 引擎偏好），退登/换号/切服时 100% 保留。
  - **L2 服务器公共素材大文件**：带服务端自增 ID 的大体积公共素材物理缓存落入 `cacheDir/server_scoped/<asset_type>/`，同服换号复用，换服或断连时整目录清空。
  - **L3 会话临时区（默认全清）**：所有业务数据库表统一落 Room（重置时整库 `clearAllTables()`）、所有业务/背包/锚点键值统一落 `dinoroar_session_prefs`（重置时整文件 `clear()`）、隐私媒体缓存落 `cacheDir/user_scoped/`；所有配置同步须单事务全量替换并响应式订阅 `serverUrlFlow`，页面 ViewModel 须挂载路由级 `ViewModelStoreNavEntryDecorator` 自动销毁。
- **Android 文本输入语音灵动岛默认接入与 IME 防遮挡约定**：为方便低龄儿童免打字检索与自然语言录入，今后任何新增或重构包含自然语言文本输入框或关键字搜索框的 Android 页面、下拉面板、底部抽屉或输入弹窗，在规格设计（OpenSpec）与代码实现阶段**必须**默认评估并接入通用语音灵动岛底座（`ui/common/voice/`）：
  - **统一底座与注入**：复用 `LocalSttCoordinator`（由 `MainActivity.kt` / `ExternalProtectedActivity.kt` 根层注入）、`DinoVoiceIslandOverlay`、`VoiceEnabledBottomSheetOverlay` 与 `VoiceEnabledDialogContainer`；单字段搜索须启用 `isSearchField = true`（紧凑 `🎙️ 说话` 胶囊并自动剥离尾部句号），多文本字段表单须传入 `VoiceTargetSpec` 与 `onFieldFocusChanged` 支持免键盘切框连录。
  - **按需动态显隐与常驻例外**：无持续文本输入框的纯浏览/点选态（如商城专场商品网格、选择器常规浏览态、未展开搜索的好词好句列表）**严禁**常驻显示语音胶囊，仅在点击展开搜索下拉、索引抽屉或打开输入弹窗时动态浮现，收起或离开输入上下文时立即隐藏并调用 `cancelSession()` 安全终止录音。**例外/常驻原则**：包含常驻自然语言搜索或输入文本框的页面（如「我的日记」「素材淘金」），语音灵动岛在初始态、输入态与查询结果浏览态**须保持常驻可见**，严禁因搜索完成清空焦点而误隐藏，确保孩子随时能开口续搜。
  - **同窗防 IME 遮挡**：禁止在独立窗口（`ModalBottomSheet`、`DropdownMenu`、未设 `SOFT_INPUT_ADJUST_RESIZE` 的 `Dialog`）内部或跨窗下方叠加 `DinoVoiceIslandOverlay`。所有带搜索/输入的下拉、抽屉、弹窗**必须**采用同窗根布局覆盖或 `VoiceEnabled*` 容器配合 `.navigationBarsPadding().imePadding()`，确保软键盘弹出时输入弹窗/抽屉本体、搜索框与灵动岛同步上浮避让，且下方滚动区与浮层预留充足底距（列表/网格底留白 `≥ 84.dp`、有底栏/FAB 时动态避让），杜绝挡住卡片或确认按钮。
  - **合理豁免边界**：登录密码、服务器 URL、IP 端口、恐龙九宫格解锁等纯技术凭据与安全密钥场景豁免接入语音灵动岛。


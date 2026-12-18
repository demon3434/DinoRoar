## ADDED Requirements

### Requirement: Android 全端通用语音灵动岛底座与按需动态显隐机制
Android 客户端 MUST 抽离全端通用的 `DinoVoiceIslandOverlay`、`VoiceInputController` 与 `LocalSttCoordinator`（置于 `ui/common/voice/`，单文件严格 `< 500` 行），统一承接全端所有用户可编辑文本场景的语音转文字输入：
1. **单字段搜索模式与多字段表单模式统一**：支持单字段搜索框紧凑模式（不渲染左侧字段切换钮，识别文本自动剥离尾部 `。？！.,?!` 标点以便即时匹配关键字）与多字段模式（支持无键盘切换目标框与智能标点衔接）；
2. **动态显隐与生命周期安全**：支持 `visible` 受控显隐，当 `visible` 转为 `false` 或宿主销毁时 MUST 自动中断并取消活跃录音会话，不残留后台音频采集；
3. **软键盘（IME）与底层操作栏防遮挡**：宿主容器统一采用同窗布局（`windowSoftInputMode="adjustResize"` 配合 `.navigationBarsPadding().imePadding()`），确保软键盘弹出时灵动岛稳定上浮于输入法正上方而不被遮挡；按下语音触发区瞬间自动收起系统输入法，且支持配置 `idleBottomPadding` / `idleEndPadding` 显式避让底层悬浮 `+` 按钮、底栏或结算条。

#### Scenario: 通用语音灵动岛在软键盘弹出时自动上浮且隐藏时自动终止录音
- **WHEN** 任意挂载 `DinoVoiceIslandOverlay` 的页面点击输入框唤出系统软键盘，随后轻点或按住「🎙️ 说话」；或用户未结束录音直接关闭所在动态浮层时
- **THEN** 软键盘弹出瞬间灵动岛 SHALL 随输入法上浮保持完全可见；按下说话瞬间软键盘收起并启动录音，识别完成后单字段搜索文本自动去除末尾句号上屏；若用户中途收起浮层使 `visible = false`，系统 SHALL 自动取消录音会话，不产生错误弹窗。

### Requirement: 商城合集切换下拉与选择器合集抽屉的动态语音搜索及 IME 防遮挡
针对按需展开的合集选择浮层，Android 客户端 MUST 采用**同窗浮层容器**（禁止被独立窗口遮挡或脱离软键盘安全区），严格执行「默认隐藏、展开即现、收起即隐、双避输入法」规则：
1. **贴纸/画布商城专场切换下拉（`CollectionSwitchHeader`）**：下钻专场默认不展示语音灵动岛；点击顶栏 `合集名 ▾` 展开同窗切换下拉控件时，下拉顶部展示关键字搜索框且同窗底部动态浮现语音灵动岛，列表高度随 IME 自动缩放；
2. **贴纸/画布选择器 `☰` 抽屉（`DualTopCollectionBar`）**：选择器平时不展示语音灵动岛；点击右端 `☰` 展开同窗「选择主题合集」网格抽屉时，同窗底部动态浮现语音灵动岛，抽屉面板响应 `.navigationBarsPadding().imePadding()` 并在内部滚动区底部预留安全留白，保证抽屉本体、搜索框与语音灵动岛三者均不被输入法或彼此遮挡，关闭抽屉即时隐藏。

#### Scenario: 仅在展开商城下拉或选择器抽屉时动态浮现语音灵动岛且三端视觉互不遮挡
- **WHEN** 用户分别在商城专场点击 `合集名 ▾` 或在选择器点击 `☰` 展开合集检索界面，并在输入法已弹出状态下切换点击「🎙️ 说话」语音搜索「仙剑」时
- **THEN** 语音灵动岛 SHALL 仅在浮层展开时动态出现、关闭后立即消失；软键盘、检索抽屉/下拉卡片与语音灵动岛 SHALL 三者清晰分层显示，抽屉底端与搜索框均不被软键盘或灵动岛遮挡。

### Requirement: 我的日记、关系人管理及全端日常文本输入页面的语音灵动岛接入与避让
除新建/编辑日记页外，Android 客户端下列用户日常文本输入页面与弹窗 MUST 同步接入通用语音灵动岛（当全局 `sttUiState.isFeatureEnabled` 开启时启用），并严格避让输入法与页内主操作控件；纯技术凭证类输入（登录账号/密码、服务器地址 IP/URL、安全锁图案及密码校验）明确豁免：
1. **我的日记（`DiaryListTab` 与 `FilterBottomSheet`）**：日记列表搜索栏右侧接入语音灵动岛且设置安全底距避让右下角 `+` 新建日记悬浮按钮；唤出筛选抽屉时隐藏列表灵动岛并在同窗筛选抽屉内动态切换呈现（仅搜关联人物关键字，抽屉与灵动岛双避 IME）；
2. **关系人管理全链路**：
   - `PersonEditScreen`（新增/编辑关系人）接入双字段语音灵动岛（支持「姓名」与「关系」切换，语音写入姓名时自动调用 `PinyinUtils.getAbbreviation` 同步生成拼音首字母）；
   - `PersonSelectScreen`（关联关系人选择）接入语音搜索灵动岛并随底部「确定」选择栏是否显示动态调整避让高度；
   - `CategorySelectScreen`（选择分类搜索）、`PersonCategoryManageScreen` 的分类命名弹窗（`CategoryNameInputDialog`）、`QuickCreateFormalPersonDialog` 与 `LogCreatePersonDialog` 统一接入同窗 `VoiceEnabledDialogContainer` 语音灵动岛并避让输入法。

#### Scenario: 在我的日记避让加号按钮并在编辑关系人时语音填写姓名自动生成拼音缩写
- **WHEN** 用户切换至「我的日记」页面查看右下角区，随后打开「新增/编辑关系人」通过语音向「姓名」输入「李逍遥」并点击「🎙️ 说话」切换向「关系」语音输入「师兄」时
- **THEN** 我的日记中语音胶囊 SHALL 悬浮停靠在右下角 `+` 新增日记按钮正上方而不重叠遮挡；在 `PersonEditScreen` 中语音写入姓名「李逍遥」时拼音缩写输入框 SHALL 自动更新对应首字母缩写，「关系」字段准确承接「师兄」，且整个过程中软键盘弹出均不遮挡灵动岛与底部操作按钮。

### Requirement: 全局研发规范与 OpenSpec 语音输入强制约束沉淀
仓库研发约定 `AGENTS.md` 与 OpenSpec 规划规则 `openspec/config.yaml` MUST 将「**Android 文本输入语音灵动岛默认接入、按需动态显隐与 IME 防遮挡原则**」固化为永久全局规范，确保后续所有涉及 Android 新页面、抽屉或弹窗的变更在生成 OpenSpec Proposal / Design / Specs / Tasks 阶段均自动核查：
1. 凡包含用户日常可编辑文本框/搜索框的 Android 页面、下拉面板、抽屉与弹窗，默认必须接入通用语音灵动岛（纯技术凭证、服务器 URL 与密码字段豁免）；
2. 非主表单按需呼出的浮层（下拉搜索、索引抽屉）一律遵循「展开即现、收起即隐」动态挂载；
3. 严禁使用阻塞 IME 自适应调整或与语音岛窗口隔离的原生 `Popup`/`Dialog` 导致输入法遮挡输入框或灵动岛。

#### Scenario: 后续新增含搜索框的 Android 功能制定 OpenSpec 方案时自动触发语音规范检查
- **WHEN** 开发者或 AI Agent 基于仓库 `AGENTS.md` 与 `openspec/config.yaml` 为未来含文本框的 Android 新模块生成 OpenSpec 变更方案时
- **THEN** 规范上下文 SHALL 明确要求在 Proposal/Design 中定义该页面/浮层的语音灵动岛显隐时机、位置避让策略（FAB/底栏）与同窗 IME 防遮挡设计（或声明所属纯技术字段豁免理由）。


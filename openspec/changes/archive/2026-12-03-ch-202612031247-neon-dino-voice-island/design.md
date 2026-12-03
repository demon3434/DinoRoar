## Context

当前日记创建/编辑页（`LogCreateContent.kt`、`LogCreateSections.kt`、`LogCreateSttComponents.kt`）将三个 `VoiceInputButton` 胶囊置于 `Modifier.verticalScroll(scrollState)` 容器内的各标题行右侧，并在录音时弹出全屏半透明黑底遮罩 `CenterWaveHud`。该结构引发了四大痛点（详见 `proposal.md`）：父滚动容器拦截上滑取消手势、右上角小按钮缺乏滑动空间与靶心/震动反馈、全屏黑罩遮挡日记上下文、以及转写后调用 `FocusRequester.requestFocus()` 导致软键盘反复弹出。

现有底层语音引擎协调器 `SttCoordinator`（支持服务端 SenseVoice / 本地 Sherpa-ONNX / 系统原生 STT 及实时音量振幅 `liveAmplitudeFlow`）工作稳定，本次设计完全复用 `SttCoordinator` 接口，聚焦于重构 UI 挂载层级、双模手势状态机、输入法（IME）协同与文本智能拼接逻辑，并严格遵守单文件不超过 500 行的代码规范。

## Goals / Non-Goals

**Goals:**
- 将语音输入重构为挂载在 `Scaffold` 顶层 `Box` 的全局唯一组件：平时为右下角悬浮胶囊（FAB），录音/转写时平滑变形为底部居中「霓虹恐龙语音岛」。
- 实现 0ms 抢录热启动下的双模混合手势（`< 250ms` 轻点免提锁定 vs `≥ 250ms` 长按对讲机模式 + 上方圆形 `✕ 取消` / `🔒 锁定` 靶心磁吸放大与 `HapticFeedback` 震动反馈）。
- 实现输入法（IME）与目标字段完全解耦：支持无键盘静默切框、软键盘弹起时 `imePadding()` 自动伴随上浮、按下语音瞬间自动收起键盘并保留光标偏移量、转写完毕绝不重弹键盘。
- 实现尾部续写时紧接上一句的智能标点/空格追加策略，并在实现验证后打包签名版 Release APK。

**Non-Goals:**
- 不改动 `SttCoordinator`、`LocalSherpaEngine`、`SystemSttEngine` 或服务端 `stt/` 微服务的音频采集与识别推理协议。
- 不做流式边说边上屏（Streaming ASR），保持录完一段完整句子后高准确率一次性上屏的稳健架构。
- 不修改日记页面第 6 节「影音留念」中的独立音频附件录制逻辑。

## Decisions

### 1. 顶层悬浮层级架构与底部避让布局
- **决策**：移除 `LogCreateFormSection` 内三个标题旁的 `VoiceInputButton` 以及 `LogCreateContent` 内的 `CenterWaveHud`，改为在 `LogCreateContent` 最外层 `Box`（与 `Scaffold` 同级、`AnimatedVisibility(showMoodSelectScreen)` 之下）挂载 `NeonDinoVoiceIslandOverlay` 组件，并在其内部叠加 `Modifier.navigationBarsPadding().imePadding()`；同时将表单滚动列表底部末尾 `Spacer` 由 `12.dp` 增至 `84.dp`。
- **理由**：脱离 `Modifier.verticalScroll(scrollState)` 后，`pointerInput` 在顶层独立接收触摸事件，彻底根绝纵向滑动被滚动容器抢占的问题；同时通过 `imePadding()` 让右下角胶囊在软键盘弹起时自动浮于键盘右上方，且滚到底部时 `84.dp` 留白可确保双通道保存按钮完整露在胶囊上方。
- **备选方案**：在子组件内调用 `requestDisallowInterceptTouchEvent`——Compose 中与 `verticalScroll` 嵌套协调复杂且无法解决右上角按钮上方物理空间不足的问题，故弃用。

### 2. 0ms 热启动的双模混合手势状态机（Tap-to-Lock vs Hold-to-Talk）
- **决策**：定义清晰的状态机 `VoiceIslandMode`：`IDLE`（右下角待命胶囊）→ `PRESSING_WARMUP`（按下 `< 250ms` 窗口期）→ `HOLD_TALKING`（持续按住 `≥ 250ms`，展示上方 `✕` 与 `🔒` 双圆形靶心）→ `LOCKED_HANDS_FREE`（轻点松手或滑入 `🔒` 松手，展示 `[✕ 取消] 音浪+计时 [✓ 完成]`）→ `TRANSCRIBING`（非阻塞底部流光转写态）。
  - 在 `awaitFirstDown` 触发瞬间（0ms）：先执行 `keyboardController?.hide()` 与光标锁存回调，随即异步启动 `sttCoordinator.startSession()` 并触发轻触感反馈；
  - 启动一个 `250ms` 协程计时器：若手指在 `250ms` 内抬起（且未大幅外滑取消），直接转入 `LOCKED_HANDS_FREE` 免提模式，录音不中断；若 `250ms` 届满手指仍按住，转入 `HOLD_TALKING` 模式并浮现上方双靶心；
  - **靶心命中判定（正交内收布局）**：针对待命胶囊位于右下角的人体工学特征，上方偏右正对拇指起点设 `( ↑ 上滑取消 )` 靶心（`dy < -46dp`），上方偏左朝屏幕中央宽敞区域设 `( ← 左滑免提 )` 靶心（`dx <= -44dp && dy > -95dp`），彻底消除向右滑出屏幕边缘或误触系统侧滑返回的问题。每次跨入靶心边界时调用 `LocalHapticFeedback.current.performHapticFeedback(HapticFeedbackType.LongPress)` 并通过 `animateFloatAsState` 将对应圆圈放大至 `1.3f`。
  - **高对比主题自适应调色盘（`VoiceIslandPalette`）与外部点击自动收起**：接入 `LocalAppColors.current`，亮色主题采用同色系深底锚点舱体搭配实心高亮宝石触发键（杜绝白底叠白条隐身），暗色主题采用提亮悬浮舱配高饱和描边；目标选择器展开时通过 `PointerEventPass.Initial` 结合 `boundsInRoot` 监听胶囊外部触摸自动收起且不消费原事件。
- **理由**：传统的 `detectTapGestures(onTap, onLongPress)` 会等待长按超时（约 400ms）才触发录音，导致用户开口前两个字被吞掉；采用 `awaitEachGesture` 自定义指针追踪 + `0ms` 启动会话 + `250ms` 分流，兼顾零延迟收音与丝滑双模切换。

### 3. 输入法（IME）零干扰与目标字段状态上提
- **决策**：将 `activeSttTargetField: SttTargetField` 状态上提至 `LogCreateContent` 层级：
  1. **初始与自动顺延**：初始值在 `title.isBlank()` 时为 `TITLE`，否则为 `CONTENT`；当一次语音成功写入 `TITLE` 后，若此时 `content.isBlank()`，自动将 `activeSttTargetField` 切换至 `CONTENT`。
  2. **双向联动但不误唤键盘**：当用户主动点击任一 `OutlinedTextField` 获焦时，`onFocusChanged` 同步更新 `activeSttTargetField`；反之，当用户点击右下角胶囊左侧的目标切换器（循环或展开 `[标题 | 经过 | 感想]` 微型胶囊组）时，仅更新 `activeSttTargetField` 并清除旧框键盘（`keyboardController?.hide()`），**绝不调用 `FocusRequester.requestFocus()`**。
  3. **视觉呼应**：`OutlinedTextField` 在 `unfocusedBorderColor` 上判断 `if (activeSttTargetField == field) neonBlue.copy(alpha = 0.65f) else textSecondary`，并用轻微发光/描边宽度区分当前语音投递框。
  4. **移除转写后强拉焦点**：删除 `LogCreateSections.kt` 中 `handleAppendText` 末尾的三处 `FocusRequester.requestFocus()`，仅更新对应 `TextFieldValue(text, selection)`，从而彻底消灭转写完成后输入法突然弹出的问题。

### 4. 智能标点与空格无缝拼接算法
- **决策**：抽离纯函数 `smartMergeVoiceText(existing: String, incoming: String, target: SttTargetField, insertOffset: Int?): Pair<String, TextRange>`：
  - 先清洗 `incoming.trim()`；
  - **段中插入（`insertOffset != null && insertOffset < existing.length`）**：若 `insertOffset > 0` 且前一个字符为标点、同时 `incoming` 首字符也是同类标点，剥离 `incoming` 首标点；若 `incoming` 末尾自带句末标点而紧随其后的原字符也是标点，剥离 `incoming` 末标点，随后精确插入并将光标置于插入段末尾；
  - **尾部续写（`insertOffset == null || insertOffset >= existing.length`）**：
    - 若 `existing.isBlank()`：直接返回 `incoming`（若目标为 `TITLE`，自动剥离 `incoming` 末尾多余的句号 `。.` 让标题更干净）；
    - 若 `existing` 非空：检查末尾非空白字符 `lastChar`：
      - 若 `lastChar` 属于标点集合 `。！？，、；：～….,!?;:~—-`：直接紧接（若 `lastChar` 为英文标点且 `incoming.first()` 为 ASCII 字母则补单个空格）；
      - 若 `lastChar` 不含标点：`TITLE` 补充单个空格 `" "`；`CONTENT` 与 `OWN_THOUGHTS` 若前后均为 ASCII 字母数字则补单个空格，否则自动补中文逗号 `"，"` 后紧接 `incoming`。

### 5. 模块拆分（遵循单文件 ≤ 500 行规范）
- **决策**：将语音 UI 拆分为职责清晰的独立文件：
  - `LogCreateSttTextMerger.kt`：封装 `SttTargetField`、光标锁存模型与 `smartMergeVoiceText` 纯函数算法（便于独立测试与复用）；
  - `LogCreateVoiceIsland.kt`（或更新 `LogCreateSttComponents.kt`）：实现右下角待命胶囊、目标框迷你切换器与底部「霓虹恐龙语音岛」视图渲染（音浪动画、计时器、靶心圆圈动效）；
  - 手势状态机与协调逻辑若使文件接近 400 行，则进一步拆出 `VoiceIslandGestureModifier.kt`，确保每个 `.kt` 文件严格控制在 350 行以内。

## Risks / Trade-offs

- **[Risk] 用户极短误触轻点（如不小心碰到胶囊）立刻进入免提录音** → **Mitigation**：免提模式下底部语音岛有极其醒目的红色 `[✕ 取消]` 按钮及动态音浪提示，一键即可秒关丢弃；同时按下 `< 80ms` 的极轻微擦碰若是滑出组件边界则不锁入免提。
- **[Risk] 系统原生语音引擎（`SystemSttEngine`）在部分国产 ROM 自带提示音或静音超时自动结束** → **Mitigation**：监听 `SttCoordinator` 状态，若免提锁定期间底层会话异常中断或提前结束，安全回退 UI 状态并给出轻提示，防止语音岛卡死在录音态。
- **[Risk] `LogCreateSections.kt` 当前已达 742 行（历史遗留大文件）** → **Mitigation**：本次移除三处冗余 `VoiceInputButton` 布局及内联拼接逻辑（移入 `LogCreateSttTextMerger.kt`），净削减 `LogCreateSections.kt` 行数，绝不向其堆砌新膨胀代码。

## Migration Plan

1. 纯客户端 UI 交互升级，不涉及本地 Room 数据库迁移或服务端 API 变更，老版本数据 100% 兼容。
2. 完成代码实现与单元测试/编译校验后，适当更新或确认 `android/app/build.gradle.kts` 版本信息（如需），执行根目录 `scripts\build_apk.bat release` 生成签名版 `app-arm64-v8a-release.apk` 安装包产物。


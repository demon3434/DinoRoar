## Context

在目前的写日记功能中，`LogCreateFormSection` 组件通过 `remember(title)`、`remember(content)`、`remember(ownThoughts)` 维护文本输入状态。当外部驱动 State 更改时，重构造的 `TextFieldValue` 会无差别覆盖当前输入框的光标位置 `selection` 及其 `composition`（拼音高亮输入选区），导致输入中间被强行覆盖错位或替换词语。此外，语音识别胶囊按钮在被触发时未能捕获按下瞬间的焦点框与光标 position。

## Goals / Non-Goals

**Goals:**
- 将写日记表单中 3 个 `TextFieldValue` 的状态管理重构为持续稳定更新的声明式 State，消除外部 key 导致的解构与初始化。
- 支持在 `VoiceInputButton` 的 `PointerDown` 手势瞬间向父组件发送 `onPressStart(targetField)` 事件，锁存当前焦点所在输入框与其光标选区。
- 精准实现用户要求的 3 种语音文本插入/追加策略：
  1. 聚焦且目标一致：光标原位 `replaceRange` 插入并定位光标；
  2. 未聚焦输入框：在目标输入框文本末尾追加；
  3. 聚焦输入框 A 但点击目标输入框 B 的语音按钮：在目标输入框 B 文本末尾追加。

**Non-Goals:**
- 改动音频录制工具类 `AudioRecorder` 或 SenseVoice 后端接口的转写 API。
- 改动日记其它非文本域 UI（如心情选择器、照片上传控件）。

## Decisions

### 1. 将光标与文本选区状态锁存提升至 `LogCreateFormSection`
- **方案**：在 `LogCreateFormSection` 中定义 `var focusedField by remember { mutableStateOf<SttTargetField?>(null) }` 以及一个锁存对象 `var latchedSelection by remember { mutableStateOf<LatchedVoiceInput?>(null) }`。
- **锁存数据结构**：
  ```kotlin
  data class LatchedVoiceInput(
      val targetField: SttTargetField,
      val isSameFieldFocused: Boolean,
      val cursorOffset: Int?
  )
  ```
- **Rationale**：在语音按钮触摸 `Down` 事件触发的瞬间进行锁存。此时焦点尚未因为按钮点击而被系统切换，能够捕获最为准确的光标位置。

### 2. 重构 `TextFieldValue` 的同步机制
- **方案**：移除 `remember(title)`、`remember(content)`、`remember(ownThoughts)` 中的依赖 key。使 `TextFieldValue` 的文本只通过在输入框 `onValueChange` 中直接对内部 State 进行更新，同时仅在必要时同步字符串给外部上层回调 `onTitleChange`。
- **Rationale**：规避输入法拼音过程中的 composition 覆盖与光标强行拉回文本末尾。

### 3. 光标处精准插入与语义连接
- **方案**：
  - 如果 `isSameFieldFocused` 为 true 且 `cursorOffset != null`：
    对当前 `TextFieldValue.text` 使用 `replaceRange(cursorOffset, cursorOffset, recognizedText)` 插入。新的 `selection` 设置为 `TextRange(cursorOffset + recognizedText.length)`。
  - 如果为追加模式：
    对单行框 `TITLE` 使用空格连接 `"$old $new"`；对多行框 `CONTENT` / `OWN_THOUGHTS` 如果尾部无换行，使用 `"\n$new"` 追加。

## Risks / Trade-offs

- **[Risk]** 用户在输入法拼音合成未完成时按下语音按钮。
  - **Mitigation**：优先读取 `selection.min` 作为安全插入点。
- **[Risk]** 在草稿装载或加载已有日记时，文本初次填充 `TextFieldValue` 需初始化。
  - **Mitigation**：通过内部 `LaunchedEffect(initialValue)` 仅在首次非空或初始化时同步一次 `TextFieldValue`，绝不在打字响应过程重置 `TextFieldValue`。

## Migration Plan

本次更改为纯前端逻辑调整，不涉及数据库 Migration。修改完成后直接在模拟器/真机测试日记编辑流程。

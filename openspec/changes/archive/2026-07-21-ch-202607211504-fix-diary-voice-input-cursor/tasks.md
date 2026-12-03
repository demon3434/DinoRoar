## 1. 锁存交互机制与组件接口改动

- [x] 1.1 在 `LogCreateSttComponents.kt` 的 `VoiceInputButton` 添加 `onPressStart: (SttTargetField) -> Unit` 回调参数，并在 pointerInput 按下瞬间触发调用
- [x] 1.2 在 `LogCreateSections.kt` 中为 3 个 `OutlinedTextField` 加上 `onFocusChanged` 监听，跟踪当前聚焦的文本框

## 2. 表单输入框 TextFieldValue 状态管理重构

- [x] 2.1 重构 `LogCreateFormSection` 中 `titleState`、`contentState` 与 `ownThoughtsState` 的 `remember` 方式，移除带 `title`/`content`/`ownThoughts` 依赖 key 的重复重新初始化逻辑
- [x] 2.2 修复初始草稿和编辑初始化数据填充，避免在输入打字过程中引起选区 `selection` 与组合框 `composition` 被强行抹除

## 3. 语音转写结果场景算法实现

- [x] 3.1 在 `LogCreateFormSection` 中实现 `onPressStart` 处理函数，锁存按下按键瞬间的目标字段、是否同字段获焦以及选区 `cursorOffset`
- [x] 3.2 实现重构后的 `handleAppendText` 逻辑：支持同字段光标处精准插入与跨字段/未聚焦文本框末尾平滑追加
- [x] 3.3 验证处理输入框在中间插入时不插入非法换行符的边界行为

## 4. 验证与回归测试

- [x] 4.1 验证光标在文本框已有文字中间时，语音识别文字正常原位插入且不替换原有文字
- [x] 4.2 验证未在 3 个输入框获焦或光标在框 A 但按框 B 语音按钮时，识别结果正确追加在框 B 末尾
- [x] 4.3 验证中文拼音输入法联想高亮词（Composition）打字过程不受语音锁存影响

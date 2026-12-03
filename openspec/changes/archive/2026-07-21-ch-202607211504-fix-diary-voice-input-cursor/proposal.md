## Why

在日记编辑页面中，用户长按“按下说话”按钮进行语音转写时，转写出的文字存在插入点错误与文字覆盖替换的问题。具体表现为：当光标处于输入框已有文字中间时，新识别文本会误替换光标处的词语；同时缺少对按下按钮时刻光标所在文本框及插入点位置的精确捕获机制，导致无法准确在光标处插入或在非当前框末尾追加。

## What Changes

- **精准文本插入机制**：根据长按说话按键瞬间的焦点与光标位置，区分 3 种语音文本插入场景：
  1. 光标停留在该文本框：识别成功后在记录的光标插入点处插入文本；
  2. 光标不在 3 个文本框中：识别成功后在该文本框末尾追加；
  3. 光标停留在 A 文本框，但点击了 B 或 C 的说话按钮：识别成功后在对应的 B 或 C 文本框末尾追加。
- **防止文字替换与拼音断流**：重构 `TextFieldValue` 状态管理，消除由于 `remember(text)` 重新初始化导致的 Selection 和 Composition 状态丢失问题。
- **智能连接符**：优化段落与词语之间的连接逻辑，避免在句子中间插入时插入多余换行符拆断语句。

## Capabilities

### New Capabilities
- `diary-voice-input`: 定义写日记页面中 3 个输入框（标题、事情经过、我的感想）在按住说话识别成功后的文本插入点定位与选区处理规范。

### Modified Capabilities

## Impact

- `LogCreateFormSection` & `LogCreateSections.kt`：重构 `TextFieldValue` 状态提升与长按事件按键瞬间的 `cursorOffset` / `focus` 捕获逻辑。
- `VoiceInputButton` & `LogCreateSttComponents.kt`：增加触发手势开始回调，以便上层在 Pointer Down 瞬间记录焦点与选区状态。

## 1. 语音文本智能拼接与状态模型抽离

- [x] 1.1 新建 `LogCreateSttTextMerger.kt`，定义 `SttTargetField`（含中文短标签映射）、`VoiceInputLatch` 光标锁存模型以及 `smartMergeVoiceText` 纯函数（支持尾部已有标点直接紧接、无标点时正文/感想自动补 `，` 且标题补空格、段中插入去重双标点），并通过本地单元测试覆盖中英文及段中插入多场景断言验证。

## 2. 右下角灵动胶囊与底部「霓虹恐龙语音岛」组件实现

- [x] 2.1 重构 `LogCreateSttComponents.kt`（如超出 350 行则拆分手势/靶心子文件，确保单文件 ≤ 500 行），废弃全屏黑罩 `CenterWaveHud` 与旧版 `VoiceInputButton`，实现右下角悬浮待命胶囊（左侧无键盘目标框切换器 `标题/经过/感想` + 右侧语音触发区）及底部居中展开的「霓虹恐龙语音岛」视图（免提锁定态、长按对讲态、上方圆形 `✕ 取消` 与 `🔒 锁定` 磁吸放大靶心、非阻塞流光转写态、动态音浪与录音秒表），确认各状态 UI 编译无误。
- [x] 2.2 实现 0ms 热启动双模混合手势状态机与触觉反馈：手指按下瞬间调用 `SoftwareKeyboardController.hide()` 收起软键盘并启动 `SttCoordinator` 采集；`< 250ms` 松手切入免提锁定模式；`≥ 250ms` 持续按住浮现双靶心，滑入 `✕` 红圈放大 `1.3x` 并触发 `HapticFeedback` 震动且松手丢弃录音，滑入 `🔒` 松手转入免提锁定，正常松手立即执行转写，确认协程生命周期与 `DisposableEffect` 销毁清理安全。

## 3. 日记编辑页顶层挂载与输入法（IME）零干扰集成

- [x] 3.1 修改 `LogCreateSections.kt`：移除「3. 日记标题」「4. 事情经过」「5. 我的感想」标题行右侧的 3 个旧 `VoiceInputButton`；接入外部传入的 `activeSttTargetField` 为对应 `OutlinedTextField` 渲染霓虹高亮指示边框；同步文本框 `onFocusChanged` 至目标字段；接入 `smartMergeVoiceText` 并移除转写完成后三处强制唤起输入法的 `FocusRequester.requestFocus()` 调用，验证语音写入后软键盘保持收起不重弹。
- [x] 3.2 修改 `LogCreateContent.kt`：移除旧版 `CenterWaveHud` 蒙层，管理全局 `activeSttTargetField`（空白新建默认指向 `TITLE`，标题首次语音写入后若正文为空自动顺延至 `CONTENT`），在 `Scaffold` 外层顶层 `Box` 挂载霓虹恐龙语音岛组件（叠加 `navigationBarsPadding()` 与 `imePadding()` 使键盘弹起时胶囊自动上浮），并将滚动列表底部留白增至 `84.dp` 以确保滚到底部时不遮挡双通道保存按钮。

## 4. 编译校验与签名版 Release APK 构建

- [x] 4.1 运行 Android 单元测试（`.\gradlew.bat testDebugUnitTest`）验证智能标点拼接及现有测试套件全部通过。
- [x] 4.2 执行根目录打包脚本 `scripts\build_apk.bat release` 完成 Release 编译签名，验证 `android\app\build\outputs\apk\release\app-arm64-v8a-release.apk` 成功生成且无编译告警错误。


## Context

当前日记编辑页（`LogCreateScreen`）包含三个基础文本域：日记标题、事情经过、我的感想。后端拥有运行于 `stt:18000` 容器中的 SenseVoice-Small 识别引擎。本次设计旨在将客户端长按语音录音与后端代理透传接口串联，实现免手打的语音转文本体验。

## Goals / Non-Goals

**Goals:**
- 在 Android 端 3 个文本框标题最右侧提供 `🎙️`（Studio Microphone）专属图标按钮。
- 支持长按录音、松开提交、上滑 50dp 取消的按压手势与遮罩反馈（Center Wave HUD）。
- 在 FastAPI 主后端提供可鉴权、安全代理转发的 `POST /api/stt/transcribe` 接口。
- 转写成功后智能追加文本至目标输入框。
- 同步输出 Android 端配套中文开发接口文档。

**Non-Goals:**
- 不支持流式实时边说边转写（SenseVoice 为离线文件识别模式）。
- 不支持在线声音合成（TTS）。

## Decisions

1. **图标与交互方案选型**
   - **选型**：使用纯 Emoji 字符 `🎙️` 搭配胶囊状触控按钮。
   - **理由**：比普通话筒更加专业别致，且原生支持无缝渲染，防遮挡依靠全屏/居中 HUD。

2. **后端代理转发架构**
   - **选型**：FastAPI 主后端路由转发（`httpx.AsyncClient` 异步请求 `http://stt:18000/api/transcribe`）。
   - **理由**：避免客户端独立配置 18000 端口及跨域/凭证泄露风险，符合已有服务组网约定。

3. **Android 手势与 HUD 反馈**
   - **选型**：使用 Compose `pointerInput` 与 `detectTapGestures` 自定义按压控制。
   - **理由**：准确捕捉按压起止时刻及位移，手势松开立刻终止录制并切入识别状态。

## Risks / Trade-offs

- **[Risk]** 音频解码格式兼容问题 → **Mitigation**: 使用原生 `AudioRecorder` 录取兼容性最佳的 `m4a` (AAC) 或 `wav` 格式，服务端通过 `ffmpeg` 自动转码至 16kHz PCM 单声道。
- **[Risk]** 网络超时与用户中途离开页面 → **Mitigation**: 在协程 `Dispatchers.IO` 中异步请求，并在控件 `onDispose` 时清理临时录音文件。

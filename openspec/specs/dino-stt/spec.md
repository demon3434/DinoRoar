# dino-stt Specification

## Purpose
TBD - created by archiving change ch-202607051928-initialize-dinoroar. Update Purpose after archive.
## Requirements
### Requirement: 本地 SenseVoice-Small ONNX 语音转文字接口
系统应当（SHALL）部署一个独立的、针对 CPU 优化的 Docker 容器，运行 SenseVoice-Small ONNX 运行时，并暴露 REST API 用以转写由 Android 客户端发送的音频文件。

#### Scenario: 在 CPU 上成功转写中文语音
- **WHEN** 一个包含中文语音的 `.opus` 或 `.aac` 格式音频文件被发送至 `/api/transcribe`
- **THEN** 该服务在 CPU 上执行经过 AVX2 加速的推理，并在 500 毫秒内返回包含转写文字、标点符号以及情绪/事件标签（如哭声或笑声）的 JSON 响应数据


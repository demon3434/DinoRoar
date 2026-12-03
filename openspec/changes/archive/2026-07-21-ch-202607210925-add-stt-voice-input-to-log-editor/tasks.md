## 1. 服务端 STT 代理转发路由开发

- [x] 1.1 在 `backend/app/routers/stt.py` 中新增 `POST /api/stt/transcribe` 路由，支持接收 Multipart 音频文件并代理至内网 STT 容器
- [x] 1.2 在 `backend/app/main.py` 中注册 `stt.router`

## 2. Android 客户端 API 与网络层改造

- [x] 2.1 在 `DinoApiService.kt` 中定义 `transcribeAudio(file: MultipartBody.Part)` Retrofit 方法及 `SttTranscribeResponse` 模型
- [x] 2.2 在 `LogCreateScreen.kt` / `LogCreateViewModel.kt` 中加入发起语音转写协程及智能追加逻辑

## 3. Android 客户端 UI 与交互手势实现

- [x] 3.1 在 `LogCreateSections.kt` 的 `LogCreateFormSection` 中为标题、事情经过、我的感想标题行添加带有 `🎙️` 的语音交互胶囊按钮
- [x] 3.2 实现长按录音、上滑 50dp 取消手势，以及包含动态波形提示的 `CenterWaveHUD` 悬浮组件
- [x] 3.3 处理权限校验与音频文件释放，确保转写完成无临时文件泄露

## 4. 双端协同与中文文档输出

- [x] 4.1 按项目约定在 `../DinoRoar-Android/docs/` 目录下生成统一的 Android 端 STT 语音输入接入开发文档

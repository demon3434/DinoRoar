## ADDED Requirements

### Requirement: 日记编辑页文本框语音转文字输入 (STT Input)
系统必须 (MUST) 允许用户在日记编辑页面的“日记标题”、“事情经过”及“我的感想”三个文本框标题同行最右侧，通过长按 `🎙️` 按钮录制语音，并发送至后端进行 STT 识别后自动追加到文本框中。

#### Scenario: 成功长按录音并转写文本
- **WHEN** 用户在“事情经过”标题行的 `🎙️` 按钮上长按说话，并在结束说话后松开手势
- **THEN** 系统展示 `Center Wave HUD` 音纹浮层，并在 STT 接口返回转写结果后自动将文本追加至“事情经过”文本框中

#### Scenario: 上滑取消语音录制
- **WHEN** 用户长按 `🎙️` 按钮录音期间向上滑动手指超过 50dp
- **THEN** `Center Wave HUD` 浮层显示红色取消警告，用户松手后系统停止录音并删除临时音频文件，不发起接口请求

### Requirement: FastAPI 服务端 STT 代理转发 (STT Proxy)
服务端必须 (MUST) 提供 `POST /api/stt/transcribe` 代理接口，接收客户端上传的音频文件并透传转接至 Compose 网络内的 STT 独立引擎。

#### Scenario: 透传音频并返回转写结果
- **WHEN** 客户端提交包含 Multipart 音频文件的 `POST /api/stt/transcribe` 请求
- **THEN** 服务端异步向 `http://stt:18000/api/transcribe` 发送请求，并将获得的 `text` 与 `emotion` JSON 结果返回给客户端

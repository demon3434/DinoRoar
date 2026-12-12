# DinoRoar STT 语音输入 Android 端协同开发与接口文档

## 一、 架构概述与设计目标

为提升用户在“日记编辑”页面的记录效率与倾诉体验，系统对接后端基于 SenseVoice-Small ONNX 的语音识别（STT）服务。用户可以通过长按日记标题、事情经过、我的感想三个文本框标题同行最右侧的 `🎙️`（Studio Microphone）专属图标按钮，录制语音并将文字自动追加转写填入。

## 二、 服务端接口规范

主后端统一暴露 STT 代理转译接口，避免客户端直接访问底层的 18000 端口：

- **请求路径**：`POST /api/stt/transcribe`
- **请求格式**：`multipart/form-data`
- **请求参数**：
  - `file`: 录制的音频文件二进制流（支持 `.m4a` / `.wav` / `.mp3` / `.opus` 等常用格式）。
- **响应格式**：`application/json`
- **响应示例**：
  ```json
  {
    "text": "今天去公园里看到了好多小白鸽，心里非常高兴！",
    "emotion": "开心",
    "raw_tags": ["zh", "HAPPY", "speech"]
  }
  ```

## 三、 Android 端组件与手势交互设计

### 1. 核心组件
- **`VoiceInputButton`** (`com.example.dinoroar.ui.diary.LogCreateSttComponents.kt`)：
  带 `🎙️` 字符的胶囊交互按钮。内部集成手势识别（Press / Drag Offset）与权限拦截，并统一负责调起 `AudioRecorder` 录制及网络发送。
- **`CenterWaveHud`**：
  位于屏幕中央的半透明高斯模糊音浪浮层。录音时展现多条音频分贝波动柱与手势撤销引导提示；转写状态下转为 Progress 进度提示。

### 2. 手势状态转移表

| 状态 | 用户操作 | UI / HUD 表现 | 处理逻辑 |
| :--- | :--- | :--- | :--- |
| **空闲** | 无 | 呈现 `🎙️ 按住说话` | 随时准备捕获 TouchDown 手势 |
| **录音中** | 按住按钮不放 | 按钮背景变高亮红色；屏幕中央弹出 `CenterWaveHud` 音浪浮层 | 启动 `AudioRecorder` 录取 `m4a` 临时音频 |
| **上滑取消** | 按住同时向上滑位移 > 120px | 按钮及 HUD 转换为警告红色，提示“松开取消” | 处于丢弃缓冲区准备状态 |
| **识别中** | 正常松开手势 | HUD 切换为 `🦖 小恐龙正在识别中...` Spinner 圈 | 协程向 `POST /api/stt/transcribe` 发送文件，成功后追加文字并清除临时文件 |

## 四、 核心接口定义 (`DinoApiService.kt`)

```kotlin
@Multipart
@POST("api/stt/transcribe")
suspend fun transcribeAudio(
    @Part file: MultipartBody.Part
): SttTranscribeResponse

@Serializable
data class SttTranscribeResponse(
    val text: String,
    val emotion: String = "平静",
    val raw_tags: List<String> = emptyList()
)
```

## 五、 数据清理与内存安全约定

1. 每次录音生成的 `m4a` 文件均存储在应用 `cacheDir` 目录下。
2. 无论语音识别成功、失败或是手势上划取消，系统在 `finally` 协程块中强制执行 `file.delete()` 物理清理，严禁垃圾临时文件常驻存储盘。


---

## 补充：动态语音模型目录、多引擎家族支持与 SHA256 热更新（2026-12）

### 1. 多引擎家族通用支持 (`LocalSherpaEngine.kt`)
基于内置 `sherpa-onnx-2.0.3.aar`，Android 端已一次性接通以下 8 大离线 ASR 引擎家族，服务端在 Web Admin 后台新增任意同家族模型时，Android 端无需修改代码或升级 APK 即可动态展示、下载并加载推理：

| `engine_type` | 对应 `sherpa-onnx` 配置类 | 目录内必需权重匹配规则 |
| :--- | :--- | :--- |
| `offline_sensevoice` | `OfflineSenseVoiceModelConfig` | 单 `.onnx` + `tokens.txt` |
| `offline_paraformer` | `OfflineParaformerModelConfig` | 单 `.onnx` + `tokens.txt` |
| `offline_whisper` | `OfflineWhisperModelConfig` | 含 `encoder` 与 `decoder` 的 `.onnx` + `tokens.txt` |
| `offline_transducer` | `OfflineTransducerModelConfig` | 含 `encoder`、`decoder`、`joiner` 的 `.onnx` + `tokens.txt` |
| `offline_fire_red_asr` | `OfflineFireRedAsrModelConfig` | 含 `encoder` 与 `decoder` 的 `.onnx` + `tokens.txt` |
| `offline_fire_red_asr_ctc` | `OfflineFireRedAsrCtcModelConfig` | 单 `.onnx` + `tokens.txt` |
| `offline_dolphin` | `OfflineDolphinModelConfig` | 单 `.onnx` + `tokens.txt` |
| `offline_zipformer_ctc` | `OfflineZipformerCtcModelConfig` | 单 `.onnx` + `tokens.txt` |

### 2. 存量模型 SHA256 热更新机制
- `SttModelManager.kt` 在模型下载解压校验通过后，于本地模型目录写入 `.sha256` 标记文件；
- 每次刷新 `GET /api/stt/status` 时比对本地 `.sha256` 与服务端最新 `sha256`：若不一致则在 `SttModelItemUi` 中置 `hasUpdate = true`；
- 设置页卡片自动显示 **「有新版本」** 徽标与 **「⬆ 更新」** 按钮，点击后流式下载校验并原子替换本地模型目录（安全释放旧推理句柄），实现免重装 APK 热更新。

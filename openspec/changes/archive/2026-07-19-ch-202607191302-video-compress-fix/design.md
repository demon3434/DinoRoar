# 设计方案：视频压缩全面修复与增强

## 整体架构

本次改动集中在三个文件：
- `MediaCompressor.kt`：核心压缩逻辑、全档参数调整、HEVC 支持
- `LogCreateScreen.kt`：修复全局设置与压缩参数的联通断层
- `SettingsScreen.kt`：新增 360P 档位 UI 选项

---

## Bug 1 修复：全局设置联通

### 问题

`processAndAddVideo` 调用 `compressVideo(uri, selectedVideoResolution)`，
而 `selectedVideoResolution` 来自 ViewModel 默认值 `"720p"`，与 `securePrefs.globalVideoQuality` 完全断开。

### 修复方案

在 `LogCreateScreen.kt` 的 `processAndAddVideo` 函数中，
将 `selectedVideoResolution` 替换为 `securePrefs.globalVideoQuality`：

```kotlin
// 修改前
val compressed = mediaCompressor.compressVideo(uri, selectedVideoResolution)

// 修改后
val compressed = mediaCompressor.compressVideo(uri, securePrefs.globalVideoQuality)
```

---

## Bug 2 修复：转码失败诊断与加固

### 修复方案

**Step 1：完整暴露 stacktrace**

```kotlin
} catch (e: Exception) {
    Log.e(TAG, "Transcode failed [${e.javaClass.simpleName}]: ${e.message}", e)
    return false
}
```

**Step 2：安全获取视频宽高**

```kotlin
val srcWidth = try { srcFormat.getInteger(MediaFormat.KEY_WIDTH) } catch (e: Exception) { 0 }
val srcHeight = try { srcFormat.getInteger(MediaFormat.KEY_HEIGHT) } catch (e: Exception) { 0 }
if (srcWidth <= 0 || srcHeight <= 0) {
    Log.e(TAG, "Invalid source dimensions: ${srcWidth}x${srcHeight}")
    return false
}
```

**Step 3：保证 dstWidth 最小值**

```kotlin
var dstWidth = ((dstHeight * ratio).toInt() / 16) * 16
dstWidth = maxOf(dstWidth, 16)
```

---

## 方案 A：全档位降低码率目标值

| 档位 | 原码率 | 新码率 | 降幅 |
|------|--------|--------|------|
| 360p | （无） | 250 Kbps | 新增 |
| 480p | 800 Kbps | 400 Kbps | -50% |
| 720p | 1500 Kbps | 900 Kbps | -40% |
| 1080p | 2500 Kbps | 1500 Kbps | -40% |

```kotlin
val targetHeight = when (resolution) {
    "360p"  -> 360
    "480p"  -> 480
    "720p"  -> 720
    "1080p" -> 1080
    else    -> 720
}
val targetBitrate = when (resolution) {
    "360p"  -> 250 * 1024
    "480p"  -> 400 * 1024
    "720p"  -> 900 * 1024
    "1080p" -> 1500 * 1024
    else    -> 900 * 1024
}
```

---

## 方案 B：拉长关键帧间隔（全档位）

日记场景以说话/低动态为主，P 帧压缩效率极高，拉长 I 帧间隔对播放无影响。

```kotlin
val iFrameInterval = when (resolution) {
    "360p"  -> 10
    "480p"  -> 8
    "720p"  -> 8
    "1080p" -> 6
    else    -> 8
}
encoderFormat.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, iFrameInterval)
```

---

## 方案 C：启用 VBR 模式（全档位）

```kotlin
encoderFormat.setInteger(
    MediaFormat.KEY_BITRATE_MODE,
    MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
)
```

**效果**：说话/静止片段自动降至几十 Kbps；仅在运动片段提高码率。
**兼容性**：Android API 21+ 全面支持，无风险。

---

## 方案 D：HEVC (H.265) 编码 + H.264 Fallback（全档位）

### 决策流程

```
compressVideo(uri, resolution)
       │
       ├─── doTranscodeVideo(..., preferHevc = true)
       │           │
       │     isHevcEncoderAvailable()?
       │           ├── YES → 用 HEVC 编码
       │           └── NO  → 用 H.264 编码
       │           │
       │     成功? ─── YES → return true
       │           │
       │           └── NO（编码器异常）
       │
       ├─── doTranscodeVideo(..., preferHevc = false)  ← HEVC Fallback
       │           │
       │     H.264 编码
       │     成功? ─── YES → return true
       │           │
       │           └── NO
       │
       └─── 复制原始文件（兜底保证业务可用）
```

### `isHevcEncoderAvailable()` 实现

```kotlin
private fun isHevcEncoderAvailable(): Boolean {
    return try {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        val testFormat = MediaFormat.createVideoFormat(
            MediaFormat.MIMETYPE_VIDEO_HEVC, 1280, 720
        )
        testFormat.setInteger(MediaFormat.KEY_BIT_RATE, 900 * 1024)
        testFormat.setInteger(MediaFormat.KEY_FRAME_RATE, 30)
        testFormat.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 8)
        testFormat.setInteger(
            MediaFormat.KEY_COLOR_FORMAT,
            MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
        )
        list.findEncoderForFormat(testFormat) != null
    } catch (e: Exception) {
        Log.w(TAG, "HEVC encoder availability check failed", e)
        false
    }
}
```

### `doTranscodeVideo` 签名扩展

```kotlin
private fun doTranscodeVideo(
    inputUri: Uri,
    outputFile: File,
    targetHeight: Int,
    targetBitrate: Int,
    iFrameInterval: Int,
    preferHevc: Boolean = true
): Boolean
```

---

## 新增 360P 档位 UI（SettingsScreen.kt）

在 `qualities` 列表头部插入 360p 选项：

```kotlin
val qualities = listOf(
    Pair("360p",  "极小体积 (360P) [日记留影最省空间]"),  // 新增
    Pair("480p",  "标清流畅 (480P) [适合家庭小空间调试]"),
    Pair("720p",  "高清标准 (720P) [清晰省流最佳比例]"),
    Pair("1080p", "超清画质 (1080P) [细节饱满画幅清晰]")
)
```

同时更新当前质量 label 显示：

```kotlin
val qualityLabel = when (securePrefs.globalVideoQuality) {
    "360p"  -> "极小 (360P)"
    "480p"  -> "标清 (480P)"
    "720p"  -> "高清 (720P)"
    "1080p" -> "超清 (1080P)"
    else    -> "高清 (720P)"
}
```

---

## 整体效果叠加估算

| 场景 | 修复前 | 仅修 Bug | + A+B+C | + D(HEVC) |
|------|--------|---------|---------|-----------|
| 360p / 20s | ~60 MB | ~0.8 MB | ~0.4 MB | ~0.25 MB |
| 480p / 20s | ~60 MB | ~1.3 MB | ~0.7 MB | ~0.4 MB |
| 720p / 20s | ~60 MB | ~2.4 MB | ~1.2 MB | ~0.7 MB |
| 1080p / 20s | ~60 MB | ~4.0 MB | ~2.0 MB | ~1.2 MB |

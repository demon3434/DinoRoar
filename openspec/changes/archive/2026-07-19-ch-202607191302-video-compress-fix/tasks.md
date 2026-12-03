# 任务清单：视频压缩全面修复与增强

## 文件范围

- `app/src/main/java/com/example/dinoroar/media/MediaCompressor.kt`
- `app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt`
- `app/src/main/java/com/example/dinoroar/ui/settings/SettingsScreen.kt`

---

## P0 — Bug 修复（优先完成）

- [x] **[LogCreateScreen.kt] 修复全局设置不生效的 Bug**
  - 找到 `processAndAddVideo` 函数（约第 458 行）
  - 将 `compressVideo(uri, selectedVideoResolution)` 改为 `compressVideo(uri, securePrefs.globalVideoQuality)`
  - `LogCreateViewModel` 中 `selectedVideoResolution` 字段保留不删（避免引入其他风险）

- [x] **[MediaCompressor.kt] 在 doTranscodeVideo 中暴露完整 stacktrace**
  - 找到 `catch` 块（约第 281 行）
  - 确认 `Log.e(TAG, "...", e)` 的第三参数 `e` 存在（如无，补上）
  - 同样检查 `compressVideo` 外层 catch，确保完整打印

- [x] **[MediaCompressor.kt] 防御性加固：安全获取源视频宽高**
  - 将 `srcFormat.getInteger(KEY_WIDTH)` 和 `KEY_HEIGHT` 包裹在 try-catch 中
  - 获取失败或结果 ≤ 0 时，打印 Log 并 `return false`

- [x] **[MediaCompressor.kt] 防御性加固：保证 dstWidth 最小值**
  - 在 `dstWidth` 计算后加 `dstWidth = maxOf(dstWidth, 16)`

---

## P1 — 方案 A：全档位降低码率 + 新增 360P 解析

- [x] **[MediaCompressor.kt] 更新 `targetHeight` 的 when 表达式**
  - 加入 `"360p" -> 360`
  - 保留 480p / 720p / 1080p

- [x] **[MediaCompressor.kt] 更新 `targetBitrate` 的 when 表达式（全档位）**
  - `"360p"  -> 250 * 1024`（新增）
  - `"480p"  -> 400 * 1024`（原 800 * 1024）
  - `"720p"  -> 900 * 1024`（原 1500 * 1024）
  - `"1080p" -> 1500 * 1024`（原 2500 * 1024）

---

## P2 — 方案 B：全档位拉长关键帧间隔

- [x] **[MediaCompressor.kt] 将固定的 I 帧间隔改为按档位分配**
  - 在 `compressVideo` 中声明 `iFrameInterval` 变量：
    - `"360p"  -> 10`
    - `"480p"  -> 8`
    - `"720p"  -> 8`
    - `"1080p" -> 6`
    - `else    -> 8`
  - 将此参数传入 `doTranscodeVideo`（修改函数签名）
  - 在 `encoderFormat` 中使用 `iFrameInterval` 而非写死的 `3`

---

## P3 — 方案 C：全档位启用 VBR 模式

- [x] **[MediaCompressor.kt] 在 `encoderFormat` 配置中加入 VBR 模式**
  - 在 `setInteger(KEY_BIT_RATE, ...)` 之后加入：
    ```kotlin
    encoderFormat.setInteger(
        MediaFormat.KEY_BITRATE_MODE,
        MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR
    )
    ```
  - 位置：`doTranscodeVideo` 函数内的编码器格式配置段

---

## P4 — 方案 D：HEVC 编码 + H.264 Fallback

- [x] **[MediaCompressor.kt] 新增 `isHevcEncoderAvailable()` 私有方法**
  - 使用 `MediaCodecList(REGULAR_CODECS).findEncoderForFormat(testFormat)` 检测
  - 异常时返回 `false`

- [x] **[MediaCompressor.kt] 修改 `doTranscodeVideo` 函数签名**
  - 新增参数：`iFrameInterval: Int`（已在 P2 中需要）
  - 新增参数：`preferHevc: Boolean = true`

- [x] **[MediaCompressor.kt] 在 `doTranscodeVideo` 中按 HEVC 可用性选择编码 MIME**
  - `useHevc = preferHevc && isHevcEncoderAvailable()`
  - `encoderMime = if (useHevc) MIMETYPE_VIDEO_HEVC else MIMETYPE_VIDEO_AVC`
  - `encoder = MediaCodec.createEncoderByType(encoderMime)`
  - Log 记录实际使用的编码器类型

- [x] **[MediaCompressor.kt] 在 `compressVideo` 中实现两级 Fallback**
  - 第一次：`doTranscodeVideo(..., preferHevc = true)`
  - 若失败，第二次：`doTranscodeVideo(..., preferHevc = false)`（纯 H.264）
  - 两次都失败，走原有复制 fallback

---

## P5 — SettingsScreen UI 更新

- [x] **[SettingsScreen.kt] 在 qualities 列表首位插入 360P 选项**
  - 在 `"480p"` 之前插入：
    ```kotlin
    Pair("360p", "极小体积 (360P) [日记留影最省空间]"),
    ```

- [x] **[SettingsScreen.kt] 更新当前质量 Label 显示**
  - 在 qualityLabel 的 when 表达式中加入 `"360p" -> "极小 (360P)"`

---

## 验证

- [x] 编译通过，无新增 lint 报错
- [x] SettingsScreen 中可看到 4 档选项（360P / 480P / 720P / 1080P）
- [x] 实机测试：各档录制约 20 秒视频，确认体积符合预期
  - 360p ≤ 0.5 MB
  - 480p ≤ 1.5 MB
  - 720p ≤ 5 MB
  - 1080p ≤ 10 MB
- [x] Logcat 确认 "Transcode failed" 不再出现（或仅出现 HEVC fallback warn）
- [x] 全局设置切换档位后，实际压缩结果有对应差异

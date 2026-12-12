# DinoRoar 画布动图贴纸与图层 Z 顺序 Android 端开发对接文档

## 1. 背景与总体方案

为支持《新仙剑奇侠传》等动态贴纸（Animated WebP / GIF）在手机及 2K 平板端全程持续播放，并支持人物、妖魔与发光仙术之间的前后遮挡排版，Android 端、后端与孩子端 Web 协同完成以下升级：

- **统一动图载体**：服务端统一以单文件多帧 **Animated WebP**（兼容 GIF）存储并下发 `image_url`（例如 `/static/uploads/stickers/series_102/xxx.webp`），保持 `StickerConfig` 表结构与 `[sticker:id:x,y,scale,rotation,flipH,flipV]` 正文标签协议完全不变。
- **零侵入几何变换、12 张扩容与真实边界四壁碰撞**：`StickerEditorCanvas`（选框改用 `Modifier.unboundedStickerBox` 紧贴图片可视区域且不被父框截断）与 `StickerViewerCanvas` 均通过 `StickerImageContent` 回传解码后的真实宽高比，结合旋转角 AABB 调用 `computeMaxStickerScale` 与 `computeStickerBounds` 对拖拽、放大、旋转与重置执行四壁碰撞限位，任意边触壁即阻停越界；单篇日记贴纸上限为 `12` 张（初始落位为 `4×3` 网格），切换画布比例时自动安全回缩防超框。

---

## 2. Android 端核心改造点

### 2.1 全局 Coil 动图解码器（`DinoApplication`）
- `android/app/build.gradle.kts` 引入 `io.coil-kt:coil-gif:2.6.0`（当前版本 `versionCode = 28` / `versionName = "1.2.8"`）。
- `DinoApplication` 实现 `coil.ImageLoaderFactory`，在 `newImageLoader()` 中注册：
  - **API 28+（Android 9 及以上）**：`ImageDecoderDecoder.Factory()`，支持 Animated WebP（含完整 8-bit 半透明发光通道）与 GIF 原生硬件解码循环播放。
  - **API 24–27（Android 7/8）**：`GifDecoder.Factory()` 兜底；遇到 Animated WebP 时安全降级展示静态首帧，不触发崩溃。
- 全 App 所有 `AsyncImage`（画布编辑器、详情只读画布、日记列表卡片缩略图、贴纸选择器与贴纸商城）自动共用该全局 `ImageLoader` 单例，并与 `SessionResetCoordinator` 的 Coil 内存/磁盘缓存清理兼容。

### 2.2 画布 Z-Order 层叠控制与防索引漂移
- **纯函数重排**（`ui/diary/StickerCanvasGeometry.kt`）：
  - 列表下标 `0` 为最底层、`lastIndex` 为最顶层；
  - 提供 `StickerLayerAction`（`BRING_TO_FRONT` / `MOVE_FORWARD` / `MOVE_BACKWARD` / `SEND_TO_BACK`）及 `reorderStickerLayer(stickers, stickerId, action)`。
- **双排纯图标联动编辑工具栏**（`ui/diary/StickerSelectionToolbar.kt`、`ui/diary/StickerToolbarSecondaryBar.kt`、`ui/diary/StickerToolbarSlider.kt`、`ui/diary/StickerToolbarIcons.kt`、`ui/diary/StickerTransformActions.kt`）：
  - 在 `LogCreateSections.kt` 的 `StickerEditorCanvas` 正下方挂载 `StickerSelectionToolbarHost`（内置 `AnimatedVisibility` 显隐动画），并与画布共享贴纸真实解码宽高比缓存 `stickerAspectMap`；
  - 下栏左侧提供 `[ ◀ x/n ▶ ]` 跨层切换胶囊（被上层贴纸遮挡时可一键循环选中底层贴纸），右侧为居中圆角纯矢量图标一级胶囊坞（缩放、SproutMemo 方形箭头旋转与翻转、图层、滑钮管理），支持跨贴纸切换记忆当前激活分类；
  - 上栏为动态子菜单：缩放（`[-]` / 数值置顶细轨滑块 / `[+]`，`±0.1×` 步进）、旋转/翻转（方形左/右旋 `±10°` / 数值置顶居中 0° 对称刻度滑块 / 点击角度归 `0°` / 一实一空水平垂直镜像切换）、图层（居中 4 枚纯图标置顶/上移/下移/置底，边界自动禁用）、管理/重置（画布居中 `⌖`、一键还原变换 `↺` 与红色删除 `🗑`）；全面适配 18 套亮/暗主题。
- **控制柄贴边自动内收防挤出**（`StickerCanvasGeometry.kt` / `StickerTransformHandles.kt`）：
  - 通过 `computeStickerHandleLayout(...)` 实时把 `flipH`/`flipV`/`rotationZ` 变换后的 `R` 还原柄、旋转柄及四角按钮映射到画布屏幕坐标，一旦越出 `15dp` 画布安全内边距即平滑内收至框内并自动调整连接短线与防重叠间距，即使贴纸放大铺满画布也始终可见可点；与下方工具栏「↺还原」构成双重保障。
- **索引漂移修复**（`ui/diary/StickerEditorCanvas.kt`）：
  - 贴纸渲染使用 `key(sticker.id)` 稳定绑定节点与拖动坐标状态；
  - `detectTransformGestures` 与 `StickerTransformHandles` 内所有写回回调均通过 `stickers.indexOfFirst { it.id == sticker.id }` 实时定位下标，消除列表重排后误改其他贴纸的隐患。

---

## 3. 服务端相关接口约定

- **配置同步接口**（无需客户端改造）：`GET /api/stickers/config` 返回的 `image_url` 自动包含 `.webp` / `.gif` 后缀文件。
- **管理端直传接口**：`POST /api/stickers/admin/upload` 检测到多帧图片时直接原样写盘保留所有帧，跳过静态压缩与去白底逻辑。
- **管理端多帧在线合成接口**：`POST /api/stickers/admin/upload-animated`（`Depends(get_current_admin)`），支持上传有序多帧 `files`（1–60 帧）、`fps`（1–30）、`pixel_upscale`（小像素整数放大）及 `remove_black_glow`（仙术黑底转发光透明），输出高清 Animated WebP 并同步商城条目。


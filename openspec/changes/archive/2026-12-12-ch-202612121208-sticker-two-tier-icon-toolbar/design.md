## Context

当前 Android 写日记页面的贴纸编辑区位于 `android/app/src/main/java/com/example/dinoroar/ui/diary/` 下：
- `LogCreateSections.kt`（目前 480 行）中的 `LogCreateStickerSection` 负责编排画布 `StickerEditorCanvas` 与下方的 `StickerSelectionToolbarHost`。
- 现有的 `StickerLayerToolbar.kt` 仅为单排带文字栏（`图层 x/y`、`⬆️置顶`、`上移`、`下移`、`⬇️置底`、`↺还原`），窄屏已占满，无法容纳缩放、旋转、镜像与画布居中，且 Emoji 在各安卓机型上外观不一致。
- `StickerEditorCanvas.kt` 内部维护了局部 `stickerAspectMap` 记录每张贴纸解码后的真实宽高比，导致工具栏无法得知每张贴纸的最大允许缩放比 `computeMaxStickerScale` 与居中限位边界。
- `StickerCanvasGeometry.kt` 目前已有 468 行，已接近项目规定的 500 行单文件物理上限红线。
- 参考项目 `E:\code\SproutMemo\sproutmemo-android` 的图片编辑栏（`ImageEditorToolbars.kt`、`ImageEditorSecondaryBar.kt`、`AppIcons.kt`）采用“下栏圆角胶囊主分类 + 上栏动态子菜单 + 24×24 SVG Path 解析矢量图标”的手机相册式双排架构。

动机与范围说明详见 [proposal.md](proposal.md)，具体行为约束详见 [specs/sticker-background-canvas/spec.md](specs/sticker-background-canvas/spec.md)。

## Goals / Non-Goals

**Goals:**
- 将选中贴纸浮动栏重构为下栏 4 分类纯矢量图标胶囊坞 + 上栏动态子菜单（含滑块与微调按钮）的双排联动控件栏，适配 `360dp` 等小屏手机单拇指精准操作。
- 彻底消除图标歧义：「旋转/翻转」复用 `SproutMemo` 方形箭头旋转图标（`rotate-ccw` / `rotate-cw`），「管理/重置」使用三行横滑钮管理图标（`sliders-manage`），「一键还原」使用经典环形弧箭（`reset`）。
- 支持旋转步长 `10°` 微调与 `-180°..+180°` 连续滑块（支持 `0°` 磁吸与点击角度徽标归零）、缩放 `±0.1×` 微调与连续滑块、水平/垂直镜像切换、Z 顺序调整、画布居中、一键还原与删除，并在编辑会话内记忆一级 Tab。
- 工具栏完全自适应 DinoRoar 18 套亮/暗主题色盘（`LocalAppColors.current`），确保浅色高亮主题下依然有高对比度可读性。
- 严格遵守仓库单文件 500 行上限与零死代码门禁。

**Non-Goals:**
- **不改动**画布内 6 个悬浮黑圆点控制柄（`StickerTransformHandles.kt`）的功能定义及其 `computeStickerHandleLayout` 贴边内收算法（仅修复 `StickerEditorCanvas` 外层 `graphicsLayer` 导致镜像翻转连带翻转控制柄的渲染层级问题，并令底部 `R` 在旋转下保持正立）。
- **不改动** `[sticker:id:x,y,scale,rotation,flipH,flipV]` 存储序列化协议。
- **不改动**后端、管理端、孩子端 Web 或 Android 只读详情画布 `StickerViewerCanvas.kt`。

## Decisions

### 1. 状态提升：共享贴纸真实宽高比 `stickerAspectMap`
- **决策**：将原本私有声明在 `StickerEditorCanvas.kt` 内部的 `stickerAspectMap = remember { mutableStateMapOf<String, Float>() }` 提升至 `LogCreateStickerSection`（`LogCreateSections.kt`），并分别传入 `StickerEditorCanvas` 与 `StickerSelectionToolbarHost`。
- **理由**：宽幅仙术动图或竖长角色贴纸在画布内的 `computeMaxStickerScale` 与 `computeStickerBounds` 高度依赖真实解码宽高比 `imageAspectRatio`。只有让画布与双排工具栏共享同一份 `stickerAspectMap`，缩放滑块上限、旋转自动收缩、画布居中边界以及一键还原限位才不会与画布双指手势产生偏差。
- **替代方案**：在工具栏内再次异步解码贴纸图片获取宽高比——会造成重复图片解码和瞬态不一致，予以否定。

### 2. 纯几何变换逻辑独立成 `StickerTransformActions.kt`
- **决策**：由于 `StickerCanvasGeometry.kt` 已达 468 行，新增的双排工具栏纯几何与状态变更函数统一置于新文件 `StickerTransformActions.kt`，继续复用 `StickerCanvasGeometry.kt` 导出的 `parseCanvasAspectMetrics`、`computeMaxStickerScale`、`computeStickerBounds`、`resetStickerTransform`、`reorderStickerLayer` 等底座函数。
- **核心函数设计**：
  - `normalizeStickerRotation(angleDeg: Float): Float`：将任意累计角度（如画布双指旋转产生的 `+375°` 或 `-200°`）规约至 `[-180f, 180f]`（`180f` 与 `-180f` 边界稳定映射），保证上栏角度滑块与徽标不会越界。
  - `snapRotationNearZero(angleDeg: Float, thresholdDeg: Float = 3f): Float`：供旋转滑块拖动时 `0°` 附近磁吸吸附，便于单手回正。
  - `applyStickerScale(stickers, stickerId, targetScale, canvasAspectRatio, imageAspectRatio): StickerInfo?`：限位至 `[STICKER_MIN_SCALE, maxScale]` 并重算 `computeStickerBounds` 收敛 `(x, y)`。
  - `stepStickerScale(stickers, stickerId, deltaScale, canvasAspectRatio, imageAspectRatio): StickerInfo?`：默认步进 `±0.1f`，边界截断。
  - `applyStickerRotation(stickers, stickerId, targetRotationDeg, canvasAspectRatio, imageAspectRatio): StickerInfo?`：归一化角度后先算新旋转角下的 `maxScale` 并截断 `scale`，再收敛 `(x, y)`，杜绝旋转导致角落溢出画布。
  - `stepStickerRotation(stickers, stickerId, deltaDeg = ±10f, ...): StickerInfo?`：在当前角度基础上加减 `10f` 后归一化并收敛边界。
  - `toggleStickerFlip(stickers, stickerId, horizontal: Boolean): StickerInfo?`：切换 `flipH` 或 `flipV`。
  - `centerStickerOnCanvas(stickers, stickerId, canvasAspectRatio, imageAspectRatio): StickerInfo?` & `isStickerCenteredOnCanvas(...)`：逻辑居中坐标为 `(STICKER_CANVAS_LOGICAL_W - STICKER_SIZE_DP) / 2f`（即 `152f`）与 `(metrics.logicalHeight - STICKER_SIZE_DP) / 2f`，并经当前 `computeStickerBounds` 限位保护；`isStickerCenteredOnCanvas` 允许 `0.5f` 浮点误差内判为已居中以禁用按钮。
  - `removeStickerById(stickers, stickerId): Boolean`：从列表移除指定 ID 贴纸。
  - `selectAdjacentSticker(stickers, currentStickerId, step): StickerInfo?`：按 `step`（`-1` / `+1`）在叠加图层间循环切换选中相邻贴纸，解决上层大图遮挡底层贴纸点不中问题。
- **单测覆盖**：新增纯 JVM JUnit 测试 `StickerTransformActionsTest.kt`，验证所有变换、切层循环与边界极限。

### 3. 纯矢量图标渲染与彻底消歧义（`StickerToolbarIcons.kt`）
- **决策**：借鉴 `SproutMemo` `StationeryIcon` 的 `PathParser` + Compose `Canvas` 24×24 视口缩放方案（内置 `remember(icon)` 路径解析缓存，并同时支持 `StrokePath` 与 `FillPath` 实心绘制，不引入重型图标库），在 `StickerToolbarIcons.kt` 定义全部 18 枚统一风格 24×24 矢量图标：
  - **一级胶囊坞 4 图标**：
    1. `SCALE`（缩放）
    2. `ROTATE_CW`（旋转/翻转——复用 `SproutMemo` `AppIcons.kt` 的「圆角方框 + 外旋箭头」矢量路径，避免与环形还原图标混淆）
    3. `LAYERS`（图层——三层叠放菱形片路径）
    4. `MANAGE`（管理/重置——三条横向调节滑钮路径，零弧线箭头，彻底区分旋转与还原）
  - **下栏切层胶囊图标**：`CHEVRON_LEFT`、`CHEVRON_RIGHT`
  - **二级子菜单图标**：
    - 缩放：`MINUS`、`PLUS`
    - 旋转/翻转：`ROTATE_CCW`（`-10°`，`SproutMemo` 方形逆时针箭头）、`ROTATE_CW`（`+10°`，`SproutMemo` 方形顺时针箭头）、`FLIP_HORIZONTAL`（复刻画布左下角柄：左实心 + 右空心直角三角）、`FLIP_VERTICAL`（复刻画布左上角柄：上空心 + 下实心直角三角）
    - 图层：`LAYER_TOP`（顶横线 + 向上箭头）、`LAYER_UP`（向上箭头）、`LAYER_DOWN`（向下箭头）、`LAYER_BOTTOM`（向下箭头 + 底横线）
    - 管理/重置：`CENTER_CANVAS`（方框内十字定位准星）、`RESET`（大圆弧逆时针还原箭）、`TRASH`（垃圾桶）

### 4. 双排联动交互、数值置顶精致滑块、控制柄不随镜像翻转与小屏 360dp 布局预算
- **Tab 记忆状态**：定义 `enum class StickerToolbarCategory { SCALE, TRANSFORM, LAYER, MANAGE }`，在 `StickerSelectionToolbarHost` 中以 `rememberSaveable { mutableStateOf(StickerToolbarCategory.SCALE) }` 维护；跨贴纸切换、下栏切层或取消选中后再选中均自动保留当前分类。
- **自定义数值置顶精致滑块（`StickerToolbarSlider.kt`）**：
  - 放弃 Material 3 默认粗轨与 `44dp` 高竖条滑块，自绘 `4dp` 细圆角轨道 + `12dp` 带隔离环圆形滑钮，并将实时倍率/角度数值以清晰大字号（`14sp` 等宽粗体）居中置于滑块正上方（旋转非 `0°` 时带轻量高亮胶囊，点击归 `0°`），零重叠且在手机端清晰易读；
  - 旋转模式以轨道正中为 `0°` 基准刻度向左右两侧对称高亮填充。
- **画布控制柄防镜像翻转隔离（`StickerEditorCanvas.kt` + `StickerTransformHandles.kt`）**：
  - 将 `scaleX`/`scaleY` 镜像从同时包裹贴纸图像与 `StickerTransformHandles` 的外层 `Box` 下沉至仅包裹 `StickerImageContent` 的内层 `Box`，外层仅留 `rotationZ = sticker.rotation`（数学上仍保持先镜像再旋转，与只读渲染端完全等价），传入 `computeStickerHandleLayout(..., flipH = false, flipV = false)`，同时底部 `R` 字母路径绘制反旋 `-sticker.rotation` 保持正立。
- **360dp 小屏横向空间分配**（页面左右各 `16dp` + 工具栏内左右各 `10dp`，净可用宽约 `308dp`）：
  - **上栏 · 缩放**：`34dp (－)` + `8dp` + `weight(1f)` 数值置顶滑块（约 `224dp`）+ `8dp` + `34dp (＋)` —— 轨道宽阔充裕。
  - **上栏 · 旋转/翻转**：`32dp (方形左旋)` + `6dp` + `weight(1f)` 数值置顶滑块（约 `120dp`）+ `6dp` + `32dp (方形右旋)` + `6dp` + `1dp` 分割线 + `6dp` + `32dp (⇄)` + `6dp` + `32dp (⇅)` —— 稳定收拢在 `308dp` 内。
  - **上栏 · 图层**：居中排布 4 个 `36dp` 圆形纯图标 Z 序按钮（间隔 `14dp`）。
  - **上栏 · 管理/重置**：居中排布 `36dp (⌖居中)` + `14dp` + `36dp (↺还原)` + `14dp` + `1dp` 分割线 + `14dp` + `36dp (🗑删除)`。
  - **下栏 · 切层胶囊与主分类胶囊坞两端分离对齐**：`Arrangement.SpaceBetween` 使左侧 `[ ◀ x/n ▶ ]`（宽 ~`88dp`）贴左缘、右侧 4 分类纯图标胶囊坞（宽 ~`186dp`）贴右缘，总宽 ~`274dp <= 308dp`，中间留出清晰间距且与上栏左右边缘齐平。

### 5. 18 套亮/暗主题自适应色板策略
- **问题分析**：在 `AppThemeColors.kt` 的 12 套亮色主题中，部分主题的 `neonBlue` 为低对比度浅彩色（如「元气柠檬」`#FFF176`、「暖阳燕麦」`#D7CCC8`、「海盐青蓝」`#80DEEA`），若直接用作白底下的图标前景色会导致纯图标不可辨识。
- **色板规则**（由 `StickerToolbarPalette` 基于 `LocalAppColors.current` 派生）：
  - **容器底色**：外层卡片 `cardBg.copy(alpha = if (isDark) 0.94f else 0.98f)`，边框 `neonBlue.copy(alpha = if (isDark) 0.45f else 0.55f)`；下栏胶囊坞槽底统一用 `darkBg`（在亮色主题为柔和高亮底色，在暗色主题为深槽底）。
  - **选中态胶囊与图标前景色**：
    - `isDark == true`（6 套暗色）：选中胶囊底 `neonBlue.copy(alpha = 0.22f)` + 边框 `neonBlue.copy(alpha = 0.7f)`，图标前景 `neonBlue`；未选中图标前景 `textPrimary.copy(alpha = 0.78f)`，禁用态 `0.28f`。
    - `isDark == false`（12 套亮色）：选中胶囊底 `neonBlue.copy(alpha = 0.30f)` + 边框 `neonBlue`，**选中图标前景强制采用高对比 `textPrimary`**；未选中图标前景 `textSecondary.copy(alpha = 0.85f)`，禁用态 `0.30f`。
  - **危险删除按钮**：统一使用 `neonRed` 浅底（`alpha = 0.14f`）+ `neonRed` 边框与图标色。

### 6. 文件组织与 500 行控制
| 文件路径 | 职责与预估行数 | 状态 |
| :--- | :--- | :--- |
| `ui/diary/StickerTransformActions.kt` | 纯几何动作（缩放/步进/旋转归一化/居中/翻转/删除/切层循环），~230 行 | 新增 |
| `ui/diary/StickerToolbarIcons.kt` | 24×24 矢量图标定义（含一实一空翻转与左右切层箭头）及渲染组件，~225 行 | 新增 |
| `ui/diary/StickerToolbarSlider.kt` | 数值置顶居中、4dp 细轨与中心 0° 对称刻度自绘精致滑块，~180 行 | 新增 |
| `ui/diary/StickerToolbarSecondaryBar.kt` | 4 个上栏子菜单 + 圆形图标按钮基元，~320 行 | 新增 |
| `ui/diary/StickerSelectionToolbar.kt` | `StickerSelectionToolbarHost`、下栏 `[◀ x/n ▶]` 切层胶囊 + 4 分类胶囊坞、主题色板，~360 行 | 新增 |
| `ui/diary/StickerEditorCanvas.kt` | 接收外部共享的 `stickerAspectMap`（可兼容默认参数） | 局部修改 |
| `ui/diary/LogCreateSections.kt` | 在 `LogCreateStickerSection` 提升 `stickerAspectMap` 并接入新版宿主（注意现有 480 行，需严控在 500 行内） | 局部修改 |
| `ui/diary/StickerLayerToolbar.kt` | 被取代的旧单排文字工具栏 | **删除** |
| `docs/reusable_modules_guide.md` | 登记新模块索引并移除废弃 `StickerLayerToolbar.kt` 条目 | 同步更新 |

## Risks / Trade-offs

- **[Risk] 上栏横向 Slider 拖动时被外层 `LogCreateScreen` 的 `verticalScroll` 抢夺或引发页面上下晃动** → **Mitigation**: 在上栏 `Slider` 容器及宿主卡片上叠加 `Modifier.disallowParentScroll(view)`（已在 `StickerCanvasGeometry.kt` 提供），按下即请求父级禁止拦截触摸事件。
- **[Risk] 当高宽比贴纸或大角度旋转导致 `maxCanvasScale` 接近 `1.0f` 时，Material3 `Slider(valueRange = 1f..maxScale)` 可能因上下限相等导致除零或崩溃** → **Mitigation**: UI 传入滑块的 `valueRange` 必须兜底 `1f..maxOf(maxScale, 1.05f)`，并在 `maxScale <= STICKER_MIN_SCALE + 0.005f` 时将滑块与 `+0.1×` 按钮统一设为 `enabled = false`。
- **[Risk] `LogCreateSections.kt` 当前已达 480 行，状态提升传参后容易逼近 500 行上限** → **Mitigation**: 实施时仅做最小行数传参，并在修改后立即运行 500 行上限扫描脚本；如实测超过 500 行，将 `LogCreateStickerSection` 拆入独立文件 `LogCreateStickerSection.kt` 或抽离局部按钮区。
- **[Risk] 滑块连续拖动时频繁刷新 `stickers[liveIdx] = updated` 引发不必要的整个画布重测量** → **Mitigation**: 在上栏拖动仅更新目标贴纸实例（`key(sticker.id)` 隔离各贴纸槽位），且不触发 `stickerAspectMap` 解码重建，保持 60fps 顺滑响应。


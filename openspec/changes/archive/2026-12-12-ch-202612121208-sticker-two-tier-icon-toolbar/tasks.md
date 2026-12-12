## 1. 纯几何变换动作与单元测试

- [x] 1.1 新增 `android/app/src/main/java/com/example/dinoroar/ui/diary/StickerTransformActions.kt`（严格控制在 500 行内），实现旋转归一化 `normalizeStickerRotation`、近零磁吸 `snapRotationNearZero`、按真实宽高比四壁限位缩放 `applyStickerScale` / `stepStickerScale`（`±0.1f`）、四壁安全旋转 `applyStickerRotation` / `stepStickerRotation`（`±10f`）、水平/垂直镜像切换 `toggleStickerFlip`、画布居中 `centerStickerOnCanvas` / `isStickerCenteredOnCanvas`、删除 `removeStickerById` 及跨层循环切换 `selectAdjacentSticker`；复用 `StickerCanvasGeometry.kt` 现有几何边界计算并确保文件物理行数 <= 500。
- [x] 1.2 新增 `android/app/src/test/java/com/example/dinoroar/ui/diary/StickerTransformActionsTest.kt`，覆盖 `10°` 步进与跨 `±180°` 归一化、`0°` 磁吸、宽/高贴纸连续缩放触壁截断、`1.0×` 与 `maxCanvasScale` 极值限位、大角度旋转防越界缩放回缩、不同比例画布居中与误差判等、`toggleStickerFlip`、`removeStickerById` 及 `selectAdjacentSticker` 跨层循环用例，并执行 `gradlew.bat testDebugUnitTest --tests "com.example.dinoroar.ui.diary.*"` 全部通过。

## 2. 纯矢量图标底座与双排主题色板

- [x] 2.1 新增 `android/app/src/main/java/com/example/dinoroar/ui/diary/StickerToolbarIcons.kt`（严格控制在 500 行内），借鉴 `SproutMemo` 的 `PathParser` + `Canvas` 24×24 视口缩放与路径缓存机制，支持描边与实心填充绘制，完整提供 18 枚纯矢量图标：`SCALE`、`MINUS`、`PLUS`、`ROTATE_CW` 与 `ROTATE_CCW`（直接复用 `SproutMemo` 方形箭头路径）、一实一空风格的 `FLIP_HORIZONTAL` / `FLIP_VERTICAL`、`LAYERS`、`LAYER_TOP`、`LAYER_UP`、`LAYER_DOWN`、`LAYER_BOTTOM`、`CHEVRON_LEFT` / `CHEVRON_RIGHT`、`MANAGE`（三行横滑钮管理图标）、`CENTER_CANVAS`、`RESET` 与 `TRASH`。

## 3. 双排联动工具栏实现与状态提升

- [x] 3.1 新增 `android/app/src/main/java/com/example/dinoroar/ui/diary/StickerToolbarSlider.kt` 与 `StickerToolbarSecondaryBar.kt`（均严格控制在 500 行内），实现带正上方居中数值标签的精致 4dp 细轨圆形滑钮滑块（旋转模式支持中心 `0°` 基准刻度与点击数值归零，无任何遮挡重叠，叠加 `disallowParentScroll` 防父级抢滑）及 4 套上栏二级子菜单（缩放、旋转/翻转、居中 4 枚纯图标图层 Z 序、管理/重置）。
- [x] 3.2 新增 `android/app/src/main/java/com/example/dinoroar/ui/diary/StickerSelectionToolbar.kt`（严格控制在 500 行内），实现 `StickerToolbarCategory` 与记忆上次激活分类的双排联动宿主 `StickerSelectionToolbarHost`、下栏左侧 `[ ◀ x/n ▶ ]` 跨层切换选中胶囊与右侧 4 项纯图标一级胶囊坞，以及基于 `LocalAppColors.current` 派生的 `StickerToolbarPalette`（适配 12 亮 + 6 暗共 18 套主题）。
- [x] 3.3 修改 `android/app/src/main/java/com/example/dinoroar/ui/diary/StickerEditorCanvas.kt`、`StickerTransformHandles.kt` 与 `LogCreateSections.kt`：将 `stickerAspectMap` 从 `StickerEditorCanvas` 提升到 `LogCreateStickerSection` 供画布与工具栏共享，接入新版 `StickerSelectionToolbarHost`；将镜像变换 `scaleX`/`scaleY` 下沉至图像内层并令底部 `R` 反向旋转保持正立，彻底解决贴纸翻转时 6 个控制柄跟着倒置的问题并保留完整 `15dp` 内收逻辑；删除旧文件 `StickerLayerToolbar.kt` 且全仓检索确认零残留引用。

## 4. 质量门禁、测试编译与文档同步

- [x] 4.1 在仓库根目录执行 Android 单元测试与 Release APK 构建（`gradlew.bat testDebugUnitTest` 与 `scripts\build_apk.bat release`），确认全部 82 条单元测试通过且 `android/app/build/outputs/apk/release/app-arm64-v8a-release.apk` 成功生成。
- [x] 4.2 运行 `docs/reusable_modules_guide.md` 记载的三端 500 行上限扫描命令，确认本次新增及修改的所有 `.kt` 文件均不超过 500 行；同步更新 `docs/reusable_modules_guide.md`（移除已删除的 `ui/diary/StickerLayerToolbar.kt`，登记新可复用模块与导出符号）及按需刷新 `docs/android/DinoRoar_画布动图贴纸与图层Z顺序Android端开发对接文档.md` 中的工具栏描述。

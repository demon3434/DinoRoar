## Context

在 DinoRoar-Android 系统中，用户可以在日记中装饰卡通恐龙贴纸。当前实现的缺陷在于，贴纸在 Canvas 上的显示尺寸硬编码为 `56.dp`。
由于画布在不同设备上的宽度（$W_{box\_dp}$）通常跟随屏幕拉伸，这会导致贴纸在宽屏（如平板、折叠屏）上相对于背景画面显得极其微小。
另外，原来的拖拽物理边界是由物理缩放系数 $scaleX$ 动态参与计算的，这导致不同设备上的逻辑坐标边界是不恒定的，进而引起了跨设备同步时的贴纸坐标越界和截断。

## Goals / Non-Goals

**Goals:**
- **自适应比例对齐**：通过归一化公式，使得贴纸在 Android 和 Web 双端渲染出的物理尺寸及相对位置高度协调且保持完全一致。
- **恒定拖拽视口**：确保贴纸在逻辑坐标系中具有恒定的大小（$56f$）和恒定的拖动边界（$maxLogicX = 304f$），彻底杜绝跨设备坐标截断。
- **零延迟提前占位**：贴纸的位置计算不依赖图片的异步加载结果，仅依赖外层容器在首帧渲染时的物理宽度，实现完美的无抖动预渲染。
- **平滑兼容存量数据**：完美兼容目前已有的贴纸坐标数据格式。

**Non-Goals:**
- **后端模型重构**：不修改后端关于贴纸和画布的存储协议。
- **历史数据重写**：无需运行后端迁移脚本来批量重置旧数据（当前存量贴纸日记极少，主要依靠自愈或用户手动微调）。

## Decisions

### 1. 采用“方案 A+（归一化视口自适应系统）”作为双端统一模型
- **决策理由**：根据后端 [CanvasInstance](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/models.py#L222) 的设计，所有的画布背景图在上传入库时就已经被分割成了与外层容器长宽比完全一致的独立文件（16:9, 4:3, 1:1, 2:1）。因此，容器没有发生实质性的二次 Crop 裁剪。在这套背景图无裁剪的业务模型下，基于容器的比例坐标在视觉上直接等价于基于图片像素的定位。
- **对比方案 B**：方案 B 需要组件在渲染前等待图片异步加载并探测其分辨率元数据，这会带来渲染闪烁跳变，且对于无底图的纯色画布需要单独的 fallback 分支。方案 A+ 仅依赖首帧立即可知的容器宽度即可计算，同时具备方案 A 的高鲁棒性、零延迟提前占位和方案 B 的跨端比例一致性，为工程最优解。

### 2. 双端渲染算法的对齐实现
Android Compose 端和 Web 端（HTML5/JS）均采用以下镜像换算公式：
- **逻辑基准**：逻辑宽度 $W_{logical} = 360f$，贴纸逻辑尺寸 $S_{logical} = 56f$。
- **Android 侧**：
  - 计算 scale：`scaleX = canvasW / 360f`，`scaleY = canvasH / logicalHeight`。
  - 贴纸物理尺寸：`stickerSizeDp = 56f * scaleX`。
  - 贴纸偏移：`x = offsetX * scaleX`, `y = offsetY * scaleY`。
- **Web 侧**：
  - 计算 scale：`scaleX = W_container_px / 360`，`scaleY = H_container_px / logicalHeight`。
  - 贴纸物理尺寸：`stickerSizePx = 56 * scaleX`。
  - 贴纸物理偏移：`left = offsetX * scaleX`, `top = offsetY * scaleY`。

## Risks / Trade-offs

- **[Risk] 旧有日记坐标越界**：部分旧数据可能因为计算出的逻辑最大值在新边界 $304f$ 之外而被截断。
- **[Mitigation] 容错处理**：在 [StickerViewerCanvas.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/StickerViewerCanvas.kt) 渲染时采用 `.coerceIn(0f, maxLogicX)` 自动防越界处理，在用户再次编辑并保存该日记时自动写入最新的合法坐标，实现自愈。

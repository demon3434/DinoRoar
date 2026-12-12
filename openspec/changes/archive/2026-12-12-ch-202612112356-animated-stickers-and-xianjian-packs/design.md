## Context

当前手账画布贴纸功能（参见 [proposal.md](./proposal.md)）在三端均依赖静态单帧图像管线：Android 使用 `coil-compose`（未配置 `coil-gif` 解码器），后端保存与导入贴纸时会调用 Pillow `Image.save(..., optimize=True)` 导致多帧文件退化为首帧，Vue 管理端上传弹窗强制通过 `<canvas>` 裁切为 `256×256` 静态 PNG，且画布选中贴纸后缺少层叠前后顺序（Z-Index）调整能力。同时，在现有 `StickerEditorCanvas.kt` 中 `stickers.forEachIndexed` 未绑定稳定 `key(sticker.id)` 且在手势回调中捕获固定 `index`，引入 Z 顺序重排后会触发错位覆盖风险。

另一方面，经对游戏目录 `D:\Program Files\07.游戏\PalGame` 实测分析：`all_char.tsw`（3,437 目录槽位，有效人物/战斗/技能条目集中在 `1..1696`，44 字节 Big5 目录项，与 `E:\仙剑素材\all_char.tsw\` 索引 1:1 对应）、`all_magic.tsw`（313 组完整官方仙术，含 `6010_14_天劍_前段`、`6015_4_斬龍訣_劍氣`、`6010_2_萬劍訣`、`6025_2_五雷咒`、`6030_3_風雪冰天`、`6050_1_酒神`、`6040_5_山神` 等）与 `all_map1.tsw`（57 组人物立绘）均包含完整的官方中文名称与 `0xABCD` 帧载荷。对 `E:\仙剑素材\` 样本实测编码体积表明：赵灵儿 `60×104` 8 帧步行图经 5× 最近邻放大至 `300×520` 后，无损 Animated WebP 仅 **11.0 KB**；`224×480` 28 帧光柱动图在 `quality=85` 下仅 **115.8 KB**。

## Goals / Non-Goals

**Goals:**
- 以单文件 **Animated WebP**（兼容 GIF）作为全栈统一动图载体，实现 Android、孩子端 Web 与 Vue 管理端全程持续播放且无缝复用旋转、镜像，并将单篇日记容量扩展至 **12 张**、放大倍率升级为 **动态画布边界自适应上限**。
- 在 Android 画布编辑器增加选中态浮动 Z 顺序层叠工具栏，并根除 `StickerEditorCanvas` 列表重排后的下标漂移缺陷。
- 打通后端多帧保留存盘/导入与在线多帧 PNG 合成接口，并拆分改造 Vue 管理端上传弹窗支持静态裁切 / 动图直传 / 多帧在线合成三模式。
- 建成可复用、模块化的本地《新仙剑》自动化解包与打包工具 `scripts/xianjian_sticker_packer/`，分两阶段交付（先产首批测试包快速手机验收，再审阅全量清单产出四大主题标准 ZIP 包）。

**Non-Goals:**
- 不设计角色多动作切换状态机或自动施法对战脚本。
- 不更改数据库表主键设计、`StickerConfig` 字段结构或 `[sticker:id:x,y,scale,rotation,flipH,flipV]` 正文标签格式。
- 不超出 500 行单文件架构红线，也不修改 194 生产服部署配置。

## Decisions

### 1. 动图存储与传输格式：单文件 Animated WebP 为主（兼顾 GIF）
- **方案选择**：服务端按单文件多帧 Animated WebP（`.webp`）存储，数据库 `StickerConfig.image_url` 仅变更文件后缀，无需拆成多张静态帧或引入雪碧图帧描述表。
- **架构流转**：
  ```
  [本地打包工具 / 管理端合成] ──(多帧 RGBA + 整数放大 + 去黑底)──▶ 单文件 .webp
                                                                       │
        ┌──────────────────────────────────────────────────────────────┘
        ▼
  [后端 storage.py / import_export.py] ──(检测到 is_animated 原样保留全部帧)──▶ /static/uploads/stickers/series_{id}/*.webp
        │
        ├──▶ [Android Coil (DinoApplication ImageLoaderFactory)] ──▶ 编辑器/详情/列表/商城持续播放
        └──▶ [孩子端 Web & 管理端 <img>] ──▶ 浏览器原生持续播放
  ```
- **备选方案与权衡**：GIF 仅支持 1-bit 全透明，发光仙术透明光晕边缘会出现严重白/黑锯齿；自定义多图帧播放器需三端重造缓存与解码循环。Animated WebP 支持 8-bit Alpha 且体积比 GIF 小 40%–70%，综合收益最高。

### 2. Android 动图解码与画布 Z 顺序防漂移设计
- **Coil 全局解码器**：`android/app/build.gradle.kts` 新增 `io.coil-kt:coil-gif:2.6.0`；在 [DinoApplication.kt](file:///e:/code/DinoRoar/android/app/src/main/java/com/example/dinoroar/DinoApplication.kt) 实现 `coil.ImageLoaderFactory`，在 `newImageLoader()` 中注册 `ImageDecoderDecoder.Factory()`（`Build.VERSION.SDK_INT >= 28`）并加 `GifDecoder.Factory()` 兜底，保持原有磁盘/内存缓存实例，与 `SessionResetCoordinator` 清理逻辑完全兼容。
- **Z 顺序与还原工具栏拆分 + 控柄贴边内收**：[LogCreateSections.kt](file:///e:/code/DinoRoar/android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateSections.kt) 逼近 500 行上限，因此将选中态浮动栏封装为 `ui/diary/StickerLayerToolbar.kt` 中的 `StickerSelectionToolbarHost` / `StickerLayerToolbar`（提供 `⬆️置顶` / `上移` / `下移` / `⬇️置底` 与 `↺还原` 及边界/未变换态禁用）；同时在 [StickerCanvasGeometry.kt](file:///e:/code/DinoRoar/android/app/src/main/java/com/example/dinoroar/ui/diary/StickerCanvasGeometry.kt) 沉淀 `reorderStickerLayer()`、`resetStickerTransform()`、`hasStickerTransformChanged()` 与 `computeStickerHandleLayout()`，配合 [StickerTransformHandles.kt](file:///e:/code/DinoRoar/android/app/src/main/java/com/example/dinoroar/ui/diary/StickerTransformHandles.kt) 在贴纸放大贴边时自动将越出 `15dp` 安全区的多向控制柄内收至框内可视区域。
- **索引漂移缺陷修复**：[StickerEditorCanvas.kt](file:///e:/code/DinoRoar/android/app/src/main/java/com/example/dinoroar/ui/diary/StickerEditorCanvas.kt) 内遍历 `stickers` 必须使用 `key(sticker.id)` 包裹，且 `pointerInput(sticker.id)` 与 `StickerTransformHandles` 的所有写回回调一律通过 `stickers.indexOfFirst { it.id == sticker.id }` 动态定位实时下标（替代闭包捕获的陈旧 `index`）；同时同步更新 `docs/android/` 中文对接文档与 `docs/reusable_modules_guide.md`。

### 3. 后端无损存储、多帧合成与 ZIP 预览升级
- **公共动图构建模块**：在 `backend/app/services/stickers/animated_builder.py` 封装 `is_animated_image()`、像素最近邻整数放大 `upscale_pixel_frame()`、亮度转透明发光 `apply_luma_to_alpha_glow()` 与 `build_animated_webp()`，同时供后端上传路由使用并登记至 `docs/reusable_modules_guide.md`。
- **存盘与导入导出修复**：
  - [storage.py](file:///e:/code/DinoRoar/backend/app/services/stickers/storage.py) 与 [import_export.py](file:///e:/code/DinoRoar/backend/app/services/stickers/import_export.py) 在写盘前检测 `is_animated_image()`，若为多帧动图则直接写入原始字节并跳过单帧 Pillow 重压缩及 `remove_background_and_shadow`。
  - [import_export.py](file:///e:/code/DinoRoar/backend/app/services/stickers/import_export.py) 单包上传上限由 `50MB` 提升至 `100MB`；[pack_io_utils.py](file:///e:/code/DinoRoar/backend/app/services/pack_io_utils.py) 中 `generate_thumbnail_b64()` 对体积 `<= 512KB` 的多帧动图直接返回原格式 Data URL（如 `data:image/webp;base64,...`），保留导入预览弹窗动态效果。
- **在线合成接口**：在 [admin_stickers.py](file:///e:/code/DinoRoar/backend/app/routers/admin_stickers.py) 新增 `POST /api/stickers/admin/upload-animated`（强绑定 `Depends(get_current_admin)`），支持多文件序列帧上传、校验 `len(name) <= 6`、写入配置并调用 `sync_asset_shop_item`。

### 4. Vue 3 管理端三模式上传拆解
- 为保证 [StickerUploadCropModal.vue](file:///e:/code/DinoRoar/frontend/src/views/stickers/components/StickerUploadCropModal.vue)（当前 158 行）远低于 500 行上限，将多帧序列在线合成 UI 独立抽离为同目录私有子组件 `StickerAnimatedFramesUploader.vue`（支持多选/拖入 PNG 帧、拖拽调序、FPS 滑动调节、像素放大与去黑底发光开关、定时器模拟预览）；主弹窗新增顶部模式切换（「静态图裁切」/「动图直传」/「多帧序列合成」），其中「动图直传」直接跳过 `CropperDropzone` 走原文件 `FormData` 上传。继续复用 `BaseModal.vue`、`showToast` 与 `apiClient` 全局拦截器。

### 5. 本地《新仙剑》`.tsw` 解析与四大高清贴纸包管线
在 `scripts/xianjian_sticker_packer/` 下按 500 行规范拆分为 4 个独立模块：
- `tsw_parser.py`：解析 `all_char.tsw` / `all_magic.tsw` / `all_map1.tsw` 的 28 字节头部与 44 字节 Big5 目录项，内置 `0xABCD` 16-bit RLE 帧直解器（并与 `E:\仙剑素材\all_char.tsw\27-1.png` 逐像素比对验证一致），同时兼容读取 RPGViewer 导出目录作为降级来源。
- `image_effects.py`：
  - 像素小人（长边 `< 140px`）最近邻整数倍放大至长边 `400–520px` + 无损 Animated WebP；
  - 中型战斗单位（`140–260px`）2× 放大至 `320–512px` + `quality=85` WebP；
  - 大型仙术/召唤（`> 260px`）长边封顶 `512px` + `quality=85` WebP；
  - 人物立绘（`200×250`）2× 放大至 `400×500`；
  - **Luma-to-Alpha 去黑底算法**：提取 `luma = max(R, G, B)`（或配合边角暗底阈值抑制），在低亮度暗区平滑衰减 Alpha 并在半透区执行 `RGB / alpha` 去预乘还原，消除黑色光晕底边同时保持火焰/雷电/剑气饱和色彩。
- `curator.py`：集成 Big5→简体转换（按需内置简繁字表/映射，无强外部依赖风险）、分段仙术合并规则、妖魔白名单过滤（保留经典 Boss 与僵尸/刑天/跳跳蛙/五毒等特色怪，剔除蜜蜂/扫把/树桩子等杂牌小怪）、贴纸名 ≤ 6 字截断规范化，生成供用户审阅确认的 `manifest.json` 及带 ID/名称拼图图鉴。
- `pack_exporter.py`：提供 CLI 入口，支持 `--mode preview`（首批测试包，优先含赵灵儿 + 经典发光仙术用于手机速验）与 `--mode full`（四大系列全量 ZIP：`新仙剑人物`=20、`新仙剑妖魔`=15、`新仙剑仙术`=10、`新仙剑人物立绘`=10），目录结构严格对齐 `pack_io_utils.py`。

### 6. 12 张贴纸上限与动态画布边界自适应缩放策略
- **为何不采用“完全不设上限”或“单一固定倍数”**：画布逻辑宽 `360dp`、逻辑高 `logicalHeight = 360 / aspectFloat`，贴纸基础边长 `56dp`。若完全不设上限，放大超过 `min(360, logicalHeight) / 56` 会直接溢出画布并导致安全边界反转（`xMin > xMax` 或 `yMin > yMax` 引发 `coerceIn` 参数非法崩溃）；若采用单一固定倍数（如 `4.0×`），在 `2:1`（`180dp` 高）画布下 `4.0 × 56 = 224dp > 180dp` 仍会超框，而在 `1:1`（`360×360`）画布下又远未铺满。
- **动态自适应天花板与四壁碰撞公式**：不再假定贴纸占据固定 `56×56` 方形像素框，而是由 `StickerImageContent` 回调解码后的真实可视宽高比 `imageAspectRatio = w / h`，结合旋转角 `rotationDeg` 计算单位尺度外接半宽高 `(unitHalfW, unitHalfH) = computeRotatedUnitHalfExtents(imageAspectRatio, rotationDeg)`：
  - `maxScale = computeMaxStickerScale(logicalHeight, imageAspectRatio, rotationDeg) = max(1.0, min(360 / (2 * unitHalfW), logicalHeight / (2 * unitHalfH)))`
  - `computeStickerBounds()` 以中心点 `(x + 28, y + 28)` 推算四壁精确碰撞区间：`xMin = halfExtX - 28`、`xMax = max(xMin, 360 - halfExtX - 28)`、`yMin = halfExtY - 28`、`yMax = max(yMin, logicalHeight - halfExtY - 28)`。单边触壁继续放大时，贴壁边保持贴紧并向对侧剩余空间延展，直到对向两壁同时触边才停止生长；未触及边界的另一轴向仍可自由平移。
  - **无约束布局选框**：新增 `Modifier.unboundedStickerBox` 按贴纸实际可视宽高 `(fittedW, fittedH)` 加 `24dp` 控柄边距精确测量布局，避免放大至画布高度附近时父容器被 Compose 强制截断而锁死移动或导致顶部溢出。
- **跨比例切换防越界与四壁全手势一致性**：`clampStickersToAspectRatio()` 在冷加载尚未解码出真实宽高比前先以 `computeOuterStickerScaleCeiling()` 保底避免误砍合法大比例贴纸，解码完成立即精确收敛四壁坐标；Android `StickerEditorCanvas`（覆盖拖拽、双指变换、角柄缩放、顶部旋转与重置）与 `StickerViewerCanvas`、孩子端 Web `diary_detail.js`（`computeDiaryStickerPlacement` + `onload` 自适应）共用同一公式保持像素级对齐。
- **12 张贴纸 4×3 防堆叠初始排布**：`STICKER_MAX_COUNT` 统一调整为 `12`（收口 `StickerPickerActivity`、`StickerPickerComponents`、`LogCreateUiContracts` 消除硬编码 `6`），`applyStickerPickerResult()` 初始落位升级为 4 列 × 3 行网格（`x = 12 + col * 82`，`y = 8 + row * 56`），保证最矮的 `2:1` 画布上 12 张贴纸均互不堆叠且不越界。

## Risks / Trade-offs

- **[Android 7/8（API 24–27）不支持系统 Animated WebP 解码]** → 在 `DinoApplication` 注册 `GifDecoder` 兜底，且 Coil 对无法解码的 Animated WebP 会自动回退为首帧静图展示而不崩溃；目标 2K 平板与主流手机（Android 9+）均通过 `ImageDecoderDecoder` 原生流畅播放。
- **[`all_magic.tsw` 中少数条目可能存在非标准 RLE 压缩变体]** → `tsw_parser.py` 校验载荷签名与解码长度并在异常时记录详细条目名称与十六进制头，允许工具无缝回退至对应解包 PNG 目录或跳过异常帧而不中断全量扫描。
- **[贴纸名称 ≤ 6 字符硬性约束导致极少数长名 NPC/多视角角色命名冲突]** → `curator.py` 在生成 `manifest.json` 时自动执行简称规约（如 `李逍遥正`、`赵灵儿正`、`林月如战`、`元灵归心`）并强制检测同系列内重名与超长，输出前交由用户审阅微调。
- **[12 张高帧数大尺寸动图同时在画布播放的内存开销]** → 严格将大型仙术长边封顶 `512px`、对人物/妖魔按帧数自适应封顶帧率、并限制仙术抽帧上限 `20` 帧，使 12 张动图同时在 2K 平板画布渲染时内存余量依然充足。


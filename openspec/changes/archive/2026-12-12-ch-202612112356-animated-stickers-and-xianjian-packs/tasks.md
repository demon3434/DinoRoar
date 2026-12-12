## 1. 后端多帧动图底座与在线合成接口

- [x] 1.1 新增公共动图工具模块 `backend/app/services/stickers/animated_builder.py`，实现 `is_animated_image`、`upscale_pixel_frame`、`apply_luma_to_alpha_glow` 与 `build_animated_webp`，并通过 `pytest` 单测验证像素放大锐利度及黑底透明 Alpha 通道转换结果
- [x] 1.2 修复 `backend/app/services/stickers/storage.py` 的 `save_sticker_image_file`，检测到多帧 `.webp`/`.gif` 时跳过单帧重写与静态去白底逻辑并原样写盘；通过单测验证 8 帧 WebP 上传后重新打开 `n_frames == 8`
- [x] 1.3 升级 `backend/app/services/stickers/import_export.py` 与 `backend/app/services/pack_io_utils.py`，在 `confirm_import_stickers` 原字节保留多帧文件并扩展单包体积上限至 `100MB`，且对 `<= 512KB` 动图保留原格式 Data URL 预览；通过 `test_sticker_import_export.py` 扩展用例验证含动图贴纸包的导入导出帧完整性
- [x] 1.4 在 `backend/app/routers/admin_stickers.py` 新增 `POST /api/stickers/admin/upload-animated`（接入 `Depends(get_current_admin)` 与 `sync_asset_shop_item`，校验 `len(name) <= 6` 与合法帧数及 `fps`），在 `docs/reusable_modules_guide.md` 登记新增共享模块并通过路由单测验证鉴权、入库与商城同步

## 2. Vue 3 管理端动图上传升级与孩子端 Web 联调

- [x] 2.1 在 `frontend/src/views/stickers/components/` 下新增私有组件 `StickerAnimatedFramesUploader.vue`（支持多帧 PNG 拖入、顺序拖拽、FPS 滑块、像素放大与去黑底开关及实时动态预览，严禁使用原生弹窗 API 且文件行数不超过 `500` 行），通过 `npm run build` 验证 TypeScript 类型与模板编译无报错
- [x] 2.2 改造 `frontend/src/views/stickers/components/StickerUploadCropModal.vue` 集成「静态图裁切 / 动图直传 / 多帧序列合成」三种模式（「动图直传」跳过 `CropperDropzone` 直接上传原始动图文件），执行 `npm run build` 构建产物至 `backend/app/static/dist/` 并通过页面实测验证三种模式上传成功率
- [x] 2.3 验证孩子端 Web 贴纸渲染链路（`diary_detail.js`、`diary.js`、`stickers.js`）中 Animated WebP 的持续播放、CSS 缩放/旋转/镜像变换与前后层叠绘制顺序完全对齐，确认浏览器开发者工具无 404 或解码报错

## 3. Android 端全局动图解码与画布 Z 顺序层叠控制

- [x] 3.1 在 `android/app/build.gradle.kts` 引入 `io.coil-kt:coil-gif:2.6.0` 并在 `DinoApplication.kt` 实现 `ImageLoaderFactory` 注册 `ImageDecoderDecoder.Factory()`（API 28+）与 `GifDecoder.Factory()`（兜底），通过真机/模拟器或代码检查确认 Coil 缓存配置兼容 `SessionResetCoordinator`
- [x] 3.2 在 `ui/diary/StickerCanvasGeometry.kt` 新增纯函数 `reorderStickerLayer()`（支持置顶、上移、下移、置底及边界安全处理），并编写单元测试覆盖首尾边界与空/单元素场景验证通过
- [x] 3.3 修复 `ui/diary/StickerEditorCanvas.kt` 中列表遍历缺少 `key(sticker.id)` 与手势/控制柄闭包捕获陈旧 `index` 的问题，统一通过 `stickers.indexOfFirst { it.id == sticker.id }` 定位实时下标，确保图层重排后拖拽、缩放、旋转、镜像与删除不发生错位
- [x] 3.4 新建独立组件 `ui/diary/StickerLayerToolbar.kt` 并在 `LogCreateSections.kt` 中以 `AnimatedVisibility` 挂载于 `StickerEditorCanvas` 正下方（严格遵守三端 `500` 行上限），选中贴纸时提供「⬆️ 置顶 / 上移 / 下移 / ⬇️ 置底」操作与边界禁用态；在 `docs/android/` 新增中文对接文档并同步更新 `docs/reusable_modules_guide.md`
- [x] 3.5 执行 `scripts/build_apk.bat`（或 `.\gradlew.bat assembleDebug`）及 Android 单元测试，确认零编译错误并输出可安装 `app-debug.apk`

## 4. 本地《新仙剑》自动化工具与首批手机端预览验证（Milestone 1）

- [x] 4.1 创建 `scripts/xianjian_sticker_packer/tsw_parser.py`，解析 `D:\Program Files\07.游戏\PalGame` 下 `all_char.tsw`、`all_magic.tsw` 与 `all_map1.tsw` 的 28 字节头、44 字节 Big5 目录项及 `0xABCD` 16-bit RLE 帧数据，通过自动化脚本逐像素对比 `E:\仙剑素材\all_char.tsw\27-1.png` 验证解码一致性
- [x] 4.2 创建 `scripts/xianjian_sticker_packer/image_effects.py` 与 `pack_exporter.py`，实现小像素最近邻放大（300–520px）、大型图封顶 `512px`、Luma-to-Alpha 仙术去黑底发光透明、分段仙术拼接与标准 DinoRoar ZIP 打包，并通过输出文件分辨率、Alpha 边界检查与体积验证
- [x] 4.3 运行 `--mode preview` 生成首批测试预览包（含赵灵儿步行高清动图及 1–2 个去黑底发光知名仙术），部署最新后端/前端至 186 测试服（`192.168.7.186:8081`）并导入测试包，安装最新 APK 在真机验证动图播放、缩放旋转镜像及 Z 顺序覆盖效果

## 5. 《新仙剑》四大高清贴纸包全量筛选、审阅与打包（Milestone 2）

- [x] 5.1 创建 `scripts/xianjian_sticker_packer/curator.py` 完成全量 Big5→简体清洗、四系列分类规则（`新仙剑人物`=20、`新仙剑妖魔`=15 且剔除蜜蜂/扫把/树桩子等杂牌小怪、`新仙剑仙术`=10 原著命名、`新仙剑人物立绘`=10）、≤ 6 字贴纸名规约与重名校验，生成 `manifest.json` 及带编号名称的网格图鉴预览图供用户人工审阅微调
- [x] 5.2 基于用户确认后的 `manifest.json` 执行 `--mode full` 生成四大标准高清贴纸 ZIP 包，并校验所有包体体积 ≤ `100MB`、每个 `series.json` 条目命名与定价 100% 合规
- [x] 5.3 将四大完整贴纸包导入 186 测试服并在管理端、孩子端 Web、Android 商城与画布进行全链路回归验收；最后执行三端 `500` 行文件上限扫描脚本，确保全仓零新增超标文件与零死代码

## 6. 画布容量扩容（12 张）与动态画布边界自适应缩放

- [x] 6.1 升级 Android 几何核心 `StickerCanvasGeometry.kt`：将 `STICKER_MAX_COUNT` 改为 `12`，新增 `STICKER_MIN_SCALE` 与 `computeMaxStickerScale(logicalHeight)`，加固 `computeStickerBounds()` 防边界反转，改造 `clampStickersToAspectRatio()` 支持切画布比例自动回缩 `scale`，并将 `applyStickerPickerResult()` 初始排布升级为 `4×3` 网格
- [x] 6.2 更新 `StickerEditorCanvas.kt`、`StickerViewerCanvas.kt` 与 `StickerTransformHandles.kt`：双指缩放与右下角拖拽缩放全部接入 `computeMaxStickerScale()` 动态上限，编辑器与只读详情页统一按安全倍率渲染
- [x] 6.3 消除贴纸选择器与编辑页的 6 张硬编码：在 `StickerPickerActivity.kt`、`StickerPickerComponents.kt` 与 `LogCreateUiContracts.kt` 统一引用 `STICKER_MAX_COUNT`（12）并更新托盘计数 `(N/12)` 与超限提示文案
- [x] 6.4 同步更新孩子端 Web `backend/app/static/js/diary_detail.js` 贴纸渲染边界与动态最大缩放计算，确保大倍率贴纸在双端像素级一致且不溢出画布
- [x] 6.5 扩充 Android 几何单元测试（覆盖 12 张上限、`4×3` 初始坐标、`2:1/16:9/4:3/1:1` 动态最大倍率及 `1:1→2:1` 切比例自动回缩），同步更新 `AGENTS.md`、`openspec/specs/`、`docs/android/` 与 `docs/reusable_modules_guide.md`，执行单测、部署 186 并生成新版 Android Release APK


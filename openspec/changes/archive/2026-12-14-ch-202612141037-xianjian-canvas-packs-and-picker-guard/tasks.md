# Tasks

## 1. 异体繁体字清理与源目录分类校准

- [x] 1.1 更新 `scripts/xianjian_map_packer/organize_pal_maps.py` 中的 `to_simp()`，在 `LCMapStringW` 后追加显式替换（`舖→铺`、`後→后`、`塚→冢`、`南绍→南诏`、`臺→台`、`裏→里`），并校准 `classify_scene()` 中 `"铺"` 归入 `02_客栈与室内建筑`、`("后山", "圣姑家后")` 归入 `03_迷宫与野外洞窟`，随后执行 `python -m py_compile` 确认无语法错误
- [x] 1.2 运行 `python scripts/xianjian_map_packer/fix_organized_names_and_cats.py` 原地同步 `output/res_organized` 与 `output/res_organized_hd`，并执行全量校验脚本确认两目录均保留 481 张 PNG、1:1 对齐、0 个非 GB2312/异体繁体字符残留（含 `苏州当铺/药铺/铁铺` 在 `02`、`圣姑家后/尚书府后山/林家后山` 在 `03`、`将军冢*` 全转为简体）

## 2. Android 画布选择器部分比例兼容与单元测试

- [x] 2.1 在 `android/app/src/main/java/com/example/dinoroar/ui/diary/components/CanvasPickerComponents.kt` 提取纯函数 `resolveAvailableCanvasRatios` 与 `resolveEffectiveCanvasRatio`（按 `16:9 -> 4:3 -> 1:1 -> 2:1 -> first` 回退），并将 `CanvasSetFoodItemCard` 改为仅渲染套件实际存在的有效比例按钮，保证初始化与点击切换均使用有效比例
- [x] 2.2 更新 `android/app/src/main/java/com/example/dinoroar/ui/diary/CanvasPickerActivity.kt`，在选中套件与底部点击「确定 ✔」时通过 `resolveEffectiveCanvasRatio` 及兜底实例回落获取有效 `CanvasInstanceEntity`，消除缺失比例时静默调用 `onCancel()` 的问题，并保持底部选中比例文本实时一致
- [x] 2.3 在 Android 本地测试目录（`android/app/src/test/java/com/example/dinoroar/ui/diary/`）新增单元测试覆盖部分比例集合过滤、无效初始/跨套比例回退顺序及单档/空实例边界，在 `android/` 目录执行 `.\gradlew.bat testDebugUnitTest` 验证全部单测编译并通过

## 3. 五大主线分卷与专题精品画布裁剪、质检拼图与 ZIP 打包流水线

- [x] 3.1 新建 `scripts/xianjian_map_packer/canvas_catalog.py`（严格控制在 500 行以内），定义五大系列（`新仙剑·卷一·余杭苏州`、`新仙剑·卷二·白河至长安`、`新仙剑·卷三·蜀山南诏`、`新仙剑·战斗场景`、`新仙剑·水墨插画`）完整选图清单、按构图声明的允许长宽比与定价规则，并校验清单中每条源映射都能在 `output/res_organized_hd` 中唯一命中现存图片（含全部主要城市及城郊多区块/昼夜全量保留）
- [x] 3.2 新建 `scripts/xianjian_map_packer/smart_cropper.py`（严格控制在 500 行以内），实现纯黑外框剥离、纹理能量滑动窗口裁剪、斜菱形居室收边裁剪、水墨 CG 偏上保头锚点裁剪、外部 `crop_overrides.json` 覆盖支持、`1440px` 宽 JPEG `quality=90` 导出及并排质检拼图生成，并执行小样本测试验证输出尺寸与非黑比例
- [x] 3.3 新建 `scripts/xianjian_map_packer/canvas_pack_builder.py`（严格控制在 500 行以内），先执行 `--preview-only` 为 5 大系列生成全量质检总览图至 `output/preview_sheets/` 并人工/视觉抽检各系列代表页，对存在黑角或裁脸风险的个别图补充 `crop_overrides.json` 微调并复核拼图
- [x] 3.4 执行 `canvas_pack_builder.py --build-zip` 输出 5 个标准 DinoRoar 画布包 ZIP 至 `scripts/xianjian_map_packer/output/canvas_packs/`，并编写校验脚本确认每个 ZIP 均含合规 `pack_info.json`（`type="canvases"`、`spec_version="1.0"`）与 `series.json`、单包体积远小于 500 MB、全部实例文件均可正常解码且宽高严格对齐所属比例

## 4. 全链路集成与管理端预览验收

- [x] 4.1 确认 `git status` 未意外跟踪 `scripts/xianjian_map_packer/` 产物且变更代码均符合 500 行及中文规范，同时调用后端 `preview_import_canvas_zip`（或上传至 186 测试服管理后台导入预览接口）实测 5 个 ZIP 包均可正常解析预览、缩略图展示完整且无异常报错





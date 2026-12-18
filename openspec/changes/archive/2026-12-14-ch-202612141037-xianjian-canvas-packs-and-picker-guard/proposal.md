# Proposal

## Why

前期已完成《新仙剑奇侠传》全量地图与场景资源的提取、黑线修复（含扬州城白天无损修补与 `盛渔村王家` 重跑修复）及 AI 超分高清化，共计 **481 张**完好图片落位在 `scripts/xianjian_map_packer/output/{res_organized, res_organized_hd}`。要将其正式整理为可直接导入 DinoRoar 的高清画布系列，还需解决三项关键问题：① 彻底消除文件名中残留的 19 个异体繁体字（`舖`/`後`/`塚`）与分类偏差；② 按**主线剧情分卷 + 独立专项**重新设计 5 套命名清晰的精品画布系列，在**全量保留主要城市与城郊多区块/昼夜地图**及重要剧情室内房的同时，按画面构图特点执行智能裁剪与按需长宽比输出；③ 升级 Android 端画布选择器，使其在套件仅提供部分长宽比（`< 4` 档）时仅展示有效比例、不误点退出。

## What Changes

- **源目录异体繁体清理与归类校准**：补全 Windows `LCMapStringW` 未覆盖的异体繁体字符（`舖→铺`、`後→后`、`塚→冢`）及 `南绍→南诏` 统一规范化，同步把 `苏州当铺/药铺/铁铺` 移回室内分类、把 `圣姑家后/尚书府后山/林家后山` 移回迷宫野外分类，确保 `res_organized` 与 `res_organized_hd` 481 张图片 1:1 完全对齐且零繁体残留。
- **构建五大主线/主题精品画布裁剪、质检与打包流水线**（位于受 `.gitignore` 保护的 `scripts/xianjian_map_packer/`）：
  - 放弃“九州城邑/剧情名邸/仙途秘境”等易产生边界歧义的旧系列名，改按**主线剧情分卷（城镇与剧情、迷宫合并）+ 独立专项**拆分为 **5 大系列**：`新仙剑·卷一·余杭苏州`、`新仙剑·卷二·白河至长安`、`新仙剑·卷三·蜀山南诏`、`新仙剑·战斗场景`、`新仙剑·水墨插画`；
  - 贯彻**主要城市及城郊全量保留**（含多区块及昼夜变体）、**重要剧情斜菱形居室保留**、同质普通客房/杂物房与开场软件 Logo 剔除原则；
  - 按构图特点执行差异化裁剪（1440px 宽 JPEG `quality=90`）与**按需长宽比输出**（满屏地图全 4 档，剧情斜菱形居室 `4:3`+`1:1`/`16:9` 2~3 档，极宽条幅 `2:1`/`16:9`，竖版秘境 `1:1`/`4:3`，水墨 CG `4:3`+偏上安全 `16:9`/`1:1`），先输出四宫格质检拼图与可微调覆盖表，再生成 5 个标准 DinoRoar 画布包 ZIP。
- **Android 端画布选择器部分比例兼容升级**：修改 `CanvasPickerComponents.kt` 与 `CanvasPickerActivity.kt`，对仅包含部分长宽比实例的画布套件只渲染实际可用的比例按钮，并在初始/切换比例无效时自动回退至有效比例，避免点「确定 ✔」静默关闭页面。

## Capabilities

### New Capabilities
- `xianjian-canvas-pack-pipeline`: 面向《新仙剑奇侠传》已超分地图资产的异体字清洗、五大主线分卷与专题系列精选、差异化智能裁剪与按需比例输出、四宫格质检预览生成及标准 DinoRoar 画布包 ZIP 打包流水线。

### Modified Capabilities
- `sticker-background-canvas`: 补充 Android 画布选择器对部分长宽比套件（`< 4` 档）的可用比例过滤展示、自动比例回退及确认兜底选择行为要求。

## Impact

- 本地打包工具链与产物（受 `.gitignore` `scripts/*` 保护）：`scripts/xianjian_map_packer/` 下既有脚本更新与新增模块（`canvas_catalog.py`、`smart_cropper.py`、`canvas_pack_builder.py`）及其 `output/` 下的预览拼图、裁剪工作区与 5 个标准画布包 ZIP。
- Android 客户端：`android/app/src/main/java/com/example/dinoroar/ui/diary/components/CanvasPickerComponents.kt`、`android/app/src/main/java/com/example/dinoroar/ui/diary/CanvasPickerActivity.kt` 及对应单元测试。
- 后端、Vue3 管理端与孩子端 Web：无需修改代码，现有 `import_export.py` 与 `canvases.js` 已原生支持本次产出的标准 JPEG 画布包与部分比例实例。


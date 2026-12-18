# Tasks

## 1. 脚本目录按游戏分级重组与文档同步

- [x] 1.1 保持 `scripts/animated_sticker_toolkit/` 原位不变，创建 `scripts/game_assets/{pal1, pal2}/` 分级目录及各层 `__init__.py`，将 `scripts/xianjian_map_packer` 原子迁入 `scripts/game_assets/pal1/map_packer`、将 `scripts/xianjian_sticker_packer` 原子迁入 `scripts/game_assets/pal1/sticker_packer`，并验证原根目录 `xianjian_*` 不再存在
- [x] 1.2 修正 `scripts/game_assets/pal1/sticker_packer/{curator, image_effects, pack_exporter}.py` 的 `scripts.animated_sticker_toolkit` 绝对包导入及 `scripts/game_assets/pal1/map_packer/upscale_pal_maps.py` 中的 `EXE_PATH` 相对定位，执行 `pytest backend/tests/test_animated_sticker_toolkit.py`、`py_compile` 与 `import` 校验确认全部通过
- [x] 1.3 新建 `scripts/game_assets/README.md` 中文分级索引文档，并同步更新 `docs/reusable_modules_guide.md` 与 `docs/DinoRoar_动图贴纸制作与帧裁剪规范.md` 中旧脚本路径引用，验证文档内路径与实际目录一致

## 2. 阶段一：《仙剑二》四大精品画布系列整理、超分与质检生图（门禁 1）

- [x] 2.1 新建 `scripts/game_assets/pal2/map_packer/organize_pal2_maps.py`（≤500 行），解析 `Game_Data/maps.dat`、`PicLib/HUGE.LMF` 与 `PicLib/all_map2.tsw`（`uint16` 头 + `seq_idx` 对齐），仅取 `HUGE.LMF` `fid==1` 主图与 `all_map2.tsw` 不透明全屏图并剔除前作残留与雾气，执行并验证繁简清洗、`2` 处黑带自动修补与 `output/res_organized/` 输出汇总
- [x] 2.2 生成战斗场景网格拼图并视觉初筛 65 张去重战斗图及重复迷宫场景，编写 `scripts/game_assets/pal2/map_packer/canvas_catalog.py`（≤500 行）定义四大系列（`仙剑2·卷一·杭州至江宁`、`仙剑2·卷二·月凉至蜀山`、`仙剑2·卷三·酆都至仙霞`、`仙剑2·战斗场景`）精品选图清单与按构图长宽比规则，执行校验确认 0 缺失、0 重名与 0 跨系列冲突
- [x] 2.3 新建 `scripts/game_assets/pal2/map_packer/upscale_pal2_maps.py`（≤500 行），基于 `realesr-animevideov3` + YCbCr 色度保真运行 `--catalog-only` 对入选画布执行自适应超分落盘至 `output/res_organized_hd/`，并通过 `canvas_catalog.py` 校验 `res_organized_hd` 100% 命中
- [x] 2.4 新建 `smart_cropper.py`、`crop_overrides.json` 与 `canvas_pack_builder.py`（均 ≤500 行），运行 `--preview-only` 生成四大系列 `1440px` 宽 JPEG 裁剪件及四宫格质检拼图至 `output/preview_sheets/`，抽检关键页确认无黑角/截断瑕疵、所有 `.py` ≤500 行且尚未生成画布 ZIP（暂停等待门禁 1 人工确认）
- [x] 2.5 【门禁 1 确认后执行】依据用户审阅意见微调 `canvas_catalog.py` / `crop_overrides.json` 并重跑 `--preview-only` 复核后，运行 `canvas_pack_builder.py --build-zip` 输出 4 个标准 Canvas ZIP 1.0 至 `output/canvas_packs/` 并校验文件与分辨率合规

## 3. 阶段二：《仙剑二》七大主题贴纸系列策展、零留白渲染与图鉴预览（门禁 2）

- [x] 3.1 新建 `scripts/game_assets/pal2/sticker_packer/` 下 `tsw_parser.py`（`uint16` 头 + `seq_idx` 对齐与像素比对校验）及静态目录配置模块（均 ≤500 行），严剔前作残留、`(old)`/`暂用` 与辅助影光图层，完成 7 大系列（`仙剑2人物动图`、`仙剑2御灵`、`仙剑2妖魔`、`仙剑2仙术`、`仙剑2五灵阵术`、`仙剑2苗疆奇蛊`、`仙剑2人物立绘`）选品与 ≤6 字命名
- [x] 3.2 编写 `curator.py` 与 `pack_exporter.py`（复用 `scripts.animated_sticker_toolkit` 九步零留白流水线），生成 7 大系列渲染预览 WebP 与暗底网格图鉴 `preview_*.png` 供审阅（暂停等待门禁 2 人工确认）
- [x] 3.3 【门禁 2 确认后执行】依据用户审阅图鉴反馈微调清单、帧切片或 `remove_black_glow` 参数后，打包输出 7 个单系列 Sticker ZIP 1.0 与 1 个合集 ZIP，并执行 `python -m scripts.animated_sticker_toolkit verify` 确认全部贴纸通过 `L=T=R=B=0` 零留白逐帧门禁

## 4. 阶段三：186 测试服导入与端到端验收

- [x] 4.1 在画布与贴纸 ZIP 全部确认打包后，将 4 个画布 ZIP 与 7 个贴纸 ZIP 导入 186 测试服（`192.168.7.186:8081`）并确认系列与条目均成功落库、无名称或 ID 冲突
- [x] 4.2 通过 186 测试服接口抽检画布与贴纸资源可正常访问解码且展示完整，更新文档收尾

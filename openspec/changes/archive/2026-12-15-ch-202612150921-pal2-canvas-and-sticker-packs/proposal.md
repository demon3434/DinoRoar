# Proposal

## Why

继《新仙剑奇侠传》精品画布与动态贴纸落地后，需要以同等高清规格整理《仙剑奇侠传二》（`D:\Program Files\07.游戏\Pal2\res`）的画布与贴纸素材，丰富 DinoRoar 商城内容。同时，随着多款游戏素材管线并存，亟需将离线素材打包脚本按游戏名称分级归档（区分通用底座、《新仙剑》与《仙剑二》独立脚本），并通过单一变更分阶段完成「目录梳理 → 画布生图与质检确认 → 贴纸生图与图鉴确认 → 打包导入 186 测试服」全流程。

## What Changes

- **离线素材脚本目录按游戏名称分级重组**：
  - 保留 `scripts/animated_sticker_toolkit/` 作为跨游戏通用动图与超分底座；
  - 将原 `scripts/xianjian_map_packer/` 与 `scripts/xianjian_sticker_packer/` 迁入 `scripts/game_assets/pal1/{map_packer, sticker_packer}/` 并修正内部相对导入路径；
  - 新建独立定制的 `scripts/game_assets/pal2/{map_packer, sticker_packer}/` 目录（基于《新仙剑》经验按需重写，不直接耦合《新仙剑》业务逻辑），配套总索引 `scripts/game_assets/README.md`，并同步更新相关文档路径引用。
- **阶段一：《仙剑二》四大精品画布系列整理、超分、裁剪与质检生图（门禁 1）**：
  - 专注 `D:\Program Files\07.游戏\Pal2\res`（放弃 `video/*.bik` 截取，剔除 `all_sys.tsw` 内的《新仙剑》开发残留图），解析 `Game_Data/maps.dat`（327 个官方地名）、`PicLib/HUGE.LMF` 与 `PicLib/all_map2.tsw`，提取并去重 244 张唯一地图与 65 张全满屏 640×480 战斗场景，自动修补 2 处内部黑带（`139-1.png` 圣姑家、`22-1.png` 山洞）并完成繁简异体清洗；
  - 剔除高度雷同的高黑边迷宫通道（如禅寺通道、龙门邪域通道、离宫通道等），按主线分卷加独立专项精品策展 **4 大画布系列**：`仙剑2·卷一·杭州至江宁`、`仙剑2·卷二·月凉至蜀山`、`仙剑2·卷三·酆都至仙霞`、`仙剑2·战斗场景`；
  - 经 RealESRGAN 自适应超分 + YCbCr 色度保真 + 四比例智能裁剪（输出 `1440px` 宽 JPEG `quality=90`），先生成四宫格质检拼图，**经用户审阅确认并微调后**再输出 4 个标准 Canvas ZIP 1.0。
- **阶段二：《仙剑二》七大主题贴纸系列策展、零留白渲染与图鉴预览（门禁 2）**：
  - 在画布确认后推进，基于 `PicLib/*.tsw` 连续有效槽位 `seq_idx` 对齐解析（适配 `all_magic.tsw` `uint16` 头）与 `Pal2\res` 导出帧，严剔前作残留与 `(old)/暂用` 条目；
  - 按标准九步零留白流水线策展 **7 大贴纸系列**：`仙剑2人物动图`、`仙剑2御灵`（独立六大御灵与虎煞）、`仙剑2妖魔`、`仙剑2仙术`、`仙剑2五灵阵术`（独立沈欺霜五灵阵与符法阵）、`仙剑2苗疆奇蛊`（独立百蛊与奇门法宝动效）、`仙剑2人物立绘`（微表情聚类精选 + 全配角）；
  - 生成暗底网格图鉴供用户审阅确认，确认微调后输出 7 个单系列 ZIP + 1 个合集 ZIP，并通过零留白逐帧验收。
- **阶段三：标准 ZIP 打包与 186 测试服导入验收**：
  - 在画布与贴纸均生图确认并完成打包后，统一导入至 186 测试服（`192.168.7.186:8081`）并执行端到端预览与数据完整性验收。

## Capabilities

### New Capabilities
- `pal2-asset-pack-pipeline`: 面向《仙剑奇侠传二》游戏原档与导图目录的离线素材分级脚本管线，覆盖目录按游戏归档、`.tsw`/`LMF`/`maps.dat` 对齐解析、四大精品画布系列制作与质检、七大主题贴纸系列零留白渲染与图鉴审阅、标准 ZIP 1.0 打包及 186 测试服导入验收。

### Modified Capabilities

## Impact

- 本地离线打包工具与文档（受 `.gitignore` `scripts/*` 保护，文档部分纳入版本控制）：
  - `scripts/game_assets/README.md`、`scripts/game_assets/pal1/{map_packer, sticker_packer}/`、`scripts/game_assets/pal2/{map_packer, sticker_packer}/`；
  - `docs/reusable_modules_guide.md` 与 `docs/DinoRoar_动图贴纸制作与帧裁剪规范.md`；
  - 跨游戏底座 `scripts/animated_sticker_toolkit/` 保持原位不变。
- 前端、后端、Android 业务代码与数据库表结构：无需修改，直接兼容现有标准 Canvas ZIP 1.0 与 Sticker ZIP 1.0 导入链路。
- 186 测试服（`192.168.7.186:8081`）：在最终阶段将画布与贴纸 ZIP 导入至测试服供预览验收。


# Design

## Context

`DinoRoar` 此前已建成《新仙剑奇侠传》画布工具链与动态贴纸工具链，以及跨游戏复用的动图零留白引擎 `scripts/animated_sticker_toolkit/`。本次任务以同等规格制作《仙剑奇侠传二》（`D:\Program Files\07.游戏\Pal2\res`，共 27,898 张导出 PNG，配合 `PicLib/` 与 `Game_Data/` 元数据）的画布与贴纸资源，并借此机会将 `scripts/` 下的游戏素材脚本按游戏名称分级归档。动机参见 [proposal.md](proposal.md)。

## Goals / Non-Goals

**Goals:**
- 建立清晰的 `scripts/game_assets/{pal1, pal2}/` 分级目录与 `README.md` 索引，保持 `scripts/animated_sticker_toolkit/` 为跨游戏公共底座不动；
- 《仙剑二》脚本独立建目录按需定制编写，规避 `.tsw` 索引错位、前作残留、同质走廊冗余、微表情误去重等特定问题；
- 在单一变更内严格按「目录整理 + 阶段一画布生图（门禁 1 人工确认）→ 画布打 ZIP → 阶段二贴纸生图（门禁 2 人工确认）→ 贴纸打 ZIP → 阶段三导入 186 测试服」渐进交付。

**Non-Goals:**
- 不从 `Pal2/video/*.bik` 截取任何视频画面，专注于 `Pal2/res`；
- 不修改后端 FastAPI、前端 Vue3 与 Android 客户端业务源码（现有标准 ZIP 1.0 导入与展示逻辑已完整兼容）；
- 不向正式环境（玩客云 52）部署，仅在两阶段生图确认并打包后导入 186 测试服（`192.168.7.186:8081`）。

## Decisions

### 1. 脚本目录分级架构：`scripts/game_assets/{pal1, pal2}/` + 通用底座原位保留
- **选型**：保留 `scripts/animated_sticker_toolkit/` 于原位置（因已被 [backend/tests/test_animated_sticker_toolkit.py](../../../backend/tests/test_animated_sticker_toolkit.py)、`.gitignore` 及 [docs/reusable_modules_guide.md](../../../docs/reusable_modules_guide.md) 直接引用），新建 `scripts/game_assets/` 承载分游戏目录：
  - `scripts/game_assets/pal1/{map_packer, sticker_packer}/`（由原 `xianjian_*` 迁入并修正相对导入为 `scripts.animated_sticker_toolkit...`）；
  - `scripts/game_assets/pal2/{map_packer, sticker_packer}/`（《仙剑二》独立代码，基于 `pal1` 设计按需修改，不相互耦合）。
- **备选与取舍**：曾考虑将 `animated_sticker_toolkit` 也一并移入 `game_assets/common/`，但会改动既有测试导入路径、`.gitignore` 二进制排除规则与文档链接，收益低而扰动大，故保留原位。

### 2. 《仙剑二》二进制与目录对齐关键技术规则
通过实地勘察 `Pal2/PicLib/*.tsw` 与 `Pal2/res/*`（共 2,198 组），确认必须按以下规则解析才不会串名或漏图：
- **`.tsw` 条目数读取**：偏移 24 处必须按 `<H`（`uint16`）读取而非 `<I`（例如 `all_magic.tsw` 的高 16 位含标志位 `1`，导致 `<I` 读出 `66091` 而实际有效槽位数为 `555`）。
- **连续序号 `seq_idx` 对齐**：RPGViewer 导出 `res/*.tsw/{id}-{frame}.png` 时跳过了目录表中的空槽位并从 `1` 连续编号；解析 `.tsw` 必须仅对有效条目按顺序从 `1..N` 编号，方可与 `res` 文件夹 100% 精确对齐。
- **`HUGE.LMF` 主图筛选与黑带修补**：`res/HUGE.LMF` 中部分组存在 `fid > 1` 的前景碎片（如 `63-12`、`68-14` 含 82% 纯黑）或水波微动帧，因此地图整理阶段严格仅抽取 `fid == 1` 主帧（去重后共 244 张唯一地图）；同时对内部纯黑横带执行自动插值修补（实测命中 `139-1.png` 圣姑家、`22-1.png` 山洞）。
- **`all_map2.tsw` 战斗场景过滤**：跳过 `seq == 24`（96 帧雾气遮罩）及不透明比例 `< 85%` 的半透明前景帧，经跨组缩略图去重后提取 65 张全满屏 `640×480` 战斗场景，再通过视觉拼图精选代表场次。
- **严格剔除《新仙剑》残留与废稿**：放弃 `all_sys.tsw`（实测 `52-1`、`54-1`、`77-1`、`84-1` 为前作标题与李逍遥状态图）；贴纸阶段严剔 `(old)`、`暂用`、`2001逍遥*`、`043李逍遥-old` 与 `_影`/`_光`/`8801_辅助光` 辅助层。

### 3. 画布与贴纸双门禁渐进策展
- **画布 4 大系列**（聚焦精品策展，剔除重复度极高的高黑边通道如禅寺通道 23 张、龙门通道 15 张、离宫通道 12 张）：
  1. `仙剑2·卷一·杭州至江宁`
  2. `仙剑2·卷二·月凉至蜀山`
  3. `仙剑2·卷三·酆都至仙霞`
  4. `仙剑2·战斗场景`
- **贴纸 7 大系列**（预计后续阶段二按独立系列 `id` 2001–2007 编排，避免与《新仙剑》1001–1004 冲突）：
  1. `仙剑2人物动图`
  2. `仙剑2御灵`（六大御灵 + 虎煞独立成系列）
  3. `仙剑2妖魔`
  4. `仙剑2仙术`
  5. `仙剑2五灵阵术`（沈欺霜五灵阵 + 符法阵独立成系列）
  6. `仙剑2苗疆奇蛊`（苗疆奇蛊与奇门法宝动效独立成系列）
  7. `仙剑2人物立绘`（对多表情立绘采用面部局部差异/图鉴精选，不用全图粗去重）
- **门禁机制**：画布生图先运行 `--preview-only` 产四宫格质检拼图，**等待用户看图确认并微调 `crop_overrides.json` 后**再进贴纸阶段；贴纸生图先产暗底网格图鉴，**等待用户确认并微调后**再统一完成 ZIP 打包、零留白验收并导入 186 测试服。

## Risks / Trade-offs

- **斜菱形室内房黑角风险** → `smart_cropper.py` 为 `isometric_room` 设置高黑像素惩罚（`black_penalty=180.0`）并限制安全比例（`4:3` / `1:1`），辅以四宫格拼图人工目检与 `crop_overrides.json` 精调。
- **RealESRGAN Vulkan 超分偶发色偏或大走廊耗时** → 沿用经验证的 YCbCr 色度融合对齐原图色彩；在 `upscale_pal2_maps.py` 中默认仅超分 `canvas_catalog.py` 入选精品图（`--catalog-only`），避免对已淘汰的百余张通道图浪费 GPU 时间。
- **阶段二黑底叠加阵术/奇蛊绿边或裁伤光效** → 阶段二通过 `animated_sticker_toolkit` 逐条校准 `remove_black_glow` 开关并通过网格图鉴与 `verifier` 逐帧零留白验收兜底。


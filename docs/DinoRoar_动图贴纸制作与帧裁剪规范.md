# DinoRoar 动图贴纸制作与帧裁剪规范

> **适用范围**：所有离线批量制作与在线多帧合成的 DinoRoar 贴纸（含《新仙剑奇侠传》已上线包及未来《仙剑奇侠传二》、自制序列帧系列）。
> **配套工具包**：[`scripts/animated_sticker_toolkit/`](../scripts/animated_sticker_toolkit/)（可直接用于拆包目录批量加工、ZIP 打包与零留白逐帧验收）。

---

## 一、背景与五大核心红线

### 1.1 为什么透明白边会“卡死”画布放大？

DinoRoar Android 端（[`StickerCanvasGeometry.kt`](../android/app/src/main/java/com/example/dinoroar/ui/diary/StickerCanvasGeometry.kt) 中的 `computeMaxStickerScale` / `computeStickerBounds`）与孩子端 Web（[`diary_detail.js`](../backend/app/static/js/diary_detail.js) 中的 `computeDiaryStickerPlacement`）**统一依据图片文件本身的宽高比与外框边界执行四壁碰撞封顶**：

```text
手账画布 (例如 2:1 逻辑高度 180dp)
┌──────────────────────────────────────────────────────────┐
│                  ┌ ─ ─ ─ ─ ─ ─ ─ ─ ─ ┐  ← 顶边透明像素先撞顶壁 │
│                  │   透明留白 T       │                   │
│                  │   ┌───────────┐   │                   │
│                  │ L │  可见主体  │ R │  ← 主体实际未能撑满画布 │
│                  │   └───────────┘   │                   │
│                  │   透明留白 B       │                   │
│                  └ ─ ─ ─ ─ ─ ─ ─ ─ ─ ┘  ← 底边透明像素已撞底壁 │
│                        系统阻止继续放大！                    │
└──────────────────────────────────────────────────────────┘
```

只要贴纸外围存在透明空白像素（哪怕只是游戏拆包自带的对齐框或放大前残留的边距），这圈“透明空气墙”就会先碰触画布边界，导致主体明明还很小却**无法继续放大撑满画布**，编辑态选中框也会虚胖一圈。

### 1.2 制作与程序处理的五大核心红线

1. **红线 1：严禁单帧独立裁切后再拼接**
   - 所有有效帧**必须共用同一张全帧合并（Union）后的最小外接矩形 `(x0, y0, x1, y1)`** 统一裁切。单帧各自按自身包围盒裁剪并居中对齐会导致人物走路/挥剑时脚底上下左右剧烈跳帧鬼畜。
2. **红线 2：必须按 Alpha 通道（`alpha > 0`）计算联合包围盒，严禁 `Image.getbbox()` 与 `alpha > 8` 硬切**
   - `Image.getbbox()` 只要 RGB 任一通道非零（如 `(12, 0, 0, 0)` 全透明脏像素）就不裁，极易漏裁。
   - **禁止**使用高 Alpha 阈值（如 `alpha > 8`）强行去边：发光仙术在经过亮度转透明（`Luma-to-Alpha`）后，外围存在柔和的真实半透明光晕（实测有效光晕 `alpha` 最低可低至 23 左右）。按 `alpha > 0`（`f.getchannel("A").getbbox()`）裁切，既能 **100% 保留微弱光晕不损伤特效边缘**，又能通过流水线顺序做到四边 **`L=0, T=0, R=0, B=0`**。
3. **红线 3：严禁倒置“去黑底 → 抽帧 → 对齐 → 裁切 → 缩放”流水线顺序**
   - 必须先去黑底让黑色变为 `alpha=0`，再抽帧，再统一画布尺寸，再裁切，最后缩放。顺序倒置会导致：①未去黑底就裁切等于白裁；②被抽帧丢弃的边缘动作帧把留存帧的外框撑大出巨幅白边；③不同尺寸的帧跳过联合裁切。
4. **红线 4：严禁在整数放大前提前加透明边距 `pad`**
   - 放大前即使只留 `pad=4`，经过 `3× ~ 4×` 最近邻放大后四周就会硬生生膨胀成 `12 ~ 16px` 死边。所有类别标准出品默认 **`pad = 0`**。
5. **红线 5：非最近邻缩放后必须兜底紧贴裁切一次**
   - `LANCZOS` 等平滑插值缩放时，即使输入是 `0px` 边距图像，采样核外缘偶尔仍会多出 1px 全透明像素边。`LANCZOS` 缩放后须再执行一次全帧 `crop_union_bbox(..., pad=0)` 消除振铃透明边。

---

## 二、标准帧处理流水线（9 步不可逆顺序）

### 2.1 标准流程图

```text
原始输入帧序列 (PNG 序列帧 / GIF / WebP / 游戏归档帧)
   │
   ▼ 1. 过滤全透明空帧与极微噪点 (is_blank_frame: alpha>8 像素 >= 2)
   │
   ▼ 2. [可选] 过滤内嵌地面暗影帧 (is_shadow_frame: combat 默认开启，可显式关闭)
   │
   ▼ 3. [可选] 去黑底转透明发光 (apply_luma_to_alpha_glow) ──▶ 再次过滤空帧
   │       ※ 黑底变为 alpha=0 后，后续联合裁切才会把黑底空框切掉
   ▼ 4. 均匀等间隔抽帧 (subsample_frames, 保留首尾帧; magic<=20f, 其余<=28f)
   │       ※ 先抽帧再算包围盒，避免被丢弃的边缘瞬间帧撑大保留帧的留白
   ▼ 5. 统一异尺寸帧画布 (align_max_canvas: center / bottom_center)
   │       ※ 解决多段拼接动画或战斗变形帧前后原始画布尺寸不一致的问题
   ▼ 6. 全帧共享 Alpha 联合包围盒统一裁切 (crop_union_bbox, pad=0, alpha>0)
   │       ※ 仅切掉“所有帧全周期永不经过”的四周死边；帧间相对位移 100% 保留
   ▼ 6.5 [magic+去黑底默认启用] 发光粒子能量核心裁切 (crop_sparse_particle_core)
   │       ※ 单侧截尾 0.25%（保 99.5% 能量）+ 单帧 3% 保护 + 三项边缘稀疏度门控，
   │         切掉风雪/爆散星火外圈孤立飞屑，完成后补一次 crop_union_bbox(pad=0)
   ▼ 7. 按类别目标分辨率策略缩放 (compute_size_for_kind, 2K 平板 512px 封顶)
   │
   ▼ 8. 若本次缩放采用非最近邻算法 (如 LANCZOS / xBR 4×) ──▶ 兜底再执行一次联合裁切 (pad=0)
   │
   ▼ 9. 按类别自适应封顶帧率 + 质量参数编码 Animated WebP / 静态透明 WebP
```

### 2.2 踩坑案例与边界说明

1. **《新仙剑》实测踩坑复盘**（未按上述 9 步规范前 vs 严格按规范重打后）：
   - **未裁切类别漏网**：旧版只裁了 `magic` 和 `combat`，导致 `pixel`（`梦蛇灵儿正` 从 `400×496` 内有效 `132×368` 占比 24.5% → 修复后 **`165×460` 占比 100%**）和 `portrait`（`王小虎` `400×500` 内有效 `260×346` → 修复后 **`250×336` 占比 100%**）大量留白。
   - **异尺寸帧静默跳过**：`巫后变身` 2 帧原尺寸分别为 `208×156` 与 `256×156`，旧代码遇尺寸不等直接跳过裁切造成左右留白 `173px/161px`；先 `align_max_canvas` 再裁切后产出 **`168×298` 零留白**。
   - **抽帧顺序倒置**：`气剑指` 39 帧先裁后抽 20 帧，底部被丢弃帧撑出 `187px` 死白边；先抽帧再裁切后产出 **`488×289` 零留白**。
   - **放大前硬加 `pad=4`**：`怪老头` 原像素先加 4px 边再 `3×` 放大变成四周各 `12px` 死边；改为 `pad=0` 后直接放大至 **`512×476` 零留白**。
2. **关于动态位移类仙术/妖魔的合法空白**：
   - 像《新仙剑》的 `乾坤一掷`（铜钱飞行轨迹）、`五彩蜘蛛`（爬丝垂直位移）这类单帧面积较小但全动画在画布不同区域移动的贴纸，**帧间相对位移路径本身必须保留**。
   - 联合包围盒只裁去“所有保留帧从始至终都未像素到达的四周外围死边”，绝不缩小单帧之间的运动空间；因此这类贴纸中某个单帧局部看似有透明区是完全正常且必需的。
3. **发光粒子/星火特效的视觉能量核心裁切（`crop_sparse_particle_core`）**：
   - **痛点现象**：像《新仙剑》的 `风雪冰天`、`三尸咒`、`爆炸蛊`、`灵血咒` 这类暴风雪/爆散粒子发光特效，四周外圈常有零星几颗淡蓝雪点或飞散火星一直飘到最边角（像素密度仅 `1%` 左右）。严格按 `alpha > 0` 裁切后四边虽已无纯透明边，但主体核心仅占画布中心 20%~32%，肉眼仍觉得四周“空荡荡”。
   - **默认启用边界**：仅当 **`kind == "magic" and remove_black_glow is True`** 时默认自动启用；`pixel`、`combat`、`portrait` 以及实体召唤神/武器类仙术（`remove_black_glow=False`，如 `酒神`、`武神`、`雷神`、`天剑`、`乾坤一掷`）默认**绝不触发**，避免误切实体轮廓或位移路径；需要时可通过 `trim_sparse_particles` / `--trim-particles` / `--no-trim-particles` 显式覆盖。
   - **三道防误切保险（全帧仍共享同一矩形，零抖动）**：
     1. **全局 99.5% 视觉能量分位**：统计全帧 Alpha 累加分布，单侧最多截尾 `0.25%` 极外围稀疏飞屑；
     2. **单帧主体 3% 保护**：任意单帧在任意侧被裁能量一旦超过该帧总量的 `3%`，立即将该侧边界回拉（保护局部出场或轨迹帧）；
     3. **逐边三项稀疏度 + 5% 收益门控**：某侧只有同时满足“裁切幅宽 ≥ 5%、条带亮像素(`>64`)占比 `< 3.0%`、高不透明像素(`>160`)占比 `< 1.0%`、平均最大透明度 `< 4.5`”才允许裁切，完整保住 `五雷咒` 闪电末梢、`冰咒` 顶部光柱等高亮细结构。

---

## 三、四大贴纸类别参数与编码标准

| 类别 (`kind`) | 典型内容（《仙剑一/二》对照） | 分辨率缩放策略 (`compute_size_for_kind`) | 重采样算法 | 帧率封顶 (`resolve_effective_fps`) | 编码格式与质量 | 最大帧数 | 阴影帧过滤 / 去黑底默认 | 对齐策略推荐 (`align_mode`) |
| :--- | :--- | :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| **`pixel`** | 大地图行走 4 向精灵（李逍遥、王小虎、苏媚步行） | 长边 `<140px` 放大至 `400–520px`；`140–260px` 至多 `2×`；`>512px` 封顶 512px | **`<140px` `RealESRGAN-anime`**；其余 `LANCZOS` | `≤2f→2`，`3f→4`，`≥4f→5 FPS` | 有损 `q=85` | `28` | 不滤阴影 / 不去黑底 | `center`（异尺寸步行建议 `bottom_center`） |
| **`combat`** | 战斗挥砍动作、Boss 与小怪（妖魔/召唤兽） | 长边 `<140px` 放大 `2×–4×` 至 `≤512px`；`140–259px` 至多 `2×`；`>512px` 封顶 | **`<140px` `RealESRGAN-anime`**；其余 `LANCZOS` | `≤2f→2`，`≤4f→4`，`≤8f→5`，`>8f→6 FPS` | 有损 `q=85` | `28` | **默认滤除阴影帧**（极暗色怪物可显式关闭） | `bottom_center` 或 `center` |
| **`magic`** | 发光法术、剑气、全屏/局部阵法特效 | `auto_hd_floor` 下 `≤320px` 抬升至 `360–400px`（实体法术 `440px`），`>512px` 封顶 `512px` | **黑底前置 `realesrgan-x4plus`**（先超分后 `Luma-to-Alpha`） | 按配置（`1–30 FPS`，常用 `10–14`） | 有损 WebP `q=80, method=2` | **`20`** | 不滤阴影 / 叠加光效开 **`remove_black_glow`** | `center` |
| **`portrait`** | 角色对话静态立绘与表情差分 | `≤320px` 自动超分并超采样回 `460–512px` | **`RealESRGAN-x4plus-anime` + `xBR Alpha`** | 固定 `1 FPS`（单帧静态透明 WebP） | 有损 WebP `q=90, method=3` | `1` | 均关闭 | `center` |
| **`item`** | 兵器、服饰、草药丹药、奇珍宝物等去框/去底盘静态物品 | `≤320px` 自动 4× 超分并超采样回 `460–512px` | **`RealESRGAN-x4plus-anime` + `xBR Alpha`**（+ 众数/泛洪抠图） | 固定 `1 FPS`（单帧静态透明 WebP） | 有损 WebP `q=90, method=3` | `1` | 先去框/去底盘并做 `inspect_cutout_quality` 自动质检，发光件走 `glow_cutout` | `center` |

> **Clean Two-Pass v2 与零静默降级规范**：
> - `ffmpeg.exe` 与 `realesrgan-ncnn-vulkan.exe` 已统一内置在 `scripts/animated_sticker_toolkit/bin/` 下（`bin/ffmpeg/ffmpeg.exe`、`bin/realesrgan/realesrgan-ncnn-vulkan.exe`，受 `.gitignore` 忽略）；[`sprite_upscaler.py`](../scripts/animated_sticker_toolkit/sprite_upscaler.py) 按 `环境变量 → 相对路径 → PATH` 探测，批处理入口**必须**调用 `assert_upscaler_ready(require_ffmpeg=True)` 并开启 `strict_upscaler=True`，杜绝跨用户缺少 `ffmpeg`/`scipy` 导致的静默降级。
> - **Clean Two-Pass v2**：当 `in_long * 5.2 < tgt_long`（需超过 `5.2×` 放大的超迷你精灵）时才触发两轮 4× RealESRGAN；Pass 2 直接接收 Pass 1 的纯 AI RGB（中间不混入 LANCZOS YCbCr 模糊、不二次外推脏边），Alpha 通道连续执行 1/2 次干净 `xBR 4×` 后仅在末尾做单次 `sigma=0.65` 抗锯齿平滑，最终仅执行一次 YCbCr 色度保真（`Y=0.88×AI+0.12×Ref`、`CbCr=0.75×Ref+0.25×AI`）。
> - **黑底前置发光超分（`preglow_upscale=True`）**：对 `≤320px` 且开启 `remove_black_glow=True` 的低分发光法术/奇蛊/鬼火，先将共享裁切区（外扩 4px 上下文）合成为纯黑底，用写实模型 `realesrgan-x4plus`（避免卡通模型切出硬边黑线）完成 1/2 轮超分后再执行 `Luma-to-Alpha` 与联合零留白裁切，兼顾星芒锐利与柔光过渡。
> - **后端静态 WebP 无损透传**：[`import_export.py`](../backend/app/services/stickers/import_export.py) 对预编码的动态及静态 `.webp` 均直接原字节透传，严禁被 Pillow 默认 `quality=80` 二次有损重压。
>
> **与后台在线多帧合成器的一致性**：Web 管理端「新增贴纸 → 多帧合成动图」对应的后端服务 [`animated_builder.py`](../backend/app/services/stickers/animated_builder.py)（`build_animated_webp` / `crop_frames_union_bbox`）已同步对齐本规范：默认 `auto_crop=True`、`pad=0`，同样遵循“先去黑底 → 画布对齐 → Alpha 联合包围盒裁切 → 缩放 → 非最近邻缩放后兜底再裁切”的顺序。

---

## 四、DinoRoar 标准 ZIP 规范与线上替换机制

### 4.1 ZIP 目录结构与 JSON Schema

由打包器生成的 `.zip` 文件 100% 兼容服务端导入接口 `/api/stickers/admin/import/preview`：

```text
<pack_name>.zip
├── pack_info.json
└── series_{series_id}_{安全系列名}/
    ├── series.json
    ├── st_{series_id}_001.webp
    ├── st_{series_id}_002.webp
    └── ...
```

- **`pack_info.json` 关键字段**：`spec_version: "1.0"`、`app: "DinoRoar"`、`exported_at`（UTC ISO-8601）、`series_count`、`series_list`（每项含 `series_name`、`dir_name`、`sort_order`）。
- **`series.json` 关键字段**：`series_name`、`sort_order`、`description`、`stickers` 数组（每项含 `name`、`image_file`、`sort_order`、`exchange_price`、`description`）。
- **硬性命名与编码约束**：
  1. 贴纸 `name` 去除空格后**严格 ≤ 6 个汉字/字符**（超过服务端校验直接报错 400）。
  2. ZIP 内部路径**一律使用 POSIX 正斜杠 `/`**，JSON 统一 `UTF-8` 编码。
  3. 仅依赖 `series_{id}_{name}` 隔离磁盘目录；**系列 ID 建议按游戏分区分配独立正整数段**（ZIP 2.0 同步在 `pack_info.json` 写入 `spec_version: "2.0"`、`collections` 列表及各系列 `collection_name`）：
     - 《新仙剑》原系列 `1001 ~ 1004` + 全家桶增补 **`1005 ~ 1010`**（`1005` 萌宠奇趣、`1006` 奇蛊法宝、`1007` 神兵利器、`1008` 华服配饰、`1009` 灵草仙药、`1010` 奇珍宝物）；
     - 《仙剑二》原系列 `2001 ~ 2007` + 全家桶增补 **`2008 ~ 2012`**（`2008` 萌宠奇趣、`2009` 神兵利器、`2010` 华服配饰、`2011` 灵草仙药、`2012` 奇珍宝物，`sort_order` 从 `201` 起）。

### 4.2 线上贴纸无损更新与增量增补流程

1. **修正既有贴纸图片/定价**（覆盖同名）：保持原有 `series_name` 与 `name` 不变，使用 **「覆盖同名系列」**（`merge`）上传，服务端复用 `series.id` 与 `sticker.id` 并更新图片 URL（注意：仅会改写 ZIP 内包含的同名贴纸，未包含的老贴纸零触碰）。
2. **向已上线系列安全增补新贴纸（双产物规范）**：严禁直接把含老贴纸的全量母包上传做 `merge`（会重写老贴纸 UUID 触发客户端全量重下）；必须产出两套 ZIP 2.0：
   - **权威全量母包**：供全新服务器或归档留存（如 `docs/贴纸素材/新仙剑/`）；
   - **纯增量补丁 ZIP + 新增独立系列单系列 ZIP**：预检强制断言补丁 ZIP 与线上既有贴纸零重名交集，再使用 [`upload_sticker_packs.py`](../scripts/game_assets/upload_sticker_packs.py) 按 `merge` 逐包导入并核验老贴纸 `(id, image_url)` 100% 未变更。

---

## 五、配套工具 `scripts/animated_sticker_toolkit` 使用指南（《仙剑二》实战）

### 5.1 三种素材接入模式

| 场景 | 适用情况 | 推荐做法 |
| :--- | :--- | :--- |
| **模式 A：按文件夹整理的序列帧/GIF** | 已从工具拆包出按贴纸命名的子目录（如 `01_王小虎/` 内含 `1.png..8.png`）或直接散落的 `.gif`/`.webp`/`.png` | 用 `init-manifest` 一键扫描生成 `manifest.json`，人工审阅改名/调参数后执行 `build --verify` |
| **模式 B：RPGViewer 混合导出目录** | 同一个目录里堆满 `{group_id}-{frame}.png`（如 `27-1.png ~ 27-8.png`） | 在 `manifest.json` 中使用 `"source_dir"` + `"group_ids": [27]`（支持多组号合并、帧切片） |
| **模式 C：《仙剑二》私有二进制归档直解** | 需要像《新仙剑》`.tsw` 一样直接解析游戏打包文件避免手动导出 | 新建 `scripts/game_assets/pal2/sticker_packer/` 仅编写私有格式解码器返回 `List[PIL.Image]`，直接调用 `scripts.animated_sticker_toolkit` 的 `process_animation_to_webp`、`write_zip_bundle`、`render_series_contact_sheet`、`verify_sticker_zip`，**严禁复制粘贴图像裁剪和打包代码** |

### 5.2 《仙剑二》`manifest.json` 标准配置模板

```json
{
  "series": [
    {
      "id": 2001,
      "name": "仙剑二人物动图",
      "sort_order": 201,
      "description": "《仙剑奇侠传二》主角与配角动态像素精灵",
      "items": [
        {
          "name": "王小虎正",
          "source": "仙剑二人物动图/01_王小虎正",
          "kind": "pixel",
          "fps": 5,
          "exchange_price": 20,
          "align_mode": "bottom_center",
          "description": "王小虎正面步行"
        },
        {
          "name": "苏媚变身",
          "source_dir": "raw_rpgviewer/char",
          "group_ids": [105, 106],
          "frame_slice": [0, 12],
          "kind": "combat",
          "fps": 6,
          "exchange_price": 20,
          "filter_shadow_frames": true,
          "description": "苏媚战斗动作拼接"
        }
      ]
    },
    {
      "id": 2003,
      "name": "仙剑二仙术",
      "sort_order": 203,
      "description": "《仙剑奇侠传二》经典仙术与御灵特技",
      "items": [
        {
          "name": "魔刀天吒",
          "source": "仙剑二仙术/魔刀天吒.gif",
          "kind": "magic",
          "fps": 12,
          "exchange_price": 10,
          "remove_black_glow": true,
          "trim_sparse_particles": true,
          "description": "王小虎魔刀绝技（trim_sparse_particles 可省略，magic+去黑底默认自动启用）"
        }
      ]
    },
    {
      "id": 2004,
      "name": "仙剑二立绘",
      "sort_order": 204,
      "description": "《仙剑奇侠传二》主角群高清立绘",
      "items": [
        {
          "name": "沈欺霜",
          "source_dir": "raw_rpgviewer/face",
          "group_ids": [8],
          "single_frame_index": 0,
          "kind": "portrait",
          "fps": 1,
          "exchange_price": 10,
          "description": "沈欺霜标准立绘"
        }
      ]
    }
  ]
}
```

### 5.3 常用命令行（在仓库根目录执行）

1. **单张动图快捷试验（调试黑底发光、帧率、对齐效果）**：
   ```powershell
   # 处理一个目录的序列帧（或直接传 GIF/WebP）
   python -m scripts.animated_sticker_toolkit pack-single path\to\frames_dir -o out\test.webp --kind pixel --fps 5 --align-mode bottom_center

   # 带黑底发光的仙术动图（默认自动开启粒子稀疏外圈裁切；若想保留全部最外圈飞屑可加 --no-trim-particles）
   python -m scripts.animated_sticker_toolkit pack-single path\to\magic.gif -o out\magic.webp --kind magic --fps 12 --remove-black-glow
   python -m scripts.animated_sticker_toolkit pack-single path\to\magic.gif -o out\magic_full.webp --kind magic --fps 12 --remove-black-glow --no-trim-particles
   ```

2. **扫描《仙剑二》素材目录自动生成草稿清单 `pal2_manifest.json`**：
   ```powershell
   python -m scripts.animated_sticker_toolkit init-manifest --input-dir E:\仙剑二素材 --output E:\仙剑二产出\pal2_manifest.json --start-series-id 2001 --start-sort-order 201 --default-price 15
   ```
   > 生成后建议人工核对：①长命名是否准确截为 6 字以内；②发光仙术把 `remove_black_glow` 改为 `true`；③存在黑影底色怪物的条目按需调整 `filter_shadow_frames`；④单张立绘多表情文件可用 `single_frame_index` 拆分。

3. **一键批量生成 4 个系列 ZIP + 合集 ZIP + 图鉴 PNG + 自动像素验收**：
   ```powershell
   python -m scripts.animated_sticker_toolkit build --manifest E:\仙剑二产出\pal2_manifest.json --base-dir E:\仙剑二素材 --out-dir E:\仙剑二产出\output --combined-name pal2_all_series.zip --verify
   ```
   （若是按子目录整齐分类的小批贴纸，也可免清单直接扫描打包：`build --input-dir E:\仙剑二素材 --out-dir E:\仙剑二产出\output --verify`。）

4. **独立校验任意成品 ZIP 包（验收门禁）**：
   ```powershell
   python -m scripts.animated_sticker_toolkit verify scripts\game_assets\pal1\sticker_packer\output\新仙剑人物动图.zip
   ```

### 5.4 发布前 6 项质量验收门禁

每次正式导入服务器前，必须确认以下 6 项全部通过：
1. `verify` 命令返回退出码 `0`：全部贴纸 **`L=0, T=0, R=0, B=0`（零透明留白）**，无任何 `alpha == 0` 空帧。
2. 人工抽查生成的 `preview_*.png` 网格图鉴：无文字错字/截断歧义，暗色怪物未被阴影过滤误删。
3. 发光类仙术抽查确认：半透明外圈光晕平滑过渡，无黑灰脏边，也未被过度切掉光效。
4. 帧间动态播放抽查（可在管理端「动图直传」预览框拖入验证）：人物走路/挥剑脚底稳定不闪烁跳帧，位移类特效轨迹完整保留。
5. 所有贴纸名称 ≤ 6 字且同一系列内无重名，系列 `id` 与 `sort_order` 未与既有《新仙剑》(`1001–1004`) 冲突。
6. 增量覆盖线上已有系列时，已验证使用 **「覆盖同名系列」** 导入且 Android / Web 端展示正常撑满画布。


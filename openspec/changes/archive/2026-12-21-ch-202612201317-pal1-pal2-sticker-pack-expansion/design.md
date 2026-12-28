## Context

DinoRoar 当前已在线上及 186 测试服运行《新仙剑奇侠传》（`8002`，4 个系列共 482 张）与《仙剑奇侠传二》（`8003`，7 个系列共 516 张）两套贴纸包；后端 [`import_export.py`](../../../backend/app/services/stickers/import_export.py) 与 [`pack_io.py`](../../../backend/app/services/collections/pack_io.py) 已完整支持 ZIP `2.0` 主题合集元数据自动匹配与 `conflict_resolution="merge"` 按名合并。同时，离线公共底座 [`scripts/animated_sticker_toolkit/`](../../../scripts/animated_sticker_toolkit/)（详见 [docs/reusable_modules_guide.md](../../../docs/reusable_modules_guide.md)）已沉淀九步零留白流水线、RealESRGAN 超分与逐帧验收器，本机 `bin/realesrgan/models/` 已预置 `realesrgan-x4plus-anime`、`realesrgan-x4plus` 与 `realesr-animevideov3` 三套权重。本次变更动机参见 [proposal.md](proposal.md)。

## Goals / Non-Goals

**Goals:**
- 将静态物品双引擎抠图（黑底金框泛洪 + 云纹圆盘中值模板差分）与批量残边/黑晕质检沉淀到 `scripts/animated_sticker_toolkit/` 公共底座，避免两代脚本复制粘贴；
- 统一补齐 1080P/2K 高清超分盲区（静态物品、`≤320px` 实体图与 `<80px` 超迷你精灵），并确保所有成品严格通过 `L=T=R=B=0` 全帧零留白验收；
- 所有新增与修改的 Python 源码文件严格控制在 `≤500` 行以内，按职责清晰拆分子模块；
- 通过“全量母包存档 + 纯增量补丁/新增系列 ZIP 2.0”双产物策略，实现 186 测试服与玩客云正式服对存量 482/516 张老贴纸的零破坏增量导入。

**Non-Goals:**
- 不修改后端 FastAPI、Vue 3 管理端、孩子端 Web 或 Android 客户端业务代码及数据库结构；
- 不涉及任何 Android 页面与文本输入改动，无需接入或变更语音灵动岛；
- 不重做既有画布包，不在未完成 AI 自检与人工总览图鉴确认前直接执行服务器导入。

## Decisions

### 1. 公共底座拆分与单文件 500 行边界
- **公共工具箱（`scripts/animated_sticker_toolkit/`）**：
  - 新增 `item_cutout.py`（预计 280–360 行）：封装 `cutout_framed_black_item`（固定内窗裁剪 + 边缘泛洪去黑 + 可选发光件 `Luma-to-Alpha`）、`build_median_bg_template` / `cutout_template_diff_item`（像素中值底盘模板精确差分 + 外围连通泛洪 + 柔边羽化）、`inspect_cutout_quality`（检测边缘暗像素环、直线框残留、全透明与低面积过掏空异常并产出结构化报告）；
  - 扩展 `sprite_upscaler.py`（当前 237 行 → 预计 ~330 行）：新增 `model_name` 参数支持切换 `realesrgan-x4plus-anime` / `realesrgan-x4plus` / `realesr-animevideov3`，新增多级超分辅助函数（供 `<80px` 超迷你精灵在单次 4× 不足时执行二次放大），完整保留现有 `xbr` 与 `LANCZOS` 逐级降级链；
  - 扩展 `frame_pipeline.py`（当前 467 行 → 严格拆分保持 ≤500 行；若新增 `item` 参数与超分阈值规则接近 500 行，将 `compute_size_for_kind` / `resolve_effective_fps` 抽离或精简冗余注释，确保物理行数 ≤500 行）：在 `VALID_STICKER_KINDS` 中新增 `"item"`，引入 `upscale_max_dim=320` 与 `upscale_model` 可选参数，默认向后兼容既有调用。
- **《新仙剑》脚本（`scripts/game_assets/pal1/sticker_packer/`）**：
  - 保持既有 `catalog_data.py`（265 行）与 `catalog_magic_portraits.py`（271 行）稳定不动；
  - 新增 `catalog_expansion.py`（≤450 行）：承载既有 4 系列追加条目（天鬼皇、小怪、简单魔法/大招、童趣生活动图）、`新仙剑萌宠奇趣`（`1005`）与 `新仙剑奇蛊法宝`（`1006`）清单；
  - 新增 `catalog_items.py`（≤450 行）：封装 `all_item.act` 官方二进制解析器（精确读取 `(tsw_idx, frame_idx)` 与官方简体名称）及 4 大静态物品系列（`1007–1010`）梯度定价清单；
  - 升级 `pack_exporter.py`（≤450 行）：对齐 `pal2` 模式引入多线程渲染 + 全局 `_GPU_LOCK` 互斥、`all_map1.tsw[38]` PNG 回退读取、`--preview-only` 暗底图鉴与质检报告、`--build-zip` 双产物导出（全量母包 ZIP 2.0 + 纯增量补丁 ZIP / 新增系列 ZIP 2.0），确保既有 `curator.py` 无膨胀。
- **《仙剑二》脚本（`scripts/game_assets/pal2/sticker_packer/`）**：
  - 保持既有 `catalog_chars_yuling.py`、`catalog_monsters.py`、`catalog_magic_gu.py`、`catalog_portraits.py` 稳定不动；
  - 新增 `catalog_expansion.py`（≤400 行）：承载既有系列追加条目（蜜蜂/鼠/小怪、5 药效与小魔法、核验后的 `王小虎-1` 立绘）与 `仙剑2萌宠奇趣`（`2008`）清单；
  - 新增 `catalog_items.py`（≤450 行）：封装 `Game_Data/Item.dat` / `PicLib/all_item.act` 解析与 `372×356` 奇数帧云纹底盘剥离配置，定义 4 大静态物品系列（`2009–2012`）梯度定价清单；
  - 扩展 `pack_exporter.py`（当前 367 行 → ≤480 行）：接入 `item_cutout` 模板缓存、增量补丁 ZIP 与 ZIP 2.0 合集元数据导出（若接近 500 行则将 ZIP 打包逻辑抽至同目录 `incremental_bundler.py`）。

### 2. 静态物品双引擎抠图与 1080P/2K 超分流水线
- **《新仙剑》黑底金框物品（`236×148` → `440–512px`）**：
  1. 裁除固定外圈青铜框保留纯黑内窗；
  2. 默认走外围 4/8 连通泛洪去纯黑/近黑背景（容差阈值保守起步并按边沿暗晕清理），确保剑鞘、玄铁剑、夜行衣等暗色主体内部不被掏穿；带明显径向发光的符咒与灵珠条目在目录表显式标注 `glow_cutout=True` 走 `Luma-to-Alpha`；
  3. 首批样本并行对比 `realesrgan-x4plus`（偏写实 3D 质感）与 `realesrgan-x4plus-anime`（偏线条锐利），选定更清透自然的一版用于全量物品，执行前景 RGB 外推 + 4× 超分 + YCbCr 色度保真 + Alpha xBR 抗锯齿，再超采样回 `440–512px` 零留白 WebP。
- **《仙剑二》淡黄云纹圆底盘物品（`372×356` 奇数帧 → `440–512px`）**：
  1. 从 `all_item.tsw` 奇数帧抽取跨品类多样性样本（实测 63 件 `(50, 50)` 背景一致性 100.0%）生成像素级中值背景模板；
  2. 对每件物品计算与中值模板的 RGB 差异掩码，仅从画布外围连通泛洪剥离淡黄云纹底盘，并对过渡边缘做轻度羽化与去黄晕处理；
  3. 同样经 RealESRGAN 4× + YCbCr 保真超采样回 `440–512px` 零留白 WebP。
- **动态小精灵与简单魔法分级策略**：
  - 超迷你精灵（`<80px`，如小鸡、蝴蝶、五灵珠）先 4× 超分再按需补第二级放大至长边 `360–512px`（单帧/多帧均保留锐利线条与透明边）；
  - `140–320px` 实体战斗小怪、萌宠与实体暗器动图统一扩展启用 RealESRGAN 4× 并超采样回 `440–512px`；
  - 纯光晕类魔法（`kind == "magic" and remove_black_glow == True`）保持 `Luma-to-Alpha` + `LANCZOS` 避免 AI 推理将柔和发光切出硬边色块；
  - 所有 RealESRGAN Vulkan 子进程沿用全局 `_GPU_LOCK` 互斥以保护 RX 460 显存稳定。

### 3. 双产物无损增量打包与双服导入策略
基于后端 [`import_export.py`](../../../backend/app/services/stickers/import_export.py) 的实测语义：使用 `conflict_resolution="merge"` 导入已有系列时，**同名老贴纸会被删除旧图并重写 UUID 导致手机端重复缓存**，而**纯新名称贴纸会纯粹插入并同步 `ShopItem`，完全不动老贴纸**。因此采用双产物方案：
- **产物 A（权威全量母包，ZIP 2.0）**：含既有全部老贴纸 + 本次追加新贴纸 + 全部新系列（标注 `collection_name` 为 `新仙剑奇侠传` / `仙剑奇侠传二`），用于未来冷启动重建新服务器；《新仙剑》母包同步更新至 `docs/贴纸素材/新仙剑/`。
- **产物 B（双服专用纯增量补丁包 + 新增独立系列 ZIP 2.0）**：
  - 增量补丁 ZIP **仅包含向既有系列追加的新名称贴纸**（导入时走 `merge`）；
  - 每个新增独立系列各自导出单系列 ZIP（归入对应主题合集 `新仙剑奇侠传` / `仙剑奇侠传二`，体积轻、远低于后端 `100MB` 上限）；
  - 严格执行 **先 186 测试服（`192.168.7.186:8081`）导入与接口/解码验收 → 再玩客云正式服导入与抽检**。

### 4. AI 前置自动质检 + 轻量化人工审阅门禁
为节省用户逐张细看成本：
1. `--preview-only` 跑完后自动触发 `inspect_cutout_quality` 生成告警 JSON，列出所有疑似黑晕、残留外框、低面积或异常裁边条目；
2. Agent 主动调取告警样本与各系列暗底网格图鉴 PNG 做视觉核验，逐批调参/剔除/重渲直至图鉴干净无明显瑕疵；
3. 再将干净的总览暗底图鉴提交用户快速拍板确认（门禁 1：《新仙剑》；门禁 2：《仙剑二》），确认后方才执行 `--build-zip` 与导入。

## Risks / Trade-offs

- **深色物品（夜行衣、玄铁剑）边缘泛洪误掏** → 泛洪种子严格限于外窗边缘像素，采用低容差纯黑阈值并配合 `inspect_cutout_quality` 的有效像素占比下限告警自动拦出调参；
- **淡色草药/白瓷碗与《仙剑二》淡黄云纹底盘局部色差相近** → 采用逐像素绝对色差最大值 + 仅从外围连通域侵蚀，避免误伤内部闭合浅色区，并通过 AI 抽检重点核验 `仙剑2灵草仙药`；
- **RX 460 多线程调起 Vulkan 超分可能显存溢出或崩溃** → 所有触发 RealESRGAN 的任务统一经 `_GPU_LOCK` 串行化，其余 Luma-to-Alpha / WebP 编码 / PNG 读取走线程池并发；
- **两代增量包误包含旧名覆盖线上老贴纸** → 增量补丁打包前自动对比既有 `docs/贴纸素材/新仙剑/xianjian_all_4_series.zip` 与 `pal2_all_7_series.zip` 中的老贴纸名称集合做断言：若增量补丁中出现任何存量同名条目立即报错中止；
- **玩客云正式服为生产环境且磁盘/内存资源相对有限** → 严格等待 186 测试服全量验收通过后再按小包分批（补丁包 + 逐个新增系列 ZIP）导入玩客云，导入前核验目标合集名称与可用磁盘空间，确保零超时与零误覆盖。

## Migration Plan

1. 完成阶段零公共底座开发与单元测试；
2. 执行阶段一《新仙剑》预览、AI 质检清理、门禁 1 确认、双产物打包及零留白验收，先导 186 验收再分批导玩客云；
3. 执行阶段二《仙剑二》预览、AI 质检清理、门禁 2 确认、双产物打包及零留白验收，先导 186 验收再分批导玩客云；
4. 若某新增贴纸/系列在线上发现瑕疵，可通过管理端单条替换/停用或重打同名补丁 `merge` 热更新，无需回滚数据库或触碰存量老贴纸。


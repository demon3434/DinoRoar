## Context

当前贴纸体系存在“双轨制”与“异构 ID”的硬伤：内置 3D 恐龙贴纸在 Android 端硬编码且缺少数据库表记录，导致在无网状态或数据失配时频发全屏贴纸退化变为“三角龙”或贴纸商店白屏的问题。

用户已明确：**无需考虑旧数据的迁移与兼容问题**（改造前会物理删除测试日记贴纸数据，改造后直接通过 Web 端重新导入“仙剑粘土人”贴纸 Zip 包，并在客户端重新点选添加贴纸）。因此，本次改造可以彻底切断所有历史兼容量包袱，全面采用纯粹自增序列 ID 体系。

## Goals / Non-Goals

**Goals:**
- **先改 Web 端 / 后端**：
  1. 数据库贴纸主键统一为纯粹自增序列整数（`INTEGER PRIMARY KEY AUTOINCREMENT`），内置与自定义贴纸规则彻底对齐。
  2. 实现系统启动时的 Seed 初始化自动插表，将 3D 恐龙贴纸作为第一批基础数据（ID 1~11）写入数据库。
  3. 贴纸静态图片物理存储路径统一为 `/static/uploads/stickers/`。
  4. 支持通过 Web 后台正常导入导出贴纸包（如“仙剑粘土人”Zip），自动分配接续的自增数字 ID（ID 12+）。
- **后改 Android 端**：
  1. 在 `res/drawable` 保存 256x256 标准规格的 `sticker_fallback_logo.png` 作为统一托底图片。
  2. 新建本地 Room `stickers` 与 `sticker_series` 数据库表，实现服务端贴纸元数据的本地同步与持久化存储。
  3. 彻底干掉 `getDinoResource()`、`LEGACY_STICKER_ID_MAP` 等历史兼容硬编码代码，统一从 Room 查询贴纸配置。
  4. 实现编辑日记离线拦截 Toast 气泡提示与贴纸商店离线置灰展示。

**Non-Goals:**
- **无需兼容历史旧数据迁移**：由于测试环境日记数据已提前物理清理，代码中不再编写任何历史贴纸 ID 到新 ID 的向下兼容/转换映射逻辑。

## Decisions

### 1. Web 端 / 后端数据表与 Seed 初始化设计
- **决策**：
  - 贴纸表 `stickers` 使用 `id INTEGER PRIMARY KEY AUTOINCREMENT`，不预设任何段位上限。
  - 后端服务首次启动（或贴纸表为空）时，自动运行 Seed 逻辑：将 3D 恐龙贴纸（包含名称、排序、交换价格与统一路径 `/static/uploads/stickers/sticker_3d_xxx.png`）作为初始数据插入数据库，自动生成 ID 1~11。
  - 用户重新导入“仙剑粘土人”等贴纸 Zip 包时，Web 后台依序自动分配自增整数 ID（如 `12, 13 ...`）。

### 2. Android 端 Room 数据库与废除硬编码
- **决策**：
  - 在 `Entities.kt` 中添加 `StickerEntity`（包含 id, seriesId, name, imageUrl, sortOrder 等）及 `StickerSeriesEntity`。
  - 首次登录或离线同步时，调用 `StickerAssetSyncer` 拉取 Web 端 `GET /api/v1/stickers/config` 写入 Room 本地库。
  - 在 `DiaryLogCard` 与 `StickerViewerCanvas` 中，统一根据 `stickerId` 从 Room 库中查询 `imageUrl`。
  - 彻底删除 `LEGACY_STICKER_ID_MAP` 以及将 1001 减去 1000 算 2D 恐龙的硬编码逻辑，纯净实现。

### 3. 256x256 标准规格 Logo 托底图片
- **决策**：
  - 将 App Logo 裁切调整为标准 256x256 像素 PNG 文件，存入 `app/src/main/res/drawable/sticker_fallback_logo.png`。
  - 当 Room 查询为空、Coil 磁盘缓存缺失或图片损坏时，`AsyncImage` 统一以 `sticker_fallback_logo` 兜底展现。

### 4. 离线交互与贴纸商店置灰
- **决策**：
  - 编辑日记页面点击“装饰我的手账贴纸”按钮时，校验连通性。若断网，拦截跳转并显示 Toast 气泡：`"🌐 当前处于离线状态，无法获取贴纸持有数量，暂不支持添加贴纸"`。
  - 贴纸商店在离线时直接查询 Room 本地表渲染，贴纸图片叠加 `ColorMatrix().apply { setToSaturation(0f) }` 灰度蒙层（置灰），并禁用兑换按钮逻辑。

## Risks / Trade-offs

- 无显着风险。全量数据重新插表与同步使得实现逻辑极简，性能与可靠性达到最高水平。

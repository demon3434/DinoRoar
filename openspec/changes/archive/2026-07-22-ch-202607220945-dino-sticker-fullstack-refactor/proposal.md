## Why

目前 DinoRoar 应用的贴纸体系存在“双轨制”与“异构 ID”硬伤：内置 3D 恐龙贴纸在 Android 端硬编码且没有数据库表记录，而自定义贴纸则通过网络加载并使用异构 ID。这导致客户端存在大量静态映射补丁代码，且在离线或数据错配时频发“全屏贴纸只显示三角龙”和“贴纸商店白屏”的严重 Bug。

本变更旨在建立全栈统一的贴纸架构：**先改造 Web 端/后端，后改造 Android 端**。通过 Web 端数据库与初始化 Seed 脚本统一数据源与纯粹自增序列 ID，再由 Android 端拉取并同步至本地 Room 数据库，彻底抹平双端差异，根治离线渲染与贴纸报错问题。

## What Changes

### 1. Web 端 / 后端改造（先执行）
- **纯粹自增序列 ID 数据表**：规范 `stickers` 与 `sticker_series` 数据表，主键使用标准的纯自增整数 ID（`id INTEGER PRIMARY KEY AUTOINCREMENT`），内置贴纸与自定义贴纸使用完全相同的表结构与校验规则，不设置任何预设 ID 范围段。
- **首次运行初始化 Seed 自动插表**：在 Web 端/服务端初始化启动逻辑中，自动将内置 3D 恐龙贴纸作为默认系列插入数据库中（生成自增 ID 1~11，包含名称、统一静态路径 `/static/uploads/stickers/sticker_3d_xxx.png`、排序等字段），保证数据源头完整。
- **静态资源存储路径统一**：所有贴纸图片文件统一保存在服务端物理目录 `backend/app/static/uploads/stickers/` 下，对外暴露一致的静态访问 URL 规范。
- **贴纸配置与库存同步 API**：升级 `GET /api/v1/stickers/config` 贴纸配置接口，返回标准的纯数字 ID 与统一静态路径 Payload。

### 2. Android 客户端改造（紧随其后）
- **256x256 Logo 托底图片**：生成标准 256x256 规格的 App Logo 托底图片 `sticker_fallback_logo.png` 保存在 `res/drawable` 目录，用于任何贴纸图片加载异常或离线缺失时的统一兜底展示。
- **本地 Room 贴纸数据库**：在 Android 端建立本地 Room `stickers` 和 `sticker_series` 表。在应用启动或登录后从 Web 端同步贴纸元数据并写入 Room，作为 Android 本地单一事实源。
- **彻底废除硬编码逻辑**：完全清理移除 `getDinoResource()`、`LEGACY_STICKER_ID_MAP` 等历史兼容硬编码函数。日记预览卡片、详情页与贴纸选择托盘统一从 Room 数据库查询贴纸配置。
- **离线操作拦截与气泡 Toast**：在无网络状态下，编辑日记页面点击“装饰我的手账贴纸”按钮时拦截跳转，并弹出手账气泡 Toast 提示；贴纸商店直接读取本地 Room 展示全量系列与贴纸，图片叠加灰度滤镜（置灰），并禁用兑换交互。

## Capabilities

### New Capabilities
- 无

### Modified Capabilities
- `dino-backend`: 统一 Web 端/后端贴纸 Seed 首次插表初始化、自增主键 ID 规范、静态目录结构与同步 API。
- `dino-android`: 增加 Android 本地 Room 贴纸数据库、与 Web 端数据同步、256x256 Logo 托底图片、去除历史硬编码、编辑页离线拦截与贴纸商店离线置灰展示。

## Impact

- **Web端 / 后端**：
  - `backend/app/main.py` / `backend/app/routers/stickers.py`: 数据库 Seed 初始化插表与贴纸配置接口。
  - `backend/app/static/uploads/stickers/`: 统一贴纸静态图片物理目录。
- **Android端**：
  - `app/src/main/res/drawable/sticker_fallback_logo.png`: 裁切生成的 256x256 统一托底图片。
  - `app/src/main/java/com/example/dinoroar/data/local/Entities.kt` & `AppDatabase.kt`: 新增 Room 贴纸实体与 DAO。
  - `app/src/main/java/com/example/dinoroar/ui/main/components/DiaryLogCard.kt`: 统一 Room 数据库查询与 Logo 托底渲染。
  - `app/src/main/java/com/example/dinoroar/ui/diary/StickerViewerCanvas.kt`: 统一 Room 数据库查询与 Logo 托底渲染。
  - `app/src/main/java/com/example/dinoroar/ui/diary/LogCreateSections.kt`: 增加离线点击拦截与气泡 Toast 提示。
  - `app/src/main/java/com/example/dinoroar/ui/sticker/StickerExchangeActivity.kt`: 读取本地 Room 数据库渲染离线置灰贴纸商店。

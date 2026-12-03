## 1. Web 端 / 后端改造（优先执行）

- [x] 1.1 确认/重构 Web 端数据库贴纸表结构，使用纯自增序列整数 ID (`id INTEGER PRIMARY KEY AUTOINCREMENT`)
- [x] 1.2 实现系统启动阶段的 Seed 初始化插表逻辑，自动将 3D 恐龙贴纸数据（名称、排序、价格与统一路径 `/static/uploads/stickers/sticker_3d_xxx.png`）插入 `stickers` 数据表（自增 ID 1~11）
- [x] 1.3 统一贴纸静态图片的物理存放目录为 `backend/app/static/uploads/stickers/`
- [x] 1.4 升级贴纸配置 API `GET /api/v1/stickers/config`，输出标准纯数字 ID 与统一路径 JSON

## 2. Android 端资源与 Room 数据库准备

- [x] 2.1 裁切生成 256x256 像素标准规格的 App Logo 托底图片 `sticker_fallback_logo.png` 并保存至 `app/src/main/res/drawable/`
- [x] 2.2 在 `Entities.kt` 和 `AppDatabase.kt` 中创建本地 Room 贴纸表 `StickerEntity` 与 `StickerSeriesEntity`
- [x] 2.3 在 `StickerAssetSyncer.kt` 中实现从 Web 端拉取 `GET /api/v1/stickers/config` 并写入本地 Room 数据库的同步逻辑

## 3. Android 端去除硬编码与渲染修复

- [x] 3.1 彻底清理删除 `getDinoResource()`、`LEGACY_STICKER_ID_MAP` 以及将 1001 减去 1000 的硬编码代码
- [x] 3.2 改造 `DiaryLogCard.kt` 与 `StickerViewerCanvas.kt`，改为直接从本地 Room 数据库查询贴纸配置；加载失败或离线无缓存时统一渲染 `sticker_fallback_logo`

## 4. Android 端离线交互与贴纸商店改造

- [x] 4.1 在 `LogCreateSections.kt` 中添加连通性校验，离线点击“装饰我的手账贴纸”按钮拦截跳转并弹出 Toast 气泡：“🌐 当前处于离线状态，无法获取贴纸持有数量，暂不支持添加贴纸”
- [x] 4.2 改造 `StickerExchangeActivity.kt` 与 `StickerExchangeComponents.kt`，离线直接读取 Room 数据库渲染全量贴纸系列，贴纸图片应用灰度滤镜（置灰），并禁用兑换逻辑

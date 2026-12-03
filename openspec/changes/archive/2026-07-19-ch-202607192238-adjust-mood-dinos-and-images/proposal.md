## Why

心情恐龙中“懒懒甲龙”（😐 一般）与“缩壳甲龙”（😰 紧张）品种重复。同时，“缩壳甲龙”原图绘制不合理（多出了前爪，且缺乏硬甲和尾锤特征）。为提升审美体验并规范恐龙设定，需要将“懒懒甲龙”替换为“佛系迅猛龙”，并重新绘制具备标准硬甲和无前爪的“缩壳甲龙”，统一双端图片、贴纸和数据库的尺寸与参数。

## What Changes

- **更名与替换**：将配置表中的第 6 号心情恐龙“懒懒甲龙”变更为“佛系迅猛龙”；对应的 `legacyKey` 从 `Ankylosaurus` 变更为 `Velociraptor`；其商城贴纸（ID 1006）变更为“迅猛龙”。
- **重绘与覆盖**：重新绘制第 7 号“缩壳甲龙”的图片，去除多余的前爪，增加明显的骨质甲板与尾锤，使其符合蜷缩防卫的形象。
- **图像格式与尺寸统一**：
  - 心情恐龙图片的尺寸统一缩放至 `509 x 509` 像素。
  - 贴纸恐龙图片的尺寸统一缩放至 `1024 x 1024` 像素。
  - 服务端使用 `.png` 格式；Android 客户端转换为 `.webp` 格式。
- **历史数据兼容**：服务端 `LEGACY_REDIRECT` 和 Android 端映射字典保留对旧版 `Ankylosaurus` 的重定向，使历史数据在同步和加载时能平滑映射至新版“佛系迅猛龙”。
- **行数控制与重构**：重构 `backend/app/main.py`，将冗余函数剥离以使其行数下降至 500 行以下，满足 `AGENTS.md` 规范。
- **Android端文档**：在 Android 端 `docs/` 目录下新增中文协同开发文档。
- **部署与编译**：重新打包部署至 186 服务器，并编译打包 release 版本的 Android APK。

## Capabilities

### New Capabilities

<!-- None -->

### Modified Capabilities

- `dino-backend`: 修改恐龙心情的主配置表、同步逻辑及关联的贴纸属性。

## Impact

- 服务端数据库表种子数据（`dino_config` 和 `sticker_configs`）。
- 服务端核心程序 `backend/app/main.py` 结构与接口兼容层。
- Web 页面与前端映射脚本。
- Android 客户端 `assets/dinos_init.json` 种子、`DinoHelper.kt` 图像转换器和日记详情卡片映射。
- 双端静态图片资源覆盖。

## Why

当前系统在应用启动（`lifespan` 阶段）时，现场运行 BFS 图像处理算法对默认的心情恐龙图片进行去背景与阴影清理。这种实现方式存在系统启动耗时高、依赖容器运行环境中的第三方图像库（Pillow）、且易因图像容差匹配波动导致贴纸白底残留等问题。

为提高系统启动效率与稳定性，需要将默认 3D 恐龙贴纸的预处理与服务启动进行解耦：在编译构建期将 100% 透明的标准贴纸预制入源码静态库中，服务启动时仅需执行静态文件同步；同时将现有的抠图算法抽取下沉为独立的工具服务，为未来用户上传自定义贴纸时提供可选的“自动抠图”功能。

## What Changes

1. **内置透明贴纸基线预置与隔离**：在源码目录 `backend/app/static/images/default_stickers/` 中预置已经完成抠图且达到 256x256 RGBA 标准的 11 张 3D 恐龙贴纸，与原有带有背景色的“心情恐龙图片 (`static/images/dinosaurs/`)”实现文件级与业务级的完全独立隔离。
2. **极简高效启动初始化**：重构 `backend/app/main.py` 中的贴纸播种逻辑，移除启动期的动态 BFS 图像抠图算法，改由直接将静态基线透明贴纸同步拷贝放入默认内置贴纸系列目录（`uploads/stickers/series_1/`）。
3. **抠图算法工具化下沉**：将抠图与阴影清理算法下沉封装进 `app/services/stickers/image_processor.py` 模块中，提供标准的 API 方法。
4. **用户自定义贴纸上传扩展接口预留**：在贴纸创建与上传 API 中预留 `remove_background` 参数接口，供用户自定义贴纸上传时勾选是否自动去背景。

## Capabilities

### New Capabilities
<!-- 无新 Capability 增加 -->

### Modified Capabilities
- `sticker-management`: 调整默认贴纸初始化方式为静态文件基线同步，并提供自定义贴纸上传抠图服务能力。

## Impact

- **后端应用 (`backend`)**：`app/main.py` 启动耗时大幅缩短，提升容器强杀或冷启动时的系统稳定性；增加 `app/services/stickers/image_processor.py` 工具模块。
- **静态资源与构建**：源码仓库增加预制透明贴纸静态资产，不再依赖启动期现场抠图。

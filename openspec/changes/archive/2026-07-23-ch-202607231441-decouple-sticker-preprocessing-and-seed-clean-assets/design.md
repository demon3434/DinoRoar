## Context

当前系统在每次 Docker 容器启动或应用重载（`lifespan`）时，会在后台通过广度优先搜索 (BFS) 算法现场对 11 张 3D 恐龙图片进行去背景与脚下灰色阴影清理。
这种动态算法生成方式导致：
1. 启动延迟：首次启动需消耗数秒在内存中进行逐像素处理。
2. 环境脆弱：依赖容器中必须正确安装 `Pillow` 库，缺少依赖时易回退为白底图。
3. 算法波动：对于细节边缘或浅色背景，逐像素判断可能产生误判。

因此需要将贴纸的静态资源基线预先处理好打包入源码，并在后端抽离独立服务模块。

## Goals / Non-Goals

**Goals:**
- 预处理 11 张标准的 256x256 RGBA 透明 3D 恐龙贴纸，存放在源码目录 `backend/app/static/images/default_stickers/` 中。
- 重构 `backend/app/main.py` 启动初始化逻辑，在系统初始化时将这 11 张透明贴纸复制放入默认内置贴纸系列目录（`uploads/stickers/series_1/`）中。
- 确保“心情恐龙图片”（用于日记心情）与“3D 恐龙贴纸”（用于手账排版）在图片资产文件与数据库业务表上完全独立隔离，互不影响。
- 提取下沉图像处理逻辑为 `app/services/stickers/image_processor.py` 模块。
- 在贴纸上传 API 中扩展 `remove_background` 可选参数。

**Non-Goals:**
- 本次变更不修改数据库 `sticker_configs` 和 `sticker_series` 的主键及 ID 映射表设计。
- 本次变更不修改前端已有的绘图引擎组件。

## Decisions

### 1. 静态预置基线资产 vs 启动期实时处理
- **决策**：将 100% 抠图完毕的 3D 恐龙贴纸直接保存在 `backend/app/static/images/stickers_3d_clean/`。
- **替代方案**：保留启动期 Pillow 计算。
- **选择理由**：预打包确保 100% 的确定性、零启动延时、无环境依赖。

### 2. 扣图服务模块抽离
- **决策**：新建 `app/services/stickers/image_processor.py`，提供 `remove_background_and_shadow(input_path, output_path, tolerance)`。
- **选择理由**：为后续用户上传自定义贴纸时勾选“自动去背景”提供通用服务接口。

## Risks / Trade-offs

- **[Risk]**：源码仓库增加了约 3.5MB 的静态预置透明 PNG 贴纸资产。
  - **Mitigation**：PNG 图片已完成统一 256x256 LANCZOS 压缩，体积较小，对 Git 仓库影响可忽略。

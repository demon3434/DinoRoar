## Why

为丰富儿童日记画布趣味，引入孩子喜爱的《新仙剑奇侠传》像素动态角色、妖魔、原著仙术与人物立绘资源，支持全端多帧动图持续播放、画布图层前后遮挡调节及便捷的动图生产工具链。

## What Changes

- **全端动图贴纸支持**：三端采用 Animated WebP/GIF 持续渲染动图，无缝继承缩放、旋转与镜像特性。
- **画布容量扩容（12 张上限）**：将单篇日记贴纸数量上限从 `6` 张扩容至 `12` 张，便于同屏摆放多主角、多妖魔与多法术组合场景。
- **基于真实可视边界的动态缩放上限与四壁碰撞**：突破原本固定 `2.5×` 放大限制，按贴纸解码后的真实可视宽高比（`ContentScale.Fit`）与旋转角 AABB 包围盒动态计算四壁封顶 `maxScale` 与安全坐标范围 `computeStickerBounds`，并通过 `unboundedStickerBox` 解除父级选框截断，使拖拽、缩放、旋转在触及画布任意四边时精准阻断越界且保留剩余方向移动自由。
- **Z 顺序层叠控制**：Android 编辑器选中贴纸时在画布顶部/底部浮现精简工具栏（置顶/上移/下移/置底），同步详情页与 Web 端遮挡顺序。
- **服务端与管理后台**：后端无损保留多帧动图并新增多帧 PNG 在线合成接口；Vue 管理端支持静态图裁切、动图直传与多帧合成三模式。
- **仙剑自动化打包工具**：解析游戏 `.tsw` 官方映射，优先产出首批手机预览包，再输出 4 套高清贴纸包：`新仙剑人物动图`(20 能量)、`新仙剑妖魔`(15 能量)、`新仙剑仙术`(125 枚，普通/妖魔法术 10 能量，11 项召唤神 15 能量，含黑底去光晕)、`新仙剑人物立绘`(10 能量)。

## Capabilities

### New Capabilities
- `xianjian-animated-asset-pipeline`: 《新仙剑》`.tsw` 官方映射解析、2K 高清缩放、仙术去黑底透明与四大主题 ZIP 贴纸包自动化生成。

### Modified Capabilities
- `sticker-background-canvas`: 扩展全端动图贴纸持续播放及选中态 Z 顺序层叠工具栏。
- `sticker-management`: 保留上传多帧动图并支持多帧 PNG 在线合成 Animated WebP。
- `sticker-import-export`: 导入保留多帧动图原字节与动态预览，扩容单包上限。

## Impact

- Android（Coil 解码、`StickerLayerToolbar.kt`、几何纯函数及对接文档）、Backend（`animated_builder.py`、存储与导入导出）、Vue 管理端上传弹窗、孩子端 Web 及 `scripts/xianjian_sticker_packer/`。

## 非目标 (Non-goals)

- 不实现角色多动作套装或自动施法对战引擎；不改 `[sticker:...]` 存储协议；不部署 194 生产服。


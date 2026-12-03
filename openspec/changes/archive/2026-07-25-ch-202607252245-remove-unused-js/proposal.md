## Why

为了保持前端项目代码的整洁性、减少容器发布资源体积，同时排除死代码对系统维护性带来的潜在隐患，我们需要对项目现存的前端静态资源与代码结构进行健康检查。

经排查：
1. **未引用文件**：`backend/app/static/js/galaxy-map.js` 属于废弃或未发布功能（SVG 关系星座小岛、羁绊手账）的遗留脚本。在所有前端页面模板、API 路由及关联脚本中均无任何引入与调用。
2. **函数级与页面路由健康度**：
   - 现存的所有活动页面路由均在菜单栏或跳转关系中有明确对应，不存在无入口的“幽灵页面”；
   - 除 `galaxy-map.js` 之外的 12 个活动 JS 文件中，所有声明的函数皆有合理调用关系（已通过静态引用计数校验），无死函数。

因此，本案主要工作是安全物理移除废弃的 `galaxy-map.js` 文件，消除冗余代码。

## What Changes

1. **物理删除废弃 JS 文件**：彻底删除 `backend/app/static/js/galaxy-map.js` 文件。

## Capabilities

### New Capabilities
<!-- 无新 Capability 增加 -->

### Modified Capabilities
- `static-resources`: 清理冗余静态 JavaScript 资源，提升系统包纯净度。

## Impact

- **静态资产与构建**：源码仓库删除冗余文件 `galaxy-map.js`，无其他任何关联修改。
- **双端及系统行为**：对 Android 客户端与 Web 服务端的所有现存业务逻辑均没有任何影响。

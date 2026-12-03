## Context

当前系统目录 `backend/app/static/js/` 下包含 `galaxy-map.js` 脚本文件。该文件包含了 SVG 渲染星座小岛的交互逻辑，但已确认为闲置、未发布且没有任何引用的冗余文件。
本变更旨在将其从版本库中完全物理删除，以降低技术债务。

## Goals / Non-Goals

**Goals:**
- 安全、彻底地删除文件 `backend/app/static/js/galaxy-map.js`。

**Non-Goals:**
- 不修改其他任何活动 JS 脚本文件和 HTML 模板（经静态分析，其他活动代码不存在绝对零引用的死函数）。
- 不对后端 Python 路由进行调整（经检查，所有页面均被正常路由且有正确的访问入口）。

## Decisions

### 1. 物理删除闲置脚本
- **决策**：直接删除文件 `backend/app/static/js/galaxy-map.js`。
- **选择理由**：由于该文件未在任何 HTML 模板中通过 `<script src="...">` 引入，在其它任何 JS 文件中也没有跨脚本调用其声明的 `renderGalaxyMap` 和 `showBendingHandBook` 函数。直接删除是消除死代码的最简路径。

## Risks / Trade-offs

- **[Risk]**：删除该文件是否会引起潜在的路由或打包缺失报错？
  - **Mitigation**：经全工作区深度检索，无任何指向该文件的引用，不会引发任何构建及运行时异常。

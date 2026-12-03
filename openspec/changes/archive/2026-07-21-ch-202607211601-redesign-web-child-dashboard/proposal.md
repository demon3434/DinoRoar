## Why

为了让 DinoRoar Web 端孩子账号的首页看板与 Android 端保持一致的产品体验与视觉维度，需要参照 Android 端的 3 个核心功能板块（蛋能量储蓄罐、时光机自然周期回顾、关系人分类晴雨表）对 Web 端 `dashboard.html` 及后端统计 API 进行重构设计与补齐，提供更富有童趣与多维数据洞察的首页面板。

## What Changes

- **Web 首页看板 (dashboard.html & CSS/JS) 界面重构**：
  - 参照 Android 端全新增加 **“🥚 蛋能量储蓄罐”** 板块，展示当前蛋能量余额、蛋能量规则说明弹窗、前往贴纸商店入口及今日/本周/上周/本月四宫格新增统计。
  - 将原有的 30 天心情散点区重构为 **“📊 时光机自然周期回顾”** 板块，支持【本周 | 本月 | 上月 | 本年】多维度切换、增量篇数环比、开心/平静/难过三色分段柱状图及高频提及伙伴 Top 3。
  - 将原有的拓扑星云图重构为 **“👥 日记中的 ta - 关系人分类晴雨表”** 板块，支持按分类标签页（家人/朋友/老师等）切换，展示该分类下关系人及其心情标签统计（😊/😐/😢）。
- **Web 后端统计 API (REST API & log_service.py) 数据补齐**：
  - 在 `/api/logs/stats/overview` 接口响应中扩展返回 `egg_energy`（余额及四宫格增量数据）、`period_reviews`（周/月/上月/年回顾及 Top 3 伙伴）和 `category_summaries`（分类关系人及其心情计数）。

## Capabilities

### New Capabilities
- `web-child-dashboard-redesign`: 重写 Web 端孩子账号首页看板，实现参照 Android 端 3 大板块（蛋能量储蓄罐、时光机周期回顾、关系人分类晴雨表）的界面呈现与后端数据接口支撑。

### Modified Capabilities
- (无)

## Impact

- Web 后端接口 `backend/app/routers/logs.py` 与业务逻辑 `backend/app/services/log_service.py` 扩充统计逻辑。
- Web 前端 `backend/app/templates/dashboard.html`、`backend/app/static/js/overview.js` 及 CSS 页面重构。

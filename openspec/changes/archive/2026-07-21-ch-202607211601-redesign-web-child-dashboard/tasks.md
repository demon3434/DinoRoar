## 1. Web 后端 API 数据补充扩展 (log_service.py)

- [x] 1.1 在 `backend/app/services/log_service.py` 的 `get_logs_stats_overview_service` 函数中添加蛋能量余额与今日、本周、上周、本月四宫格新增量计算逻辑
- [x] 1.2 在 `log_service.py` 中添加自然周期回顾逻辑（周、月、上月、年回顾数据，包含增减对比、开心/平静/难过三色分段占比和提及最多的 Top 3 小伙伴）
- [x] 1.3 在 `log_service.py` 中添加分类关系人及其包含的心情 Badge 发生次数统计映射
- [x] 1.4 更新 `/api/logs/stats/overview` 的返回 JSON 结构

## 2. Web 前端 UI 模板重构 (dashboard.html)

- [x] 2.1 更新 `backend/app/templates/dashboard.html` HTML 布局，新增“蛋能量储蓄罐”全宽顶部面板与四宫格增量小卡片
- [x] 2.2 更新 `dashboard.html` 添加 Modal 提示弹窗（显示蛋能量规则介绍）与贴纸界面快捷跳转按钮
- [x] 2.3 重构 HTML 结构，新增“时光机自然周期回顾”板块结构（含【本周|本月|上月|本年】页签与情绪进度条）
- [x] 2.4 重构 HTML 结构，新增“日记中的 ta - 关系人分类晴雨表”板块结构（含分类 Tab 页签与关系人列表展示）

## 3. Web 前端脚本交互与样式更新 (overview.js & CSS)

- [x] 3.1 在 `backend/app/static/js/overview.js` 中新增蛋能量卡片数据渲染与弹窗控制逻辑
- [x] 3.2 在 `overview.js` 中新增时光机 Tabs 点击切换函数与柱状比例条 DOM 动态渲染
- [x] 3.3 在 `overview.js` 中新增分类关系人列表及 😊/😐/😢 统计徽章渲染逻辑
- [x] 3.4 调整 `backend/app/static/css/dashboard.css` 对应的 Glassmorphic 样式与微动效

## 4. 联调测试与验证

- [x] 4.1 启动 Web 后端并验证 `/api/logs/stats/overview` 返回数据格式完整性
- [x] 4.2 访问 Web 端孩子账号看板，验证 3 个板块的渲染与数据准确性

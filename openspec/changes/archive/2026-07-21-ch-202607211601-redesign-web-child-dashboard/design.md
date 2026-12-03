## Context

DinoRoar Web 端现有的看板组件包含今日放映室、散点心情热力图、星云拓扑图、AI Caring 贴士及词云。在 Android 端，孩子账号首页看板采用了更加清晰易读的 3 大核心板块：“蛋能量储蓄罐”、“时光机自然周期回顾”、“关系人分类晴雨表”。
由于 Web 端架构与 Android 端的纯本地 Room 数据库计算不同，Web 端数据依赖服务端 FastAPI 接口结构。因此，本次设计重点在于后端 API 数据聚合扩展与 Web 前端渲染。

## Goals / Non-Goals

**Goals:**
1. 在 Web 端 `dashboard.html` 及 CSS/JS 中全新实现对齐 Android 端的 3 大核心板块。
2. 扩充 Web 后端 `/api/logs/stats/overview` 统计服务接口，支持蛋能量四宫格增量、周/月/年时光机聚合数据及分类关系人心情分布统计。
3. 保持 Web 端原有的现代美感（卡片拟态 Glassmorphism、响应式 Grid 布局、色彩分类统一）。

**Non-Goals:**
1. 不修改贴纸交易/兑换逻辑本身（仅触发页面跳转至已有 Web 贴纸界面）。
2. 不破坏既有家长端或其他页面的后台数据契约。

## Decisions

### 1. 布局架构方案：双栏网格 (Grid) + 顶栏保留
- **选择**：顶部保留【🎬 秘密基地放映室】作为记忆回顾氛围区，下方使用 2 栏 Responsive Grid：
  - **第一行 (全宽卡片)**：蛋能量储蓄罐 (包含蛋能量余额、规则问号弹窗、贴纸快捷入口、四宫格历史新增增量统计)。
  - **第二行 (双栏平衡分布)**：
    - **左栏**：时光机自然周期回顾（含【本周 | 本月 | 上月 | 本年】页签切换，显示周期范围、篇数环比、高/中/低 3 种心情流体占比进度条及 Top 3 伙伴列表）。
    - **右栏**：日记中的 ta - 关系人分类晴雨表（含分类 Tab 切换，关系人列表及其 😊/😐/😢 情绪次数 Badge）。
- **理由**：既不浪费 Web 宽屏的空间优势，又能完美复刻 Android 的 3 大板块。

### 2. 后端数据接口扩展 (REST API)
- **选择**：在 `get_logs_stats_overview_service` 函数中整合计算逻辑，扩展输出 JSON 结构：
  - `egg_energy`: `{ balance: int, today: int, this_week: int, last_week: int, this_month: int }`
  - `period_reviews`: 包含 `week`, `month`, `last_month`, `year` 4 个周期统计对象，每个对象包含 `count`, `diff`, `date_range`, `mood_percentages`, `top_persons`
  - `category_summaries`: 包含 `categories` 列表及各分类下 `persons` 的心情汇总 Badge

## Risks / Trade-offs

- **[Risk] 服务端统计计算性能** → **Mitigation**: 对日记基础数据查全量只发生在单用户维度（Log.user_id 且 is_deleted=False），单用户日记量级在千条级别，Python 内存内存处理速度为 ms 级，无需额外 Redis 缓存；使用一次 SQLAlchemy 查询，复用以减少 DB IO。

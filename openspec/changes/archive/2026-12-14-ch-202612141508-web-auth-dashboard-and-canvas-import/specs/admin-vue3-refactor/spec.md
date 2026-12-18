## MODIFIED Requirements

### Requirement: 视觉风格与主题色彩 100% 忠实继承
前端重构 MUST 严格保留 DinoRoar 现有的视觉规范、色彩 Tokens、毛玻璃质感与 16 款多主题体系，并 SHALL 补全暗色与亮色主题通用的语义化主色（`--primary`）与表面层级 Tokens（`--surface-subtle`、`--surface-hover`、`--accent-soft`、`--accent-border`、`--card-shadow`、`--chart-grid`），严禁因引入通用组件库或硬编码颜色而破坏既有设计语言。

- **WHEN** 渲染后台侧边栏、主内容卡片、数据表格、按钮与弹窗时
- **THEN** 界面 SHALL 应用原有的深色星空渐变背景（`--bg-gradient`）、毛玻璃卡片（`--card-bg` / `--card-border`）以及恐龙主题色（`--dino-green` / `--dino-orange` / `--accent-sunny` 等），并支持多主题的无缝切换。

#### Scenario: 16 套多主题切换联动全局表面与强调色
- **WHEN** 渲染后台侧边栏、首页看板、主内容卡片、数据表格、按钮与弹窗，并在 6 套暗色与 10 套亮色主题间切换时
- **THEN** 界面 SHALL 应用当前激活主题的背景渐变（`--bg-gradient`）、毛玻璃卡片（`--card-bg` / `--card-border` / `--card-shadow`）、语义化表面色（`--surface-subtle` / `--surface-hover`）及主题主色（`--primary` / `--accent-soft`），确保侧边栏选中态与全部图表文字始终保持和谐的高对比度。

### Requirement: 侧边栏导航单一配置驱动与路由高亮一致
管理后台侧边栏菜单分组、顶层直达项与子路由激活态 MUST 由单一导航配置表（`constants/navMenu.ts`）驱动，确保「📊 首页看板」（`/admin/dashboard`）位于侧边栏首位直达入口且任意管理端子路由均能正确展开并高亮对应父菜单与子菜单；点击侧边栏品牌区与访问站点根路径 `/` / `/admin` 均 SHALL 统一默认进入 `/admin/dashboard`。

#### Scenario: 访问蛋能量流水账本路由
- **WHEN** 管理员访问 `/admin/energy/ledger` 页面时
- **THEN** 侧边栏自动展开“签到与能量”分组并高亮“蛋能量流水账本”菜单项

#### Scenario: 管理员点击侧边栏首页看板或品牌区直达总览页
- **WHEN** 管理员点击侧边栏顶部「📊 首页看板」菜单项或侧边栏品牌头像区域时
- **THEN** 页面 SHALL 导航至 `/admin/dashboard`，并激活高亮「📊 首页看板」主入口（颜色跟随当前主题 `--primary`）。

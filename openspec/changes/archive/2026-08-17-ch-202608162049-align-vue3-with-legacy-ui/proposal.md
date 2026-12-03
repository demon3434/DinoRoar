# 变更提案：严格对齐旧版 UI 视觉、菜单项与控件样式规范

## 背景与问题描述
在管理后台向 Vue 3 + Vite + TypeScript 现代化工程重构落地后，经实机测试（186 环境验证），发现部分菜单结构、页面布局、登录入口与旧版经典设计存在偏差。用户明确指示：“请严格按照旧代码修改所有的功能页面，包括菜单项、页面布局、主题配色、控件样式。”

为彻底消除视觉与交互割裂，本次变更将以原版 HTML 模板（`backend/app/templates/*.html`）和旧版样式表（`backend/app/static/css/dashboard.css`、`admin_base.css`）为黄金基准（Ground Truth），进行 100% 像素级、结构级与控件级对齐改造。

## 目标与改动范围
1. **登录页面（`login.html`）严格对齐**：
   - 恢复星空紫夜渐变背景（`linear-gradient(135deg, #0f172a 0%, #1e1b4b 50%, #311042 100%)`）与双向发光光斑（`.blob.blob-1` / `.blob.blob-2`）。
   - 恢复渐变 Logo 文字 `DinoRoar` 与副标题 `🦖 恐龙风暴 · 私密树洞守护舱 🦕`。
   - 恢复输入框标签、输入框微发光、以及紫色渐变主按钮“进入树洞”。
   - 登录成功根据 `user.is_admin` 自动跳转控制台（`/admin/stickers`）或前台（`/dashboard`）。

2. **管理端主框架与侧边栏（`admin_base.html`）严格对齐**：
   - 恢复侧边栏顶部品牌：恐龙圆形头像 (`ic_launcher.png`) + 管理员昵称 + “控制面板”副标。
   - 恢复 5 大核心折叠菜单组与二级子菜单项（含 Emoji 图标与旋转箭头动画）：
     - 👥 **账户管理** ➔ 👦 孩子账号列表 (`/admin/users`)
     - 🎨 **手账资产管理** ➔ 🦄 贴纸管理 (`/admin/stickers`)、🖼️ 画布管理 (`/admin/canvases`)
     - 🎉 **优惠活动** ➔ 🎉 优惠活动管理 (`/admin/promotions`)
     - ⚙️ **系统维护** ➔ 🌐 全局服务发现 (`/admin/settings`)、🧹 磁盘冗余清理 (`/admin/maintenance`)
     - 🔧 **个人设置** ➔ 🔒 修改安全密码 (`/admin/password`)、🎨 个性化主题色 (`/admin/theme`)
   - 恢复底部：🚪 退出控制台与侧边栏折叠收起交互。
   - 恢复与旧版一致的纯净内容区排版（移除突兀的顶部二次 HeaderBar，统一采用原版页面顶部标题与操作栏布局）。

3. **各功能子模块页面 1:1 精准复刻**：
   - **贴纸管理**：系列分类 Tab 药丸、操作按钮区（新建/批量导入/导出）、贴纸卡片发光边框、价格药丸、Switch 状态开关、操作悬浮按钮组。
   - **画布管理**：画布套件列表、多比例预览图展示（1:1, 4:3, 16:9, 2:1）、套件卡片。
   - **优惠活动**：活动卡片、折扣规则、兑换码生成弹窗与导出。
   - **孩子账号管理**：经典深色透明表格、蛋能量数值高亮、重置密码与新建弹窗。
   - **系统维护（服务发现 & 磁盘清理）**：mDNS 状态面板、一键孤儿文件清理卡片。
   - **个人设置（修改密码 & 个性化主题）**：密码修改表单、10 套主题色网格选择器。

4. **主题配色与控件样式系统**：
   - 完整移植 `dashboard.css` 的 10 款主题类（`theme-dark-neon`, `theme-light-warm`, `theme-nordic-cool`, `theme-sakura-peach`, `theme-autumn-maple`, `theme-macaron-pink`, `theme-macaron-blue`, `theme-macaron-green`, `theme-macaron-yellow`, `theme-macaron-purple`, `theme-macaron-orange`）。
   - 100% 沿用旧版按钮、输入框、标签、卡片毛玻璃、弹层遮罩与 Toast 动效。

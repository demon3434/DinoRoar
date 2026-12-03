## 1. 后端路由重构与模板母版创建

- [x] 1.1 新建公共页面母版 base.html，提取公共的 Sidebar 布局、通用 CSS 样式引用、主题色动态应用、公共自定义 confirm 确认框和登出功能。
- [x] 1.2 重构 backend/app/routers/pages.py 后端页面路由，将每个子路径绑定渲染至独立的子 HTML 模板中，取代原先的单页面返回模式。
- [x] 1.3 拆分并重写原 dashboard.html 为继承自 base.html 的多个独立 HTML 文件：dashboard.html（首页）、diary.html（日记列表）、diary_detail.html（日记详情）、settings_persons.html（关系人管理）、settings_personal.html（参数设置）。

## 2. 前端 JS 模块拆分与懒加载

- [x] 2.1 新建 static/js/overview.js，迁移今日放映室、SVG 情绪罐、人际拓扑星云、高频词云及 AI Caring 贴士的数据请求与重绘逻辑。
- [x] 2.2 新建 static/js/diary.js，迁移日记时光机列表的 DOM 渲染、关键字/人物/心情/日期过滤器监听、分页动作与翻页处理。
- [x] 2.3 新建 static/js/diary_detail.js，迁移单篇日记内容渲染、录音视频标签组装及装饰手账贴纸墙动态渲染逻辑。
- [x] 2.4 新建 static/js/kanban.js，迁移分类及关系人卡片的拖拽排序（Kanban 排序同步）、关系人编辑模态框动作。
- [x] 2.5 新建 static/js/personal.js，迁移主题切换事件及修改登录密码的表单接口提交流程。

## 3. Bug 修复与竞态条件控制

- [x] 3.1 彻底解除 fetchLogs 渲染列表时对 updateOverview 的串联调用，保证日记的分页和过滤操作极为纯粹高效。
- [x] 3.2 在 static/js/diary.js 中定义全局 fetchLogsCount 请求计数器，在 fetchLogs() 请求响应返回后比对序列号，直接丢弃已过时的网络响应，彻底解决分页竞态条件引起的页面覆盖闪烁 Bug。
- [x] 3.3 在关系人管理 static/js/kanban.js 中的增删改成功后，同步触发 updateOverview() 和 fetchLogs()，以保持最新的社交拓扑图星云图数据一致。

## 4. 清理与自动化验证

- [x] 4.1 彻底物理删除原先冗余的庞大脚本 static/js/dashboard.js。
- [x] 4.2 部署并登录秘密基地 Web 页面，进行翻页、过滤、关系人排序等各项功能的手工回归测试，验证有无页面错乱及竞态 Bug 残留。

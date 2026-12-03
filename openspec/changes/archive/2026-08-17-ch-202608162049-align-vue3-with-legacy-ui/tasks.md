# 任务拆解清单：旧版 UI 视觉与控件样式精准对齐

## 阶段一：全局样式表与主题系统完整注入
- [x] 1.1 将原版 `backend/app/static/css/dashboard.css` 与 `admin_base.css` 的完整变量与控件类注入 `frontend/src/styles/`
- [x] 1.2 注入 10 款主题类（`theme-dark-neon`、`theme-light-warm`、`theme-nordic-cool` 等）与全局动画

## 阶段二：登录页面 1:1 精准复刻
- [x] 2.1 重构 `frontend/src/views/login/LoginView.vue`，还原背景光晕气泡、Logo 文字、表单输入框与“进入树洞”渐变按钮
- [x] 2.2 完善登录鉴权与角色自适应跳转（管理员 ➔ `/admin/users`，普通用户 ➔ `/dashboard`）

## 阶段三：管理后台骨架与侧边栏 1:1 精准复刻
- [x] 3.1 重构 `frontend/src/components/layout/SidebarNav.vue`，实现 5 大折叠菜单组、Emoji 图标与折叠动画
- [x] 3.2 重构 `frontend/src/components/layout/AdminLayout.vue`，移除多余顶部条，实现旧版纯净宽屏工作区
- [x] 3.3 对齐 `frontend/src/router/index.ts` 路由表，包含所有二级子页面路由

## 阶段四：各业务模块页面 1:1 精准复刻
- [x] 4.1 贴纸管理模块：还原系列 Tab 药丸、新建贴纸、上架开关、价格药丸与导入导出
- [x] 4.2 画布套件模块：还原画布套件卡片、多比例预览与拖拽上传
- [x] 4.3 优惠活动模块：还原促销卡片、折扣规则、兑换码生成与导出
- [x] 4.4 孩子账号管理：还原透明表格、蛋能量徽标、重置密码与新建弹窗
- [x] 4.5 系统维护（服务发现 & 磁盘清理）：还原 mDNS 控制面板与孤儿文件清理
- [x] 4.6 个人设置（修改密码 & 个性化主题）：还原密码表单与 10 款主题选择网格

## 阶段五：构建编译与 186 实机验证
- [x] 5.1 本地执行 `npm run build` 生成最新静态产物并同步至 `backend/app/static/dist`
- [x] 5.2 重新部署到 186 测试服务器（端口 8081）
- [x] 5.3 浏览器实机验证登录与各页面交互

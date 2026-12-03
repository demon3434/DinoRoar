# 任务清单：旧前端代码备份清理、SPA 路由精简与 186 全新部署验证

- [x] 1. **阶段一：历史旧代码完整归档备份**
  - [x] 1.1 编写并执行备份脚本，将 `backend/app/templates/`、`backend/app/static/js/` 及旧版 CSS 压缩打包至 `docs/legacy_frontend_vanilla_backup.zip`
  - [x] 1.2 校验 zip 归档文件的完整性（检查文件列表与大小），确保历史代码安全存盘

- [x] 2. **阶段二：旧代码物理清理与后端 SPA 路由精简**
  - [x] 2.1 物理删除 `backend/app/templates/` 目录
  - [x] 2.2 物理删除 `backend/app/static/js/` 目录以及 `backend/app/static/css/` 中的旧版样式（`admin_base.css`、`admin_stickers.css`、`dashboard.css`）
  - [x] 2.3 重构 `backend/app/routers/pages.py`，彻底移除 Jinja2 模板依赖，将所有 Web 请求直传统一导流至 Vue 3 SPA（`static/dist/index.html`）
  - [x] 2.4 从 `backend/requirements.txt` 中剔除 `jinja2` 依赖

- [x] 3. **阶段三：186 测试服务器挂载清理与全新重置部署**
  - [x] 3.1 本地编译 Vue 3 前端工程（`npm run build`）并将最新构建产物同步至 `backend/app/static/dist/`
  - [x] 3.2 升级 186 部署脚本（`deploy_186_vue3_port8081.py`），加入清理远端宿主机数据与上传挂载目录的指令
  - [x] 3.3 执行 186 自动化部署流程：停止旧容器、清空挂载目录、解压最新代码、`--no-cache` 构建镜像并启动容器
  - [x] 3.4 检查 186 容器运行日志，确认数据库初始化种子数据自动成功加载

- [x] 4. **阶段四：全链路 E2E 接口测试与业务数据录入检测**
  - [x] 4.1 编写 `test_clean_186_e2e.py` 全链路自动化端到端测试套件
  - [x] 4.2 执行认证与用户管理接口测试，录入测试用户
  - [x] 4.3 执行贴纸与画布管理接口测试，录入测试系列与贴纸/画布数据
  - [x] 4.4 执行商城促销与兑换码核销测试
  - [x] 4.5 执行每日签到调控与测算接口测试，模拟签到并录入签到流水
  - [x] 4.6 执行蛋能量账户与资金对账接口测试
  - [x] 4.7 执行人物库与手账日记流转测试
  - [x] 4.8 验证 SPA 页面直达（`/login`、`/admin/*`）与前端静态资源加载，出具完整测试报告

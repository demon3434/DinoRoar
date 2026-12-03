## 1. Database & Seed Migration

- [x] 1.1 在 models.py 中新增 StickerSeries 数据模型，字段包含：id (主键自增), name, sort_order, is_active
- [x] 1.2 在 models.py 中修改 StickerConfig 数据模型，增加：series_id (外键), sort_order, exchange_price (默认20)
- [x] 1.3 在 main.py 的数据库迁移与初始化逻辑中，在启动时检测并自动插入默认系列 101 “3D恐龙”，并将存量贴纸（1001-1011）更新为 series_id = 101，exchange_price = 20
- [x] 1.4 在 schemas.py 中定义和更新系列与贴纸相关的输入输出数据验证 Schema（StickerSeriesResponse, StickerConfigResponse, StickerExchangeRequest等）

## 2. Backend APIs & Services

- [x] 2.1 修改 `GET /api/stickers/config` 路由与服务层实现，按系列嵌套输出已启用的贴纸系列及内部排好序的贴纸配置，包含 exchange_price
- [x] 2.2 废弃原有 `POST /api/stickers/inventory` 全量覆写接口，屏蔽或剔除其逻辑
- [x] 2.3 新建 `POST /api/stickers/exchange` 接口，在数据库事务中进行强校验：检查 egg_energy，扣减蛋能量，在 sticker_inventory 中将对应贴纸数量自增 1，返回最新资产，防止作弊
- [x] 2.4 在 `POST /api/logs/sync` 同步处理中，实现服务端计算蛋能量积分累加逻辑：当识别 to 新日记 UUID 时，用户账户基础增加 10 蛋能量；若该日记附带有媒体附件，则额外累加 20 蛋能量；修改及删除操作不进行能量变更
- [x] 2.5 新建管理员接口 `POST /api/admin/stickers/series` 新增系列分类
- [x] 2.6 新建管理员接口 `POST /api/admin/stickers/upload`，接收 multipart 图片并调用服务层保存 to static/uploads/stickers/，插入 StickerConfig 配置记录

## 3. Web Admin Console

- [x] 3.1 在 Web 管理端页面中（如 `stickers.html`）引入 Cropper.js 裁剪插件
- [x] 3.2 增加系列管理面板，支持新建系列分类并设定排序
- [x] 3.3 新增导入贴纸 Dialog，提供 1:1 图片裁剪和滑动缩放，使用 Canvas 将裁剪后的图片导出为 256x256 透明 PNG Blob 格式
- [x] 3.4 实现图片 Blob 及表单信息的 AJAX 异步上传并保存，重新拉取配置渲染列表
- [x] 3.5 在 Web 页面端（如主页时光机头部、贴纸画廊页）新增当前账户蛋能量值的动态读取与渲染显示

## 4. Android Client Integration

- [x] 4.1 废弃 Android 本地的 mapDinoIdToName/mapNameToDinoId 双向映射，直接对接自增数字 ID 传输
- [x] 4.2 定义接口实体，将网络请求库（如 Retrofit）中拉取配置与同步的 API 接口替换为新设计的 `/api/stickers/config` 与 `/api/stickers/exchange`
- [x] 4.3 在主页面或侧边栏新增“兑换贴纸”菜单入口，点击跳转到独立的 `StickerExchangeActivity`
- [x] 4.4 开发独立的 `StickerExchangeActivity` 页面，复用美团外卖点餐式两栏联动布局
- [x] 4.5 重构编辑日志 Activity 贴纸交互，将底部单行换成“+添加贴纸”按钮，点击跳转至 `StickerPickerActivity`（复用美团联动两栏点选布局）
- [x] 4.6 在点选和兑换流程中，选中 0 库存贴纸时弹出兑换 Dialog，点击确认后调用 `/api/stickers/exchange`
- [x] 4.7 实现贴纸连续选择的计数限制（上限 6 张），选好后通过 setResult 将已选贴纸 ID 列表带回编辑 Activity
- [x] 4.8 在编辑 Activity 的 StickerCanvasView 画布上绘制返回的贴纸，并支持用户拖拽重新调整相对摆放坐标
- [x] 4.9 在 Android 主页侧边栏、个人信息看板及写日记手账页面中，添加当前用户蛋能量的显示渲染逻辑

## 5. Documentation & Verification

- [x] 5.1 在 `../DinoRoar-Android/docs/` 下同步创建中文文档：`多系列贴纸与外卖布局点选开发对接说明.md`
- [x] 5.2 运行数据库初始化和接口测试，验证配置拉取、在线兑换扣分和加分同步功能
- [x] 5.3 联合调试并手动验证管理端 1:1 裁剪上传、Android 端外卖式联动选择、在线自主兑换以及写日记保存功能

## 6. UI Bug 修复（截图反馈）

### 6.1 服务端：贴纸名称数据清洗与自愈
- [ ] 6.1.1 修改 `main.py` 中 3D 恐龙系列种子数据的 `name` 字段，去掉所有"贴纸"后缀（共 11 条记录）
- [ ] 6.1.2 修改 `test_stickers_rules.py` 中 3 条初始化贴纸的 `name` 字段，同步清洗
- [ ] 6.1.3 在 `main.py` 的启动迁移自愈逻辑中，对 ID 1001~1011 贴纸进行依次遍历校验与强重命名清洗，确保其名称不以"贴纸"结尾

### 6.2 Android：StickerExchangeActivity（贴纸商店页）顶栏与卡片优化
- [ ] 6.2.1 从 `MainScreen.kt` 的 TopAppBar actions 块中删除贴纸商店特有的"蛋能量"计数显示控件，避免头部拥挤
- [ ] 6.2.2 在 `MainScreen.kt` 的 TopAppBar 标题 Text 控件中限制 maxLines = 1 与 overflow = TextOverflow.Ellipsis，彻底解决换行覆盖分类菜单及首个菜单项的问题
- [ ] 6.2.3 采用 Card 外包裹 Box 容器方案，将角标对齐到 Box 边缘右上角，并使用 offset(4.dp, -4.dp) 显示，彻底避免遮挡恐龙图案头部
- [ ] 6.2.4 缩窄卡片内部 padding 并减少 Text Spacing，在 Y 方向上缩短卡片控件高度，实现紧凑布局

### 6.3 Android：贴纸图片加载与映射 Bug 修复（全局）
- [ ] 6.3.1 在 `LogCreateScreen.kt` 引入 `stickerCacheMap` 动态缓存，并从 `securePrefs` 解析与从服务器 API 异步拉取同步
- [ ] 6.3.2 修复 `LogCreateScreen.kt` 和 `LogDetailScreen.kt` 图片加载逻辑，若 image_url 为本地文件名且 `getStickerLocalResource` 不为空则用本地 Drawable；未命中则通过 `serverBaseUrl` 进行网络加载，纠正三角龙覆盖 bug
- [ ] 6.3.3 修改 `LogCreateScreen.kt` 内的 `legacyToIdMap` 与解析模块，将 legacy ID 映射清洗为规范的 `1001`~`1011` Numeric ID

### 6.4 Android：StickerPickerActivity（我的贴纸页）角标优化
- [ ] 6.4.1 与 6.2.3 保持一致，通过 Box 容器包裹 Card，将角标移动到卡片最右上角，不遮挡贴纸图案主体

### 6.5 Android：贴纸拖拽触摸事件冲突修复（StickerCanvasView）
- [ ] 6.5.1 定位 `pointerInput(sticker)` 因 recomposition 重启手势检测器的根因，将 key 变更为恒定的 `sticker.id` (UUID)
- [ ] 6.5.2 将 `remember(sticker)` 变更为 `remember(sticker.id)`，保证拖拽流畅度，不意外中断
- [ ] 6.5.3 验证在真机上拖动贴纸不松手、垂直滚动条不被误触发的安全拦截效果

## 7. 同步更新 Android 开发对接说明文档
- [ ] 7.1 更新 `../DinoRoar-Android/docs/贴纸UI修复与拖拽事件冲突说明.md` 详细指导 Android 开发人员关于 pointerInput key 根因及 Box 外部角标定位、图片异步缓存加载机制的代码逻辑。

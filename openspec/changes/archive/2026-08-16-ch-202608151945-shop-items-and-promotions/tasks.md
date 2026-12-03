# 实现任务书：手账商城统一商品销售层与节日促销折扣体系

## 1. 服务端数据模型与平滑数据迁移
- [x] 1.1 在 `backend/app/models.py` 中新增 `ShopItem`（主键 7001 起步）、`Promotion`（主键 5001 起步）与 `PromotionTarget`（主键 6001 起步）ORM 模型
- [x] 1.2 编写平滑数据迁移服务 `backend/app/services/shop/migration.py`，在应用启动时自动检测并为现有贴纸和画布生成 `ShopItem` 记录，历史售价无损同步
- [x] 1.3 在 `StickerConfig` 和 `CanvasSet` 模型中保持向后兼容代理属性，确保已有日记录入与同步代码零影响运行

## 2. 计价引擎与统一服务层实现
- [x] 2.1 创建 `backend/app/services/shop/pricing.py`，实现多规则匹配、向下取整（`math.floor`）、保底 1 蛋能量与最优价（Min Price）比价算法
- [x] 2.2 创建 `backend/app/services/shop/items.py` 与 `backend/app/services/shop/promotions.py`，提供商品查询、库存分发、活动 CRUD 及快捷启停服务
- [x] 2.3 在 `backend/app/schemas.py` 中定义标准的直传 Pydantic DTO 模型（`ShopItemResponse`、`ShopExchangeRequest`、`PromotionCreateRequest` 等）

## 3. 统一商城 API 路由与旧版兼容适配层
- [x] 3.1 创建 `backend/app/routers/shop.py`，实现 `/api/shop/items` 与 `/api/shop/exchange` 接口，并挂载至 `backend/app/main.py`
- [x] 3.2 在 `backend/app/routers/stickers.py` 与 `backend/app/routers/canvases.py` 中改造旧版兑换接口为兼容适配层（Compatibility Shim），确保旧版 App 客户端稳定运行

## 4. Admin 管理后台页面与交互重构
- [x] 4.1 创建 `backend/app/templates/admin_promotions.html` 与 `backend/app/static/js/admin_promotions.js`，实现活动列表、状态标签（进行中/未开始/已结束/已停用）与快捷 Switch 启停
- [x] 4.2 实现动态规则配置抽屉，支持灵活添加全场打折、商品分类、系列折扣与单品一口价规则
- [x] 4.3 改造 `admin_stickers.js` 与 `admin_canvases.js`，在新增/编辑资产时联动维护 `ShopItem` 售价
- [x] 4.4 在 `admin_base.html` 侧边栏导航中新增【促销活动】菜单入口

## 5. Web 端手账商城对接
- [x] 5.1 在 Web 端商城页面顶部增加简约节日促销横幅提醒
- [x] 5.2 对接统一商品列表与结算接口，展示 `current_price`

## 6. Android 端对接开发文档同步
- [x] 6.1 在 `../DinoRoar-Android/docs/手账商城统一商品与节日促销改造方案.md` 中编写详尽中文开发指南，指导客户端人员：
  - Room 本地数据库新增 `ShopItemEntity` 并解耦资产价格；
  - 首页看板增设卡通微勋章/活动提示挂件（不破坏原有看板排版）；
  - 卡片底部极简展示实付价格（防拥挤）；
  - 画布商城单件弹窗（提示立省 X 能量）与贴纸商城购物车合并弹窗（提示总体优惠 X 能量）；
  - 无论是否处于活动期，离线断网状态下严格死锁禁用兑换按钮。

## 7. 自动化测试、回归验证与部署兼容性验证
- [x] 7.1 编写单元测试与集成测试（测试全场打折、向下取整、最优价选取、多商品合并兑换、资产库存自动分发）
- [x] 7.2 验证日记录入与同步接口（`/api/logs`、`/api/logs/sync`），确保旧版 App 流程 100% 兼容无报错


# 实现任务书：Android 端首页看板活动提示与弹窗

## 1. UI 组件开发
- [x] 1.1 开发 `PromotionDetailDialog.kt` 弹窗组件，支持展示活动名称、时间区间、折扣力度、适用商品与直达商城按钮
- [x] 1.2 在 `StickerEnergyPouchPanel.kt` 中设计小巧优雅的活动呼吸胶囊挂件，支持响应点击事件

## 2. 数据与页面集成
- [x] 2.1 在 `DashboardTab.kt` 中拉取 `apiService.getActivePromotionsSummary()` 并将活动状态传入 `StickerEnergyPouchPanel`
- [x] 2.2 绑定弹窗的“前往手账商城”操作与 `onNavigateToHandcraftShop` 回调，确保 Tab 平滑切换

## 3. 协同文档与构建验证
- [x] 3.1 编写 Android 端协同开发文档 `promotions_dashboard_dialog_guide.md`
- [x] 3.2 运行 `./gradlew assembleRelease` 验证构建并输出 Release APK

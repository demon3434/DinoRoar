# 技术设计方案：Android 首页看板活动提示与弹窗

## 1. 架构与组件设计

### 1.1 首页活动提示入口（非侵入式排版）
* **展示载体**：[StickerEnergyPouchPanel.kt](file:///e:/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/StickerEnergyPouchPanel.kt)
* **设计策略**：
  * 当检测到 `activePromotion != null` 时，在面板右上角购物袋图标左侧，或在“蛋能量余额”下方，以**紫粉色渐变呼吸胶囊（Pill Badge）**呈现：
    * 胶囊文案：`🎉 ${promo.name} 进行中 >` 或 `🔥 限时特惠 >`；
    * 胶囊背景：`Brush.horizontalGradient(listOf(Color(0xFF8B5CF6), Color(0xFFEC4899)))`；
    * 微微圆角 `RoundedCornerShape(50)`，高度 `22.dp`，小巧精致；
  * 点击该胶囊，触发 `showPromotionDialog = true`。

---

### 1.2 促销活动详情弹窗组件（`PromotionDetailDialog.kt`）
* **弹窗布局**：
  * **顶部横幅**：渐变底色 + 节日小恐龙插画/彩带图标 + 活动大标题（如“六一儿童节·贴纸全场 8 折”）；
  * **活动时间**：起止时间（如 `2026-08-15 00:00 ~ 2026-08-18 23:59`）；
  * **优惠规则卡片**：
    * 🏷️ **折扣力度**：直观高亮展示“全场 8.0 折”、“特定系列特惠”；
    * 🎯 **适用范围**：支持手账贴纸、背景画布；
  * **底部行动按钮**：
    * `✨ 立即前往手账商城`：一键直达 `MainTab.HANDCRAFT_SHOP` 并关闭弹窗；
    * `关闭`：右上角关闭叉号或底部外侧点击关闭。

---

### 1.3 数据流与状态管理
* **拉取时机**：`DashboardTab` 在 `LaunchedEffect(Unit)` 中通过 `apiService.getActivePromotionsSummary()` 拉取当前有效活动；
* **离线容错**：网络异常或离线时静默捕获，活动提示自动隐藏，不影响首页任何基础功能；
* **Tab 导航协同**：点击“前往手账商城”直接调用 `onNavigateToHandcraftShop()` 回调，在 `MainActivity` 内切换 Tab，完全不产生外部 Activity 跳转，零锁屏风险。

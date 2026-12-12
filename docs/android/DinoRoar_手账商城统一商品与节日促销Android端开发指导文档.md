# DinoRoar 手账商城统一商品与节日促销 Android 端开发指导文档

本技术规范与开发指导文档旨在指导 Android 客户端开发人员完成**手账商城统一商品销售层（ShopItem）解耦**、**节日促销活动（Promotion）视觉呈现**、**列表极简防拥挤排版**、**差异化兑换确认弹窗**以及**全局离线死锁防护机制**的落地改造。

---

## 1. 核心架构与设计原则

1. **工业级商品与资产解耦**：
   * 贴纸（Sticker）与画布（Canvas）纯粹聚焦于手账日记的排版、渲染与多比例自适应；
   * 售价与售卖逻辑全面收拢于统一商品（`ShopItem`）实体；
   * 接口数据 100% 零转换直传直收。
2. **儿童友好与极简防拥挤排版**：
   * 移动端卡片尺寸紧凑，**卡片上只显示活动实付价格（`current_price`）**，严禁堆叠原价、划线价或复杂折扣角标，防止小屏幕上文字折行重叠难看；
   * 折扣力度与活动详情在**首页看板的卡通挂件/消息区**集中传达。
3. **画布单件立省 vs 贴纸购物车合并立省**：
   * 画布商城（单件独立兑换）：弹窗展示单品原价、活动价与立省蛋能量；
   * 贴纸商城（购物车多选合并兑换）：全局仅弹窗一次，汇总展示原价总和、实付总和与总体优惠蛋能量。
4. **全局严格死锁的离线防兑换机制**：
   * 无论是否处于活动期，离线断网状态下一律严格死锁禁用兑换按钮，拦截点击并友好提示，坚决禁止本地虚增库存或伪造扣除蛋能量。

---

## 2. Room 本地数据库实体设计

在客户端 Room 数据库中新增 `ShopItemEntity`，并保持 `StickerEntity` 与 `CanvasSetEntity` 专注资产属性：

```kotlin
package com.dinoroar.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 统一商品销售实体：主键 ID 从 7001 起步
 */
@Entity(tableName = "shop_items")
data class ShopItemEntity(
    @PrimaryKey
    val shopItemId: Int,              // 统一商品 ID (从 7001 起步)
    val itemType: String,             // "STICKER" 或 "CANVAS_SET"
    val targetId: Int,                // 关联的贴纸 ID 或画布套件 ID
    val originalPrice: Int,           // 基础原价蛋能量
    val currentPrice: Int,            // 当前有效实付价 (经活动计算并向下取整)
    val isOnSale: Boolean,            // 是否处于活动打折中
    val isActive: Boolean,            // 是否上架
    val sortOrder: Int,               // 商城展示排序
    val updatedAt: Long = System.currentTimeMillis()
)
```

---

## 3. 双端统一 API 契约与 Retrofit 接口定义

```kotlin
package com.dinoroar.data.remote.api

import retrofit2.http.*

// 1. 商品与资产直传数据结构
data class ShopItemDto(
    val shop_item_id: Int,
    val item_type: String,
    val target_id: Int,
    val original_price: Int,
    val current_price: Int,
    val is_on_sale: Boolean,
    val is_active: Boolean,
    val sort_order: Int,
    val is_owned: Boolean,
    val owned_count: Int,
    val asset: Map<String, Any>
)

// 2. 统一兑换请求与响应
data class ShopExchangeRequest(
    val shop_item_ids: List<Int>
)

data class ShopExchangeResponse(
    val success: Boolean,
    val total_original_cost: Int,
    val total_cost: Int,
    val saved_energy: Int,
    val remaining_energy: Int,
    val purchased_count: Int
)

// 3. 生效活动简报
data class ActivePromotionSummary(
    val id: Int,
    val name: String,
    val description: String?,
    val start_time: String?,
    val end_time: String?
)

interface ShopApiService {
    @GET("/api/shop/items")
    async suspend fun getShopItems(
        @Query("item_type") itemType: String? = null,
        @Query("series_id") seriesId: Int? = null
    ): List<ShopItemDto>

    @POST("/api/shop/exchange")
    async suspend fun exchangeShopItems(
        @Body request: ShopExchangeRequest
    ): ShopExchangeResponse

    @GET("/api/promotions/active-summary")
    async suspend fun getActivePromotionsSummary(): List<ActivePromotionSummary>
}
```

---

## 4. UI/UX 深度改造细节

### 4.1 首页看板卡通微挂件（无侵入融入）
* **位置**：在首页看板（`DashboardScreen` / `DinoHomeHeader`）顶部或右上角悬挂一个戴节日派对帽的小恐龙可爱微徽章（附带轻柔呼吸微动效）。
* **文案展示**：拉取 `/api/promotions/active-summary`，若有活动则显示如 `"🎉 节日特惠中!"`；若无活动则自动隐藏。
* **交互响应**：点击该徽标直接跳转至手账商城（`MallActivity`），**绝对不改变看板原有的宽高比与日记列表排版**。

### 4.2 商城列表卡片极简防拥挤排版
* **贴纸与画布卡片**：
  * 卡片底部价格区域**仅展示单一价格文本**：例如 `⚡ 14 蛋能量`。
  * **严禁在小卡片内部塞入划线原价或折扣标签**，保证字体大而醒目，杜绝换行与重叠。

### 4.3 差异化结算确认弹窗
1. **背景画布商城（单件独立结算）**：
   * 用户点击画布“兑换”按钮时，弹出单件 BottomSheet / Dialog：
   * **文案格式**：
     > “✨ 兑换【${canvas.name}】背景画布  
     > 原价：~~${originalPrice}~~ 蛋能量  
     > 节日特惠：**${currentPrice}** 蛋能量  
     > 🎉 本次兑换为您**立省 ${originalPrice - currentPrice} 蛋能量**！”
2. **贴纸商城（购物车批量合并结算）**：
   * 用户勾选 1~N 张贴纸，点击底部“一并结算”时，**全局仅弹出一次确认弹窗**：
   * **文案格式**：
     > “🎒 贴纸选购一并结算  
     > 共选购 **${selectedList.size}** 张贴纸  
     > 原价总额：~~${totalOriginalPrice}~~ 蛋能量  
     > 活动特价：**${totalCurrentPrice}** 蛋能量  
     > 🎉 本次合并结算为您**立省 ${totalOriginalPrice - totalCurrentPrice} 蛋能量**！”

---

## 5. 全局严格死锁的离线防兑换安全机制

手账商城的所有资产兑换操作**强制必须在线进行**（非活动期与活动期均严格执行）：

```kotlin
// 兑换前置安全断言拦截
fun performExchange(context: Context, shopItemIds: List<Int>, onProceed: () -> Unit) {
    if (!NetworkUtils.isNetworkAvailable(context)) {
        Toast.makeText(
            context,
            "当前处于离线状态，手账商城兑换需要同步蛋能量与云端库存，请联网后重试",
            Toast.LENGTH_LONG
        ).show()
        return
    }
    onProceed()
}
```

* **UI 状态**：断网时兑换按钮显示为置灰禁用状态（`enabled = false` 或半透明），点击直接弹出友好拦截提示。
* **数据安全**：严禁在本地 Room 数据库中离线直接向 `sticker_inventory` / `canvas_inventory` 写入新资产，严禁本地伪造扣减蛋能量。

---

## 6. 向后兼容性保障

服务端已对旧版接口（`/api/stickers/exchange` 与 `/api/canvases/exchange`）建立了透明适配层（Shim），老版本 App 在未升级前写日记、同步日记与基础功能均 100% 正常稳定运行，无任何破坏性中断。

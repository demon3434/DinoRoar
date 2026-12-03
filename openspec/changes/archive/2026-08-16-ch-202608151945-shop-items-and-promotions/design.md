# 架构设计方案：手账商城统一商品销售层与节日促销折扣体系

## 1. 架构总览与解耦设计

本架构严格遵循“销售商品（Product）与领域资产（Asset）关注点分离”原则，将价格属性与售卖逻辑统一收拢于 `shop_items`，专业资产表纯粹聚焦于手账日记的物理排版与渲染。

```
                              ┌───────────────────────────────┐
                              │    promotions / 促销活动       │ (5001 起步)
                              └───────────────┬───────────────┘
                                              │ 关联优惠规则 (6001 起步)
                                              ▼
                              ┌───────────────────────────────┐
                              │   shop_items (统一商品销售表)   │ (7001 起步)
                              │  (original_price, is_active)  │
                              └───────┬───────────────┬───────┘
                                      │               │
                      ┌───────────────┴────┐     ┌────┴────────────────┐
                      ▼ (item_type=STICKER)│     │(item_type=CANVAS_SET)▼
               ┌─────────────────────────┐ │     │ ┌─────────────────────────┐
               │     sticker_configs     │ │     │ │       canvas_sets       │ (3001 起步)
               │ (排版、图片资源、分类)   │ │     │ │  (长宽比实例 4001 起步)  │
               └─────────────────────────┘ │     │ └─────────────────────────┘
                                           ▼     ▼
                               【未来扩展：字体、印章、装扮...】
```

---

## 2. 数据库物理表与实体关系（ORM）

### 2.1 统一商品销售表 (`shop_items`)
* 主键 `id`: 整数自增，从 **`7001`** 起步。
* `item_type`: 枚举字符串，当前支持 `"STICKER"`、`"CANVAS_SET"`，未来扩展 `"FONT"`、`"STAMP"`。
* `target_id`: 整数，外键指向具体资产主键（如 `sticker_configs.id` 或 `canvas_sets.id`）。
* `original_price`: 整数，商品基础售价（蛋能量），默认 20。
* `sort_order`: 整数，商城推荐与展示排序。
* `is_active`: 布尔值，是否上架（默认 True）。
* `is_deleted`: 布尔值，软删除（默认 False）。
* `created_at`: 创建时间 (UTC)。

### 2.2 促销活动主表 (`promotions`)
* 主键 `id`: 整数自增，从 **`5001`** 起步。
* `name`: 字符串，活动标题（如 `"2026儿童节手账狂欢"`）。
* `description`: 文本，活动介绍文案。
* `start_time`: 时间戳，生效开始时间 (UTC)。
* `end_time`: 时间戳，生效结束时间 (UTC)。
* `is_active`: 布尔值，管理员快捷启停开关（默认 True）。
* `is_deleted`: 布尔值，软删除标记。
* `created_at`: 创建时间。

### 2.3 促销适用目标与规则表 (`promotion_targets`)
* 主键 `id`: 整数自增，从 **`6001`** 起步。
* `promotion_id`: 外键，级联关联 `promotions.id`。
* `target_scope`: 字符串枚举：
  * `"ALL"`: 全场通用折扣（仅需 1 条记录，自动覆盖全商城所有商品）。
  * `"ITEM_TYPE"`: 按商品大类（如所有贴纸或所有画布）。
  * `"SERIES"`: 按资产系列（如贴纸仙剑系列、画布恐龙世界系列）。
  * `"SHOP_ITEM"`: 按具体商品单品。
* `target_type`: 目标商品类型（`"STICKER"`、`"CANVAS_SET"`，全场时为 NULL）。
* `target_id`: 目标实体的 ID（系列 ID 或 `shop_items.id`，全场时为 NULL）。
* `discount_rate`: 浮点数折扣率（如 `0.80` 表示 8 折）。
* `fixed_price`: 整数单品一口价（如 `10` 蛋能量，与 discount_rate 择优生效）。
* `created_at`: 创建时间。

---

## 3. 计价引擎与算法核心

### 3.1 小数向下取整与保底规则
计算打折价格时，一律执行**向下取整（`math.floor`）**，且实付蛋能量保底不低于 **1 蛋能量**：
$$\text{price}_{\text{candidate}} = \max\left(1, \lfloor \text{original\_price} \times \text{discount\_rate} \rfloor\right)$$

### 3.2 多活动最优价原则 (Min Price)
若同一商品同时命中多个生效活动规则（如全场 8 折 + 某单品特价 10 能量），系统遍历全部匹配规则，自动取**最小蛋能量实付价**作为最终结算价。

---

## 4. 零停机平滑迁移与旧版 App 兼容性设计

为了保证代码部署至 194 服务器后，**正在使用旧版 App 的用户写日记、同步日记、展示手账贴纸与画布背景完全不受影响**，采取以下平滑兼容策略：

1. **服务启动自动初始化与无损数据迁移**：
   * 启动时自动执行 `migrate_shop_items()`，扫描 `sticker_configs` 与 `canvas_sets`；
   * 为尚未关联 `shop_items` 的存量资产自动生成对应记录，并将原有 `exchange_price` 复制到 `shop_items.original_price`；
   * 资产表的物理 ID（贴纸 ID、画布套 ID、画布实例 ID）保持不变，因此已有的日记关联外键 `log_canvases.canvas_instance_id` 与日记贴纸完全无需任何改动。

2. **数据模型向后兼容代理**：
   * 在 `StickerConfig` 和 `CanvasSet` ORM 模型中保留 `exchange_price` 属性访问（通过 hybrid property 代理至 `ShopItem.original_price` 或保留列），旧代码读取该字段完全透明兼容。

3. **旧版商城接口兼容适配层 (Compatibility Shims)**：
   * 旧版 `/api/stickers/exchange`、`/api/canvases/exchange` 等接口继续保留，内部逻辑无缝转换为调用新版 `ShopService.exchange()`；
   * 旧版 App 录入日记（`/api/logs`、`/api/logs/sync`）零改动直通，写日记流程 100% 正常稳定运行。

---

## 5. 双端 API 接口契约规范

### 5.1 统一商品列表接口 (`GET /api/shop/items`)
* **Query 参数**：`item_type` (可选: `STICKER` / `CANVAS_SET`)、`series_id` (可选)。
* **响应数据结构（直传零转换）**：
  ```json
  [
    {
      "shop_item_id": 7001,
      "item_type": "CANVAS_SET",
      "target_id": 3001,
      "name": "侏罗纪原始森林",
      "description": "茂密蕨类与火山地貌",
      "series_id": 1,
      "series_name": "恐龙世界",
      "original_price": 50,
      "current_price": 35,
      "is_on_sale": true,
      "canvas_instances": [
        {"aspect_ratio": "16:9", "image_url": "/uploads/canvases/3001_16_9.jpg"},
        {"aspect_ratio": "4:3", "image_url": "/uploads/canvases/3001_4_3.jpg"},
        {"aspect_ratio": "1:1", "image_url": "/uploads/canvases/3001_1_1.jpg"},
        {"aspect_ratio": "2:1", "image_url": "/uploads/canvases/3001_2_1.jpg"}
      ]
    }
  ]
  ```

### 5.2 统一兑换结算接口 (`POST /api/shop/exchange`)
* **Request Payload**：
  ```json
  {
    "shop_item_ids": [7001, 7002]
  }
  ```
* **服务端逻辑**：
  1. 开启数据库事务；
  2. 动态计算选中商品列表的实时 `current_price` 总和；
  3. 校验用户 `users.egg_energy` 是否充足，不足则回滚并返回 400；
  4. 扣除对应蛋能量；
  5. 依据 `item_type` 分发资产：贴纸追加至 `users.sticker_inventory`，画布追加至 `users.canvas_inventory`；
  6. 提交事务并返回最新余额 `remaining_energy`。

---

## 6. Admin 后台管理界面与交互设计

1. **侧边栏新增【促销活动】独立菜单**。
2. **活动列表管理**：展示活动 ID、名称、时间范围、实时状态（🟢 进行中 / 🟡 未开始 / ⚪ 已结束 / 🔴 已停用）、规则摘要、快捷 Switch 启停开关、编辑与删除。
3. **动态规则配置抽屉**：
   * 基础信息表单（名称、描述、起止时间、启用状态）；
   * 规则配置区：支持点击 `+ 添加规则` 自由组合多条规则（全场、按类型、按系列、单品特价）。
4. **资产管理联动**：Admin 在创建/编辑贴纸与画布时，输入的价格自动联动保存至 `shop_items.original_price`。

---

## 7. Android 客户端视觉与交互深度优化

1. **首页看板卡通微徽标/彩蛋**：
   * 在首页看板挂载可爱卡通活动徽标（如戴派对帽的恐龙徽章），点击直达手账商城，**严格不破坏看板原有排版样式与宽高比**。
2. **卡片极简防拥挤排版**：
   * 贴纸与画布卡片尺寸紧凑，卡片底部仅保留单一醒目的当前实付价格（`current_price` 蛋能量），不堆叠角标与划线价；
   * 活动范围与折扣信息在首页看板消息区中集中传达。
3. **差异化结算确认弹窗**：
   * **画布商城**：单件独立兑换，弹窗展示单品原价、活动价与立省蛋能量；
   * **贴纸商城**：购物车多选结算，全局仅弹出一次合并弹窗，计算展示选购总数、原价总和、实付总额与总体立省蛋能量。
4. **全局严格死锁的离线防兑换安全机制**：
   * 无论是否处于活动期，断网/离线状态下商城兑换按钮直接置灰禁用，点击拦截并弹出 Toast：`"当前处于离线状态，手账商城兑换需要同步蛋能量与云端库存，请联网后重试"`。

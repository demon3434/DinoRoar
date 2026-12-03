# 0002-手账商城统一商品销售层与节日促销折扣体系设计

本设计方案与架构决策文档（ADR）旨在为 DinoRoar 系统确立工业级标准的**“统一商品销售层（Shop Items）”与“专业领域资产层（Domain Assets）”解耦架构**，将定价与售卖属性从贴纸、画布等专业渲染资产中彻底剥离；并基于统一商品模型构建多维度促销活动管理、向下取整最优价计算引擎、双端（Android / Web）差异化交互规范，以及全局离线兑换死锁防护机制。

---

## 1. 架构决策

### 决策点 1：工业级“统一商品销售层”与“领域资产层”职责彻底解耦
* **决策结论**：
  * **价格唯一定义在商品表**：彻底废除贴纸表（`sticker_configs`）与画布套表（`canvas_sets`）中的 `exchange_price` 字段。所有涉及手账商城的“蛋能量售价（original_price）”、“上架状态（is_active）”、“商城推荐展示排序（sort_order）”全部收拢进独立的 **`shop_items`（统一商品表）**。
  * **资产表专注专业领域功能**：贴纸表仅负责图片资源、手账编辑器排版、分类所属；画布表仅负责 4 种固定比例（16:9, 4:3, 1:1, 2:1）裁剪实例与背景自适应；未来新增的字体包、印章、恐龙装扮等只需各自建立领域物理表，挂载到 `shop_items` 即自动获得售卖能力。
  * **主键 ID 独立号段**：`shop_items` 表的主键 ID 采用独立自增整数，从 **`7001`** 起步。
* **【用户补充细节】**
  > [!IMPORTANT]
  > * 用户提出：“价格只出现在商品表，贴纸、画布表，是负责各自专业领域的功能。这样不管是否有折扣活动，都按这个规划来改造，可能更符合工业化标准。商品有类型字段，标识是画布还是贴纸，商品有价格字段，画布ID、贴纸ID作为外键，商品表只负责销售方面的功能；而具体的画图、贴纸的功能，是贴纸、画布表来实现。”
  > * “未来可能还会有别的商品，数据库设计必须能支持扩展其它商品的折扣活动。”

---

### 决策点 2：促销活动挂载模型、最优比价与向下取整算法
* **决策结论**：
  * **规则作用范围**：促销活动规则（`promotion_targets`）直接面向统一商品体系，支持：【全场（`ALL`）】、【按商品大类（`ITEM_TYPE`: STICKER / CANVAS_SET）】、【按资产系列（`SERIES`: 贴纸系列 / 画布系列）】、【按具体商品（`SHOP_ITEM`）】。
  * **全场配置极简性**：全场打折仅需 1 条 `target_scope = 'ALL'` 规则，无需为成百上千个商品逐一配置价格。
  * **小数向下取整（Floor）与保底**：计算打折价格出现小数时，一律采用**向下取整（`math.floor`）**，最大化让利用户，且最终实付蛋能量保底不低于 **1 蛋能量**：
    $$\text{price}_{\text{candidate}} = \max\left(1, \lfloor \text{original\_price} \times \text{discount\_rate} \rfloor\right)$$
  * **多活动最优价原则**：若商品同时命中全场与特定单品特价，系统自动比价并采用计算结果中的**最低蛋能量值（Min Price）**。
* **【用户补充细节】**
  > [!IMPORTANT]
  > * 用户明确指示：“折扣后价格，如果有小数，就向下取整。”
  > * 用户指出：“如果全场都打折，而贴纸和画布数量又非常多，不需要每个活动针对每个商品都配置价格，必须支持规则范围自动计算。”

---

### 决策点 3：规范化物理表结构与独立数字主键 ID 规约
* **决策结论**：全面遵循系统独立数字 ID 号段规约，杜绝字符串主键，实现物理表结构清晰解耦。
* **物理表与号段分配**：
  1. **`shop_items`（统一商品表，主键 ID 起步：`7001`）**：
     * `id`: 整数自增主键（从 7001 起始）
     * `item_type`: 商品类型枚举字符串（`STICKER`、`CANVAS_SET`、未来扩展 `FONT`、`STAMP`）
     * `target_id`: 对应领域资产表的数字主键 ID（如关联 `sticker_configs.id` 或 `canvas_sets.id`）
     * `original_price`: 基础蛋能量原价（整数）
     * `sort_order`: 商城展示排序
     * `is_active`: 上架/下架开关
     * `is_deleted`: 软删除
     * `created_at`: 创建时间
  2. **`promotions`（促销活动主表，主键 ID 起步：`5001`）**：
     * `id`: 整数自增主键（从 5001 起始）
     * `name`: 活动名称（如 `"2026儿童节手账狂欢"`）
     * `description`: 活动文案与说明
     * `start_time`: 生效开始时间（UTC）
     * `end_time`: 生效结束时间（UTC）
     * `is_active`: 管理员手动启用/停用开关
     * `is_deleted`: 软删除
     * `created_at`: 创建时间
  3. **`promotion_targets`（促销适用目标规则表，主键 ID 起步：`6001`）**：
     * `id`: 整数自增主键（从 6001 起始）
     * `promotion_id`: 外键关联 `promotions.id`（级联删除）
     * `target_scope`: 范围枚举（`ALL`、`ITEM_TYPE`、`SERIES`、`SHOP_ITEM`）
     * `target_type`: 目标商品类型（如 `STICKER`、`CANVAS_SET`，全场时为 NULL）
     * `target_id`: 目标实体的 ID（系列 ID 或 `shop_items.id`，全场时为 NULL）
     * `discount_rate`: 浮点数折扣率（如 `0.80`）
     * `fixed_price`: 整数一口价蛋能量（仅单品特价有效）
     * `created_at`: 创建时间
* **【用户补充细节】**
  > [!IMPORTANT]
  > * 数据库主键必须为纯自增整数，严禁使用拼音或文本描述性字符串。
  > * `canvas_sets`（`3001`）、`canvas_instances`（`4001`）、`promotions`（`5001`）、`promotion_targets`（`6001`）、`shop_items`（`7001`）严格分配独立起始号段。

---

### 决策点 4：双端接口契约（零转换直传）与统一结算分发机制
* **决策结论**：
  * **统一商城列表 API（`/api/shop/items`）**：直传 `shop_item_id`、`item_type`、`target_id`、`original_price`、`current_price`（向下取整折后价）、`is_on_sale`，以及嵌套的资产专属数据（贴纸图片/画布4比例实例）。
  * **统一兑换结算 API（`/api/shop/exchange`）**：
    * 客户端仅上报 `shop_item_id`（单件）或 `shop_item_ids`（购物车列表）；
    * 服务端在统一事务中重算 `current_price` 并强校验扣除 `users.egg_energy`；
    * 结算成功后，服务端自动根据 `item_type` 将资产分发写入用户的背包资产字段（贴纸追加至 `sticker_inventory`，画布套追加至 `canvas_inventory`）。
* **【用户补充细节】**
  > [!IMPORTANT]
  > * 移动端本地存储、数据交互接口（API Payload）以及云端数据库字段值，在数据类型 and 序列化内容上**必须 100% 保持最终一致性**。
  > * 严禁在客户端或服务端接口编写脆弱的“双向 ID 转换映射转换器”来对冲两端命名差异，做到接口数据直传直收。

---

### 决策点 5：双端差异化视觉交互与 Android 端卡片极简防拥挤排版
* **决策结论**：
  * **Web 端**：定位为家长与管理视角，仅在商城顶部以简约横幅进行轻量提醒。
  * **Android 端（孩子第一视角）**：
    * **首页看板醒目提示**：在首页看板中增设可爱的卡通节日提示挂件/徽标（如戴派对帽的恐龙勋章），点击直达手账商城，**绝不破坏看板本身的排版样式与宽高比**。
    * **卡片极简防拥挤排版**：Android 端列表卡片尺寸紧凑，**卡片上严禁堆叠原价、划线价或复杂折扣角标，卡片价格区仅直接显示活动价格（`current_price` 蛋能量）**。具体的折扣力度、商品活动范围等信息在首页活动消息中集中传达。
* **【用户补充细节】**
  > [!IMPORTANT]
  > * 用户明确指出：“Web端简单提醒节日活动即可；活动主要是给孩子看的，所以Android端的首页看板需要设计比较醒目的提示，但不要破坏看板自身的样式。”
  > * 用户明确指出：“Android端的卡片本身比较小，价格的位置如果显示原价和活动价，可能卡片没有足够区域显示，导致位置错乱重叠，会很难看。卡片的空间都不足以显示折扣标签，只要显示活动价格即可，折扣力度、活动商品范围等信息在首页的活动消息中体现即可。”

---

### 决策点 6：背景画布与贴纸商城兑换确认弹窗的差异化结算交互
* **决策结论**：针对画布（单件即时兑换）与贴纸（购物车多选合并兑换）两套不同的业务模式，分别定制独立的确认弹窗与立省文案逻辑。
* **双商城弹窗交互规则**：
  1. **背景画布商城（单件独立结算）**：
     * 点击单个画布套件的兑换按钮时，弹出单件确认弹窗。
     * **弹窗提示信息**：展示当前画布名称、原价（带划线）、活动特惠价，并明确提示优惠力度与**节省蛋能量数量**（例如：“原价 50 蛋能量，活动特惠 35 蛋能量，本次兑换为您立省 15 蛋能量！”）。
  2. **手账贴纸商城（购物车批量合并结算）**：
     * 支持勾选多张贴纸加入购物车，点击底部“一并结算”按钮后，**无论勾选多少张贴纸，全局仅弹出一次合并确认弹窗**。
     * **弹窗提示信息**：汇总展示选中的贴纸总数量、原价总额、活动实付总额，并计算提示**总体优惠金额**（例如：“共选购 5 张贴纸，原价 100 蛋能量，活动特价 70 蛋能量，本次合并结算立省 30 蛋能量！”）。
* **【用户补充细节】**
  > [!IMPORTANT]
  > * 用户明确指出：“当前的画布商城，是每个画布独立兑换，可以弹窗提示优惠力度、节省蛋能量数量的文字信息；但是贴纸商城是加入购物车，一并结算的方式，无论兑换多少个贴纸，最终只弹窗确认一次，这时只要合并计算，提示总体优惠金额即可。两者的提示话术不一样。”

---

### 决策点 7：全局严格死锁的离线防兑换安全机制
* **决策结论**：
  * **离线安全底线**：手账商城的所有资产兑换操作**强制必须在线进行**，无论是处于节日促销活动期间还是平时日常非活动期间，均坚决执行该铁律。
  * **双重防御实现**：
    * **客户端 UI 防御**：断网或离线模式下，兑换/结算按钮直接置灰不可用，点击拦截并弹出轻量 Toast 提示：`"当前处于离线状态，手账商城兑换需要同步蛋能量与云端库存，请联网后重试"`。
    * **网络请求前置断言与服务端强事务**：离线状态下严禁在客户端本地伪造扣减蛋能量或本地直接解锁贴纸/画布，杜绝多端资产脏写与作弊。
* **【用户补充细节】**
  > [!IMPORTANT]
  > * 用户明确强调：“离线问题确实需要谨慎处理，必须阻止离线兑换。注意非活动期间，也要遵守这个原则。”

---

## 2. 数据库实体定义（SQLAlchemy DDL）

```python
import datetime
from sqlalchemy import Column, Integer, String, Boolean, DateTime, Float, ForeignKey
from sqlalchemy.orm import relationship as orm_relationship
from .database import Base

class ShopItem(Base):
    """
    统一商品销售表：主键 ID 从 7001 起步
    只负责销售、价格、上架与结算，彻底与专业资产表解耦
    """
    __tablename__ = "shop_items"

    id = Column(Integer, primary_key=True, index=True) # 7001 起步
    item_type = Column(String, nullable=False) # "STICKER" | "CANVAS_SET" (未来扩展 "FONT" 等)
    target_id = Column(Integer, nullable=False, index=True) # 关联 sticker_configs.id 或 canvas_sets.id
    original_price = Column(Integer, nullable=False, default=20) # 基础蛋能量售价
    sort_order = Column(Integer, nullable=False, default=0) # 商城排序
    is_active = Column(Boolean, nullable=False, default=True) # 是否上架
    is_deleted = Column(Boolean, nullable=False, default=False)
    created_at = Column(DateTime, default=datetime.datetime.utcnow, nullable=False)


class Promotion(Base):
    """
    促销活动主表：主键 ID 从 5001 起步
    """
    __tablename__ = "promotions"

    id = Column(Integer, primary_key=True, index=True) # 5001 起步
    name = Column(String, nullable=False) # 活动名称，如 "2026儿童节手账狂欢"
    description = Column(String, nullable=True) # 活动文案与说明
    start_time = Column(DateTime, nullable=False) # 生效开始时间 (UTC)
    end_time = Column(DateTime, nullable=False) # 生效结束时间 (UTC)
    is_active = Column(Boolean, nullable=False, default=True) # 启用/停用开关
    is_deleted = Column(Boolean, nullable=False, default=False) # 软删除
    created_at = Column(DateTime, default=datetime.datetime.utcnow, nullable=False)

    targets = orm_relationship("PromotionTarget", back_populates="promotion", cascade="all, delete-orphan")


class PromotionTarget(Base):
    """
    促销适用目标与规则表：主键 ID 从 6001 起步
    """
    __tablename__ = "promotion_targets"

    id = Column(Integer, primary_key=True, index=True) # 6001 起步
    promotion_id = Column(Integer, ForeignKey("promotions.id", ondelete="CASCADE"), nullable=False)
    
    # 作用范围: "ALL" | "ITEM_TYPE" | "SERIES" | "SHOP_ITEM"
    target_scope = Column(String, nullable=False, default="ALL")
    target_type = Column(String, nullable=True) # "STICKER" | "CANVAS_SET"
    target_id = Column(Integer, nullable=True) # series_id 或 shop_items.id
    
    # 优惠方式
    discount_rate = Column(Float, nullable=True) # 折扣率（如 0.80）
    fixed_price = Column(Integer, nullable=True) # 单品指定一口价（蛋能量整数）
    
    created_at = Column(DateTime, default=datetime.datetime.utcnow, nullable=False)

    promotion = orm_relationship("Promotion", back_populates="targets")
```

---

## 3. 计价引擎核心算法（向下取整版）

```python
import math
from typing import List, Optional

def calculate_shop_item_price(
    shop_item: ShopItem,
    series_id: Optional[int],
    active_targets: List[PromotionTarget]
) -> int:
    """
    根据当前所有生效活动规则，采用向下取整（Floor）与最优价原则（Min Price）计算最终实付蛋能量
    """
    best_price = shop_item.original_price

    for target in active_targets:
        matched = False
        if target.target_scope == "ALL":
            matched = True
        elif target.target_scope == "ITEM_TYPE" and target.target_type == shop_item.item_type:
            matched = True
        elif target.target_scope == "SERIES" and target.target_type == shop_item.item_type and series_id == target.target_id:
            matched = True
        elif target.target_scope == "SHOP_ITEM" and target.target_id == shop_item.id:
            matched = True

        if matched:
            price_candidate = shop_item.original_price
            if target.fixed_price is not None:
                price_candidate = target.fixed_price
            elif target.discount_rate is not None:
                # 严格向下取整（math.floor），保底最低 1 能量
                price_candidate = max(1, math.floor(shop_item.original_price * target.discount_rate))
            
            if price_candidate < best_price:
                best_price = price_candidate

    return max(1, best_price)
```

---

## 4. 全盘双端重构实施蓝图（Cross-End Refactoring Roadmap）

### 阶段一：服务端核心数据模型与平滑迁移
1. **数据库迁移**：
   * 创建 `shop_items`（`7001` 起步）、`promotions`（`5001` 起步）、`promotion_targets`（`6001` 起步）三张物理表。
   * 执行数据迁移脚本，为已有 `sticker_configs` 和 `canvas_sets` 自动生成对应的 `shop_items` 记录，并无损迁移其 `exchange_price` 为 `original_price`。
   * 从 `sticker_configs` 与 `canvas_sets` 表中平稳移除 `exchange_price` 字段。
2. **统一服务层与 API**：
   * 新增 `ShopService` 与 `PromotionService`，实现基于向下取整的最优比价引擎。
   * 路由层提供统一的 `/api/shop/items` 与 `/api/shop/exchange`，保持双端 100% 零转换直传。

### 阶段二：Admin 管理端重构
1. **商品管理与资产管理联动**：Admin 创建/编辑贴纸与画布时，价格保存至 `shop_items`。
2. **促销活动管理页面（Promotion Management）**：
   * 活动列表（支持进行中/未开始/已结束标签与快捷 Switch 启停）。
   * 规则动态添加抽屉（支持全场打折、按类型打折、按系列打折、单品一口价）。

### 阶段三：Web 端手账商城对接
1. 页面顶部展示简约节日活动提醒。
2. 商城列表加载直传的 `current_price` 与结算。

### 阶段四：Android 端重构与文档同步
1. **Android 端开发文档**：根据《开发者与 AI 协同约定》，在 `../DinoRoar-Android/docs/` 下同步输出详细中文对接开发指南。
2. **Room 本地数据库升级**：新增 `ShopItemEntity`，解耦贴纸与画布实体的价格。
3. **首页看板与 UI 改造**：
   * 首页看板增设节日卡通微勋章/气泡，点击直达商城，绝不破坏原有看板排版。
   * 贴纸/画布卡片仅展示 `current_price`，彻底防拥挤。
   * 画布商城单件弹窗提示“立省 X 蛋能量”；贴纸商城购物车批量结算合并弹窗提示“总体优惠 X 蛋能量”。
   * 断网与离线状态下强制死锁兑换按钮（日常与活动期均拦截）。

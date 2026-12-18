# Spec Delta

## MODIFIED Requirements

### Requirement: 双端统一商城接口与资产分发
系统必须提供统一的商品列表接口 `/api/shop/items` 与统一兑换接口 `/api/shop/exchange`。客户端视角（`admin_view=false`）获取商品列表时，系统 MUST 仅返回自身启用（`is_active == True`）且所属资产及父系列均处于启用、未软删除状态的在售商品（画布套件还须存在至少 1 个启用实例）；兑换时服务端必须在事务中重新校验商品、底层资产及其所属系列的启用状态并计算实时总价，强校验用户蛋能量余额，若任一层级已停用或软删除 MUST 立即拒绝兑换，仅在校验全部通过并扣减后根据商品类型自动分发资产到用户对应的背包字段中。

#### Scenario: 统一兑换贴纸并自动分发库存
- **WHEN** 用户调用 `/api/shop/exchange` 传入自身、底层贴纸及所属系列均启用的贴纸对应 `shop_item_id` 且蛋能量充足时
- **THEN** 服务端扣除实时计价的蛋能量，自动将该贴纸的真实 ID 追加到用户的 `sticker_inventory` 中，并返回最新余额

#### Scenario: 所属系列停用或画布无可用实例时统一商城隐藏且禁止兑换
- **WHEN** 管理员停用某贴纸系列、停用某画布系列、停用某画布套，或编辑已停用资产并触发 `sync_asset_shop_item` 同步时
- **THEN** `shop_items.is_active` MUST 保持与 `(series.is_active && asset.is_active)` 一致而不被编辑或合并导入误翻为 `true`；客户端 `GET /api/shop/items` 不返回该商品；直接调用 `POST /api/shop/exchange` 购买该 `shop_item_id` 时服务端 MUST 返回 HTTP 400/404 拒绝交易

### Requirement: Admin 促销活动可视化管理与资产价格联动
系统必须在 Admin 管理后台提供独立的【促销活动管理】模块，展示活动状态标签（进行中、未开始、已结束、已停用）与快捷 Switch 开关，并支持在同一活动中动态添加多条优惠规则（支持选择贴纸系列或画布系列）。同时，面向客户端的生效促销概要接口（`GET /api/promotions/active-summary`）MUST 自动剔除指向已停用或已软删除系列的指定系列规则；若某活动全部明细规则均已失效，则不向客户端展示该空活动横幅。

#### Scenario: Admin 快捷停用活动即时生效
- **WHEN** Admin 在活动列表中点击某进行中活动的停用开关时
- **THEN** 系统将该活动的 `is_active` 更新为 `false`，后续所有商城的计价计算即时剔除该活动规则，恢复原价或其他有效规则

#### Scenario: 优惠活动指向的贴纸或画布系列停用后横幅自动过滤
- **WHEN** 某促销活动仅配置了一条指向「太空奇遇」系列的折扣规则，且管理员停用「太空奇遇」系列后，客户端访问 `GET /api/promotions/active-summary`
- **THEN** 该失效系列规则不得出现在 `rules_summary` 中，且因无剩余有效规则，该空活动不展示在客户端促销横幅中


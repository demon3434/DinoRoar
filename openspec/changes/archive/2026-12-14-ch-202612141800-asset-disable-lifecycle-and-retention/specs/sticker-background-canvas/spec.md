# Spec Delta

## ADDED Requirements

### Requirement: 已停用画布的纯正策略 B 保权与默认画布 3001 去硬编码
系统 MUST 对所有背景画布（包括系统内置 `3001 森林家园`）统一执行纯正的策略 B（停售不停用 / 已购保权）：
1. 画布商城（Web / Android）与兑换接口（`POST /api/canvases/exchange`）MUST 校验画布所属系列、画布套件均启用且至少存在 1 个启用实例，停用后在商城彻底隐藏并禁止任何兑换。
2. 写日记画布选择器（Android `CanvasPickerActivity`）通过 `GET /api/canvases/config?include_owned_inactive=true` 拉取在售画布与当前用户已拥有但已停用的画布套件；对于已在用户 `canvas_inventory` 中的停用画布（含停用前的 `3001` 老用户），允许继续选用并在卡片标注「已停售」徽标；未拥有该停用画布的用户（含在 `3001` 或「恐龙世界」停用后创建的新账号）在选择器中不可见且不得通过任何硬编码强行塞入 `3001`。

#### Scenario: 停用画布后已拥有老用户仍可在写日记选择器中选用且商城不可买
- **WHEN** 老用户的 `canvas_inventory` 已包含画布套件 `3002`（或 `3001`），管理员停用该套件或其所属系列后，用户打开 Android 画布商城与画布选择器
- **THEN** 画布商城 SHALL 隐藏该画布且任何直接兑换请求 SHALL 被服务端以 HTTP 400 拒绝；画布选择器中 SHALL 展示该已拥有画布并带「已停售」标签允许选入日记

#### Scenario: 停用 3001 或恐龙世界后新建账号不自动获得 3001
- **WHEN** 管理员停用 `3001（森林家园）` 或其所属「恐龙世界」系列后，管理员新建孩子账号并拉取 `GET /api/canvases/inventory` 或打开 Android 画布选择器
- **THEN** 新建用户的 `canvas_inventory` SHALL NOT 自动包含 `3001`，且 Android 画布选择器、Web 端与管理端统计 SHALL NOT 无条件向其补入 `3001`

### Requirement: 存量日记画布快照持久化与禁止污染 3001
Android 客户端 MUST 在 `LogCanvasEntity` 中直接持久化服务端随日记下发的 `canvas_image_url`（Room 数据库升级 `v17 → v18`，迁移时从 `canvas_instances` 回填存量路径），日记详情页与编辑页优先直接读取 `log_canvases.canvas_image_url`；同步模块（`DiaryLogSyncer`）MUST NOT 将本地缺失或已停用的日记画布实例伪造为 `canvasSetId = 3001` 写入 `canvas_instances` 表。

#### Scenario: 逛画布商城或选择器后存量日记中已停用画布不蒸发且不污染 3001
- **WHEN** 用户存在一篇绑定已停用画布实例 `4099` 的存量日记，用户先后打开 Android 画布商城（触发 `CanvasRepository.syncCanvasesAndInventory()` 重写 `canvas_instances` 表）与画布选择器，随后返回查看该存量日记详情
- **THEN** 该存量日记详情页与编辑页 SHALL 依然正常加载并显示 `4099` 的原始背景画布图（不降级为默认草地兜底图），且本地 `canvas_instances` 表中 `3001` 套件下 SHALL NOT 出现伪造的 `4099` 实例

### Requirement: 编辑绑定已停用或已移除画布时的安全确认守卫
当用户在 Android 编辑一篇原本绑定已停用画布（且该画布因停用或历史数据原因不在当前选择器列表）的存量日记并进入画布选择器时，若用户未主动点击「🚫 移除背景」也未改选其他画布而直接点击「确定 ✔」，系统 MUST 保留原绑定画布不被静默清空或覆写为 `0` 脏值；点击「🚫 移除背景」时客户端与服务端 MUST 统一将 `canvas_instance_id` 规范化为 `null / None` 而不写入非法的 `0`。

#### Scenario: 编辑绑定未在列表画布的日记未改选直接确定保留原背景
- **WHEN** 日记原绑定了已删除或未在选择器列表中的画布实例 `4099`，用户点击编辑页「背景画布」进入 `CanvasPickerActivity` 后未做更改直接点击「确定 ✔」
- **THEN** 系统 SHALL 保持该日记的 `canvasInstanceId = 4099` 与原 `canvasImageUrl` 不变，绝不将 `0` 写入数据库或将原画布覆盖为兜底草地图

#### Scenario: 主动移除背景画布时写入 null 而非 0
- **WHEN** 用户在 `CanvasPickerActivity` 点击「🚫 移除背景」并返回编辑页保存日记
- **THEN** 客户端与服务端数据库 `log_canvases.canvas_instance_id` SHALL 保存为 `NULL`，预览与详情不再加载默认草地兜底图


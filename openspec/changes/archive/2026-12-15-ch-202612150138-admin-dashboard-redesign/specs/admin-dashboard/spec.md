# Spec Delta

## MODIFIED Requirements

### Requirement: 管理端首页看板聚合接口与隐私安全边界
后端 MUST 提供受管理员鉴权保护的聚合接口 `GET /api/admin/dashboard/overview`（支持 `force_refresh` 参数穿透服务端存储与语音状态缓存）与周期趋势接口 `GET /api/admin/dashboard/trend`（支持 `period` 枚举 `week|month|last_month|year` 与可选 `user_id` 筛选），统一基于权威业务事实表聚合统计并严格过滤仅纳入普通孩子账号，同时返回活跃孩子可兑换蛋能量总池、已上架画布套数及 3 类多媒体附件统计。接口响应 MUST NOT 返回任何日记正文、`own_thoughts`、日记标题或情绪倾向内容数据。

#### Scenario: 非管理员账号越权请求看板聚合接口被拒绝
- **WHEN** 普通孩子账号或未登录用户直接请求 `GET /api/admin/dashboard/overview` 或 `GET /api/admin/dashboard/trend` 时
- **THEN** 后端 SHALL 返回 `401 Unauthorized` 或 `403 Forbidden`，严禁泄露任何统计数据与系统状态。

#### Scenario: 管理员单次拉取完整看板聚合数据且无日记正文泄露
- **WHEN** 已认证管理员请求 `GET /api/admin/dashboard/overview?force_refresh=true` 时
- **THEN** 后端 SHALL 穿透服务端缓存并返回 `200 OK` JSON，包含仅统计普通孩子账号的日记总数与图片/语音/视频 3 类多媒体附件统计、活跃孩子可兑换蛋能量总和、贴纸与画布（含已上架画布套数）资产统计、默认「本周」脱敏趋势数据、全部孩子账号状态摘要、促销与签到摘要、最近 8 条蛋能量流水及服务器健康指标，且响应体中不包含任何 `content`、`own_thoughts`、日记标题、密码哈希、手势锁明文或情绪内容统计。

#### Scenario: 趋势统计直查事实流水表并过滤管理员及软删残留
- **WHEN** 系统仅在日记表、蛋能量流水表与签到记录表中存在普通孩子数据而 `daily_summary` 预聚合表为空，且存在管理员测试日记或已软删系列下的历史子资产时
- **THEN** `GET /api/admin/dashboard/overview` 与 `/trend` SHALL 直接基于事实流水精确计算日记篇数、发放蛋能量、消耗蛋能量与签到人次，并在所有孩子维度与商城资产统计中自动排除管理员数据及已软删父级下的子项残留。

### Requirement: 管理端首页看板信息架构与互动体验
管理端首页看板（`/admin/dashboard`）MUST 采用清晰的双栏主从布局并消除卡片重复与链接错位：顶部展示问候控制条（支持点击刷新穿透缓存及主题快切）与 3 张核心 KPI 卡；左主栏依次展示对齐 Android 端自然周期的「成长与能量统计」双轴图表、「小朋友守护概览」及「最近蛋能量动态」；右副栏保留「高频快捷通道（6 宫格）」，并将「商城限时特惠」（含独立管理入口与最快到期倒计时）、「每日签到策略」（含独立调参入口）与「家庭服务器健康舱」（含云端语音离线告警与自适应体积单位）各自独立成卡。

#### Scenario: 管理员在首页切换趋势周期并点击流水查看电子回执
- **WHEN** 管理员在 `/admin/dashboard` 的「成长与能量统计」卡片切换 `本周`、`本月`、`上月` 或 `本年` 周期，或选择全部/单个孩子账号，并在悬停图表后点击最近蛋能量流水中的某一行时
- **THEN** 页面 SHALL 请求 `GET /api/admin/dashboard/trend` 并更新周期日期范围、4 项脱敏指标摘要（日记篇数及上期环比、发放能量及上期环比、消耗能量、签到人次）与 1:1 真实像素比例 SVG 双轴图表（包含左右 Y 轴刻度、0 值柱不溢出基线、防碰撞 X 轴刻度与悬浮 Tooltip）；点击流水行 SHALL 直接弹出对应交易的电子回执抽屉展示明细。

#### Scenario: 检测到孩子账号申请重置恐龙手势锁时高亮提醒
- **WHEN** 系统中存在孩子账号的 `lock_reset_flag == "default_requested"` 时
- **THEN** 看板「用户与蛋能量池」卡左区与小朋友守护概览卡 SHALL 显式展示高对比度「待重置锁」提示徽标，点击徽标 SHALL 携带 `?highlight_user_id=<id>` 跳转 `/admin/users` 并高亮定位对应孩子行。

#### Scenario: 顶部 3 张核心卡片具备精准跳转边界
- **WHEN** 管理员查看首页顶部 3 张 KPI 卡并分别点击对应区域时
- **THEN** 第 1 张「手账商城资产」卡 SHALL 采用左右双区平等加大加粗主数值（左区贴纸总数跳转 `/admin/stickers`，右区画布套数跳转 `/admin/canvases`）；第 2 张「用户与蛋能量池」卡左区跳转 `/admin/users`，右区展示活跃孩子可兑换蛋能量总和与人均余额并跳转 `/admin/energy/ledger`；第 3 张「日记与多媒体足迹」卡仅作纯脱敏数量展示（累计日记篇数及图片/语音/视频数量），不绑定任何超链接跳转且不呈现可点击悬浮态。

#### Scenario: 小朋友守护概览、独立策略卡与加载兜底交互完整
- **WHEN** 管理员点击小朋友守护概览中的某孩子行、查看右栏策略卡或首次加载概览接口失败时
- **THEN** 点击孩子行 SHALL 跳转 `/admin/energy/ledger?user_id=<id>` 并自动预筛选该孩子账本；右栏特惠卡与签到卡 SHALL 独立展示并各自跳转 `/admin/promotions` 与 `/admin/checkin`；首次请求失败时首页 SHALL 展示带重试按钮的错误兜底态而非空白页。

### Requirement: 16 套亮暗主题语义化配色完美适配
管理端首页看板、纯 SVG 趋势图、电子回执抽屉及侧边栏高亮态 MUST 100% 基于语义化 CSS 设计令牌，确保全量 16 套主题（含 `macaron-blue` 等 10 套亮色主题）下正文与次级文字对比度层级清晰、抽屉底色不透明不透字，同时全仓所有手写源码文件物理行数 MUST 不超过 500 行且清除零引用孤儿死代码。

#### Scenario: 切换暗色与亮色主题后看板视觉层级与对比度保持完美协调
- **WHEN** 管理员切换至 `macaron-blue` 或任意亮色/暗色主题，展开右上角主题快切菜单或打开电子回执抽屉并按 `Escape` 键时
- **THEN** 看板底纹、SVG 坐标轴/折线与侧边栏高亮 SHALL 实时跟随切换至对应主题配色体系，次级文字 `--text-muted` SHALL 保持柔和清晰从属层次不喧宾夺主，电子回执抽屉背景 SHALL 保持实体不透明且不透出底层文字，`Escape` 键 SHALL 关闭主题下拉菜单，且仓库内不存在 `HeaderBar.vue` 或 `/admin/diaries`、`/admin/persons` 等孤儿路由与死页面。

## ADDED Requirements

### Requirement: 促销单品规则展示与 N+1 查询防护
管理端首页看板的限时特惠概览构建过程 MUST 兼容 `ALL`、`ITEM_TYPE`、`SERIES` 及 `SHOP_ITEM` 全部促销适用范围，自动过滤已停用或已软删除系列/商品规则，并通过批量预查方式消除循环内逐条查询。

#### Scenario: 配置单品一口价与多规则促销活动时在首页准确展示
- **WHEN** 管理员配置了一条作用范围为 `SHOP_ITEM` 的贴纸或画布套折扣/一口价促销活动及多条系列规则时
- **THEN** 首页「商城限时特惠」卡片 SHALL 展示具体的商品名称与优惠规则以及最早到期倒计时，而不会错误退化为“全场商品”或触发重复逐条查库。

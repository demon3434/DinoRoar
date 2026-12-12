# sticker-exchange-and-management Specification

## Purpose
TBD - created by archiving change ch-202607172331-expand-sticker-gameplay.
## Requirements
### Requirement: 贴纸系列与贴纸配置实体表
系统必须（MUST）定义独立的数据库表 `sticker_series` 和 `sticker_configs` 存储贴纸系列及贴纸配置，且必须（MUST）使用自增整数或标准数字作为主键 ID，严禁使用任何文本字符串标识作为主键或外键。
1. `sticker_series` 表 ID 必须（MUST）从 `101` 起始自增，包含字段：`name` (系列名), `sort_order` (排序值), `is_active` (是否启用)。
2. `sticker_configs` 表 ID 必须（MUST）从 `1001` 起始自增，包含字段：`series_id` (关联系列 ID 外键), `name` (贴纸名), `image_url` (图片路径), `description` (描述), `sort_order` (系列内排序), `exchange_price` (自主兑换单价), `is_active` (是否启用)。

#### Scenario: 自动建表和初始化自带贴纸
- **WHEN** 服务端服务启动且数据库不存在贴纸系列或贴纸配置时
- **THEN** 服务端自动创建 `sticker_series` 和 `sticker_configs` 表
- **AND** 自动插入默认系列 `101: 3D恐龙`，并将已有的 11 张恐龙贴纸（ID 1001~1011）归入该系列下，将其默认 `exchange_price` 初始化为 `20` 能量，默认 `sort_order` 依次排序

### Requirement: 贴纸系列与嵌套配置查询 API
服务端应当（SHALL）提供 API 路由 `/api/stickers/config` 供客户端拉取配置，输出格式必须（MUST）按系列进行嵌套，包含每个系列旗下的贴纸列表，均按排序字段进行升序排列。

#### Scenario: 客户端拉取嵌套贴纸配置
- **WHEN** 客户端访问 `GET /api/stickers/config` 接口时
- **THEN** 服务端返回当前启用的贴纸系列列表，且每个系列中包含其包含的已启用贴纸的列表，包含名称、图片、描述和 `exchange_price`

### Requirement: 服务端强校验贴纸兑换交易 API
系统必须（MUST）在服务端控制和强校验贴纸兑换，以确保游戏资产和能量账户的最终安全，严禁客户端自主生成贴纸库存或在余额不足时强制兑换。
1. 提供接口 `POST /api/stickers/exchange`。
2. 服务端必须（MUST）在数据库事务中运行，校验当前用户的 `egg_energy` 是否大于或等于请求兑换贴纸的 `exchange_price`。
3. 若余额不足，必须（MUST）中止事务并返回 `400 Bad Request` 和错误详情。
4. 若余额充足，服务端必须（MUST）将用户的 `egg_energy` 扣减该单价，并在 `sticker_inventory` 中将对应贴纸 ID 的库存数量累加 1。

#### Scenario: 用户蛋能量充足成功兑换贴纸
- **WHEN** 登录的用户发送 `POST /api/stickers/exchange` 请求，参数包含已启用的贴纸 ID `1001`
- **THEN** 服务端在事务中查询用户 egg_energy 余额为 50，大于三角龙贴纸的单价 20
- **AND** 扣减用户 egg_energy 至 30，增加其 sticker_inventory 中对应 1001 的数量 1，提交事务并返回最新资产

#### Scenario: 用户蛋能量不足拒绝兑换贴纸
- **WHEN** 登录的用户发送 `POST /api/stickers/exchange` 请求兑换贴纸 ID `1001`
- **THEN** 服务端查询用户 egg_energy 余额为 10，小于贴纸单价 20
- **AND** 拒绝兑换并回滚，返回 HTTP 状态码 400

### Requirement: 管理员上传与网页辅助裁剪功能
系统应当（SHALL）为管理员提供贴纸系列及贴纸上传功能，且在贴纸上传的 Web 页面中必须（MUST）集成 Cropper.js 或 Canvas 工具提供 1:1 正方形辅助裁剪，生成高宽为 256x256 像素、透明背景的 PNG 标准格式贴纸图片。
1. 提供管理员 API `POST /api/admin/stickers/series` 新增贴纸分类。
2. 提供管理员 API `POST /api/admin/stickers/upload` 上传贴纸图片并存储到 `static/uploads/stickers/` 目录中，在数据库中写入相应的贴纸配置。

#### Scenario: 管理员在后台上传贴纸并成功保存
- **WHEN** 管理员在页面端裁剪完毕并触发上传请求至 `POST /api/admin/stickers/upload`
- **THEN** 后端接收图片、进行验证，将图片以标准化 PNG 格式写入静态资源文件夹，并自动递增插入新贴纸配置记录（如 ID 从 2001 起始）

### Requirement: 服务端计算写日记蛋能量加分规则
系统必须（MUST）在服务端对日记的蛋能量积分获取进行自动计算与强校验，以防止客户端本地作弊。
1. **写日记加分规则**：对于新保存的日记（UUID 在数据库中不存在的新记录），系统必须（MUST）为孩子的基础蛋能量 `egg_energy` 增加 10。
2. **多媒体额外加分规则**：如果该篇新写的日记中检测到存在多媒体附件（包括图片、视频、音频三种类型的 Attachment 关联记录），系统必须（MUST）额外为其累加 20 蛋能量（即总共加 30 分）。
3. **修改与删除不计分**：日记被修改（版本升级）或被逻辑删除（`is_deleted = True`）时，系统绝对不能（MUST NOT）对用户的蛋能量进行任何增加或扣减。

#### Scenario: 孩子同步一篇包含照片的新日记
- **WHEN** 孩子在客户端成功保存并向 `/api/logs/sync` 提交了一篇包含一张图片的全新日记
- **THEN** 后端数据库判定该日记 UUID 为新记录，自动为该孩子增加基础分 10
- **AND** 检测到该日记关联了图片附件，额外累加 20 分（共计累加 30 分）并更新 users 表的 `egg_energy` 字段

#### Scenario: 孩子编辑修改一篇已有日记
- **WHEN** 孩子保存并同步修改了一篇已经保存在服务端的历史日记
- **THEN** 服务端更新该日记的更新时间戳和内容，但用户的 `egg_energy` 蛋能量保持不变

### Requirement: Android 端美团外卖布局与在线兑换重构
Android 端贴纸管理及点选模块必须（MUST）进行重构，并与服务端 API 进行及时的网络交互。
1. **菜单入口与独立兑换页**：Android 主界面侧边栏或主菜单中必须（MUST）新增“兑换贴纸”入口。点击跳转到一个独立的兑换页面（`StickerExchangeActivity`）。该页面布局也必须（MUST）复用美团外卖点餐式两栏联动布局。
2. **双端显示当前蛋能量**：Web 端（主页导航与贴纸页） and Android 端（主页个人信息、日记编辑手账栏、独立的兑换贴纸页面）的显著位置，都必须（MUST）动态且直观地显示当前登录用户的蛋能量值。
3. **点选与在线兑换**：点选界面必须（MUST）采用两栏式联动列表（美团外卖点单布局），左侧是贴纸系列列表，右侧是当前系列下的贴纸列表。贴纸兑换时，客户端必须（MUST）保持连接网络并向 `/api/stickers/exchange` 发送兑换申请，获取服务端成功的响应后，才能更新本地的蛋能量资产与贴纸数量，严禁支持离线自主划扣和兑换。
4. **日记编辑与摆放**：在日记编辑中，贴纸添加上限必须（MUST）控制在 12 张以内，已添加的贴纸支持在手账画布上通过拖拽手势调整其坐标位置，并与日记主体一并保存。

#### Scenario: 客户端从主菜单打开独立兑换页并显示资产
- **WHEN** 孩子在 Android 端点击主菜单中的“兑换贴纸”项
- **THEN** 界面打开 `StickerExchangeActivity`，左侧为贴纸分类，右侧网格展示贴纸，顶部清晰且醒目地渲染“蛋能量：{当前能量值}”
- **AND** 孩子点击库存为 0 的贴纸，可以进行在线兑换

#### Scenario: 客户端选中 0 库存贴纸进行在线兑换
- **WHEN** 孩子在 Android 端贴纸网格中点击一只库存为 0 的贴纸
- **THEN** 客户端弹出兑换弹窗，用户确认后发起网络请求至 `POST /api/stickers/exchange`
- **AND** 接收到服务端兑换成功的最新资产后，扣减本地界面蛋能量显示，增加贴纸库存数，并自动将该贴纸贴在日记画布中

### Requirement: Android 客户端蛋能量计分与说明话术对齐
Android 客户端在保存日记、主页显示蛋能量面板（账户余额及今日、本周、上周、本月新增能量明细）以及问号按钮玩法说明弹窗时，必须（MUST）统一且严格采用与服务端一致的计分规则（普通日记加 10 分，有多媒体附件的加 30 分，无多媒体附件不单独区分悄悄话能量）。

#### Scenario: Android 端保存日记加分
- **WHEN** 用户在 Android 客户端保存一篇全新日记且不含多媒体附件时
- **THEN** 本地及云端增加的蛋能量必须为 10 点

#### Scenario: Android 端保存多媒体日记加分
- **WHEN** 用户在 Android 客户端保存一篇全新日记且包含图片、视频或音频等多媒体附件时
- **THEN** 本地及云端增加的蛋能量必须为 30 点

#### Scenario: Android 端主页玩法说明展示
- **WHEN** 用户点击 Android 主页蛋能量面板的问号按钮时
- **THEN** 弹窗中展示的日常记录能量说明为 10 点，缤纷印记（多媒体）能量说明为 30 点，且不显示已废弃的悄悄话能量说明

### Requirement: 蛋能量兑换及玩法说明文案对齐
Android 主页蛋能量面板中所有关于蛋能量和贴纸玩法的说明文案，必须（MUST）明确说明蛋能量是作为兑换贴纸的代币使用，绝对不能（MUST NOT）再包含“满 100% 破壳”、“等级孵化”或“随机召唤野生恐龙”的相关话术。

#### Scenario: 玩法说明弹窗内容
- **WHEN** 用户点击 Android 主页蛋能量面板的问号按钮时
- **THEN** 弹窗中对于能量作用的说明必须描述为“可在【兑换贴纸】页面兑换各种手账贴纸”，而不是破壳召唤恐龙

### Requirement: 移除蛋能量满 100% 自动赠送贴纸规则
Android 客户端必须（MUST）移除在保存日记时因蛋能量增幅跨越 100 整数倍而自动随机赠送贴纸的逻辑。所有的贴纸获取，除了初始赠送，必须（MUST）统一且只能通过蛋能量手动在兑换页面进行兑换。

#### Scenario: 日记保存时不再赠送贴纸
- **WHEN** 用户保存一篇日记，无论其蛋能量余额累加后是否跨越 100 整数倍
- **THEN** 系统均不得自动扣划或增送任何随机贴纸，本地 `stickerInventory` 保持不变

### Requirement: 蛋能量兑换及玩法说明文案对齐
Android 主页恐龙蛋面板中所有关于蛋能量和贴纸玩法的说明文案，必须（MUST）明确说明蛋能量是作为兑换贴纸的代币使用，绝对不能（MUST NOT）再包含“满 100% 破壳”或“随机召唤野生恐龙”的相关话术。

#### Scenario: 玩法说明弹窗内容
- **WHEN** 用户点击 Android 主页恐龙蛋面板的问号按钮时
- **THEN** 弹窗中对于能量作用的说明必须描述为"可在【兑换贴纸】页面兑换各种手账贴纸"，而不是破壳召唤恐龙

## ADDED Requirements

### Requirement: 管理员上传与网页辅助裁剪功能
系统应当（SHALL）为管理员提供贴纸系列及贴纸上传功能，且在贴纸上传的 Web 页面中必须（MUST）集成 Cropper.js 或 Canvas 工具提供 1:1 正方形辅助裁剪，生成高宽为 256x256 像素、透明背景的 PNG 标准格式贴纸图片。
1. 提供管理员 API `POST /api/admin/stickers/series` 新增贴纸分类。
2. 提供管理员 API `POST /api/admin/stickers/upload` 上传贴纸图片并存储到 `static/uploads/stickers/series_{series_id}/` 目录中，在数据库中写入相应的贴纸配置。

#### Scenario: 管理员在后台上传贴纸并成功保存
- **WHEN** 管理员在页面端裁剪完毕并触发上传请求至 `POST /api/admin/stickers/upload`
- **THEN** 后端接收图片、进行验证，将图片以标准化 PNG 格式写入 `series_{series_id}/` 静态资源子文件夹，并自动写入包含子路径的静态 URL `image_url`

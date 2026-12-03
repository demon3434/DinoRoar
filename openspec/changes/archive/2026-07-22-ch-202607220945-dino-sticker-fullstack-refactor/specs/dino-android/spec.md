## ADDED Requirements

### Requirement: Android 本地 Room 贴纸数据库与统一托底渲染
Android 客户端必须（MUST）建立本地 Room `stickers` 和 `sticker_series` 数据库表，并在启动或同步时从服务端拉取贴纸元数据写入本地数据库，作为客户端贴纸的单一事实源。客户端必须（MUST）在 `res/drawable` 目录保存标准的 256x256 像素 Logo 托底图片 `sticker_fallback_logo.png`。客户端绝对禁止（MUST NOT）在代码中使用硬编码的贴纸 ID 减 1000 转换或静态映射补丁；日记卡片与详情页展示贴纸时必须（MUST）统一查询本地 Room 数据库，当图片加载失败、路径损坏或离线无缓存时，统一显示 `sticker_fallback_logo` 托底图片，绝对禁止（MUST NOT）退化显示为三角龙。

#### Scenario: 从服务端同步贴纸数据至 Room 本地库
- **WHEN** 客户端首次登录或触发同步，调用 `GET /api/v1/stickers/config` 成功时
- **THEN** 客户端将返回的全量贴纸系列与贴纸配置解析写入 Room `stickers` 与 `sticker_series` 本地数据库表

#### Scenario: 从 Room 数据库渲染日记贴纸与错误 Logo 托底
- **WHEN** 客户端渲染日记中的贴纸标签 `[sticker:ID:X,Y]` 时
- **THEN** 客户端查询本地 Room 数据库获取 `image_url` 进行图片渲染
- **AND** 若图片加载异常或离线无缓存，统一显示 256x256 的 `sticker_fallback_logo.png` 托底图片

### Requirement: 编辑日记离线拦截与气泡 Toast
Android 客户端必须（MUST）在编辑日记页面中对“🎨 装饰我的手账贴纸”按钮增加网络连通性校验。当处于无网状态时，客户端必须（MUST）阻止跳转至贴纸选择页，并在屏幕上弹出手账气泡 Toast，告知用户离线无法获取贴纸数量的原因。

#### Scenario: 离线点击装饰手账贴纸按钮
- **WHEN** 用户在断网状态下点击编辑日记页面的“🎨 装饰我的手账贴纸”按钮时
- **THEN** 客户端拦截跳转操作，并在屏幕中央展示 Toast 气泡：“🌐 当前处于离线状态，无法获取贴纸持有数量，暂不支持添加贴纸”

### Requirement: 贴纸商店离线 Room 渲染与置灰展示
Android 客户端必须（MUST）在离线状态下打开贴纸商店（`StickerExchangeActivity`）时，直接读取本地 Room 数据库展示全量贴纸系列与贴纸列表，禁止（MUST NOT）出现白屏；离线状态下所有贴纸图片必须（MUST）叠加单色灰度滤镜（置灰），并禁用兑换与购物车交互。

#### Scenario: 离线打开贴纸商店并显示置灰贴纸
- **WHEN** 用户在无网状态下打开贴纸商店页面时
- **THEN** 客户端从 Room 数据库查询并渲染贴纸系列与列表，所有贴纸图片应用灰度滤镜显示为灰色，且兑换按钮呈禁用状态

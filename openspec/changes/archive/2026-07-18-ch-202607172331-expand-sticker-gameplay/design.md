## Context

DinoRoar 是一款支持离线日记的童趣手账应用。在原本的贴纸与能量同步机制中，虽然用户的 `sticker_inventory` 和 `egg_energy` 存储在服务端的 `users` 表里，但此前服务端采用全量覆写接口 `POST /api/stickers/inventory` 由客户端任意上传覆盖。这容易在多设备登录、时序冲突及防篡改方面留下隐患。

为了将贴纸玩法从单一的“随机奖励”拓展到“多系列、明码标价、自主兑换”，同时遵循“数字 ID 主键解耦”、“零转换直传”等规范，我们需要重构系统的数据模型，并将与资产交易（即贴纸兑换）相关的逻辑完全收归服务端强校验控制。

## Goals / Non-Goals

### Goals
- 建立符合工业化标准的关系数据库物理表结构，使用独立的自增整数主键存储贴纸系列（`sticker_series`）和贴纸配置（`sticker_configs`）。
- 服务端提供强校验的贴纸交易接口，在事务中直接控制扣分（蛋能量）与加贴纸，废弃客户端盲目覆盖覆盖的同步 API。
- 管理员后台提供上传与辅助裁剪（标准 256x256 透明 PNG）的前后端交互流程。
- Android 客户端重构点选交互，替换为类似于美团外卖点单布局的两栏式联动列表，实现在线兑换及连续添加（上限 6 张）控制。

### Non-Goals
- 不涉及除日记编辑外的其他手账背景/卡片的游戏化拓展。
- 写日记本身的离线编辑主线功能不受影响。

## Decisions

### 1. 数据库物理模型与初始化迁移 (Decision #1)
为遵循自增整数主键和解耦原则，贴纸系列与贴纸配置物理表定义如下：

#### `sticker_series`（贴纸系列表）
- `id`: Integer, 主键, 自增（从 `101` 开始）。
- `name`: VARCHAR(100), 不能为空。
- `sort_order`: Integer, 默认 `0`。
- `is_active`: Boolean, 默认 `True`。

#### `sticker_configs`（贴纸配置表）
- `id`: Integer, 主键, 自增（从 `1001` 开始）。
- `series_id`: Integer, 外键关联 `sticker_series.id`。
- `name`: VARCHAR(100), 不能为空。
- `image_url`: VARCHAR(255), 存放绝对/相对路径（如 `/static/uploads/stickers/xxx.png`）。
- `description`: VARCHAR(255)。
- `exchange_price`: Integer, 默认 `20`。
- `sort_order`: Integer, 默认 `0`。
- `is_active`: Boolean, 默认 `True`。

> **数据迁移**：系统启动时，若检测到系列表为空，自动插入默认系列 `101: 3D恐龙`。并将已有的 `1001` 至 `1011` 的贴纸升级，绑定外键 `series_id = 101`，其默认兑换单价设为 `20`。

### 2. 服务端强校验控制交易逻辑 (Decision #2)
- **拉取配置 API (`GET /api/stickers/config`)**：
  整合输出按系列嵌套的树形 JSON 结构，让 Android 客户端和网页端能够一次性拿到全量的“分类-贴纸列表”并进行渲染，避免多次零散请求。
- **贴纸在线兑换交易 API (`POST /api/stickers/exchange`)**：
  - 接口参数：`{"sticker_id": int}`
  - 服务端开启数据库事务：
    1. 查询当前用户的 `egg_energy` 和目标贴纸配置的 `exchange_price`。
    2. 如果 `egg_energy < exchange_price`，中止事务，返回 `400 Bad Request`，提示“蛋能量不足，兑换失败”。
    3. 如果余额充足，扣除用户的蛋能量，并解析用户当前的 `sticker_inventory`（格式如 `"1001:3,1002:1"`），找到对应的贴纸 ID 将数量自增 1（若不存在则初始化为 1）。重新序列化后写回 `users` 表的 `sticker_inventory` 列。
    4. 提交事务，返回更新后的资产 `{"sticker_inventory": "...", "egg_energy": ...}`。

### 3. 服务端计算蛋能量加分规则 (Decision #3)
写日记主线支持离线，但在同步日记时，蛋能量的累加完全收归服务端处理，严禁客户端单方面上传累加。
在服务端的 `/api/logs/sync` 同步处理中：
- 当遍历同步上报的日志数据时，若判定日记的 `uuid` 不在数据库中（为新创建的日志），触发积分累加。
- **基础加分**：用户 `egg_energy` 基础累加 10。
- **额外加分**：在此同步逻辑中，检查与该新写日志关联的附件列表。若该日志包含多媒体附件（图片、视频、音频），则给用户的 `egg_energy` 额外增加 20（总计共加 30 分）。
- 日记的修改、删除操作不进行任何积分调整。
- 该积分逻辑全部在服务端的同步事务中进行，彻底解决了客户端本地篡改、利用离线缓存刷分的问题。

### 4. 双端蛋能量信息渲染 (Decision #4)
- **Android 客户端**：
  - 在主页侧边栏、日记编辑手账栏，以及独立的“兑换贴纸”页面顶部，展示可爱的蛋能量小图标，并在其侧面渲染当前登录用户的蛋能量值（数据通过 `GET /api/stickers/inventory` 获得）。
- **Web 网页端**：
  - 在日记时光机顶部面板及贴纸预览画廊页面，以“🥚 蛋能量: {energy}”的样式进行动态呈现，增强孩子写日记的成就反馈。

### 5. 网页端标准化裁剪组件集成 (Decision #5)
- 管理后台导入页面通过 CDN 引入 `Cropper.js` 脚本。
- 初始化配置：
  ```javascript
  const cropper = new Cropper(imageElement, {
      aspectRatio: 1, // 约束 1:1
      viewMode: 1,
      background: true
  });
  ```
- 上传前在前端处理图片：
  ```javascript
  // 强行渲染为 256x256 大小的 Canvas
  const canvas = cropper.getCroppedCanvas({
      width: 256,
      height: 256
  });
  // 转换为透明 PNG 的 Blob 数据流
  canvas.toBlob((blob) => {
      const formData = new FormData();
      formData.append('file', blob, 'sticker.png');
      formData.append('series_id', seriesId);
      formData.append('name', stickerName);
      formData.append('exchange_price', exchangePrice);
      // 发送 POST /api/admin/stickers/upload
  }, 'image/png');
  ```

### 6. Android 客户端联动布局与在线运行策略 (Decision #6)
- **离线与在线的边界**：写日记核心流程为离线，但**贴纸兑换**附加玩法必须连网。
- **独立兑换页面与入口**：
  - 客户端主界面或侧边栏新增“兑换贴纸”菜单入口，点击跳转到独立的 `StickerExchangeActivity`。
  - 该 Activity 复用美团外卖点餐式两栏联动布局。左侧 RecyclerView 显示贴纸分类（`StickerSeries`），右侧显示对应的贴纸及兑换操作按钮。
- **交易处理与点选**：
  - 在日记编辑手账画布上点击“+添加贴纸”也可以调起此布局进行点选。
  - 点击库存大于 0 的贴纸，直接扣减界面临时显示数，并加入返回队列。
  - 点击库存为 0 的贴纸，若当前能量值足够，弹出兑换 Dialog。点击确定后，调用 `DinoApiService.exchangeSticker(stickerId)` 进行在线兑换。成功后扣减屏幕上显示的蛋能量，增加当前贴纸的可使用库存数，使其变亮可用。若无网络或服务端返回失败，给出错误吐司并不扣减。
  - **摆放**：返回日记编辑页后，依然可以在自定义手账 View（`StickerCanvasView`）上进行拖拽重新摆放坐标。

### 7. Android 端贴纸商店与我的贴纸 UI 细节修正 (Decision #7)
- **删除能量蛋计数与标题换行**：在主导航 `MainScreen.kt` 的 TopAppBar `actions` 块中，删除贴纸商店页面特有的 `eggEnergy` 计数显示。在 `TopAppBar` 的标题 `Text` 控件中，强制添加 `maxLines = 1` 与 `overflow = TextOverflow.Ellipsis` 属性，阻止标题换行覆盖菜单按钮或分类栏。
- **角标位置平移**：用 `Box` 容器包裹 `Card`。将红底白字的库存角标对齐到该外层 `Box` 的 `Alignment.TopEnd`，并配合 `.offset(x = 4.dp, y = (-4).dp)` 外漂显示。由于角标不再绑定于小尺寸的图片 Box 内，可彻底避免遮挡恐龙或人物图案头部。此设计同步应用于 `StickerExchangeActivity.kt` 与 `StickerPickerActivity.kt`。
- **卡片 Y 方向变矮**：将贴纸卡片的内部 padding 缩窄为 `horizontal = 8.dp, vertical = 4.dp`，减少贴纸名称与单价 `Text` 之间的 Spacing，以此使圆角矩形卡片更为紧凑。

### 8. Android 端贴纸图片加载与拖拽 Bug 修正 (Decision #8)
- **日记编辑与详情页的贴纸图片纠偏**：
  - 在 `LogCreateScreen.kt` 中引入 `stickerCacheMap` 状态，在 `LaunchedEffect` 中解析本地 `securePrefs.stickerConfigCache`，并异步请求 `/api/stickers/config` 刷新。
  - 在渲染贴纸时，优先根据 `sticker.dinoId` 从 Map 中查出其正确的 `image_url`。
  - 对于默认贴纸文件名（如 `mood_xxx.png`），通过 `getStickerLocalResource` 取得本地 Drawable ID。对于自定义网络贴纸，使用 `serverBaseUrl + image_url` 通过 Coil 动态加载。若未命中或离线，则以 ID 的心情配置作为兜底。
  - 在 `LogDetailScreen.kt` 中，修复 `finalUrl` 拼接逻辑。如果 `image_url` 是文件名形式且 `getStickerLocalResource` 不为空，则直接使用本地资源 ID；若未命中则通过 `serverBaseUrl` 进行网络加载。
  - 在 `LogCreateScreen.kt` 中，将 `legacyToIdMap` 修正为映射到 `1001`~`1011` 的自增整数，并在日记加载解析贴纸序列时将 Legacy Key 直接转换存储为 Numeric ID。
- **拖拽松手与页面滑动事件冲突修复**：
  - 触发“自动松手”的根因在于 `pointerInput(sticker)` 绑定的 key 是可变对象。当在 `onDrag` 回调中通过 `stickers[index] = ...` 改变其属性时，父级 recomposition 会导致 `pointerInput` 键值发生改变，重构手势检测器从而强制中断拖动事件。
  - **解决方案**：将 `pointerInput` 的 key 改为 `sticker.id` (UUID 字符串，不会随坐标变化)，并同步将 `remember(sticker)` 改为 `remember(sticker.id)`。由于 key 保持恒定，拖动过程极其连贯顺滑。
  - 配合 nestedScroll Connection 在 Box 画布上“吃掉”所有 Drag 滚动量，双重保障拦截父级 Column 垂直滚动劫持。

### 9. 服务端种子数据与存量数据自愈洗涤 (Decision #9)
- 修改 `main.py` 的数据库启动自愈机制：不采用单纯的 `first()` 判断，而是依次轮询检查 11 种默认自带贴纸（ID `1001`~`1011`）。
- 若某贴纸不存在，则直接插入。若已存在，则强行将其名称重命名为去掉“贴纸”后缀的规范名（如“三角龙”、“翼手龙”），并更新 `series_id=101`, `exchange_price=20`。
- 如此不论本地或远程环境存量数据为何，均能保证服务启动后贴纸清单名称完全干净。

## Risks / Trade-offs

- **[Risk: 无网络时的兑换失败]** 
  - **Mitigation**: 客户端在没有网络时将兑换按钮置灰，或在点击时进行网络检查，提醒“贴纸兑换需要连接网络哦”。离线时，用户虽然不能进行自主兑换，但仍能自由使用和拖拽已拥有的贴纸。这在保留主线离线体验的同时保证了资产账本的安全。
- **[Risk: 频繁兑换的并发网络拥堵]** 
  - **Mitigation**: 在 Android 端交易按钮加入防重击控制（Debounce 0.5s），并在请求期间展示加载态，防止产生重复扣除或重复提交事务。

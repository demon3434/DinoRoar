# 0003-Android 三层数据存储隔离与公共素材接入标准

本架构决策文档（ADR）旨在为 DinoRoar 建立长期稳定的 **Android 客户端本地存储分级规范与公共素材接入标准**，彻底根治切换服务器环境（如生产环境 ↔ 测试环境）和同服切换账号时的跨环境 ID 错位、隐私残留与数据交叉污染问题，同时确保未来新增**背景音乐商城、页面装饰商城、字体包**等公共素材功能时不依赖人工记忆即可天然安全隔离。

---

## 1. 核心理念：规范分 3 级，轻量清理一锅端兜底

为同时兼顾“大体积公共素材免重复下载”与“日常开发即便遗忘清理规则也绝不污染”的双重目标，本标准确立以下核心原则：

- **规范对外分 3 级（L1 / L2 / L3）**：为所有本地资产、缓存文件与未来新增的公共素材商城确立清晰的生命周期边界。
- **轻量持久化默认全清（Fail-Closed 一锅端）**：Room 本地数据库所有表与会话首选项分区（`dinoroar_session_plain_prefs` 业务明文区 + `dinoroar_session_secret_prefs` 敏感加密区）在体量上均极轻量（几十 KB），在任何退登、换号、断连或切服场景下**一律整库/整区全清**，不维护按表区分的清理白名单；重登后 0.2s 内自动从服务端拉取权威最新配置，从机制上消除“加新表/加新字段忘记写清理代码”的隐患。
- **磁盘大文件严格物理 3 分区**：大体积公共素材缓存（如未来背景音乐音频包、装饰动画包）才真正按 L1 / L2 / L3 分目录存放，实现同服换号免重下、换服整目录端掉、L1 离线语音模型与设备诊断黑匣子永不误删。

---

## 2. 架构决策

### 决策点 1：三层数据归属标准与 10 秒判定树

所有 Android 本地持久化与缓存数据统一按生命周期划分为以下三级：

| 层级 | 名称与定位 | 包含内容示例 | 退登 / 同服换号 | 换服 / 断连 | 同服切内外网 |
| :--- | :--- | :--- | :---: | :---: | :---: |
| **L1** | **设备级共享资产** | `filesDir/stt_models/` 离线 STT 语音模型、`filesDir/logs/` 环形诊断黑匣子（512KB 上限）、`dinoroar_device_plain_prefs`（全局服务器地址配置、STT 引擎开关偏好） | **100% 保留** | **100% 保留**（仅中断进行中的旧服模型下载） | **保留** |
| **L2** | **服务器公共素材大文件** | `cacheDir/server_scoped/` 下按公共素材类型隔离的物理大文件（如未来背景音乐 `.mp3`、动态装饰包、Coil 公共图片缓存） | **保留**（同服跨号复用免重下） | **整目录彻底删除** | **保留** |
| **L3** | **账号会话与业务数据** | Room 整个数据库（全表）、`dinoroar_session_plain_prefs`（用户名/锚点/背包/蛋能量/贴纸配置缓存/主题）与 `dinoroar_session_secret_prefs`（仅 `jwt_token` 与 `lock_pattern_*`）、`cacheDir/user_scoped/` 隐私媒体及根目录兜底文件、ExoPlayer `dino_media_cache`、页面 ViewModel | **一锅端全清** | **一锅端全清** | **保留**（401 超时先保数据，仅异号/异服重登时全清） |

#### 10 秒定级判定树（开发者/AI 快速定级）

```
新增一项本地数据/缓存文件时，按顺序问 3 个问题：

1. 它是否完全不依赖任何服务器数据，也不包含任何账号信息？（如纯离线端侧模型权重、全局服务器地址、脱敏诊断黑匣子）
   ├── 是 ──▶ L1 设备级（仅允许进入 filesDir/stt_models/、filesDir/logs/ 或 dinoroar_device_plain_prefs 白名单）
   └── 否 ──▶ 进入第 2 问

2. 它是否为跨账号共享、带有服务端自增整型 ID 的「大体积公共素材物理文件」（音频/动画/装饰包等）？
   ├── 是 ──▶ L2 服务器公共素材（物理文件放入 cacheDir/server_scoped/<asset_type>/，同服换号保留，换服整删；
   │          注意：对应的元数据表依然放 Room、个人持有背包依然放 dinoroar_session_plain_prefs，随 L3 一锅端全清！）
   └── 否 ──▶ 进入第 3 问

3. 其它一切业务表、键值状态、用户隐私媒体（照片/视频/录音）、页面状态
   └── 全归为 L3 会话临时区（入 Room / dinoroar_session_plain_prefs（敏感鉴权/锁屏归 secret_prefs）/ cacheDir/user_scoped/ / 导航 ViewModel），
       任何退登、换号、换服均由底座统一一锅端全清，无需手写额外清理逻辑。
```

---

### 决策点 2：各存储介质的物理隔离与防遗忘底线

1. **Room 数据库（统一 `database.clearAllTables()` 全清）**：
   - 不区分 L2/L3 删表白名单，退登、换号、断连、切服均在挂起事务中直接执行 `database.clearAllTables()`。
   - 未来向 `DinoDatabase` 新增任何 `@Entity`（如音乐曲库表、装饰配置表、日记音乐关联表），无需修改清理协调器即可自动获得完整的跨号/跨服隔离。
2. **`SecurePrefs` 方案 A 物理三分区（异步预热与 Keystore 看门狗降级）**：
   - **`dinoroar_device_plain_prefs`（L1 严格白名单 · 明文 `MODE_PRIVATE`）**：仅允许存放全局共享的服务器地址（`server_url` / `intranet_url` / `extranet_url`，**设备级共享，不按用户名后缀拆分**）、STT 引擎开关/选型偏好及迁移版本号（`v2`）。消除冷启动主线程 Keystore 阻塞；严格受单元测试白名单门禁保护，禁止写入业务或账号数据。
   - **`dinoroar_session_plain_prefs`（L3 非敏感业务区 · 明文 `MODE_PRIVATE`）**：存放当前账号与归属锚点（`current_username`、`cached_anchor_username`、`active_server_id`、`cached_anchor_server_id`）、贴纸/画布背包、蛋能量、贴纸映射缓存、主题及所有未来新商城非敏感资产键值；高频键配合内存镜像与异步持久化消除锁竞争。
   - **`dinoroar_session_secret_prefs`（L3 敏感凭据加密区 · `SecretPrefsVault`）**：**仅加密保存 `jwt_token` 与 `lock_pattern_*`**，在 `Application.onCreate()` 后台异步预热并挂载 **3 秒 Keystore 超时看门狗**及 `AEADBadTagException`/`KeyStoreException` 自愈重建；若损坏或超时则安全降级并置空敏感凭据引导重登，**严禁将 `jwt_token` 或 `lock_pattern_*` 写入明文区**。重置时 `clearSessionPrefs()` 同步原子清空 L3 明文与加密双区。
3. **磁盘目录物理三分区（`StorageDirs`）**：
   - **L1**：`StorageDirs.sttModelsDir(context)` → `filesDir/stt_models/`、`StorageDirs.logsDir(context)` → `filesDir/logs/`（256 KB × 2 环形黑匣子 `diag_current.log` ↔ `diag_prev.log`，重置管线严禁删除）。
   - **L2**：`StorageDirs.serverCacheDir(context)` → `cacheDir/server_scoped/`（仅在切换服务器或断开连接时整目录清空，同时清空 Coil 磁盘与内存缓存）。
   - **L3**：`StorageDirs.userMediaCacheDir(context)` → `cacheDir/user_scoped/`（退登、换号、切服均整目录清空，并兼容扫除历史版本散落在 `cacheDir` 根目录的 `CAP_*` / `REC_*` / `IMG_*` / `VID_*` / `*_image.png` / `*_video.mp4` / `*.m4a` 文件，以及安全清空 ExoPlayer `MediaCacheManager` 流媒体分片）。
4. **页面级 ViewModel 自动销毁**：
   - 主导航 `NavDisplay` 必须全局挂载 `rememberSaveableStateHolderNavEntryDecorator()` 与 `rememberViewModelStoreNavEntryDecorator()`。
   - 退出登录或切服清空 `backStack` 跳转回登录页时，系统自动销毁全部业务页面的 `ViewModelStore`，杜绝筛选器、签到态、流水列表或未保存日记草稿跨账号泄漏。
5. **自动化门禁测试**：
   - 通过 JUnit 单元测试守卫：`StorageIsolationGuardTest`（校验方案 A 三区物理隔离、`v1→v2` 无损幂等迁移、`SecretPrefsVault` 超时/损坏降级、`dinoroar_device_plain_prefs` 白名单与重置不删 `filesDir/stt_models/` 和 `filesDir/logs/`）、`DiagnosticFileStoreTest`（256 KB 轮转与崩溃同步落盘）、`SessionResetCoordinatorTest`（校验原子重置步骤与同步代际拦截）、`NetworkAndLoginIsolationTest`（校验双轨 `server_id`、拓扑去重与冷却防风暴、协程取消联动、容灾降级与 401 锚点守卫）以及 `SyncPipelineAndReactiveCacheTest`（校验响应式状态流、画布路径覆写、全量替换与临时路人对账）。

---

### 决策点 3：未来新增公共素材模块标准化接入清单（Checklist）

今后在手账商城体系下扩展新素材（如**背景音乐商城、页面装饰商城、字体包、印章包**）时，双端必须按以下标准落地：

#### 后端规范（延续 [ADR-0002](./0002-promotion-campaign-and-discount-system.md)）
1. **独立整型主键号段**：严格遵循“主键 ID 数字规范”与业务表解耦原则，为新领域物理表分配独立起始号段（接续既有的 `1001` 贴纸、`3001` 画布套、`4001` 画布实例、`5001` 促销、`6001` 规则、`7001` 统一商品，后续新素材物理表建议从 **`8001`** 起步递增）。
2. **统一资源与商品挂载**：静态资源统一存放于 `/static/uploads/<asset_type>/series_<id>/...`，价格、上下架与促销计算统一挂载到 `shop_items`，兑换走统一在线强事务结算并直传数字 ID 写入对应用户持有字段。

#### Android 端规范
1. **配置同步原子全量替换**：新素材配置表（如曲库、装饰清单）写入 Room 时，必须在单个 `database.withTransaction` 内执行 `dao.deleteAll(); dao.insertOrUpdateAll(...)`，严禁只增不删，以免服务端下架或重建 ID 后本地残留幽灵编号。
2. **接入主同步管线与单条日志校准**：配置与持有清单同步必须注册进 `SyncManager` 主同步流程；当单篇日记/详情携带最新资源路径下发时，若与本地同编号缓存的路径不一致必须覆盖校准。
3. **响应式域名与映射订阅**：界面拼接 `/static/...` 完整地址时必须订阅 `SecurePrefs.serverUrlFlow`（以及对应的配置映射流），严禁在 ViewModel 或 Composable 初始化时 `remember { serverUrl }` 固化旧地址，且严禁在 UI 中局部重复 `SecurePrefs(context)` 构造。
4. **大文件与个人背包落位**：大体积公共素材文件缓存落入 `StorageDirs.serverCacheDir(context)` 下独立子目录（L2）；用户已购背包、选用状态与本地关联表落入 Room 与 `dinoroar_session_plain_prefs`（L3，仅 `jwt_token`/`lock_pattern_*` 进 `SecretPrefsVault`）。

---

### 决策点 4：服务器实例指纹（`server_id`）与会话边界守卫

1. **独立于业务数据库的指纹文件**：后端优先读取环境变量 `SERVER_INSTANCE_ID`，否则在 `data_dir/.server_instance_id` 自动持久化 UUIDv4，并通过 `GET /api/health` 返回 `server_id`。**严禁写入 `dinoroar.db`**，确保使用脚本将生产数据库文件拷贝至测试机时，两台机器仍拥有互不相同的 `server_id`。
2. **JWT 防跨服穿透**：登录签发 JWT 时写入 `iss = server_id`；接口鉴权发现令牌带有 `iss` 且与本机 `server_id` 不符时立即拒绝并返回 `HTTP 401 Unauthorized`（对不含 `iss` 的存量旧令牌保持兼容放行）。
3. **内外网双轨一致性与切服仲裁**：
   - 保存服务器地址时并发探测内外网 `/api/health`，若两端均可达但 `server_id` 不同则拦截保存，彻底杜绝“内网改新服、外网留旧服”引发的自动回切横跳；
   - `NetworkRouteManager` 测线与 `AuthInterceptor` 容灾降级仅允许在同 `server_id` 端点间切换；
   - 保存或重登发现目标 `(server_id, username)` 与本地当前会话锚点不一致时，必须先经全维度未同步统计（活跃未同步日记 + 本地待删日记 + 未同步附件 + 未同步人物与分类）防丢弹窗确认，再由 `SessionResetCoordinator` 拦截后台同步代际号并执行原子清理。


## Why

经全链路代码审计发现，当前 DinoRoar 客户端与服务端缺乏对“服务器实例边界”与“用户会话边界”的隔离机制，存在两类高危数据污染与隐私泄露隐患：

1. **切换服务器（如从 194 切换至 186）导致 ID 错位与跨服数据污染**：手机端将“修改服务器配置地址”等同于同库线路切换，直接保留全部 Room 12 张表、`SecurePrefs` 全局/同名账号资产缓存、内存单例（`StickerConfigCache`）、ViewModel 中静态绑定的 `serverBaseUrl` 与 `stickerConfigMap` 以及磁盘缓存文件；同时服务端默认共享相同的 `secret_key` 且仅凭 `username` 验签，使得旧服务器的 JWT 可直接在新服务器上鉴权通过并静默触发双向同步；外加贴纸/画布自增整型 ID 跨服不一致、主同步管线未纳入画布同步、`DiaryLogSyncer` 命中旧 `canvasInstanceId` 时丢弃新服务器 `imageUrl`、以及内外网仅改一侧时自适应路由可能悄悄回切旧服，最终造成贴纸/画布张冠李戴及跨服写入污染。
2. **同服切换账号（A → B）引发内存态继承与跨号串库**：`NavDisplay` 未挂载 `ViewModelStoreNavEntryDecorator`，导致所有业务 ViewModel 存活于 Activity 作用域跨账号复用（向新账号泄露签到状态、筛选条件、能量账本与未保存日记草稿）；401 令牌过期重登不校验账号归属变化，直接改写 `username` 导致 Room 全量残留且 `userId = ''` 记录与无 `userId` 字段的 `log_canvases` 归属新号；异步 `clearAllData()` 与进行中的同步存在写入竞态；登出前未同步检测漏检待删日记、待传附件及未同步人物分类；隐私媒体文件滞留 `cacheDir`。
3. **长远防遗忘与设备资产保护诉求**：既要确保纯设备级离线资产（如 `filesDir/stt_models/` 已下载的 STT 离线语音模型）在退出登录、换号与切服时 **100% 保留**，又要确立“规范分 3 级 + Room/Prefs 默认一锅端全清 + 磁盘大文件物理 3 分区”机制，确保未来扩展“背景音乐商城”“页面装饰商城”等公共素材功能时即使忘记清理规则也绝不污染（长期标准已在 `docs/adr/0003-android-storage-tier-and-public-asset-standard.md` 与 `.agents/AGENTS.md` 前置定稿）。

## What Changes

- **服务端实例指纹（`server_id`）与 JWT 跨服防穿透**：
  - 在后端新增独立于业务数据库 `dinoroar.db` 的服务器实例指纹生成与解析逻辑（优先读取 `SERVER_INSTANCE_ID` 环境变量，未配置时自动生成并持久化至 `data_dir/.server_instance_id`，确保即使使用脚本直接拷贝 194 数据库文件至 186 也不会撞车），并在 `GET /api/health` 返回 `server_id`。
  - 在 JWT 签发时写入 `iss = server_id`，在 `get_current_user` / `get_optional_current_user` 验签时若存在 `iss` 且与当前 `server_id` 不一致则直接拒绝（返回 401），同时向下兼容不带 `iss` 的历史 Token 平滑过渡。
- **Android 三层存储规范与“一锅端全清”防遗忘底座（L1 设备永久区 / L2 公共素材大文件 / L3 会话临时区）**：
  - 将 `SecurePrefs` 物理拆分为**双分区**（L1 设备永久区 `dinoroar_device_prefs`，严格白名单仅存全局共享的服务器地址配置与 STT 引擎偏好；L3 会话临时区 `dinoroar_session_prefs`，存放 Token、账号与会话锚点、背包、蛋能量、贴纸映射缓存等全部业务/会话键值），并提供老版本 `dinoroar_secure_prefs` 一次性幂等无损迁移。
  - 将本地存储目录按 **L1 / L2 / L3** 物理三分（`StorageDirs`）：L1 `filesDir/stt_models/`（永不清）、L2 `cacheDir/server_scoped/`（公共素材大文件，同服换号复用、换服/断连整删）、L3 `cacheDir/user_scoped/`（隐私媒体，所有重置全删，并兜底清扫历史散落于 `cacheDir` 根目录的临时附件）。
  - Room 数据库在退登、换号、断连与切服重置时统一执行 **Fail-Closed 整库全清（`database.clearAllTables()`）**，不维护按表区分的删表白名单，彻底杜绝未来新增数据表时漏清；配套自动化单元测试 `StorageIsolationGuardTest` 守卫 `dinoroar_device_prefs` 白名单边界与 `filesDir/stt_models/` 零误删。
- **原子化 `SessionResetCoordinator` 与全链路切服/切号守卫**：
  - 扩展 `DataRepository` 全维度未同步数据统计（涵盖未同步日记、待同步删除日记、待上传/待删除附件、未同步人物与分类），并在登出、断开连接、主动切服与 401 换号前统一展示明细防丢警告。
  - 新增 `SessionResetCoordinator`，按序执行“取消 WorkManager → 停止并等待 `SyncManager.cancelAndAwaitIdle()` 且递增 `sessionGeneration` 代际令牌丢弃在途脏响应 → 挂起 `await` 全清 Room 与 `dinoroar_session_prefs` + `StickerConfigCache.clear()` → 清理 `user_scoped/`（切服/断连时一并清 `server_scoped/`）与根目录散落隐私文件、`MediaCacheManager` 流媒体缓存与 Coil 缓存 → 按需中断进行中的 STT 模型下载（绝不删已落盘模型）”。
  - 为 `NavDisplay` 挂载 `rememberSaveableStateHolderNavEntryDecorator()` 与 `rememberViewModelStoreNavEntryDecorator()`，确保退出登录/换号/切服清栈时所有业务 ViewModel 自动销毁重建。
  - 改造 `SettingsServerSection`、`NetworkRouteManager`、`AuthInterceptor` 与 `LoginScreen`：保存服务器地址时探测并校验内外网双轨 `server_id` 一致性（禁止混填异服地址），发现 `server_id` 变更时先提示未同步数据并走 `SessionResetCoordinator` 彻底重置后重登；路由探测与容灾降级仅在同 `server_id` 通道间切换；401 弹窗跳转登录时锁定并比对本地 `(cachedServerId, cachedUsername)` 锚点，同服同号重登零清理保离线日记，异号或异服则警告后原子清理。
- **单服同步与响应式缓存缺口修补及规范对齐**：
  - 将 `SecurePrefs.serverUrl`、`stickerConfigCache` 暴露为 `StateFlow`，消除 `MainScreenViewModel`、`DiaryListTab`、`LogDetailViewModel`、`LogCreateScreen`（同步改用 Hilt 注入单例）等页面静态绑定旧域名与旧贴纸映射的问题。
  - 将画布配置与库存同步纳入 `SyncManager` 主同步管线；修复 `DiaryLogSyncer` 在本地已存在同 `canvasInstanceId` 时忽略新服务器 `canvas_image_url` 的缺陷；将 `StickerAssetSyncer` 与 `syncDinoConfig()` 改为单事务全量替换；修复 `RelationshipSyncer` 漏处理 `isTemporary = 1` 临时路人的同步对账缺陷。
  - 同步输出中文对接文档 `docs/android/服务器指纹与会话隔离对接文档.md`，并在收尾阶段复核已前置定稿的 `docs/adr/0003-android-storage-tier-and-public-asset-standard.md` 与 `.agents/AGENTS.md`。

## Capabilities

### New Capabilities

- `android-storage-layer-isolation`: 定义 Android 端三层存储规范（L1 设备永久区 / L2 公共素材大文件 / L3 会话临时区）、STT 离线模型绝对保留、`SecurePrefs` 双分区无损迁移、Room 与会话分区 Fail-Closed 一锅端全清及设备白名单单测门禁、`NavDisplay` 路由级 ViewModel 自动销毁、响应式服务器地址与贴纸配置流，以及画布/贴纸/恐龙/临时路人全量对账刷新能力。

### Modified Capabilities

- `dino-backend`: 扩展 `/api/health` 接口返回独立于 SQLite 数据库文件的服务器实例指纹 `server_id`，并在 JWT 签发与校验中增加基于 `iss` 的跨服防穿透验证（向下兼容历史无 `iss` Token）。
- `android-offline-data-guard`: 扩展退出/切服/换号前的全维度未同步数据检查（涵盖待删日记、待传附件、未同步人物与分类），新增原子化 `SessionResetCoordinator` 与同步代际令牌防止清库与后台同步竞态，并将强拦截与隔离守卫覆盖至主动切服与 401 异号/异服重登场景。
- `android-session-recovery`: 明确 401 会话过期重登时对原会话 `(cachedServerId, cachedUsername)` 归属锚点的比对机制（同服同号重登保留离线数据，换号或换服前必须警告并原子清空前序账号/环境数据），并确保登出或切换会话时通过导航作用域自动销毁全部页面 ViewModel。
- `android-network-adaptive-routing`: 增加内外网双地址的 `server_id` 一致性校验，阻断仅修改单侧地址时的混配提交与运行期自动降级/测线过程中的异服幽灵回切；同时将服务器地址配置从按账号后缀隔离调整为设备级全局共享配置。

## Impact

- **Backend（`backend/app/`）**：涉及 `config.py`、`main.py`、`auth.py`、`routers/auth.py`，新增 `services/server_identity.py`，以及 `.env.example` 与后端 pytest 单测；现有 REST 接口路径保持不变，`/api/health` 新增非破坏性字段 `server_id`。
- **Android（`android/app/src/main/java/com/example/dinoroar/` & `src/test/`）**：涉及 `data/local/`、`data/repository/`、`data/sync/`、`network/`、`di/`、`ui/auth/`、`ui/settings/`、`ui/main/`、`ui/diary/`、`Navigation.kt`、`NavigationRouteEntries.kt`；**完整保留** `filesDir/stt_models/` 已下载离线 STT 模型；兼容老版本 `dinoroar_secure_prefs` 与本地已有 Room 数据无损平滑升级。
- **Docs & Rules（`docs/` & `.agents/`）**：已前置定稿 `docs/adr/0003-android-storage-tier-and-public-asset-standard.md` 与 `.agents/AGENTS.md` 三层隔离约定；实施阶段补充输出 `docs/android/服务器指纹与会话隔离对接文档.md`。

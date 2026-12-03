## 1. 后端：数据模型与数据库

- [x] 1.1 在 `backend/app/models.py` 中新增 `DinoConfig` SQLAlchemy 模型（字段：id, legacy_key, name, mood_label, mood_tip, image_url, mood_score, sort_order, is_active）
- [x] 1.2 在 `backend/app/models.py` 中修改 `Log.mood_dino`（VARCHAR）为 `Log.mood_dino_id`（INTEGER），添加指向 `dino_config.id` 的外键关系
- [x] 1.3 在 `backend/app/schemas.py` 中新增 `DinoConfigResponse` Pydantic Schema；修改 `LogResponse` 中对应字段
- [x] 1.4 在 `backend/app/database.py` 或 `main.py` 中确保应用启动时自动创建 `dino_config` 表（`Base.metadata.create_all`）

## 2. 后端：数据迁移脚本

- [x] 2.1 编写 `backend/migrate_mood_dino.py` 迁移脚本：插入 11 条初始恐龙配置记录到 `dino_config` 表（含 legacy_key、name、mood_label 等所有字段）
- [x] 2.2 脚本在 `logs` 表新增 `mood_dino_id` 整型列
- [x] 2.3 脚本根据 `legacy_key = logs.mood_dino` 批量 UPDATE，将所有历史日记的心情字段从字符串转换为对应的 `dino_id` 整型值（兼容全部历史旧字符串，包括 `Parasaurolophus`、`T-Rex` 等已废弃键）
- [x] 2.4 脚本验证迁移结果：打印转换成功/失败数量，失败时回滚并输出错误详情
- [x] 2.5 将旧列 `mood_dino` 重命名为 `mood_dino_legacy`（SQLite 实现：新建表 + 数据拷贝 + 改名，因 SQLite 不支持列重命名）

## 3. 后端：恐龙配置 API

- [x] 3.1 新建 `backend/app/routers/dino_config.py`，实现 `GET /api/dino/config` 接口，按 `sort_order` 升序返回所有 `is_active=True` 的恐龙配置列表
- [x] 3.2 在 `backend/app/main.py` 中注册 `dino_config` 路由
- [x] 3.3 修改 `backend/app/routers/logs.py` 中的 `mood_dino` 过滤逻辑，使其接受整型 `mood_dino_id` 参数（同时保留对旧字符串参数的向后兼容转换）
- [x] 3.4 修改 `backend/app/routers/logs.py` 中日记同步上传接口（`sync`）：接收客户端上传的字符串时，自动查询 `dino_config.legacy_key` 转换为整型写入（向后兼容旧版 Android 客户端）

## 4. 后端：部署与迁移执行

- [x] 4.1 在测试环境（本地）运行 `migrate_mood_dino.py`，验证 11 条 dino_config 初始数据正确插入、所有现有 logs 记录转换成功
- [x] 4.2 运行 `deploy.py` 将新版后端代码部署到生产服务器（192.168.7.186）
- [x] 4.3 通过 SSH 在生产服务器上运行 `python migrate_mood_dino.py`，完成生产数据库迁移
- [x] 4.4 访问 `GET /api/dino/config` 验证接口返回 11 条恐龙配置数据

## 5. Android：本地数据库升级

- [x] 5.1 新建 `DinoConfigEntity.kt`（Room `@Entity`，字段对应 `dino_config` 表）
- [x] 5.2 新建 `DinoConfigDao.kt`（Room `@Dao`，含 `getAll()` 和 `upsert(list)` 方法）
- [x] 5.3 修改 `AppDatabase.kt`：版本号从 N 升级到 N+1，新增 `DinoConfigEntity` 到 entities 列表，编写 `Migration(N, N+1)` 对象（在 `logs` 表新增 `mood_dino_id` INTEGER 列；新增 `dino_config` 本地缓存表）
- [x] 5.4 修改 `LogEntity.kt`：新增 `moodDinoId: Int?` 字段（允许为空以兼容离线模式下尚未同步的旧记录），保留 `moodDino: String` 旧字段作为离线 fallback
- [x] 5.5 修改 `LogDao.kt`：相关查询方法支持 `moodDinoId` 过滤

## 6. Android：网络层与同步

- [x] 6.1 在 `backend/app/schemas.py` 对应位置或 Android 端新建 `DinoConfigDto.kt`（对应 `/api/dino/config` 的响应体数据类）
- [x] 6.2 在 `ApiService.kt` 中新增 `getDinoConfig()` suspend 方法（`GET /api/dino/config`）
- [x] 6.3 在 `DataRepository.kt` 中新增 `syncDinoConfig()` 方法：调用 API 并将结果 upsert 到本地 `dino_config` 表
- [x] 6.4 在 `DataRepository.kt` 中新增 `getAllDinoConfigs()` 方法：从 Room 中查询全量配置供 UI 使用
- [x] 6.5 在 `SyncManager.kt` 中在登录成功和应用联网时触发 `syncDinoConfig()`

## 7. Android：UI 层重构（移除硬编码 Map）

- [x] 7.1 修改 `Components.kt`：删除 `getDinoResource()`、`getDinoName()`、`getMoodScore()` 中的硬编码 when 映射；改为接收 `DinoConfigEntity` 参数动态渲染
- [x] 7.2 修改 `MainScreen.kt`：心情筛选底部弹窗的恐龙列表改为从 Room 动态查询 `getAllDinoConfigs()` 渲染；日记卡片的恐龙图标和名称改为通过 `moodDinoId` JOIN 查询 `dino_config` 本地表获取
- [x] 7.3 修改 `LogCreateScreen.kt`：心情选择页的 `dinos` 列表改为从 Room 动态查询；贴纸库存键由恐龙字符串改为 `dino_id` 整型字符串表示；`selectedMoodDinoId` 从 Int 类型记录
- [x] 7.4 修改 `LogDetailScreen.kt`：恐龙图标和名称从 `moodDinoId` JOIN 本地 `dino_config` 表渲染
- [x] 7.5 修改 `LogCreateViewModel.kt`：`setupSession` 中加载编辑日记时，优先读取 `moodDinoId`；旧字符串 `moodDino` 在 Room 无法匹配时通过 `legacy_key` 本地查询降级兼容

## 8. Web 端：动态配置化重构

- [x] 8.1 在 `diary.js` 中新增 `async function fetchDinoConfig()` 函数：调用 `GET /api/dino/config`，返回内存中的 `dinoMap`（key=id）、`dinoImgMap`（key=id）、`moodTipMap`（key=id）
- [x] 8.2 在 `diary.js` 的 `initDiaryPage()` 中等待 `fetchDinoConfig()` 完成后再渲染日记列表；将硬编码的 `dinoMap`/`dinoImgMap` 删除
- [x] 8.3 修改 `diary.html` 心情下拉筛选框：改为 JS 动态生成 `<option>` 标签（根据 `fetchDinoConfig()` 的结果 `sort_order` 升序填充）
- [x] 8.4 在 `diary_detail.js` 中新增 `fetchDinoConfig()` 函数（同上），在 `initDetailPage()` 中等待拉取后再渲染；删除硬编码 `dinoMap`/`dinoImgMap`/`moodTipMap`
- [x] 8.5 在 `overview.js` 中新增 `fetchDinoConfig()` 函数，在 `initOverviewPage()` 等待拉取后再渲染；删除硬编码 `dinoMap`/`dinoImgMap`
- [x] 8.6 为所有 Web 页面 JS 中的 `fetchDinoConfig()` 添加 fallback：若 API 调用失败，使用内置的最小静态 Map（只包含 id→name 映射）降级，避免白屏

## 9. 验证与测试

- [x] 9.1 在 Android 模拟器上安装带有 Room Migration 的新版 APK，确认日记列表的恐龙图标、名称渲染正确（覆盖旧日记 + 新日记）
- [x] 9.2 测试 Android 离线模式：关闭网络后打开 App，确认心情选择页、日记列表、详情页均正常渲染（使用本地缓存）
- [x] 9.3 在浏览器中打开日记列表页、日记详情页、看板总览页，确认所有恐龙名称和图片均正确显示（无白屏、无 undefined）
- [x] 9.4 验证 Web 端心情筛选下拉框是否动态填充了 11 种恐龙
- [x] 9.5 运行最终 `./gradlew assembleRelease` 确认 Release 包编译通过，无任何编译错误

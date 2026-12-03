## Why

当前双端（Android / Web）通过在代码层硬编码恐龙英文 ID 字符串（如 `"Parasaurolophus"`）到中文名称、图片文件名、心情分数等的映射关系，每次进行恐龙替换或新增时，都需要同步修改 Android Kotlin 代码、Web JavaScript 代码，并重新发版。由于没有统一的服务端配置字典，历史数据还需要在双端维护额外的向后兼容重定向映射，极易引发双端不一致的 Bug。现在引入服务端统一的恐龙配置主表，彻底解耦"恐龙展现元数据"与"日记事务数据"。

## What Changes

- **新增** `dino_config` 恐龙配置主表（服务端数据库），存储所有心情恐龙的名称、图片路径、心情分值、排序权重等属性。
- **新增** `/api/dino/config` 服务端接口，供双端拉取最新的恐龙配置字典。
- **修改** `logs` 表的 `mood_dino` 字段：从存储英文字符串 ID 改为存储 `dino_config` 表的整型主键 `dino_id`（**BREAKING**：需要数据迁移脚本）。
- **修改** Android 端：新增 `DinoConfigEntity` Room 本地缓存表；启动时拉取并缓存配置；移除所有硬编码的恐龙 Map；使用 Room 本地查询渲染 UI。
- **修改** Web 端：所有页面（日记列表、日记详情、看板总览）在初始化时请求 `/api/dino/config` 动态构建展示 Map；移除 `diary.js`、`diary_detail.js`、`overview.js` 中全部硬编码的 `dinoMap`、`dinoImgMap`、`moodTipMap`。
- **新增** 数据迁移脚本：将现有 `logs.mood_dino` 字符串值批量映射更新为对应的 `dino_id` 整型值。

## Capabilities

### New Capabilities

- `dino-config-api`：服务端恐龙配置 REST API，支持查询全量配置列表和按 ID 查询单条记录，用于双端动态拉取展示数据。
- `android-dino-config-cache`：Android 端的本地 Room 数据库恐龙配置缓存层，含同步机制，支持离线使用。

### Modified Capabilities

- `diary-log`：日记记录的心情字段类型从字符串更改为整型外键（`dino_id`），涉及数据模型、同步协议的 Breaking 变更。
- `mood-selection-ui`：双端的心情选择界面改为从动态配置中渲染，不再依赖硬编码数组。

## Impact

- **后端**：`models.py`（新增 `DinoConfig` 模型、修改 `Log.mood_dino` 字段类型）、`schemas.py`（更新相关 Pydantic 模型）、`routers/logs.py`（修改查询过滤逻辑）、新增 `routers/dino_config.py`、数据迁移 SQL 脚本。
- **Android**：`DinoConfigEntity.kt`（新 Room 实体）、`AppDatabase.kt`（数据库版本升级 + Migration）、`DataRepository.kt`（新增拉取和查询恐龙配置方法）、`Components.kt` / `MainScreen.kt` / `LogCreateScreen.kt` / `LogDetailScreen.kt`（移除硬编码 Map，改用 Room 动态查询）。
- **Web**：`diary.js`、`diary_detail.js`、`overview.js`（移除 `dinoMap` / `dinoImgMap` / `moodTipMap` 硬编码，改为动态 API 拉取后渲染）、`diary.html`（心情下拉筛选框改为动态生成）。
 

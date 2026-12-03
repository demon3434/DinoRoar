# android-dino-config-cache Specification

## ADDED Requirements

### Requirement: 离线恐龙配置 Room 缓存与自动同步
Android 客户端必须（MUST）建立本地 Room 缓存表 `dino_config`，并在应用启动及登录成功后，通过后台异步拉取最新的配置进行 upsert 更新。

#### Scenario: 联网自动同步恐龙配置
- **WHEN** 应用启动或用户登录成功，且网络可用时
- **THEN** 客户端调用 `/api/dino/config` 并将结果 upsert 保存到本地 `dino_config` 表中

#### Scenario: 离线从 Room 获取恐龙配置
- **WHEN** 应用处于无网状态且需要渲染心情或贴纸列表时
- **THEN** 客户端直接从本地 Room 数据库中读取缓存的恐龙配置进行渲染

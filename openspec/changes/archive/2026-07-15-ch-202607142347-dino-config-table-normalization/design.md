## Context

当前 DinoRoar 双端（Android + Web）将心情恐龙的所有展现属性（名称、图片路径、情绪分值、鼓励语）以硬编码 Map 的形式分别写在 Kotlin（Components.kt / MainScreen.kt 等）和 JavaScript（diary.js / diary_detail.js / overview.js）中。数据库的 `logs.mood_dino` 字段以英文字符串 Key 存储（如 `"Spinosaurus"`）。本次设计将把这一映射关系从代码层迁移到数据库配置层，并通过 REST API 统一分发。

## Goals / Non-Goals

**Goals:**
- 在服务端新增 `dino_config` 恐龙配置表，作为所有恐龙元数据的唯一来源（Single Source of Truth）。
- 将 `logs.mood_dino` 字段类型从 `VARCHAR`（英文 ID 字符串）改为 `INTEGER`（`dino_config.id` 外键）。
- 提供 `/api/dino/config` 接口，返回完整的恐龙配置列表。
- Android 端建立本地 Room 缓存表，支持离线读写；Web 端在页面初始化时动态拉取配置构建 Map。
- 提供一次性数据迁移脚本，将历史 `logs.mood_dino` 字符串值批量转换为对应 `dino_id`。

**Non-Goals:**
- 不涉及恐龙图片本身的迁移（图片文件仍存于 `/static/images/dinosaurs/` 目录，image_url 字段仅存文件名）。
- 不实现后台管理 UI（管理员通过直接操作数据库或 SQL 脚本管理恐龙配置）。
- 不修改语音识别（STT）或附件（Attachment）相关逻辑。

## Decisions

### 决策 1：主键使用自增整型 ID，而非字符串 Slug

**选择**：`dino_config.id` 使用自增整型 `INTEGER PRIMARY KEY AUTOINCREMENT`。

**理由**：
- 与 `logs.mood_dino_id`（外键）的整型匹配效率最优。
- 彻底摒弃了字符串 Key 在大小写和拼写上的歧义风险。
- 替换恐龙品种时仅更新该行数据（name, image_url），外键关联的历史日记无需变动。

**备选方案**：使用字符串 Slug（如 `"spinosaurus"`）→ 放弃，因为 Slug 修改时同样需要迁移历史数据，且牺牲了整型索引的性能优势。

### 决策 2：Android 本地 Room 缓存表 + 启动时同步

**选择**：Android 新增 `DinoConfigEntity` Room 实体表，在 `SyncManager` 中加入 `syncDinoConfig()` 方法，在账号登录成功后和应用启动联网时触发同步。

**理由**：
- Android 支持离线写日记模式，必须在无网状态下也能渲染所有心情图标和名称。
- 相比每次打开日记都发起网络请求，本地缓存极大降低了延迟和流量消耗。
- Room 的 `@ForeignKey` 关联使 `LogEntity.moodDinoId` 类型安全地外键关联到 `DinoConfigEntity.id`。

### 决策 3：Web 端在每个页面 JS 初始化时拉取配置（内存 Map）

**选择**：Web 端不引入本地 localStorage 缓存，直接在每个页面 JS 的 `init()` 函数调用 `/api/dino/config` 并在内存中构建 `dinoMap`。

**理由**：
- Web 是在线访问，无需离线支持，网络请求本身足够快。
- 避免 localStorage 缓存带来的版本不一致和手动失效管理问题。
- 实现最简单，可在配置变更后刷新页面即时生效。

### 决策 4：数据迁移策略（一次性脚本）

**选择**：提供一个 Python 迁移脚本 `migrate_mood_dino.py`，在部署新版本后执行一次，执行步骤：
1. 在 `dino_config` 表中插入 11 条初始恐龙配置记录。
2. 新增 `logs.mood_dino_id` INTEGER 列（允许为空）。
3. 根据字符串值的映射关系 `UPDATE logs SET mood_dino_id = (SELECT id FROM dino_config WHERE legacy_key = logs.mood_dino)`。
4. 验证全部转换成功后，将 `mood_dino` 旧列改名为 `mood_dino_legacy`（保留备份）。

**回滚策略**：因旧列被保留为 `mood_dino_legacy`，若出现问题可将外键切换回字符串字段并重启旧版本。

## Risks / Trade-offs

| 风险 | 缓解措施 |
| :--- | :--- |
| Android Room Migration 失败导致用户数据库损坏 | 设备端执行 Migration 前先备份数据库到缓存目录；提供 fallback 降级逻辑（Migration 失败时清空 dino_config 缓存表，重新触发同步） |
| 数据迁移脚本执行期间服务暂时不可用 | 迁移在维护窗口内执行；脚本支持断点续跑（幂等设计） |
| Android 旧版本（未升级的 APK）与新 API 不兼容 | 服务端保持同步接口向后兼容：旧端仍可上传字符串，服务端在 ingest 时自动查询 `dino_config` 转换为 `dino_id` |
| 拉取 `/api/dino/config` 失败时 Web 页面白屏 | 接口失败时降级使用内置的静态 fallback 映射（保留现有 `dinoMap` 作为 emergency fallback） |

## Migration Plan

1. **准备阶段**：编写并测试 `migrate_mood_dino.py` 迁移脚本，在测试环境的数据库副本上执行验证。
2. **部署新版本**：使用 `deploy.py` 将包含新 `DinoConfig` 模型和 `/api/dino/config` 接口的后端推送到生产服务器。
3. **执行迁移脚本**：在服务器上（或通过 SSH 远程）运行 `python migrate_mood_dino.py`，完成数据字段从字符串到整型的转换。
4. **推送 Android 更新**：发布包含 Room Migration V(n→n+1) 的新版 APK，用户安装后自动升级本地数据库并同步恐龙配置。
5. **验证**：检查 Web 端和 Android 端所有日记列表、详情页的恐龙图标和名称是否正确渲染。

## Open Questions

- 是否需要 `dino_config` 表的后台管理界面（Admin UI），还是直接用 SQL 管理足够？
- `mood_score` 的具体分值范围和业务权重如何定义（例如 1=最低心情，10=最高心情）？
- 图片资源是否要迁移到 CDN（如 OSS），还是继续存储在服务器本地 `/static/` 目录？

## Data Schema

### `dino_config` 表结构

```sql
CREATE TABLE dino_config (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    legacy_key  VARCHAR(64) UNIQUE NOT NULL,  -- 向后兼容旧字符串 ID，如 "Spinosaurus"
    name        VARCHAR(64) NOT NULL,          -- 中文显示名，如 "细雨棘龙"
    mood_label  VARCHAR(32) NOT NULL,          -- 情绪标签，如 "😭 伤心"
    mood_tip    VARCHAR(256),                  -- 鼓励语
    image_url   VARCHAR(256) NOT NULL,         -- 图片文件名，如 "mood_spinosaurus.png"
    mood_score  INTEGER NOT NULL DEFAULT 5,    -- 情绪权重分值（1=最差 ~ 10=最好）
    sort_order  INTEGER NOT NULL DEFAULT 99,   -- UI 排序权重（越小越靠前）
    is_active   BOOLEAN NOT NULL DEFAULT 1     -- 是否启用（软删除/隐藏用）
);
```

### 11 种恐龙初始数据

| id | legacy_key | name | mood_label | mood_score | sort_order |
| :--- | :--- | :--- | :--- | :--- | :--- |
| 1 | `Triceratops` | 快乐三角龙 | 😊 开心 | 10 | 1 |
| 2 | `Pterodactyl_happy` | 冲天翼手龙 | 🤩 兴奋 | 9 | 2 |
| 3 | `T-Rex_proud` | 挺胸霸王龙 | 😎 得意 | 8 | 3 |
| 4 | `Brachiosaurus` | 大眼睛雷龙 | 🌟 期待 | 7 | 4 |
| 5 | `Stegosaurus` | 呆呆剑龙 | 😮 惊讶 | 6 | 5 |
| 6 | `Ankylosaurus` | 懒懒甲龙 | 😐 一般 | 5 | 6 |
| 7 | `Ankylosaurus_scared` | 缩壳甲龙 | 😰 紧张 | 4 | 7 |
| 8 | `Pachycephalosaurus` | 叹气肿头龙 | 🍃 遗憾 | 3 | 8 |
| 9 | `Parasaurolophus_regret` | 耷拉角副栉龙 | 😣 后悔 | 2 | 9 |
| 10 | `Spinosaurus` | 细雨棘龙 | 😭 伤心 | 2 | 10 |
| 11 | `Dilophosaurus` | 怒火双脊龙 | 😡 愤怒 | 1 | 11 |

### API 接口设计

```
GET /api/dino/config
Authorization: Bearer <token>

Response 200:
[
  {
    "id": 1,
    "legacy_key": "Triceratops",
    "name": "快乐三角龙",
    "mood_label": "😊 开心",
    "mood_tip": "快乐是会传染的，今天也要开心哦！",
    "image_url": "mood_triceratops.png",
    "mood_score": 10,
    "sort_order": 1
  },
  ...
]
```
 

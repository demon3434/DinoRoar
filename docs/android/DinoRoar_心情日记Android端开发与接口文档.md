# Android 端开发改造指南与最新接口文档

本文档旨在指导 Android 研发团队，如何将原有的“被批评日志”系统 DinoRoar 改造为以“心情与有趣事件记录为主”的心情日记软件，并新增关系人物库的同步和多人物关联引用。

---

## 一、 核心需求变更说明

1. **去“负面”化与十一档童趣心情**：
   - 彻底废除原有的“被批评火苗等级（fire_level）”、“自省责任评级（error_index）”以及“批评者（scolder）”字段。
   - 移除单一被批评的界面暗示，改为提供 11 档童趣心情点选：
     - **开心** (😊 `Triceratops` / 快乐三角龙): *"今天遇到了很棒的事，心里美滋滋的！"*
     - **兴奋** (🤩 `Pterodactyl` / 冲天翼手龙): *"太棒啦！我要起飞咯，整个人都兴奋起来了！"*
     - **得意** (😎 `T-Rex` / 挺胸霸王龙): *"哼哼，今天我超级棒，快给我竖个大拇指！"*
     - **期待** (🌟 `Brachiosaurus` / 大眼睛雷龙): *"好期待明天呀，真希望时间能过得快一点！"*
     - **惊讶** (😮 `Stegosaurus` / 呆呆剑龙): *"哇塞！真是太不可思议啦，惊掉下巴！"*
     - **一般** (😐 `Ankylosaurus` / 懒懒甲龙): *"平静轻松的一天，小恐龙也在打哈欠~"*
     - **紧张** (😰 `Ankylosaurus` / 缩壳甲龙): *"捏了一把汗，好想缩进安全壳里躲一下"*
     - **遗憾** (🍃 `Pterodactyl` / 叹气翼手龙): *"唉…真可惜，要是能再试一次就好了"*
     - **后悔** (😣 `Parasaurolophus` / 耷拉角副栉龙): *"如果当时我没有那么做，会不会更好呢…"*
     - **伤心** (😭 `Parasaurolophus` / 细雨副栉龙): *"心里下起小雨了，委屈得想掉眼泪"*
     - **愤怒** (😡 `T-Rex` / 喷火霸王龙): *"吼！气呼呼，小火山要爆发啦！"*
2. **极简日志表单录入**：
   - 彻底删除原有的“谁批评的”、“火苗等级”和“责任等级”评分等控件，不再需要复杂的动态展开折叠逻辑。
   - 写日志的界面统一精简为四步：心情选择、人物关联多选、经过/留言内容（文本/录音/多媒体）、悄悄话（原自省反思输入框）。
3. **关系人物管理与关联 (NEW)**：
   - 可以在本地和 Web 新建人物（属性包括：姓名、名字缩写、关系）。
   - 在写日记时，可以多选关联多个人物（多对多关联），支持通过人物筛选历史日志。
   - 通过关联的人物（例如：爸爸、妈妈、老师）和日记心情，即可自然代替并扩展原先“谁批评的我”的功能。
4. **日记编辑与更新追踪**：
   - 孩子可以编辑修改自己创建的日记，且在保存时自动生成并记录 `updated_at` 时间戳。

---

## 二、 Android 客户端程序改造方案

### 1. 数据库与 Room 实体改造

#### 1.1 修改日志实体 `LogEntity`
在 [LogEntity](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/data/local/Entities.kt#L7-L19) 中移除被批评相关字段，增加 `updatedAt` 字段，用于 LWW（最后写入胜出）同步逻辑：
```kotlin
@Entity(tableName = "logs")
data class LogEntity(
    @PrimaryKey val uuid: String,
    val incidentDate: String, 
    val moodDino: String,     // 存储代表不同心情的守护恐龙标识（十一档）
    val content: String,
    val ownThoughts: String?, // UI展示为“我的悄悄话”
    val createdAt: String,
    val updatedAt: String,    // [NEW] 新增修改时间戳 (ISO-8601 格式)
    val isDeleted: Boolean = false,
    val isSynced: Boolean = false
)
```

#### 1.2 新增人物实体 `PersonEntity`
在 [Entities.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/data/local/Entities.kt) 中创建关系人物表实体：
```kotlin
@Entity(tableName = "persons")
data class PersonEntity(
    @PrimaryKey val uuid: String,
    val name: String,
    val abbreviation: String,   // 快速拼音缩写 (例如: "XM" -> 小明)
    val relationship: String,   // 关系 (例如: 爸爸, 老师, 同桌)
    val createdAt: String,
    val isDeleted: Boolean = false,
    val isSynced: Boolean = false
)
```

#### 1.3 新增多对多联接实体 `LogPersonCrossRef`
通过交叉引用联接表建立 Log 与 Person 的多对多关系：
```kotlin
@Entity(
    tableName = "log_person_cross_ref",
    primaryKeys = ["logUuid", "personUuid"]
)
data class LogPersonCrossRef(
    val logUuid: String,
    val personUuid: String
)
```

#### 1.4 数据库 Migration
当修改现有 schema 后，需要在 [DinoDatabase.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/data/local/DinoDatabase.kt) 中更新数据库 version（例如由 `1` 升级为 `2`），并定义 Migration 脚本。由于 SQLite 不支持 DROP COLUMN，需要使用临时表方式：
```kotlin
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // 1. 重构 logs 表：创建 logs_new（移除 scolder, fireLevel, errorIndex 字段，新增 updatedAt 字段）
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS `logs_new` (
                `uuid` TEXT NOT NULL, 
                `incidentDate` TEXT NOT NULL, 
                `moodDino` TEXT NOT NULL, 
                `content` TEXT NOT NULL, 
                `ownThoughts` TEXT, 
                `createdAt` TEXT NOT NULL, 
                `updatedAt` TEXT NOT NULL DEFAULT '', 
                `isDeleted` INTEGER NOT NULL DEFAULT 0, 
                `isSynced` INTEGER NOT NULL DEFAULT 0, 
                PRIMARY KEY(`uuid`)
            )
        """)
        // 复制原有日志数据
        db.execSQL("""
            INSERT INTO logs_new (uuid, incidentDate, moodDino, content, ownThoughts, createdAt, isDeleted, isSynced)
            SELECT uuid, incidentDate, moodDino, content, ownThoughts, createdAt, isDeleted, isSynced FROM logs
        """)
        // 删除旧 logs 表并重命名新表
        db.execSQL("DROP TABLE logs")
        db.execSQL("ALTER TABLE logs_new RENAME TO logs")

        // 2. 创建 persons 人物表
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS `persons` (
                `uuid` TEXT NOT NULL, 
                `name` TEXT NOT NULL, 
                `abbreviation` TEXT NOT NULL, 
                `relationship` TEXT NOT NULL, 
                `createdAt` TEXT NOT NULL, 
                `isDeleted` INTEGER NOT NULL DEFAULT 0, 
                `isSynced` INTEGER NOT NULL DEFAULT 0, 
                PRIMARY KEY(`uuid`)
            )
        """)

        // 3. 创建多对多交叉联接表 log_person_cross_ref
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS `log_person_cross_ref` (
                `logUuid` TEXT NOT NULL, 
                `personUuid` TEXT NOT NULL, 
                PRIMARY KEY(`logUuid`, `personUuid`)
            )
        """)
    }
}
```

---

### 2. Room Daos 与 Repository 改造

在 [Daos.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/data/local/Daos.kt) 中扩充人物管理和关联关系的方法：
* **PersonDao**：实现 `insertPerson`、`getUnsyncedPersons`、`getAllPersons` 的查询与更新。
* **LogPersonDao**：
  * 支持插入关联关系：`insertLogPersonCrossRef`。
  * 根据日志 UUID 清除旧关联（用于日记编辑重新保存）：`deleteCrossRefsForLog(logUuid: String)`。
  * 根据日志 UUID 联合查询获取该日志关联的人物列表。
* **DataRepository**：对 UI 暴露人物的 Flow 数据流，实现日记编辑时的“事务性保存”（即先插入日志实体，再清除旧关联、插入新关联，最后将日志标记为未同步 `isSynced = false`）。

---

### 3. 同步机制 (SyncManager) 与冲突合并

同步需分为**两个阶段**执行，保障离线数据合并的健壮性：

#### 阶段一：同步人物库
客户端通过 `POST /api/persons/sync` 上报本地新增或修改的人物列表，并拉取云端的人物更改。使用本地 Room 的 upsert 更新本地。

#### 阶段二：同步日志库
客户端在调用 `POST /api/logs/sync` 发送 Payload 时：
* 每一个日志元素中必须附带该日志关联的人物 UUID 数组 `person_uuids`。
* 每一个日志元素中需携带更新时间戳 `updatedAt`。
* **合并冲突规则 (LWW)**：如果拉取到服务器端日志的 `updatedAt` 比本地更新，客户端直接覆盖本地并更新多对多关联关系；若本地较新，同步成功后更新状态为 `isSynced = true`。

---

### 4. Compose UI 视图改造

1. **在 [LogCreateScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt) 页面中**：
   - 增加心情类型状态：`var selectedMoodDino by remember { mutableStateOf("Triceratops") }`。包含全部十一档童趣心情点选卡片。
   - 移除原有的批评人打星控件，将界面简化为心情卡片、内容/录音、人物关联三大核心区块。
   - 增加关联人物选择栏，通过 Flow 加载人物列表，提供复选框（Checkboxes）多选关联；并提供“➕ 新建关系人物”小入口，点击弹窗即可输入“姓名缩写与关系”并立即入库。
   - 接收一个可选的 `editingLogUuid` 参数。如果传入，则代表**编辑模式**，反填已有字段和关联人员，点击保存时更新 `updatedAt` 时间戳并保存。
2. **在 [MainScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/MainScreen.kt) 页面中**：
   - 在卡片顶部增加人物筛选横向滚动条或下拉框，利用 `remember` 的选择状态在日志列表 LazyColumn 中仅过滤出关联了该人物的 `LogEntity` 记录。
   - 在卡片内部，若是开心/一般的心情，渲染时动态隐藏火苗与爪印图标，并用精美的浅色胶囊（Badge）展示其关联的人物列表。
   - 升级统计图表 [Components.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/Components.kt)，将折线图的数据源改为 11 档数值化心情（例如开心分值高，难过分值低），并提供温柔过渡的多彩色贝塞尔折线。

---

## 三、 最新网络同步接口规范

### 1. 人物数据双向同步
用于将客户端本地新建、删除的人物同步给服务器，并拉取最新的服务器人物列表。

* **接口路径**：`POST /api/persons/sync`
* **请求格式 (JSON)**：
```json
{
  "persons": [
    {
      "uuid": "p-901-ab-cd",
      "name": "小明",
      "abbreviation": "XM",
      "relationship": "同桌",
      "created_at": "2026-07-07T23:31:00Z"
    }
  ],
  "deleted_uuids": []
}
```
* **返回格式 (JSON / 200 OK)**：返回该用户在服务器数据库中全部活跃人物的列表。
```json
[
  {
    "uuid": "p-901-ab-cd",
    "name": "小明",
    "abbreviation": "XM",
    "relationship": "同桌",
    "created_at": "2026-07-07T23:31:00Z",
    "is_deleted": false
  }
]
```

---

### 2. 日记数据双向同步（已升级）
将客户端的新日志（或被编辑后的日志）同步至云端，并拉取最新日志数据（包含多对多人物关联，且剔除了批评火苗、自省评分及批评人字段）。

* **接口路径**：`POST /api/logs/sync`
* **请求格式 (JSON)**：
```json
{
  "logs": [
    {
      "uuid": "log-789-uv-wx",
      "incident_date": "2026-07-07T23:40:00Z",
      "mood_dino": "Triceratops",
      "content": "今天和同桌小明一起组装了恐龙积木，拼成了一个超酷的三角龙！",
      "own_thoughts": "这积木拼得太有成就感了！",
      "updated_at": "2026-07-07T23:42:00Z",
      "person_uuids": ["p-901-ab-cd"] 
    }
  ],
  "deleted_uuids": []
}
```
* **返回格式 (JSON / 200 OK)**：
```json
[
  {
    "id": 42,
    "user_id": 2,
    "uuid": "log-789-uv-wx",
    "incident_date": "2026-07-07T23:40:00Z",
    "mood_dino": "Triceratops",
    "content": "今天和同桌小明一起组装了恐龙积木，拼成了一个超酷的三角龙！",
    "own_thoughts": "这积木拼得太有成就感了！",
    "created_at": "2026-07-07T23:40:00Z",
    "updated_at": "2026-07-07T23:42:00Z",
    "is_deleted": false,
    "person_uuids": ["p-901-ab-cd"],
    "attachments": []
  }
]
```

---

## 四、 关于“接口状态/服务自检页面”

为了便于开发阶段和运维过程中实时监控所有 API 的健康度，系统当前支持以下两种接口状态展示与健康验证机制：

### 1. 服务端健康检查 API (200 响应)
后端自带一个轻量级的健康状态感知接口：
* **接口路径**：`GET /api/health`
* **响应值 (200 OK)**：
```json
{
  "status": "healthy",
  "app": "DinoRoar",
  "mdns_active": true,
  "advertised_address": "<your-server-ip>:8080"
}
```

### 2. API Swagger 交互式说明页面
后端启动后会自动编译和提供一套 **Swagger 交互式文档调试页**，支持一键发送 Mock 测试验证所有接口返回：
* **本地调试地址**：`http://localhost:8080/docs`
* **部署服务器地址**：`http://<your-server-ip>:8080/docs`

---

## 五、 Android 客户端 9 项具体重构任务清单 (TODO List)

为了顺利配合服务端的这一轮改造，Android 研发人员需要领用并逐步落实以下 **9 个核心重构开发任务**。完成每一项后可在下方勾选标记：

### 1. 数据库与本地数据存储改造
- [ ] **任务 1.1：升级 Room 实体声明与 Migration 迁移**
  - **工作内容**：
    1. 在 `Entities.kt` 中新建人物实体 `PersonEntity`（含 `uuid`, `name`, `abbreviation`, `relationship`, `createdAt`, `isDeleted`, `isSynced`）。
    2. 新建多对多联接交叉引用表 `LogPersonCrossRef`（包含 `logUuid` 和 `personUuid`）。
    3. 修改 `LogEntity` 实体类：**物理删除** `scolder`, `fireLevel`, `errorIndex` 三个字段，并**增加** `updatedAt` 修改时间戳字段。
    4. 升级数据库版本号（例如从 1 到 2），并在 `DinoDatabase.kt` 中编写 SQLite 版本升级脚本（使用临时表拷贝数据，抛弃 scolder 等老旧字段，并将 `updatedAt` 默认设为空字串）。
- [ ] **任务 1.2：扩充 Room Dao 数据库交互方法**
  - **工作内容**：
    1. 在 `Daos.kt` 中新增 `PersonDao` 接口，支持关系人的 upsert 增删改查。
    2. 扩展 `LogPersonDao`，支持根据日志 UUID 清除历史交叉引用、插入新交叉关联等操作，以供日记编辑重新保存。
- [ ] **任务 1.3：扩展网络 API 与 DataRepository 数据源层**
  - **工作内容**：
    1. 在 `DinoApiService.kt` 中增加人物同步接口 `POST /api/persons/sync`，并更新日志同步接口 `POST /api/logs/sync` 的 Retrofit 传输 Payload（移除 `scolder` 等字段，加上 `updatedAt` 和 `personUuids` 字段）。
    2. 扩展 `DataRepository.kt`：向界面暴露人物 Flow 数据流，实现日记编辑时的事务级保存。
- [ ] **任务 1.4：升级网络双向同步机制 (SyncManager)**
  - **工作内容**：
    1. 升级 `SyncManager.kt` 使其分为**两个阶段**执行同步：先请求人物同步接口，将云端新关系人物落库并上报本地新建人物；再执行日志同步，在同步日志中附加关联人物的 UUID 列表。
    2. 实现**最后写入胜出 (LWW)** 冲突合并算法：对比 `updatedAt` 字段，决定是用云端覆盖本地，还是本次上报成功后标记 `isSynced = true`。

### 2. UI 界面与交互体验改造
- [ ] **任务 2.1：升级 11 档童趣恐龙心情**
  - **工作内容**：
    1. 扩展 `LogCreateScreen.kt` 的心情选择选择栏，将其从原先的 5 档升级至 11 档恐龙卡通表情。
    2. 对齐表情包的资源图（😊 快乐三角龙、🤩 冲天翼手龙、😎 挺胸霸王龙、🌟 大眼睛雷龙、😮 呆呆剑龙、😐 懒懒甲龙、😰 缩壳甲龙、🍃 叹气翼手龙、😣 耷拉角副栉龙、😭 细雨副栉龙、😡 喷火霸王龙）。
- [ ] **任务 2.2：极简日记记录表单**
  - **工作内容**：
    1. 重构并精简 `LogCreateScreen.kt` 的表单设计，**彻底从 Compose 布局中删除**“谁批评的”、“家长怒气打星”和“自我责任打分”控件。
    2. 移除之前为了隐藏批评信息而编写的动态折叠和展开界面控件逻辑，简化表单结构。
- [ ] **任务 2.3：新增日记内关联人物多选与新建交互**
  - **工作内容**：
    1. 在 `LogCreateScreen.kt` 表单中增加“关联人物”横向滚动选择条，支持多选，并显示所选人的头像/姓名。
    2. 加入“➕ 新增人物”按钮，点击后弹出 Compose 简易 Dialog 弹窗，支持就地创建新人物并实时刷新表单的候选人列表。
- [ ] **任务 2.4：升级首页情绪天气折线图与勋章墙**
  - **工作内容**：
    1. 修改 `MainScreen.kt` 晴雨表逻辑：基于最近 5 篇日记的心情等级，折算均分并渲染对应的天气背景（如晴天、雷雨）。
    2. 升级心情走势贝塞尔折线图：以 1-5 心情分值（取代原先的火苗级）展示折线起伏。
- [ ] **任务 2.5：升级日记展示卡片与首页过滤条**
  - **工作内容**：
    1. 改造 `DiaryLogCard` 卡片，彻底物理移除火苗与狗爪图案，在卡片明显位置渲染当前日记关联的人员徽章（Badge）列表。
    2. 在主页时间线顶部增设“人物筛选快捷过滤条”，当孩子点击某个头像时，时间线列表瞬时过滤并只展现与该人物关联的日记。


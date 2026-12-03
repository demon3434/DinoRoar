## 1. 数据库与后端改造 (Database & Backend)

- [x] 1.1 改造数据库模型 Log，增加 updated_at 字段，并彻底物理删除 scolder, fire_level, error_index 等被批评专属字段；新建人物模型 Person（包含姓名、缩写、关系）与联接表 log_person_association 关系模型。
- [x] 1.2 升级 Pydantic 字段校验 LogBase、LogCreate、LogResponse（废弃并移除 scolder, fire_level, error_index 等字段），以及新增 Person 相关的 Schemas，支持携带新字段以及人物 UUID 列表。
- [x] 1.3 扩展日志同步接口 /api/logs/sync，在保存和拉取日志时同步关联人物的多对多映射关系以及 updated_at 时间戳（使用 LWW 后端时钟胜出逻辑）。
- [x] 1.4 新增人物同步接口 /api/persons/sync，支持按用户拉取和离线合并保存人物库列表。

## 2. Web 端网页改造 (Web Frontend)

- [x] 2.1 升级 dashboard.html 的心情起伏折线图（用 ChartJS 呈现数值化后的心情 1-5 走势）及勋章解锁规则（改为累计记录次数）。
- [x] 2.2 重构 dashboard.html 情绪晴雨表，改为基于最近 5 篇日记的心情分布状态（开心占多则天晴，愤怒/委屈占多则雷雨）折算天气状态。
- [x] 2.3 在 dashboard.html 日志卡片中展示关联人物，并彻底物理移除页面中历史遗留的“批评者”、“火苗指数”及“我的责任”等 UI 控件。
- [x] 2.4 在页面顶部新增人物筛选下拉框，供用户选择特定人物以动态过滤日志；并添加“新建关系人物”的图形交互弹窗。

## 3. Android 本地数据存储与同步改造 (Android Database & Repository)

- [ ] 3.1 升级 Android 本地 Room 数据库，增加 PersonEntity、LogPersonCrossRef，且在 LogEntity 中移除 scolder, fireLevel, errorIndex 并增加 updatedAt 字段（编写数据库 Migration 版本升级脚本）。
- [ ] 3.2 升级 Room Dao 增删改查方法，增加获取某篇日记关联人物、获取/修改人物、级联删除关联关系等操作。
- [ ] 3.3 升级本地 DataRepository 与网络 Retrofit API 定义，新增 Person 接口的定义，支持双向同步。
- [ ] 3.4 升级 SyncManager，先进行人物列表的同步，再执行日志库的同步，在同步日志中附加关联人物的 UUID 列表并同步处理 updatedAt 时间。

## 4. Android Compose UI 界面改造 (Android Compose UI)

- [ ] 4.1 改造 LogCreateScreen.kt 心情选择栏：扩展为包含开心（快乐三角龙/😊）、一般（懒懒甲龙/😐）、伤心（细雨副栉龙/😭）、遗憾（叹气翼手龙/🍃）、愤怒（喷火霸王龙/😡）、兴奋（冲天翼手龙/🤩）、得意（挺胸霸王龙/😎）、期待（大眼睛雷龙/🌟）、惊讶（呆呆剑龙/😮）、紧张（缩壳甲龙/😰）、后悔（耷拉角副栉龙/😣）共十一档心情。
- [ ] 4.2 简化 LogCreateScreen.kt 的日志录入表单：彻底删除原有的“谁批评的”、“火苗打星”和“责任等级”评分控件，不再需要复杂的动态展开折叠逻辑。
- [ ] 4.3 在 LogCreateScreen.kt 加入人物关联模块：支持人物的多选（带过滤），以及“新建人物”入口。
- [ ] 4.4 改造 MainScreen.kt 中 MoodWeatherPanel、MoodChart 和 MedalWall 模块，分别升级晴雨表、心情指数波动贝塞尔曲线、勋章墙。
- [ ] 4.5 改造 DiaryLogCard 卡片，彻底物理移除批评火苗与责任爪印的显示，仅渲染关联人物的标签；在 MainScreen.kt 顶部增加人物过滤快速选择条。

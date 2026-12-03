## MODIFIED Requirements

### Requirement: 日记时间与同步状态的精细化UI展示
Android 客户端在日记卡片及详情预览页面上，展示“写于”（发生时间）和“改于”（修改时间）两个属性，展示的时间格式精确到时分秒。**其中“写于”日期时间必须（MUST）渲染并展示代表日记实际撰写/发生时间的 `incidentDate` 字段，绝对禁止（MUST NOT）错误展示物理创建时间 `createdAt`，以保证界面上显示的时间和列表的默认物理时序排序（`ORDER BY incidentDate DESC`）保持百分之百的一致。**

#### Scenario: 待传送日记的状态渲染与时间标识
- **WHEN** 渲染一篇树洞已编辑但未同步（isSynced = false）的日记卡片时
- **THEN** 界面展示带有斜杠的暗色云朵图标，并配有文字“已暂存在树洞，等待传送 🛫”
- **AND** 界面上“改于”时间的文字前缀显示为“树洞修改于：yyyy-MM-dd HH:mm:ss”

#### Scenario: 已同步日记的云朵展示
- **WHEN** 渲染一篇已成功完成多端合并且同步（isSynced = true）的日记卡片时
- **THEN** 界面展示明亮的绿色或蓝色云朵图标，并配有文字“已安全存入秘密基地 🦕”

#### Scenario: 同步冲突时的修改时间对比展示
- **WHEN** 弹出冲突解决提示框时
- **THEN** 对比界面同时详细打印“树洞最后修改：yyyy-MM-dd HH:mm:ss”与由服务端返回的“秘密基地最后修改：yyyy-MM-dd HH:mm:ss”

#### Scenario: Android 列表与详情页面展示发生时间
- **WHEN** 孩子查阅日记列表页或日记详情页面时
- **THEN** 日记预览处的“写于：”时间显示为 log.incidentDate 所对应的时间
- **AND** 列表页中的日记卡片排序与其显示的时间完全相符

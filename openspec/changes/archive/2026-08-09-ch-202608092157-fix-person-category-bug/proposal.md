## Why

在关系人分类管理中，用户在编辑现有关系人的分类时，系统由于状态丢失会误认为这是一个新建的关系人。这导致系统在保存时为其生成了全新的 UUID 并保存到数据库中，最终在同步时导致了重复数据（原本的分类和新分类均有同名关系人存在，其中旧关系人仍被日记引用，新关系人为空白孤立数据）。为了避免这种重复的脏数据，确保关系人状态的一致性，我们需要修复该问题。

## What Changes

- 修复 `PersonEditScreen` 状态丢失漏洞：重构 `PersonEditScreen` 里的初始化与状态恢复的 `LaunchedEffect` 逻辑。
- 防止重新 Composition 导致 state 变成 `null`：将“表单初次初始化（只在首次加载时运行）”与“现有实体对象 tracking（每次 composition 和页面返回时无条件拉取）”解耦，保证 `existingPerson` 不会在导航返回时归零。
- 无任何 Spec 水平的业务规则或后端 API 变更。

## Capabilities

### New Capabilities
无

### Modified Capabilities
- person-management: 修改现有关系人的分类或属性时，必须保持其 UUID 一致且不应在数据库中创建重复记录。

## Impact

- 影响客户端文件：`app/src/main/java/com/example/dinoroar/ui/person/PersonEditScreen.kt`。
- 本地 Room 数据库：无表结构修改。
- 服务端：无接口协议、数据库 and 网络调用的修改。

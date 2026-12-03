## 上下文

在 Android 端，编辑关系人时，页面跳转到“所属分类”选择界面并返回，会导致重组（Recomposition）或页面路由重建。在此期间，`PersonEditScreen` 使用普通 `remember` 声明的 `existingPerson` 对象会丢失归零。而 `hasLoadedInitial`（使用 `rememberSaveable` 声明）依旧保持为 `true`，拦截了 `LaunchedEffect` 的加载，使得 `existingPerson` 永久为 `null`，保存时触发了新建关系人（生成了新 UUID）的逻辑，导致产生了重复的数据记录。

## 目标 / 非目标

**目标：**
- 修复 `PersonEditScreen` 在返回时 `existingPerson` 状态变为 `null` 的问题，确保编辑关系人始终使用相同的 UUID，不生成新纪录。
- 确保 UI 的“停用/启用”按钮的状态渲染和点击事件响应在导航返回后仍然有效。
- 整个修复保持原有的表单逻辑不变，防止重新拉取数据库数据覆盖用户已填写在 UI 上的字段值（如修改后的名字）。

**非目标：**
- 不修改服务端的任何同步接口或数据库同步协议。
- 不清理或修改现有的服务端和本地数据库数据（由用户手动或后续数据修复脚本完成）。

## 技术决策

我们将原本用于同时拉取数据并初始化 UI 的 LaunchedEffect 拆分为两个独立的拉取轨道：
1. **表单初始化轨道（单次执行）**：
   - 依赖项：`personUuid`，`defaultCategoryUuid`
   - 条件：`if (!hasLoadedInitial)`
   - 职责：只执行一次。当 `personUuid != "NEW"` 时，从数据库读取数据，并将属性赋予 `personName`、`personAbbrev`、`personRelation` 等表单变量。最后将 `hasLoadedInitial` 设为 `true`。
   - 优点：使用 `hasLoadedInitial` 防御数据库旧值覆盖用户已输入的值。
2. **状态恢复轨道（多次/条件执行）**：
   - 依赖项：`personUuid`
   - 条件：`if (personUuid != "NEW")`（不限制 `hasLoadedInitial`）
   - 职责：从数据库中无条件加载 `PersonEntity`，并直接赋值给 `existingPerson`。
   - 优点：即便由于页面路由重建导致 `existingPerson` 内存值清空为 `null`，返回时该 `LaunchedEffect` 也能迅速将其从 Room 数据库中拉回恢复，且由于不触碰表单变量（如 `personName` 等），故不会覆盖用户现场输入。

## 风险与折中

- **风险**：如果在极少数情况下，用户在修改关系人的同时，后台或另一个线程修改了该关系人的状态，重新拉取可能会改变 `existingPerson` 在内存中的其他隐藏属性（如 `isDeleted` 等）。
- **缓解措施**：这种情况在单用户客户端内几乎不发生；另外，`existingPerson` 仅用于保存时 copy 不变字段（如 `createdAt`，`sortOrder` 等）和控制“停用”状态，更新数据来源最新有利于保持状态一致。

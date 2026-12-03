## Context

Android 客户端写日记流程中（`LogCreateSections.kt`与 `PersonSelectScreen.kt`），目前存在关系人强校验（必填 `*`）和新关联人物难以即时新增/修改的问题。为提升日记书写灵活性及关系人管理闭环，需要在 Android 端解耦关系人必选限制，并在选择页直连复用全量 `PersonEditScreen` 管理界面。

## Goals / Non-Goals

**Goals:**
- 取消日记表单中关系人必选标识 `*`，允许选择 0 个关系人顺畅保存日记。
- 在 `PersonSelectScreen` 顶栏新增常驻 `➕ [新增关系人]` 按钮。
- 在 `PersonSelectScreen` 人物列表项中新增 `✏️ [修改]` 按钮。
- 点击新增/修改按钮时，携带对应 `personUuid` 跳转至现有的 `PersonEditScreen`。保存完成后带回页面，自动刷新列表并保留选定状态。
- 同步更新 Android 端开发文档于 `../DinoRoar-Android/docs/`。

**Non-Goals:**
- Web 端前端页面无需增加写日记与人物快捷选择改造。
- 云端后端数据库架构与 `/api/logs/sync` 路由无改动（已有关系人多对多设计天然兼容 0 人物场景）。

## Decisions

### 决策 1：选择页面与编辑页面的解耦与跳转复用
在 `Navigation.kt` 与 `PersonSelectScreen.kt` 中，增加前往 `PersonEditScreen` 的回调路由：
- 顶栏 `➕` 按钮发起跳转：`onNavigateToPersonEdit("NEW", false, null)`。
- 列表项 `✏️` 按钮发起跳转：`onNavigateToPersonEdit(person.uuid, person.isTemporary, person.categoryUuid)`。
- 从 `PersonEditScreen` 成功保存并弹栈返回时，`PersonSelectScreen` 订阅本地 Room 数据库的 `allPersons` StateFlow，自动拉取最新人员列表，并将新加/修改的人员 `uuid` 追加至 `currentSelectedUuids` 选中集合中。

### 决策 2：表单校验解耦与日志暂存/提交兼容
修改 `LogCreateSections.kt` 中的 `SectionHeaderTitle` 参数为 `isRequired = false`；在 `LogCreateScreen` 提交/暂存判断中，移除关系人不能为空的 Toast 警示与阻断校验，当未选择关系人时正常提交 `personUuids = emptyList()`。

## Risks / Trade-offs

- **[Risk]** 页面频繁跳转导致原本已勾选的关系人丢失 → **Mitigation**: 保持 `PersonSelectScreen` 内 `currentSelectedUuids` 状态在 ViewModel / StateHolder 中长效挂载，或使用 `rememberSaveable` / StateFlow，确保从 `PersonEditScreen` 弹栈归来时既保留了历史勾选，又合并入了最新操作的关系人 `uuid`。

## Migration Plan

1. 在 `LogCreateSections.kt` 中取消关系人必填样式与逻辑限制。
2. 扩展 `PersonSelectScreen.kt` 顶栏 TopAppBar 与 PersonSelectChip 布局，添加 `➕` 和 `✏️` 响应回调。
3. 更新 `Navigation.kt` 中 `PersonSelectScreen` 的 NavGraph 配置，支持导航到 `PersonEditScreen`。
4. 编写并更新 Android 端开发与接口文档存至 `../DinoRoar-Android/docs/`。

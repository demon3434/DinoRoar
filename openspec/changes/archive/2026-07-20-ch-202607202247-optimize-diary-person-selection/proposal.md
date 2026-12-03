## Why

在编辑日记时，系统目前将“关联关系人物”设为必选项，导致记录纯个人随笔或涉及不可复用陌生人时无法灵活保存。此外，关联人物选择页缺乏快捷新建与修剪入口，当遇到新人物时必须退出日记编辑回到管理菜单添加，流转存在断层。

## What Changes

1. **取消关系人强校验**：将日记编辑表单中的“关联关系人物”修改为可选字段，支持 0 个关联关系人顺畅保存日记。
2. **顶栏快捷新增入口**：在 Android 端“关联关系人物”选择页（`PersonSelectScreen`）顶栏常驻 `➕ [新增关系人]` 按钮，点击直接跳转至全量 `PersonEditScreen`。
3. **列表快捷修改入口**：在选择页卡片列表中为每个人物项增加 `✏️ [修改]` 图标，点击直接带参数跳转至 `PersonEditScreen`。
4. **状态无缝回刷与自动勾选**：从 `PersonEditScreen` 保存返回选择页后，自动实时更新列表并将新建立或修剪的人员自动设为已勾选状态。
5. **Android 端开发文档同步**：同步更新 `../DinoRoar-Android/docs/` 下的开发文档，指导 Android 端无缝对接。

## Capabilities

### New Capabilities
<!-- 无新增 Capabilities -->

### Modified Capabilities
- `person-management`: 取消日记关联人物的强校验限制，并在关联人物选择界面提供常驻新增与编辑跳转复用机制。

## Impact

- Android 客户端应用：`LogCreateSections.kt`、`PersonSelectScreen.kt`、`Navigation.kt`
- 后端服务：现有关系人同步 API (`/api/logs/sync`) 天然兼容空人物数组，无需修改数据表与接口。
- 开发文档：`../DinoRoar-Android/docs/` 下新增/更新对应 Android 协同开发文档。

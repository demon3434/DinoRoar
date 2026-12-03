## 1. Android 端日记关系人非强校验解耦

- [x] 1.1 修改 `LogCreateSections.kt` 中的 `LogCreatePersonSection`，去除标题处必填样式 `*`。
- [x] 1.2 修改 `LogCreateScreen.kt` 与 `LogCreateViewModel.kt` 的阻断校验，允许在未关联关系人时直接提交与存入秘密基地（关系人列表为空列表 `[]`）。

## 2. Android 端选择界面快捷新增与编辑流转

- [x] 2.1 修改 `PersonSelectScreen.kt` 顶部 AppBar 动作区，添加常驻 `➕` [新增关系人] 图标按钮，响应跳转至 `PersonEditScreen(personUuid = "NEW")`。
- [x] 2.2 修改 `PersonSelectScreen.kt` 的 `PersonSelectChip` 组件，在联系人名称后方增加 `✏️` [修改] 独立触发区域，响应跳转至 `PersonEditScreen(personUuid = person.uuid)`。
- [x] 2.3 完善 `Navigation.kt` 与 `PersonSelectScreen.kt` 间的回调通知流转，使得从 `PersonEditScreen` 保存并弹栈归来时，最新的人员 `uuid` 能够自动合入选中集合，保持选定状态。

## 3. Android 双端协同开发文档编制

- [x] 3.1 编写 Android 端协同开发与接口规范文档，并保存至 `../DinoRoar-Android/docs/DinoRoar_日记关系人可选与快捷编辑Android端开发与接口文档.md`。

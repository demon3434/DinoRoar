# DinoRoar 日记关系人可选与快捷编辑 Android 端开发与接口文档

本文档用于指导 Android 客户端进行日记关系人非必选校验解耦以及“关联关系人物”页面的快捷新建/编辑流转改造。

---

## 1. 业务逻辑变更说明

### 1.1 关系人非必选约束解耦
在原有业务模型中，写日记/编辑日记流程中对“关联关系人物”施加了强校验。经本次优化后：
- 日记创建和编辑界面（`LogCreateSections.kt`）中，**取消“2. 关联人物”的必填红色 `*` 标识**。
- 日记暂存与保存提交（`LogCreateScreen.kt` / `LogCreateViewModel.kt`）中，**移除关联人物非空性断言拦截**。允许用户提交关联人物列表为空数组（`person_uuids = []`）的日志记录，以支持记随笔或涉及无法复用陌生人的场景。

### 1.2 快捷新增与修剪流转闭环
在“关联关系人物”选择页面（`PersonSelectScreen.kt`）中：
1. **顶栏 `➕` 按钮常驻**：TopAppBar 导航区右侧增加常驻 `➕` 图标按钮。点击直接拉起全量编辑界面 `PersonEditScreen(personUuid = "NEW")`。
2. **列表卡片 `✏️` 按钮**：每项人物 Chip 右侧添加微型 `✏️` 图标按钮。点击直接携带对应 UUID 拉起全量编辑界面 `PersonEditScreen(personUuid = person.uuid)`。
3. **状态带回与即时选中**：建立内存级 `PersonEditResultBus`。当在 `PersonEditScreen` 成功添加或修改保存时，发出 `postPersonSaved(uuid)` 通知，`PersonSelectScreen` 接收后自动更新 ViewModel/State 中的 `currentSelectedUuids` 集合，保持新建/修剪人物处于被选中状态。

---

## 2. 交互与通信流转示意图

```
┌─────────────────────────────────────────────────────────────────────────────┐
│                       日记关系人解耦与快捷流转架构                          │
└─────────────────────────────────────────────────────────────────────────────┘

 LogCreateScreen ──(点击点击修改)──► PersonSelectScreen (关联关系人物)
        ▲                                    │
        │                                    ├──────► [顶栏 ➕] ──────┐
        │(带回 selectedUuids, 允许为空)      │                        │
        │                                    └──────► [卡片 ✏️] ──────┼──► PersonEditScreen (全量属性)
        │                                                             │           │
        └─────────────────────────────────────────────────────────────┴───────────┘
                                                       保存成功：发 PersonEditResultBus
                                                       & 自动追加至 currentSelectedUuids
```

---

## 3. 代码变更文件清单与实现关键点

| 组件/文件 | 变更点摘要 |
| :--- | :--- |
| **`LogCreateSections.kt`** | 将 `LogCreatePersonSection` 内部的 `SectionHeaderTitle` 属性调整为 `isRequired = false`。 |
| **`LogCreateScreen.kt`** | 移除 `performSaveDiary` 中针对 `selectedPersonUuids.isEmpty()` 的阻断弹框校验。 |
| **`PersonSelectScreen.kt`** | 增加 `onNavigateToPersonEdit` 回调，顶栏增加 `Icons.Default.Add` 图标；`PersonSelectChip` 增加 `✏️` 图标；订阅 `PersonEditResultBus` 自动并入保存人员。 |
| **`PersonEditScreen.kt`** | 在 `repository.insertPerson(p)` 成功后，调用 `PersonEditResultBus.postPersonSaved(p.uuid)`。 |
| **`Navigation.kt`** | 在 `entry<PersonSelect>` 中挂载 `onNavigateToPersonEdit` 到 `PersonEdit` 的路由条目。 |

---

## 4. 后端接口数据兼容性说明

后端 RESTful 同步接口 (`POST /api/logs/sync`) 天然支持关联关系表 `log_person_association` 为空。
 Payload 结构示例：

```json
{
  "logs": [
    {
      "uuid": "log-xxxx-xxxx",
      "title": "今天天气晴朗，散步随感",
      "content": "在公园散步，看见了漂亮的小花...",
      "mood_dino_id": 1,
      "person_uuids": []  // 允许传空数组，不会引发外键或服务器 422/500 异常
    }
  ]
}
```

双端数据序列化保持 100% 直传直收一致性，不作二次转换。

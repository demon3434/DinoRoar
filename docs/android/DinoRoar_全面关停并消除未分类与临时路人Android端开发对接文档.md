# DinoRoar 全面关停并消除未分类与临时路人 Android 端开发对接文档

本文档用于指导 Android 客户端开发人员进行“全面关停并消除未分类及临时路人”的功能同步改动，以确保双端业务规则及数据一致性。

---

## 1. 业务背景与规范要求

根据最新业务规划，每个关系人物必须属于某个特定分类，系统中**严禁出现“未分类”或“临时路人”**。为此，客户端与服务端进行了如下协同调整：
- **禁止生成临时路人**：写日记/选人流程中不再提供快捷添加“一次性临时人”的入口。
- **强制约束正式分类**：正式人物转正或新建时，必须显式指定一个有效的活跃分类，不接受空分类。
- **分类停用数据穿透屏蔽**：当一个分类被停用（软删除）后，属于该分类的人员应当被安全屏蔽，不再穿透展示在搜索和点选列表中。

---

## 2. 客户端主要改造点

### 2.1 移除“一次性临时人”按钮
- **修改文件**：[`PersonSelectScreen.kt`](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/person/PersonSelectScreen.kt)
- **改动说明**：
  在搜索无匹配项时，底部原本并排显示“一次性临时人”与“正式关系人”两个按钮。现已**彻底删除“一次性临时人”按钮**（对应其包含的 `isTemporary = true` 数据生成逻辑），只保留“正式关系人”按钮，并调整其布局为 `fillMaxWidth()`。

### 2.2 移除分类管理页的临时路人列表
- **修改文件**：[`PersonCategoryManageScreen.kt`](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/person/PersonCategoryManageScreen.kt)
- **改动说明**：
  在“人物与分类管理”页面中，**移除“📁 一次性临时路人名单”折叠 Card 组件**，不再显示任何临时路人的转正入口（由于客户端已彻底关闭临时人入口）。

### 2.3 修复分类停用后的人员显示穿透
- **修改文件**：[`PersonSelectScreen.kt`](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/person/PersonSelectScreen.kt)
- **改动说明**：
  修改搜索及推荐列表的筛选逻辑。替换原有拉取已删除分类的被动排除法，改为获取当前所有活跃分类 of UUID 集合 `activeCategoryUuids`。
  过滤人物时强校验：`person.categoryUuid != null && activeCategoryUuids.contains(person.categoryUuid)`。
  这确保了归属于已停用分类或未归类的人物**绝对不会**漏进点选名单和搜索提示中。

### 2.4 人员编辑页反显停用分类
- **修改文件**：[`PersonEditScreen.kt`](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/person/PersonEditScreen.kt)
- **改动说明**：
  当编辑一个已经归属于被停用分类的已有关系人时，编辑页面需要同时读取 `repository.allCategories`（活跃分类）和 `repository.deletedCategories`（停用分类），以便正常解析出该分类的原有名称，并显示为 `分类名 (已停用)`，避免由于找不到分类名而显示“未分类”或空白。

### 2.5 快捷转正拦截空分类
- **修改文件**：[`LogDetailScreen.kt`](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogDetailScreen.kt)
- **改动说明**：
  在日记详情中点击带有 `(路人转正➔)` 标识的人物进行快捷转正保存时，强校验 `promotePersonCategoryUuid` 是否为空。若为空，使用 Toast 强阻断警告：`"请选择人物分类！所有正式关系人必须指定分类。"`。

### 2.6 筛选条件及底栏展示名称更替
- **修改文件**：[`FilterBottomSheet.kt`](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/FilterBottomSheet.kt)
- **改动说明**：
  将日记列表筛选底栏中 `catUuid == null` 时对应的文本显示由 `"临时/未分类"` 修改为 `"其他"`，避免出现违背业务规范的敏感词。

---

## 3. 同步接口与一致性要求

根据“双端数据一致性约定”，服务器端数据库已经对 `/api/persons/sync` API 施加了 Pydantic 校验（`category_uuid` 不能为空）。请确保客户端同步逻辑上传的所有活跃人物均能携带合法的 `categoryUuid`。若有遗留的旧版空分类本地数据，在其发生任何二次编辑点击保存时，UI 均会引导或自动归入合法分类再上传，以逐步清洗脏数据。

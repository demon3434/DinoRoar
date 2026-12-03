## Context

为了强化“每个人物都必须属于某个分类”的系统约束，本设计文档定义了双端（Web 前端、Android 客户端、Python 后端）如何协作消除“未分类”（unclassified / category_uuid = null）相关的业务漏洞和数据呈现 Bug。

## Goals / Non-Goals

**Goals:**
- 阻止任何新的正式关系人以“未分类”形式写入数据库。
- 修复 Web 看板由于无分类而隐藏人物的 Bug，并限制正式卡片拖拽“降级”至临时路人。
- 修复 Android 客户端在分类停用后，其下属人物仍然能够被搜索和选择的筛选 Bug。
- 在 Android 客户端快捷转正弹窗中强制校验并关联分类。
- 统一双端及图表统计接口中针对“临时路人/未分类”的数据展示。

**Non-Goals:**
- 修改历史数据库中已存在的 `category_uuid == null` 数据的物理结构（采取渐进式在客户端保存/修改时补齐分类的方案）。
- 更改临时路人（is_temporary = true）的业务模型（临时路人天然不需要分类）。

## Decisions

### 决策 1：后端 Schema 校验强化
- **设计**：在 [schemas.py](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/schemas.py) 的 `PersonBase` 中增加字段验证器：如果 `is_temporary == False` 且 `is_deleted == False`，则 `category_uuid` 必须为有效字符串（即不能为 None 或空串）。
- **理由**：从服务端 API 层面坚守规范，防止由于客户端同步时差或代码漏洞写入未分类正式关系人。

### 决策 2：Web 前端增改关系人拦截
- **设计**：在 [persons-modals.js](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/persons-modals.js) 中移除硬编码的 `"未分类"` 选项。
  - 在新建人物时：如果当前无可用活跃分类，弹窗拦截并引导其先创建分类。
  - 在编辑人物时：若其 `category_uuid` 指向一个已被停用的分类，在 dropdown 中追加该已停用分类选项并标为 `(已停用)`，确保其当前属性可以被展示，但禁止其他活跃人物选择该停用分类。
  - 移除对 `'unclassified'` 的 fallback，直接回传选中的分类 UUID。

### 决策 3：Web 看板拖拽拦截
- **设计**：在 [persons-drag-drop.js](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/persons-drag-drop.js) 中增加判断。若用户将正式关系人拖拽到“一次性临时路人”列，进行拦截并使用 toast 警告，自动重绘看板撤销拖动；若将“临时路人”拖拽到正常分类列，则自动将 `is_temporary` 设为 `false` 执行“转正”。

### 决策 4：Android 日记选择与搜索机制修复
- **设计**：修改 [PersonSelectScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/person/PersonSelectScreen.kt)。
  - 从 `repository.allCategories` 提取当前所有的活跃分类 UUID 集合 `activeCategoryUuids`。
  - 过滤人物列表时，对于正式关系人，强制要求 `person.categoryUuid != null && activeCategoryUuids.contains(person.categoryUuid)`。
- **理由**：由于 `allCategories` 仅返回 `isDeleted = 0` 的活跃分类，所以通过匹配 `activeCategoryUuids` 集合可以百分百滤除属于“已停用/已删除分类”的关系人，彻底修复筛选穿透 Bug。

### 决策 5：Android 编辑页对停用分类的名称获取
- **设计**：在 [PersonEditScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/person/PersonEditScreen.kt) 中，同时收集 `repository.allCategories` 和 `repository.deletedCategories` 融合成一个全局分类图表，使指向已停用分类的人物在编辑时仍能正确渲染原分类名称（如“📂 学校 (已停用)”），而不是由于找不到对应的分类而显示为 `"未分类"`。

### 决策 6：Android 快捷转正拦截
- **设计**：在 [LogDetailScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogDetailScreen.kt) 快捷转正的对话框中，校验 `promotePersonCategoryUuid` 是否为空。若为空（即当前无分类），拦截并 Toast 提示 `"请先创建人物分类！所有正式关系人必须落座分类。"`。

## Risks / Trade-offs

- **[Risk 1]** 历史数据中存在无分类的正式关系人。
  - **Mitigation**：这类人物在下一次在 Web 或 Android 进行修改编辑并点击保存时，会默认自动归入第一个活跃分类中，从而通过编辑流实现渐进式的数据清洗。
- **[Risk 2]** 如果用户把全部分类都停用了，可能导致无法创建或编辑人物。
  - **Mitigation**：这是预期内的业务规则（正式人必须落座分类）。只要有正式人要新增，用户就必须保证至少有一个处于启用状态的分类。

## Migration Plan

无需数据库字段级别的迁移脚本（DB Schema 无需升级，字段维持 Nullable，主要在业务层强约束）。
部署时重启 Docker 容器即可使后端 Schema 校验规则生效。

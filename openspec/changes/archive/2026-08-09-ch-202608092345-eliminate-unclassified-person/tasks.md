## 1. 后端 API 与服务层优化

- [x] 1.1 在 [schemas.py](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/schemas.py) 中，对 `PersonBase` 新增校验逻辑，确保正式人物的 `category_uuid` 不能为空。
- [x] 1.2 在 [log_service.py](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/services/log_service.py) 中，将统计中返回的 `"未分类"` 组重命名为 `"其他"`。

## 2. Web 前端页面与拖拽行为限制

- [x] 2.1 修改 [persons-modals.js](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/persons-modals.js)，清除新增及编辑的 `"未分类"` 选项，增加无活跃分类的保存拦截，并在编辑时动态追加已停用分类的特殊展示。
- [x] 2.2 修改 [persons-drag-drop.js](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/persons-drag-drop.js)，禁止正式人员卡片拖拽入“一次性临时路人”列，并在试图拖动时拦截警告。
- [x] 2.3 将后端代码及 Web 前端资源通过 SSH 或部署脚本重新部署至 194 服务器，并重启容器进行线上验证。

## 3. Android 客户端代码调整

- [x] 3.1 修改 [PersonSelectScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/person/PersonSelectScreen.kt)，通过匹配 `activeCategoryUuids` 过滤排除属于“已停用/已删除分类”的关系人，修复日记选择页面的数据穿透。
- [x] 3.2 修改 [PersonEditScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/person/PersonEditScreen.kt)，合并活跃与停用分类列表，确保指向已停用分类的已有关系人编辑时正确渲染其归属。
- [x] 3.3 修改 [LogDetailScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogDetailScreen.kt)，在快捷转正处追加分类非空校验拦截。
- [x] 3.4 修改 [FilterBottomSheet.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/FilterBottomSheet.kt)，将底栏筛选中 null 分类的显示文案修改为 `"其他"`。

# 设计方案：画布批量导入确认弹窗重构与细粒度勾选体系

## 1. 架构与状态流设计

### 1.1 导入预检数据结构（Frontend State）
在 `CanvasListView.vue` 中，维护以下响应式状态结构：

```ts
interface ImportCanvasInstance {
  aspect_ratio: string
  image_b64?: string
  width?: number
  height?: number
}

interface ImportCanvasSet {
  name: string
  description?: string
  exchange_price: number
  sort_order?: number
  instances: ImportCanvasInstance[]
  // 运行态卡片微交互状态
  activeRatio?: string // 默认为 '16:9' 或第一个有效比例
}

interface ImportCanvasSeries {
  series_name: string
  dir_name?: string
  sort_order?: number
  is_name_conflict: boolean
  set_count: number
  canvas_sets: ImportCanvasSet[]
  // 运行态手风琴折叠状态
  isExpanded?: boolean // 默认 true (展开)
}
```

### 1.2 勾选状态机与联动机制
- **存储结构**：采用 `selectedSetsMap = ref<Record<string, Set<string>>>({})` 或 `Record<string, string[]>` 结构记录选中的套件名称：
  ```ts
  // 键为 series_name，值为选中的套件名称集合
  selectedSetsMap.value = {
    "新仙剑": new Set(["李逍遥梦境", "李家客栈", ...]),
    "恐龙世界": new Set([...])
  }
  ```
- **计算属性（Computed）**：
  - `totalSelectedSetsCount`：所有系列已勾选套件数总和；
  - `totalAvailableSetsCount`：所有系列总套件数；
  - `isSeriesAllSelected(seriesName)`：某系列是否全选；
  - `isSeriesIndeterminate(seriesName)`：某系列是否部分选中（半选）；
  - `seriesSelectedCount(seriesName)`：某系列下已选套件数量。

---

## 2. 界面与交互设计（UI/UX Details）

### 2.1 弹窗尺寸与布局
- **弹窗主体**：最大宽度 `1100px`，高度自适应，最大高度 `85vh`，内部列表区域纵向滚动；
- **顶部 Header**：包含标题 `📥 画布包导入确认`、Zip 文件名、全局总选计数徽章（如 `已选 52 / 55 套`）、关闭按钮；
- **操作快捷栏**：提供 `[一键全选所有系列]` / `[一键清空选择]` 快捷操作按钮。

### 2.2 手风琴折叠系列面板（Accordion Panel）
- **面板头部（Header）**：
  - 勾选框：系列级全选框（点击全选/取消该系列下所有卡片）；
  - 系列名称：如 `📁 新仙剑`；
  - 冲突标签：`⚠️ 本地已存在同名系列`（橙黄色高亮）；
  - 已选计数：`已勾选 X / Y 套`；
  - 折叠触发按钮：点击头部任意空白处可展开/折叠下方卡片网格。
- **面板内容区（Body）**：
  - 折叠时隐藏，展开时平滑呈现 5 列卡片网格。

### 2.3 单卡片结构（Canvas Import Card）
- **尺寸与网格**：
  ```css
  .import-sets-grid {
    display: grid;
    grid-template-columns: repeat(5, minmax(0, 1fr));
    gap: 12px;
  }
  @media (max-width: 960px) {
    .import-sets-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
  }
  @media (max-width: 600px) {
    .import-sets-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  }
  ```
- **卡片内部结构**：
  1. **勾选框（Checkbox）**：位于卡片左上角，高对比度呈现，支持直接点击勾选；
  2. **当前比例指示徽章**：位于卡片右上角，如 `16:9`；
  3. **缩略图区域**：动态读取当前卡片 `activeRatio` 对应的 `image_b64`，点击后唤起全站 Lightbox 原图放大层；
  4. **信息条**：卡片图片底部半透明黑色渐变叠加层，展示画布名称（`李逍遥梦境`）与价格（`¥50 🥚`）；
  5. **比例切换条（底部）**：横排 4 个胶囊按钮（`16:9`、`4:3`、`1:1`、`2:1`）：
     - 包含该比例时亮起，点击将当前卡片的 `activeRatio` 设为该比例；
     - 缺失该比例时置灰 `disabled`。

---

## 3. 前后端接口契约（API Contract）

### 3.1 确认导入接口（`/api/canvases/admin/import/confirm`）

**请求体（Payload）**：
```json
{
  "temp_token": "import_abcdef123456",
  "conflict_resolution": "rename",
  "selected_series_names": ["新仙剑"],
  "selected_sets_map": {
    "新仙剑": ["李逍遥梦境", "李家客栈", "盛渔村"]
  }
}
```

**后端处理逻辑**：
1. 遍历解压目录中的各个系列；
2. 若系列名称不在 `selected_series_names` 或 `selected_sets_map` 中选中的集合为空，则跳过该系列；
3. 处理同名系列冲突（`rename` / `merge` / `skip`）；
4. 遍历系列下的 `canvas_sets`：
   - 若 `selected_sets_map` 存在，且当前 `cset_name` 不在 `selected_sets_map[series_name]` 列表中，则**跳过该套件**；
   - 否则执行套件创建/更新、各比例图片物理拷贝落盘、`CanvasInstance` 写入与立即 `db.flush()`，并同步写入 `ShopItem` 商城商品表；
5. 提交事务，清理临时目录，返回成功导入的系列数与套件数。

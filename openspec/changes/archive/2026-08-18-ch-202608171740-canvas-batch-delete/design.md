# 设计方案：画布列表弹出层卡片批量勾选与批量删除

## 1. 前端架构与状态设计（Frontend State）

在 `frontend/src/views/canvases/components/CanvasDetailModal.vue` 中，新增以下响应式状态与逻辑控制：

### 1.1 状态定义
```ts
// 是否处于批量删除模式
const isBatchDeleteMode = ref(false)

// 批量删除选中的画布套件 ID 列表
const selectedDeleteSetIds = ref<number[]>([])

// 二次确认弹窗控制
const isBatchConfirmOpen = ref(false)

// 弹窗关闭时自动重置批量状态
watch(
  () => props.open,
  (isOpen) => {
    if (!isOpen) {
      isBatchDeleteMode.value = false
      selectedDeleteSetIds.value = []
      isBatchConfirmOpen.value = false
    }
  }
)
```

### 1.2 勾选状态机与联动机制
1. **单项切换（`toggleDeleteSetSelect`）**：
   - 检查 `set.id === 3001`，系统预设资产直接拦截，不可被勾选；
   - 若 `selectedDeleteSetIds` 中已存在目标 ID 则移除，否则追加。
2. **全选/反选（`toggleSelectAllDetailSets`）**：
   - 过滤排除 `id === 3001` 的套件；
   - 若勾选全选框，则将所有有效套件 ID 赋给 `selectedDeleteSetIds`；若取消勾选则清空。
3. **计算属性与联动**：
   - `isAllSelected`：当前有效套件（排除 3001）是否全部处于选中状态；
   - `selectedCount`：当前选中的套件总数。

---

## 2. 界面与交互细节（UI/UX Details）

### 2.1 顶部 Header 控件布局
```html
<div class="modal-header">
  <div class="header-left">
    <span>📁 {{ series.name }} 画布套件详情</span>
    <span class="count-tip">({{ series.sets?.length || 0 }} 个画布)</span>
  </div>
  <div class="header-right">
    <!-- 常规模式 -->
    <template v-if="!isBatchDeleteMode">
      <button class="btn-outline-purple" @click="isBatchDeleteMode = true">
        🗑 批量删除
      </button>
      <button class="btn btn-primary-purple" @click="emit('open-add-set')">
        + 新增画布套件
      </button>
    </template>

    <!-- 批量删除模式 -->
    <template v-else>
      <label class="batch-select-all-label">
        <input
          type="checkbox"
          :checked="isAllSelected"
          @change="toggleSelectAllDetailSets"
        /> 全选
      </label>
      <button class="btn btn-batch-confirm-del" @click="promptBatchDelete">
        🔥 确认删除 ({{ selectedDeleteSetIds.length }})
      </button>
      <button class="logout-btn btn-exit-batch" @click="exitBatchDeleteMode">
        退出批量删除
      </button>
    </template>

    <span class="modal-close-icon" title="关闭" @click="handleClose">✕</span>
  </div>
</div>
```

### 2.2 画布卡片（`set-detail-card`）样式规范（对齐贴纸样式）
```css
/* 批量删除模式下的画布卡片规则 */
.set-detail-card.batch-delete-active {
  cursor: pointer !important;
  transition: all 0.2s ease;
}
.set-detail-card.batch-delete-active:hover {
  border-color: #ef4444 !important;
  box-shadow: 0 4px 14px rgba(239, 68, 68, 0.25);
}
.set-detail-card.batch-delete-selected {
  border-color: #ef4444 !important;
  background: rgba(239, 68, 68, 0.08) !important;
  box-shadow: 0 0 16px rgba(239, 68, 68, 0.3) !important;
}
.set-batch-checkbox {
  position: absolute;
  top: 8px;
  right: 8px;
  width: 20px;
  height: 20px;
  accent-color: #ef4444;
  cursor: pointer;
  z-index: 20;
}
/* 批量模式下禁用下部单项操作与比例按钮，避免干扰 */
.set-detail-card.batch-delete-active .ratio-switcher-row,
.set-detail-card.batch-delete-active .set-card-btn-bar {
  opacity: 0.35;
  pointer-events: none;
}
```

### 2.3 弹窗多层防护交互（AGENTS 约定）
- 遮罩防拖拽误触（`mousedown` + `click`）；
- `Escape` 按键守卫：如果处于全屏 Lightbox 则关闭 Lightbox；若处于 `ConfirmModal` 则关闭确认层；若处于批量删除模式则退出批量模式；最后才关闭主详情弹窗。

---

## 3. 后端接口契约（API Contract）

### 3.1 路由与请求载荷
- **接口路径**：`POST /api/canvases/admin/sets/batch-delete`
- **鉴权**：需管理员身份（`current_user.is_admin`）
- **请求体模型（Pydantic）**：
  ```python
  class CanvasSetBatchDeleteRequest(BaseModel):
      set_ids: List[int]
  ```

### 3.2 响应格式
```json
{
  "status": "success",
  "message": "已成功批量删除 3 套画布及其下属裁剪图片",
  "deleted_count": 3
}
```

### 3.3 事务处理流程
```mermaid
flowchart TD
    A[接收 set_ids 列表] --> B[过滤排除保留资产 id == 3001]
    B --> C[查询数据库中对应的 CanvasSet 列表]
    C --> D[批量更新 CanvasSet.is_deleted = True]
    D --> E[批量更新对应 CanvasInstance.is_deleted = True]
    E --> F[同步更新 ShopItem is_deleted = True, is_active = False]
    F --> G[db.commit 提交事务并返回结果]
```

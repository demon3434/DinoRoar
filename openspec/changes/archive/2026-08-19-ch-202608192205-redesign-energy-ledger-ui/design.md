# 技术方案设计：重构蛋能量流水账本 Web 控制台页面视觉与交互体验

## 1. 页面布局与架构演进对比

```
【改造前】
┌─────────────────────────────────────────────────────────────────────────┐
│ 🏦 蛋能量流水账本中心                                    [ 🔄 刷新对账 ] │  <- 高度偏低且有副标题
│ 银行明细级资金对账与全局流通审计看板                                    │
├─────────────────────────────────────────────────────────────────────────┤
│ [ 全平台累计发放 +134 🥚 ] [ 全平台累计回收 -20 🥚 ] [ 当前净流通 114 🥚 ]  │  <- 占据 150px+ 首屏高度
├─────────────────────────────────────────────────────────────────────────┤
│ 筛选工具栏 (无选中孩子余额显示)                                         │
├─────────────────────────────────────────────────────────────────────────┤
│ 表格 (流水号列冗余 / 签到图片 404 裂图 / 数值列极右靠错位 / 默认 15 条)   │
└─────────────────────────────────────────────────────────────────────────┘

【改造后】
┌─────────────────────────────────────────────────────────────────────────┐
│ 🥚 蛋能量流水账本                                        [ 🔄 刷新对账 ] │  <- 高度与账号列表完全一致
├─────────────────────────────────────────────────────────────────────────┤
│ ┌─ 筛选工具栏 ────────────────────────────────────────────────────────┐ │
│ │ 孩子: [ 小暴龙弟弟 ▼ ]  分类: [ 全部分类 ▼ ]  日期: [开始] 至 [结束]  │ │
│ │ [ 🔍 筛选 ] [ 重置 ]        👉 【 🥚 当前持有蛋能量: 114 】          │ │  <- 动态高亮展示孩子余额
│ └─────────────────────────────────────────────────────────────────────┘ │
│ ┌─ 全局资金对账表格 (默认 20 条 / 垂直居中 / 全局 CSS 变量) ────────────┐ │
│ │ 交易时间 │ 孩子账户 │ 事件类型 │ 关联合同实体 / 详情说明 │ 变动能量 │ 余额 │ 回单 │ │
│ ├──────────┼──────────┼──────────┼─────────────────────────┼──────────┼──────┼──────┤ │
│ │ 13:45:40 │ 🦖小暴龙 │ 🛒商城兑换│ 🖼️ 贴纸 · 3D恐龙 · 三角龙 │  -20 🥚  │ 114 🥚│[回单]│ │
│ │ 13:45:40 │ 🦖小暴龙 │ 📖日记奖励│ 📖 关联日记:《晚上搭建..》│  +10 🥚  │ 134 🥚│[回单]│ │
│ │ 13:45:40 │ 🦖小暴龙 │ 🥚每日签到│ ✨ 连续签到第1天 · 获得14 │  +14 🥚  │ 114 🥚│[回单]│ │
│ └──────────┴──────────┴──────────┴─────────────────────────┴──────────┴──────┴──────┘ │
└─────────────────────────────────────────────────────────────────────────┘
```

---

## 2. 核心模块详细设计

### 2.1 页面头部与全局布局规范 (`EnergyLedgerView.vue`)

1. **结构对齐**：
   - 移除原 `.ledger-view` 额外的大外边距（从 `padding: 24px; max-width: 1300px;` 改为全站统一的纵向弹性容器 `display: flex; flex-direction: column; gap: 16px; width: 100%;`）；
   - 页面 Header 标准化：
     ```html
     <header style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 24px; width: 100%;">
       <div>
         <h2 style="font-size: 1.4rem; font-weight: 800; margin: 0; color: var(--text-main); display: flex; align-items: center; gap: 8px;">
           <span>🥚</span> 蛋能量流水账本
         </h2>
       </div>
       <button class="btn btn-outline-purple" style="height: 38px; padding: 0 16px; font-weight: 700; white-space: nowrap;" @click="fetchTransactions" :disabled="loading">
         <span :class="{ spinning: loading }">🔄</span> 刷新对账
       </button>
     </header>
     ```
2. **彻底移除大看板**：
   - 移除 `stats-grid` 及其对应的 3 个 `stat-card` 结构与样式代码。

---

### 2.2 筛选栏与孩子实时蛋能量胶囊设计

1. **用户选项扩展**：
   - 将 `UserOption` 接口扩展为支持 `egg_energy`：
     ```typescript
     interface UserOption {
       id: number
       username: string
       nickname: string | null
       egg_energy?: number
     }
     ```
2. **计算当前选中孩子的蛋能量**：
   ```typescript
   const currentSelectedUser = computed(() => {
     if (selectedUserId.value === '') return null
     return users.value.find((u) => u.id === selectedUserId.value) || null
   })
   ```
3. **能量胶囊 UI 展示**：
   ```html
   <div v-if="currentSelectedUser" class="selected-user-energy-badge">
     <span class="energy-icon">🥚</span>
     <span class="energy-text">
       「{{ currentSelectedUser.nickname || currentSelectedUser.username }}」当前蛋能量: 
       <strong>{{ (currentSelectedUser.egg_energy ?? 0).toLocaleString() }}</strong>
     </span>
   </div>
   ```
   - 样式采用金色微发光背景：`background: rgba(245, 158, 11, 0.12); border: 1px solid rgba(245, 158, 11, 0.3); color: #fbbf24; border-radius: 8px; padding: 6px 14px; font-size: 0.85rem; font-weight: 600;`。

---

### 2.3 事件类型专属图标与徽章设计

为 4 种核心事件类型配置专属的 Emoji 图标与语义化徽章颜色：

| 事件类型 ID | 事件名称 | 图标 | Badge 文本 | 主题色 | 边框与背景色 |
| :--- | :--- | :---: | :--- | :--- | :--- |
| **101** | 每日签到奖励 | 🥚 | 每日签到 | `#10b981` (翠绿) | `rgba(16, 185, 129, 0.15)` |
| **201** | 手账日记奖励 | 📖 | 手账日记 | `#3b82f6` (天蓝) | `rgba(59, 130, 246, 0.15)` |
| **301** | 商城资产兑换 | 🛒 | 商城兑换 | `#f59e0b` (琥珀橙) | `rgba(245, 158, 11, 0.15)` |
| **401** | 活动神秘奖品 | 🎁 | 活动奖品 | `#ec4899` (粉紫) | `rgba(236, 72, 153, 0.15)` |

在模版中使用事件辅助映射函数，确保无论是哪种事件，均能精准呈现图标与 Badge。

---

### 2.4 表格对齐与裂图修复设计

1. **移除第一列流水号**：
   - 移除 `<th>流水号</th>` 及 `<td>#{{ tx.id }}</td>`。
2. **裂图安全处理**：
   - 区分商城实体图与虚拟事件：
     - 若 `tx.asset_display.image_url` 存在（主要为贴纸/画布商品），渲染 `<img>` 标签，并加上 `@error="(e) => (e.target as HTMLElement).style.display = 'none'"` 容错；
     - 若无 `image_url` 或加载失败，展示生动的事件对应 Emoji 图标与清晰的详情文案；
3. **单元格对齐规范**：
   - 全表 `td` 统一 `vertical-align: middle;`；
   - 交易时间：居左，等宽字体 `font-family: monospace; font-size: 0.85rem; color: var(--text-muted);`；
   - 孩子账户：居左，恐龙 Avatar + 昵称标签；
   - 事件类型：居左或居中，带图标 Badge；
   - 关联合同实体：居左自适应，图文居中对齐；
   - 变动能量：居中偏右（带平衡 padding），正数显示 `+14 🥚`（翡翠绿），负数显示 `-20 🥚`（琥珀橙）；
   - 变动后余额：居中偏右，粗体等宽显示 `114 🥚`；
   - 电子回单：居中，操作按钮统一为全站风格 `btn-sm btn-sm-primary`。

---

### 2.5 后端数据解析优化 (`backend/app/services/energy_service.py`)

- 在 `EnergyEngineService.resolve_transaction_asset()` 中：
  - 将 `tx.target_type_id == 2`（签到）的 `image_url = "/static/icons/ic_egg_cracked.png"` 改为 `image_url = None`；
  - 将 `tx.target_type_id == 4`（奖品）的 `image_url = "/static/icons/ic_chest.png"` 改为 `image_url = None`；
  - 将 `tx.target_type_id == 3`（日记）中无恐龙图片时的 `image_url = "/static/icons/ic_diary.png"` 改为 `image_url = None`；
  - 避免向前端提供不存在的 404 资源路径。

---

### 2.6 分页默认条数对齐

- 前端 `pageSize` 由 `15` 改为 `20`：
  ```typescript
  const pageSize = ref(20)
  ```
- 严格对齐后端 FastAPI Query 默认的 `page_size: int = Query(20)`。

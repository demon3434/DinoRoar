# 设计方案: Web端贴纸页面左侧导航与品种统计双栏重构

## 核心设计决策

### 1. 布局架构 (Layout Architecture)
采用 **左侧定宽侧边栏 (Sidebar Navigation) + 右侧弹性主内容区 (Main Sticker Panel)** 布局：
- 容器使用 Glassmorphism 样式与 Flex/Grid 组合。
- 左侧侧边栏宽度设为 `220px`，具备独立的 `overflow-y: auto` 滚动条，完美兼容 20+ 个贴纸分类列表。
- 右侧主面板占据剩余空间，包含选定分类的统计头栏（持存品种数与总款式数）及响应式贴纸网格 `stickers-grid`。

### 2. 卡片视觉与属性保持 (Sticker Card Aesthetics Retention)
严格保持现有的贴纸卡片视觉设计：
- `.sticker-item`: 保留 `border-radius: 18px`，暗色玻璃质感背景。
- `.sticker-item.locked img`: 保留黑灰灰度滤镜 `filter: grayscale(100%)`（对应 0 持有状态）。
- `.count-badge`: 保留右上角绝对定位的红底白字圆形角标 `linear-gradient(135deg, #f97316, #ef4444)`。
- 下方动作区：0 持有显示 `兑换 ( 🥚 X )` 按钮，> 0 持有显示文字描述。

### 3. 持存品种数统计规则 (Variety Statistics Calculation)
- **定义**：持存品种数（`distinct_owned_count`）指的是当前系列中持存数量 `count > 0` 的不同 `sticker_id` 数量。
- **全馆汇总 (`ALL`)**：计算用户当前持有的全部不同贴纸品种数及总款式数。
- **分类子项 (`Series`)**：左侧选单提示形如 `仙剑粘土人 (2种)`，右侧头栏提示形如 `📦 仙剑粘土人 (手头持存 2 种 / 全系列共 8 款)`。

### 4. DOM 性能与按需渲染 (DOM Performance & Switch Action)
- 点击左侧选单分类项，仅渲染该 `series_id` 对应的 `stickers` 数组。
- 解决大量 DOM 节点堆积与图片并发加载问题。

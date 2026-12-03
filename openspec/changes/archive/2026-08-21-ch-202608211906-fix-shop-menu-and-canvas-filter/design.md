# Design: 商城菜单页面靠顶排版与画布商城停用过滤技术设计

## 1. 界面与数据流架构设计

### 1.1 商城菜单页面排版结构

```
【修改前】(垂直居中，顶部大量留白)
┌─────────────────────────────────┐
│ ← 手账商城                      │
│                                 │
│          (大片空白)             │
│                                 │
│     🛍️ 欢迎光临手账商城         │
│  积攒写日记奖励的蛋能量...      │
│ ┌─────────────────────────────┐ │
│ │ 🎉 节日特惠活动进行中...    │ │
│ └─────────────────────────────┘ │
│ ┌─────────────────────────────┐ │
│ │ 贴纸商城 🦕🛒               │ │
│ └─────────────────────────────┘ │
│ ┌─────────────────────────────┐ │
│ │ 画布商城 🖼️🛍️               │ │
│ └─────────────────────────────┘ │
│          (大片空白)             │
└─────────────────────────────────┘

【修改后】(移除欢迎文案，整体靠上自然排列)
┌─────────────────────────────────┐
│ ← 手账商城                      │
├─────────────────────────────────┤
│ ┌─────────────────────────────┐ │
│ │ 🎉 节日特惠活动进行中...    │ │ ◄── 紧凑靠上
│ └─────────────────────────────┘ │
│ ┌─────────────────────────────┐ │
│ │ 贴纸商城 🦕🛒               │ │
│ └─────────────────────────────┘ │
│ ┌─────────────────────────────┐ │
│ │ 画布商城 🖼️🛍️               │ │
│ └─────────────────────────────┘ │
│                                 │
│                                 │
│                                 │
└─────────────────────────────────┘
```

---

### 1.2 画布商城数据同步与双重过滤流程

```mermaid
sequenceDiagram
    participant User as 用户进入画布商城
    participant Screen as CanvasExchangeScreen
    participant API as 云端 API (/api/canvases/config)
    participant Room as 本地 SQLite (Room)

    User ->> Screen: 打开页面
    Screen ->> API: getCanvasesConfig()
    alt 同步成功
        API -->> Screen: 返回最新活跃配置 (List<CanvasSeriesDto>)
        Screen ->> Room: 1. 清空旧数据 (deleteAll: series / sets / instances)
        Screen ->> Room: 2. 写入最新配置 (insertOrUpdateAll)
        Room -->> Screen: Flow 触发最新数据更新
    else 网络异常
        Screen ->> Screen: 降级使用本地既有缓存，Toast 提示
    end
    Screen ->> Screen: UI 层双重防御过滤 (过滤空系列与无实例套件)
    Screen -->> User: 渲染商城分类与画布卡片 (绝对不含停用商品)
```

---

## 2. 详细改造规范

### 2.1 商城菜单页面 (`HandcraftShopMenuScreen.kt`)
* **根布局排布**：
  - 将 `Column` 的 `verticalArrangement` 从 `Arrangement.Center` 改为 `Arrangement.Top`。
  - 在 `Column` 内部起始位置添加 `Spacer(modifier = Modifier.height(16.dp))`，使顶部间距舒适协调。
* **删除元素**：
  - 移除 `Text("🛍️ 欢迎光临手账商城", ...)` 与 `Text("积攒写日记奖励的蛋能量，在这里兑换各种装扮吧", ...)` 及其关联的 `Spacer`。
* **各卡片间距**：
  - 保持各卡片之间的 `Spacer(modifier = Modifier.height(16.dp))` 或 `20.dp`，底部保留适度滑动/内边距。

### 2.2 画布商城同步与过滤 (`CanvasExchangeScreen.kt`)
* **同步数据全量重置**：
  ```kotlin
  val configs = apiService.getCanvasesConfig()
  canvasSeriesDao.deleteAll()
  canvasSetDao.deleteAll()
  canvasInstanceDao.deleteAll()
  
  canvasSeriesDao.insertOrUpdateAll(newSeries)
  canvasSetDao.insertOrUpdateAll(newSets)
  canvasInstanceDao.insertOrUpdateAll(newInstances)
  ```
* **系列可见性过滤**：
  ```kotlin
  val visibleSeriesList = remember(seriesList, setsList, instancesList, unlockedSetIds, onlyUnowned) {
      val sorted = seriesList.sortedBy { it.sortOrder }
      sorted.filter { series ->
          val validSets = setsList.filter { set ->
              set.seriesId == series.id && 
              set.isActive && 
              !set.isDeleted && 
              instancesList.any { it.canvasSetId == set.id && it.isActive && !it.isDeleted }
          }
          if (onlyUnowned) {
              validSets.any { it.id !in unlockedSetIds }
          } else {
              validSets.isNotEmpty()
          }
      }
  }
  ```
* **右侧套件列表与实例过滤**：
  ```kotlin
  val rawSetsInSeries = setsList.filter { set ->
      set.seriesId == series.id && 
      set.isActive && 
      !set.isDeleted && 
      instancesList.any { it.canvasSetId == set.id && it.isActive && !it.isDeleted }
  }
  ```

---

## 3. 规范与边界处理

1. **单文件代码行数**：
   - `HandcraftShopMenuScreen.kt` 目前 235 行，修改后预计约 210 行。
   - `CanvasExchangeScreen.kt` 目前 717 行，需检查是否有组件可做进一步抽离以优化结构，或严格控制新增行数。
2. **日志与发版规范**：
   - 不增加未经控制的调试日志。

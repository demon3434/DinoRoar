## Context

现有的首页看板功能命名抽象（“想法孵化器”、“快捷呼叫群岛”等），其多媒体组件在功能上高度重合，且原本“想法孵化器”中的“孵化与升级”设定不符合现有的“积分兑换（兑换贴纸）”模式。本改版旨在提供一个纯展示、高可读性的新看板。

## Goals / Non-Goals

**Goals:**
- **界面精简**：删除 `DinoGardenPanel`、`ThoughtHatcheryPanel`、`MemoryCinemaPanel`、`MediaCapsulesRow` 与 `QuickCallArchipelago`。
- **蛋能量储蓄罐**：展示蛋能量余额，显示今日、本周、上周、本月的新增能量。
- **自然周期回顾卡片**：展示日历自然周（周一至周日）与自然月的日记总量变动、心情占比条（堆叠彩色条）、以及被提到最多的前三名小伙伴。
- **关系人分类卡片**：用 `HorizontalPager` 实现分类的左右划动翻页，展示每位小伙伴的提及总数与最近 5 次的心情小糖豆（以🟢🔵🔴圆点代表）。

**Non-Goals:**
- 不涉及后端 API 的逻辑及返回值改动。
- 不涉及本地 SQLite 数据库表的结构变更（采用无损的反向计算机制）。

## Decisions

### 1. 时间周期过滤算法（自然周与自然月）
为了严谨对齐自然历，不使用滑动窗口（如过去7天/30天），而是确定本周一的零点和周日的23:59:59作为“本自然周”。
- **计算逻辑**：
  在客户端获取本地当前时区下的日期时间，利用 Java 8 `java.time` API (如 `LocalDate`, `TemporalAdjusters`) 定位：
  - `本周`：`with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))` 至 `with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))`。
  - `本月`：`with(TemporalAdjusters.firstDayOfMonth())` 至 `with(TemporalAdjusters.lastDayOfMonth())`。
  - 日志实体中的 `incidentDate` 统一解析为本地时间并进行区间判定。

### 2. 蛋能量的“增量”反向统计设计
不在本地数据库增设多张“蛋能量流水表”，而是通过反向推算得出：
- **具体设计**：
  根据现有的计分规则（普通日记 10 分，多媒体日记 30 分），我们只需要知道在对应时间段内（例如今日、本周、上周、本月）新建的、未被逻辑删除的日记数量。
  - 计算该时间段内的日志列表。
  - 对于每一条日志，若其 UUID 在 `attachments`（附件表）中存在关联的记录，则该日志计为 30 蛋能量，否则计为 10 蛋能量。
  - 累加即可计算得出各时间段的新增值。
  - 优点：完美保证数据一致性，不增加多余的持久化写盘消耗。

### 3. 分类关系人的左右滑动卡片
利用 Jetpack Compose 的 `HorizontalPager`：
- **展示逻辑**：
  - 根据 `allCategories` 渲染滑动的页数。
  - 每页获取该分类下的 `PersonEntity`。对于每位小伙伴，查询与其关联的所有日记，按时间排序提取最近的 5 篇。
  - 绘制 5 颗发光的圆形小圆点代表心情：`moodScore` 评分 7-10 分为 🟢 绿豆，4-6 分为 🔵 蓝豆，1-3 分为 🔴 红豆。

## Risks / Trade-offs

- **[Risk] 遍历全量日志和附件计算蛋能量和心情存在性能抖动**  
  → **Mitigation**: 蛋能量增量和心情统计逻辑下沉至 `MainScreenViewModel` 进行异步线程计算（使用 `Dispatchers.Default`），计算完毕后再以 `StateFlow` 的形式吐给 Composable，保证 UI 界面在滑动时不发生任何卡顿。

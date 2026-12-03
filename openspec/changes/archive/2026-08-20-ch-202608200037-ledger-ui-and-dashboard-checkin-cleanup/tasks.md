# Tasks: 蛋能量流水明细页面自适应重构与首页看板精简

## 阶段一：蛋能量流水明细组件样式重构与加固

- [x] 1.1 改造 `EnergySummaryHeader.kt`
  - 将 `TimeFilterCard` 的硬编码 `width(84.dp)` 改为 `Modifier.widthIn(min = 76.dp).wrapContentWidth()`
  - 为时间标签与收入/支出文本添加 `maxLines = 1, softWrap = false`
- [x] 1.2 改造 `EnergyTransactionCard.kt`
  - 彻底移除 `request_uuid` 行展示逻辑，消除竖向单字符折行 Bug
  - 为标题、副标题添加单行省略截断保护，时间文本添加 `softWrap = false`
  - 优化左图标、右侧金额与贴纸图布局
- [x] 1.3 改造 `EnergyPaginationBar.kt`
  - 为左右翻页按钮设置 `widthIn(min = 68.dp)` 与 `softWrap = false`
  - 优化窄屏文字排版，防止“下一页”文字折行

---

## 阶段二：首页看板顶部栏精简

- [x] 2.1 改造 `MainTopBar.kt`
  - 移除 Actions 区域中的独立“签到”按钮
  - 保留“🥚 蛋能量余额”胶囊（点击跳转流水明细页）与网络状态下拉入口
  - 确保侧滑抽屉 `MainDrawerContent.kt` 签到功能完好无损

---

## 阶段三：编译验证与规范审计

- [x] 3.1 运行 Android 编译构建检查，确保 100% 编译成功
- [x] 3.2 检查各文件行数（全部控制在 500 行以内）与日志规范

# DinoRoar Android 端日记多段换行清洗与 UI 细节重构说明

## 1. 概述

为了改善 Android 客户端日记排版样式、统一导航菜单与页面标题命名、优化附件小图标体验，以及强化日记创建/编辑流程的字段合法性校验，系统对 Android 端 Compose 页面进行了以下技术重构。

---

## 2. 详细变更事项

### 2.1 多行文本换行清洗规范 (`LogCreateScreen.kt`)
- **规则**：
  - 中间连续出现的多个换行符（如 `\n\n\n` 或 `\r\n\r\n`）统一坍缩并替换为单个 `\n`。
  - 末尾的所有换行与尾随空白字符全部裁剪抹除。
- **实现函数**：
  ```kotlin
  fun sanitizeMultilineText(input: String): String {
      if (input.isEmpty()) return ""
      return input.replace(Regex("(\\r?\\n)+"), "\n").trimEnd('\r', '\n')
  }
  ```
- **触发时机**：
  1. 打开已有日记编辑页面解析 `content` 历史文本时。
  2. 点击保存按钮执行 `performSaveDiary` 时，对 `content`（事情经过）与 `ownThoughts`（我的感想）进行全量二次处理。

### 2.2 菜单与页面标题重命名 (`MainScreen.kt`)
- 侧边栏抽屉菜单项由原 `📓 查看笔记` 统一修改为 `📓 我的日记`。
- 顶部导航栏 TopAppBar 标题由原 `查看笔记` 替换为 `我的日记`。

### 2.3 视频附件小图标替换 (`DiaryLogCard.kt`)
- 在“我的日记”列表页面下，日记小卡片底部的视频附件计数指示图标，原先为黑色摄像机图标 `🎥`（与编辑页“文件视频”一致），现统一替换为 `📹`（与编辑页“实时录像”按钮图标完全一致）。

### 2.4 编辑日记页面章节标题重构 (`LogCreateSections.kt` & `LogCreateContent.kt`)
- 6 大章节标题重命名及必填状态规范：
  1. `1. 我的心情` (必填，标题后追加**红色的 \***)
  2. `2. 关联人物` (必填，标题后追加**红色的 \***)
  3. `3. 日记标题` (必填，标题后追加**红色的 \***)
  4. `4. 事情经过` (必填，标题后追加**红色的 \***)
  5. `5. 我的感想` (可选，不标注 `*`)
  6. `6. 影音留念` (必填，标题后追加**红色的 \***)
- 封装 `SectionHeaderTitle` 组件，通过 `buildAnnotatedString` 和 `SpanStyle(color = Color.Red)` 实现标准的红色 `*` 效果。
- 修复 `LogCreateStickerSection` 中“装饰我的手账贴纸”标题在浅色主题下无法看清的问题，字体颜色由写死的 `Color.White` 调整为主题适配变量 `textPrimary`。

### 2.5 必填字段校验控制 (`LogCreateScreen.kt`)
- 执行日记保存逻辑（`performSaveDiary`）时，对 5 个必填项进行拦截校验：
  - **关联人物**：`selectedPersonUuids.isNotEmpty()` 否则提示 `"关联人物不能为空哦！请先关联人物～"`
  - **日记标题**：`title.trim().isNotBlank()` 否则提示 `"日记标题不能为空哦！请先填写一个日记标题～"`
  - **事情经过**：`content.trim().isNotBlank()` 否则提示 `"事情经过不能为空哦！请倾诉你此刻的经过～"`
  - **影音留念**：至少包含一个图片、视频或音频附件，否则提示 `"影音留念不能为空哦！请至少选择或录制一个媒体附件～"`

### 2.6 日记详情页心情高亮高对比区分 (`LogDetailScreen.kt`)
- 在日记预览/详情页面中，原先的心情与恐龙名称整句均为黄色 `neonAmber`（如“兴奋 冲天翼手龙”）。
- 现利用 `buildAnnotatedString` 将心情短语（如“兴奋”）独立提取为 `neonGreen`（适应不同暗色/亮色主题的生动护眼绿），与黄色的恐龙名称形成优雅视觉层级，更加突显心情且不刺眼。

### 2.7 首页看板 UI 细节微调 (`NaturalPeriodReviewPanel.kt` & `CategoryPersonsPagerPanel.kt`)
- **情绪占比晴雨表 Legend**：将下方“开心/平静/难过”及百分比字号由原先超小字号 `9.sp` 提升至更清晰易读的 `12.sp`，圆点直径扩大至 `10.dp`。
- **日记中的 Ta 心情徽章 (`MoodCountBadge`)**：调整表情徽章底部的间距（增加 `5.dp` 的底部 Spacer），将表情下方的出现次数数字向上平移，解决数字紧贴卡片下边框的问题。

### 2.8 编辑日记页“1. 我的心情”双色高亮 (`LogCreateSections.kt` & `LogCreateContent.kt`)
- 对“1. 我的心情”小卡片中的选中心情标题进行智能解析与拆分渲染。
- 心情描述（如“🤩 兴奋”）使用高亮色 `neonGreen` 进行独立强调，恐龙名称（如“冲天翼手龙”）维持 `neonAmber`，实现与预览/详情页一致的双色高质感呈现。

### 2.9 设置菜单“主题颜色”更名与 8 款新主题扩充 (`SettingsScreen.kt` & `AppThemeColors.kt`)
- 设置菜单条目文本及二级页面 TopAppBar 标题由原“守护基舱主题色”统一修改为“主题颜色”。
- 在原 10 款主题基础上新增 4 款精致亮色主题与 4 款极客暗色主题，主题库总数量达到 18 款（12 款亮色 + 6 款暗色）：
  - **新增亮色**：`樱花风铃 (亮)`、`暖阳燕麦 (亮)`、`薰衣草晚霞 (亮)`、`海盐青蓝 (亮)`
  - **新增暗色**：`赛博霓虹 (暗)`、`翡翠幽谷 (暗)`、`深海极光 (暗)`、`暗夜流金 (暗)`

---

## 3. 修改影响的文件列表

1. `app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt`
2. `app/src/main/java/com/example/dinoroar/ui/diary/LogCreateSections.kt`
3. `app/src/main/java/com/example/dinoroar/ui/diary/LogCreateContent.kt`
4. `app/src/main/java/com/example/dinoroar/ui/main/MainScreen.kt`
5. `app/src/main/java/com/example/dinoroar/ui/main/components/DiaryLogCard.kt`
6. `app/src/main/java/com/example/dinoroar/ui/diary/LogDetailScreen.kt`
7. `app/src/main/java/com/example/dinoroar/ui/main/components/NaturalPeriodReviewPanel.kt`
8. `app/src/main/java/com/example/dinoroar/ui/main/components/CategoryPersonsPagerPanel.kt`
9. `app/src/main/java/com/example/dinoroar/ui/settings/SettingsScreen.kt`
10. `app/src/main/java/com/example/dinoroar/theme/AppThemeColors.kt`




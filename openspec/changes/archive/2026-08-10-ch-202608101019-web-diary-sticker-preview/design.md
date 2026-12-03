## Context

在目前的系统中，日记记录所使用的贴纸以 `[sticker:贴纸ID:X坐标,Y坐标]` 的格式编码存储在日记内容 `log.content` 中。Android 客户端已在日记卡片头部右侧以缩略图行形式展示了日记使用的贴纸。然而，Web 端的日记时光机列表（`diary.js` / `diary.html`）目前并未渲染贴纸，只在日记详情页提供了贴纸渲染墙。为实现双端对齐，需要在 Web 日记列表中加入贴纸的轻量级缩略图预览。

## Goals / Non-Goals

**Goals:**
- 在 Web 端日记时光机列表卡片的头部右侧，渲染日记所包含贴纸的缩略图行（大小为 36px x 36px，带微圆角，与 Android 对齐）。
- 鼠标悬停在缩略图上时能显示贴纸的名称（增加 Tooltip 提示）。
- 图片加载失败时，退回使用系统默认的 `/static/images/ic_launcher.png`。
- 自适应当前系统的主题色（浅色/深色模式下自适应背景与边框颜色）。

**Non-Goals:**
- 不修改任何数据库架构或后端 API 路由（直接基于现有数据渲染）。
- 不在日记列表页面提供贴纸的交互式编辑或拖拽功能。
- 不影响现有日记文本的清理逻辑（继续将日记正文中 `[sticker:...]` 去除后展示）。

## Decisions

### 决策一：纯前端解析贴纸标记
- **方案**：在 Web 前端 `renderLogs()` 执行时，使用正则表达式 `/\[sticker:([^:]+):[0-9.-]+,[0-9.-]+\]/g` 对 `log.content` 实时进行匹配解析，提取所用贴纸 ID 列表。
- **依据**：贴纸是以纯字符串形式嵌入在内容中的，前端正则提取效率极高，不需要后端进行额外的数据拼接或增加新 API 字段，实现高解耦与低侵入。

### 决策二：页面加载时全局拉取贴纸配置
- **方案**：在日记列表初始化函数 `initDiaryPage()` 中，增加 `await fetchStickersConfig()` 请求 `/api/stickers/config` 接口，拉取全局贴纸列表并建立 ID 对图片 URL 与名称的内存映射字典。
- **依据**：贴纸配置在单次页面声明周期内变化极小，一次性拉取并建立内存映射可以避免每次渲染卡片都发起请求，提升性能并杜绝网络请求并发竞态。

### 决策三：卡片头部 Flex 布局右对齐
- **方案**：将生成的 `stickersHtml` 插入至 `.log-header` 结构体的末尾。因为 CSS 中 `.log-header` 已采用 Flex 布局且属性为 `justify-content: space-between;`，添加该子节点将自然把贴纸缩略图放置在卡片顶部最右侧，并与左侧的心情恐龙信息水平对齐。
- **依据**：这与 Android 端 `DiaryLogCard` 将贴纸水平右对齐的视觉排版完全一致，且直接复用已有 CSS 类，不增加 DOM 嵌套复杂度。

## Risks / Trade-offs

- **[Risk 1] 贴纸数量过多撑开卡片布局**
  - **Mitigation**：将贴纸缩略图容器 `log-stickers-preview` 设定为 `max-width: 240px; overflow-x: auto; white-space: nowrap;`，这样即使出现异常日记贴纸过多，也只会限制在此宽度内横向滚动，而不会挤压或折行撑坏卡片布局。
- **[Risk 2] 图片路径相对与绝对路径不统一**
  - **Mitigation**：复用详情页已有的路径拼接策略，针对从接口获取的贴纸 URL 进行前缀处理：如果不以 `/` 或 `http` 开头，则自动补齐为 `/static/images/dinosaurs/`。
- **[Risk 3] 不同系统主题下的色彩适应**
  - **Mitigation**：前端动态判断 `document.documentElement.className` 是否包含浅色调主题类（如 `theme-light-warm` 等），是则采用深色调半透明背景和边框，否则采用浅色半透明，确保缩略图在任何主题下都具备良好识别度。

## 1. 前端贴纸配置获取与缓存

- [x] 1.1 在 [diary.js](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/diary.js) 头部声明全局变量 `stickerImgMap` 与 `stickerNameMap` 用以缓存贴纸图片 URL 和名称映射。
- [x] 1.2 在 [diary.js](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/diary.js) 中新增 `fetchStickersConfig()` 异步函数，拉取 `/api/stickers/config` 接口数据并完成上述映射的填充。
- [x] 1.3 修改 [diary.js](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/diary.js) 中的 `initDiaryPage()`，在执行首个 `fetchLogs()` 前，增加 `await fetchStickersConfig()` 调用，保证贴纸数据在首轮日记列表渲染前就绪。

## 2. 日记卡片贴纸解析与 HTML 渲染

- [x] 2.1 修改 [diary.js](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/diary.js) 中的 `renderLogs()` 方法，定义 `dinoIconMap` 常量字典用作贴纸兜底资产。
- [x] 2.2 在 `renderLogs()` 的日志项遍历循环内，利用正则表达式提取日记正文中的贴纸 ID 序列。
- [x] 2.3 根据提取出的贴纸 ID 列表构建 `stickersHtml`，生成包含 36x36 px 大小、自适应深浅主题背景/边框、且支持 `title` 属性（Tooltip 悬停提示）和 `onerror` 兜底图的缩略图列表 DOM 结构。
- [x] 2.4 更新卡片的 `innerHTML` 生成模板，调整 `.log-header` 的结构，将生成的 `stickersHtml` 写入其中。

## 3. 功能验证与界面校验

- [x] 3.1 启动系统，登录网页端打开日记时光机页面，校验贴纸缩略图是否在日记卡片右上方排列正常。
- [x] 3.2 鼠标悬停在贴纸缩略图上，校验 Tooltip 是否能正确显示该贴纸在后台配置的文字名称。
- [x] 3.3 人为测试或断网测试，校验贴纸配置缺失或网络异常时，卡片上的贴纸能否成功兜底显示为默认的 `ic_launcher` 图标。

# Tasks

## 1. Android 端看板 UI 结构重构

- [x] 1.1 修改 MainScreen.kt，移除原有的 MoodWeatherPanel, MoodChart, MedalWall 组件展现，重构 DASHBOARD Tab 页面布局
- [x] 1.2 在 Components.kt 新增 DinoGardenPanel（卡片背景与边框完全融合 LocalAppColors，漂浮动态恐龙限制上限 5 只，Canvas 天气雨滴/日光粒子。右上角添加计分问号 ❔ 按钮与童趣天气计算弹窗）
- [x] 1.3 在 Components.kt 新增 MemoryCinemaPanel（回忆放映室大卡片，协程随机载入历史含语音大图日志，内联 MediaPlayer，点击播放触发黑胶唱片旋转动效）
- [x] 1.4 在 Components.kt 新增 MediaCapsulesRow（横滑最近 5 个多媒体碎片，音频自带迷你波形，点击原地播放/暂停，非播放区点击穿梭跳转至关联日记详情）
- [x] 1.5 在 Components.kt 新增 ThoughtHatcheryPanel（本地计算能量值，展现 100% 破壳解锁新恐龙粒子动效。右上角添加问号 ❔ 按钮与童趣孵蛋/贴纸玩法说明弹窗）
- [x] 1.6 在 LogCreateScreen.kt 与 LogDetailScreen.kt 中支持“恐龙贴纸”的选择、拖拽摆放与保存，解析并过滤正文中的 `[sticker...]` 标签渲染贴纸挂件
- [x] 1.7 新增 QuickCallArchipelago（关系人岛屿圆形头像，绑定快捷新建与长按查看。包含“童心好友情绪榜”，用话术展示好/坏心情 Top 5 小伙伴。右上角添加问号 ❔ 按钮与小伙伴加减分计分规则说明弹窗）

## 2. Backend 统计接口与逻辑编写

- [x] 2.1 在 backend/app/main.py 注册新的 GET /api/logs/stats/overview 聚合统计端点
- [x] 2.2 在接口中实现心情格点热力大盘及 Top5 好心情/坏心情关联人统计逻辑（好心情 +1，坏心情 -1 累计计分）
- [x] 2.3 在接口中计算关联人物（persons）的星云拓扑节点结构
- [x] 2.4 实现分词/词频提取，分词计算前利用正则 `\[sticker:[^\]]+\]` 清洗剔除正文中的贴纸标志符，避免干扰词云

## 3. Web 前端看板（Dashboard）重构

- [x] 3.1 修改 dashboard.html 首页结构，改用 CSS Grid 搭建“放映室 + 热力图/星云 + 词云”的大屏布局，完全提取原生 CSS 主题颜色变量渲染各面板，严禁硬编码色值
- [x] 3.2 重构 dashboard.js 中的 updateOverview，向聚合端点发起请求并渲染“今日放映室”（内联 `<audio>` 精致波形，正文与“悄悄话”卡片）
- [x] 3.3 在网页端绘制心情热力格点（应用 Macaron 柔色调，配合折线展示情绪大盘，右上角提供计分问号 ❔ 图标与弹窗话术）
- [x] 3.4 在网页端实现基于 SVG/HTML5 Canvas 的社交生态拓扑星云，色彩与当前 8 种主题自适应融合，支持过滤点击，右上角提供好友星云与计分规则问号 ❔ 弹窗
- [x] 3.5 在网页端渲染 AI 倾听贴士与高频童心词云视觉卡片

## 4. 系统测试与回归验证

- [x] 4.1 运行 Android 编译，确认 Dino Garden 属性动画无内存泄漏，在低端设备上运行流畅
- [x] 4.2 验证 Web 端在不同设备下的响应式布局，确认多媒体 `<audio>` `<video>` 闭合正常，可以流畅在局域网拉取预览
- [x] 4.3 确认所有次级或返回交互均遵守平滑左右滑屏后退动效（Slide）

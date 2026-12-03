## MODIFIED Requirements

### Requirement: Web页面日记列表分页与详情模态框展示
Web 端日记看板（`dashboard.html`）支持对日记列表进行后端分页加载。日记卡片和详情模态框上显示的“写于”日期时间必须（MUST）渲染并展示代表日记实际撰写/发生时间的 `incident_date` 字段，绝对禁止（MUST NOT）错误展示物理创建时间 `created_at`，以确保 Web 界面上的排序与展示一致。此外，在 Web 端日记详情模态框中，语音文件附件必须（MUST）以标准的 `<audio>` 标签渲染展示，且其 HTML/CSS 标记必须（MUST）正确闭合所有的双引号与分号，避免由于 CSS/HTML 属性缺失引号导致播放器整体无法展现。在 Web 前端的贴纸挂件解析代码（`diary_detail.js` 与 `dashboard.js`）及卡牌图标加载中，若遇到历史遗留贴纸及心情标识，必须（MUST）实现如下重定向兼容以在新版 3D 图片中正确展示，防止出现渲染空白或报错：
- 伤心档旧 ID `Parasaurolophus` ➔ 兼容重定向到新恐龙 **Spinosaurus**（细雨棘龙）
- 遗憾档旧 ID `Pterodactyl` ➔ 兼容重定向到新恐龙 **Pachycephalosaurus**（叹气肿头龙）
- 愤怒档旧 ID `T-Rex` ➔ 兼容重定向到新恐龙 **Dilophosaurus**（怒火双脊龙）
- 兴奋档 `Pterodactyl_happy` 保持原样为翼手龙，得意档 `T-Rex_proud` 保持原样为霸王龙。

#### Scenario: 点击查看详情模态框
- **WHEN** 用户在 Web 列表页点击某篇日记卡片的“查看详情”按钮时
- **THEN** 界面展示全屏高亮的模态框浮层，加载该日志的完整详情和录音、大图
- **WHEN** 点击模态框的关闭“&times;”或浮层外部时
- **THEN** 模态框安全销毁，返回列表页面，不丢失当前的分页与筛选状态

#### Scenario: 历史恐龙贴纸兼容解析映射
- **WHEN** Web 端解析一篇包含旧标签 `[sticker:Parasaurolophus:100,100]`、`[sticker:Pterodactyl:100,100]` 与 `[sticker:T-Rex:100,100]` 的日记详情并渲染贴纸时
- **THEN** 前端脚本分别将其转换为 `Spinosaurus`、`Pachycephalosaurus`、`Dilophosaurus` 进行新版资源渲染，防止渲染空白或报错

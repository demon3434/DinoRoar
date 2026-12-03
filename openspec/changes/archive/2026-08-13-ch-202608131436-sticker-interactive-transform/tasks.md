## 1. Web 渲染端与宽匹配正则升级

- [x] 1.1 在 [`diary_detail.js`](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/diary_detail.js) 中升级解析贴纸的正则表达式为多参数兼容正则，提供解析默认值，并修改正文清理正则为 `[sticker:*]` 宽匹配模式。
- [x] 1.2 在 [`diary_detail.js`](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/diary_detail.js) 中重构 DOM 渲染，利用 CSS `transform-origin: center` 和 `transform` 应用贴纸的缩放、旋转与镜像变换。
- [x] 1.3 在 [`diary.js`](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/diary.js) 中升级日记卡片预览的正则清洗逻辑，重构为统一的 `[sticker:*]` 宽匹配过滤。

## 2. Android 实体数据模型与协议解析改造

- [x] 2.1 修改 [`DinoHelper.kt`](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/DinoHelper.kt) 中的 `StickerInfo` 实体类，新增 `scale`, `rotation`, `flipH`, `flipV` 字段并赋予默认初始值。
- [x] 2.2 重构 [`StickerViewerCanvas.kt`](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/StickerViewerCanvas.kt) 的 `parseStickerList` 正则表达式以兼容解析带7参数的新格式并提供兜底值，修改 `stripStickerTags` 为宽匹配 `\[sticker:[^\\]]+\\]` 过滤。
- [x] 2.3 重构 [`DiaryLogCard.kt`](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/main/components/DiaryLogCard.kt) 的正则解析与清洗逻辑，使用统一的宽匹配正则表达式过滤贴纸明文。

## 3. Android 贴纸变换渲染与限位算法

- [x] 3.1 在 [`StickerViewerCanvas.kt`](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/StickerViewerCanvas.kt) 渲染 Box 中链式挂载 `graphicsLayer` 几何变换，对齐 CSS 变换轴向。
- [x] 3.2 在 [`StickerEditorCanvas.kt`](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/StickerEditorCanvas.kt) 渲染中应用 `graphicsLayer` 进行缩放、旋转和镜像显示。
- [x] 3.3 在 [`StickerEditorCanvas.kt`](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/StickerEditorCanvas.kt) 中引入依据 scale 计算的安全自适应限位算法公式，约束拖动范围。

## 4. Android 编辑器控制交互开发

- [x] 4.1 重构 [`StickerEditorCanvas.kt`](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/StickerEditorCanvas.kt)，支持点击贴纸将其设为选中对象并绘制霓虹虚线控制框。
- [x] 4.2 在贴纸选中控制框上新增左下角“🔄 镜像”物理按钮，点击触发 `flipH` 属性反转。
- [x] 4.3 在日记编辑页面画布下方接入贴纸微调滑块抽屉，包含旋转 Slider ($-180^{\circ} \sim 180^{\circ}$) 和缩放 Slider ($0.5 \sim 2.0$)，在调整时实时套用限位算法限制坐标越界。
- [x] 4.4 修改 [`LogCreateViewModel.kt`](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/diary/LogCreateViewModel.kt) 保存序列化拼装逻辑，将缩放、旋转、翻转字段并入标签保存入库。

## 5. 联调验证与双端文档交付

- [x] 5.1 进行双端功能本地编译与运行，验证各画布比例在缩放、旋转、镜像状态下的自适应对齐。
- [x] 5.2 按照 Android 端文档同步规范，在 `../DinoRoar-Android/docs/` 下同步撰写中文对接开发文档。

## 6. 控制柄图标与操作体验优化

- [x] 6.1 在 `StickerEditorCanvas.kt` 中添加自定义 `detectDragGesturesWithoutTouchSlop` 帮助函数，解决拖拽贴纸或控制柄时被外层 `verticalScroll` 拦截而导致滚动的问题。
- [x] 6.2 替换控制柄样式：将左上垂直翻转和左下水平翻转控制柄替换为画图风格黑白 Canvas 绘制图标；右上删除控制柄保留或优化为更高端风格；右下缩放控制柄替换为斜向双箭头 (↖ ↘)；正上旋转控制柄增加 PPT 连接线，球体内部画白色旋转箭头。
- [x] 6.3 增加重置按钮：在贴纸正下方 `BottomCenter` 增加重置控制柄（加连接线），点击时重置所有变换属性。
- [x] 6.4 将缩放上下限修改为 `[1.0f, 3.0f]`，并同步验证越界自适应限制坐标的正确性。
- [x] 6.5 双端测试、运行与 Android 对接开发文档同步更新。

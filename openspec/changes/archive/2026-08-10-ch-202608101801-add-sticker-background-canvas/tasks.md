## 1. 数据库结构与数据模型定义 (Database & Models)

- [x] 1.1 云端创建 `canvas_series`、`canvas_sets`、`canvas_instances` 和 `log_canvases` 的 SQLAlchemy 数据模型。
- [x] 1.2 云端编写自增主键（画布套从 `3001`、实例从 `4001` 起步）、级联删除与 `uq_canvas_set_ratio` 联合唯一约束。
- [x] 1.3 Android 本地 SQLite (Room) 创建对应的系列、套、实例及级联外键关系关联实体类。
- [x] 1.4 编写 Android 本地 Room Database 升级 of `MIGRATION` 迁移语句逻辑并在数据库中注册。

## 2. API 接口与数据同步机制 (API & Sync)

- [x] 2.1 增加云端 Pydantic 传输模型，在 `LogBase`/`LogResponse` 增加扁平的 `canvas_instance_id` 和 `canvas_aspect_ratio` 字段。
- [x] 2.2 编写 `/api/canvases` 下的拉取配置、购买兑换与库存同步接口路由，支持按蛋能量解锁以及按排序升序输出。
- [x] 2.3 修改后端日记同步保存与读取逻辑，在接收和发送日记时，对扁平 DTO 数据在后台执行关联表 `log_canvases` 的解耦分表读写。
- [x] 2.4 Android 端扩展 `DinoApiService` 支持背景画布拉取、购买与同步接口。
- [x] 2.5 修改 Android 端的 `DiaryLogSyncer.kt` 的 `syncLogs` 逻辑，在同步日记时打包并解耦落库本地 `log_canvases` 关系表数据。

## 3. Web 端后台管理与裁剪上传 (Web Admin & Cropper.js)

- [x] 3.1 增加 `admin_canvases.html` 作为管理员背景画布管理页面，并在全局导航中重构原“贴纸商店”链接为“手账商城”二级着陆页。
- [x] 3.2 在 Web 后台集成 `Cropper.js` 剪裁上传工具，强制限定在 `16:9`、`4:3`、`1:1`、`2:1` 比例中进行图片剪裁，上传图片的物理宽度统一为 `1440px`。
- [x] 3.3 创建面向普通用户的 `canvases.html` 商城兑换页面，支持消耗蛋能量解锁画布套。

## 4. 双端编辑器与自适应渲染 (Double-End UI & Clamping)

- [x] 4.1 重构 Web 详情页 `diary_detail.js`，使贴纸容器以 CSS `aspect-ratio` 动态适配，实现无图片时的默认卡通托底渲染与贴纸相对坐标百分比定位。
- [x] 4.2 拆分 Android 编辑器底部的“装饰我的手账贴纸”宽按钮为“背景画布”与“装饰贴纸”两个小按钮。
- [x] 4.3 新建 `CanvasPickerActivity` 显示已购画布选择器，并在右上角增加“主题背景商城”入口，支持购买返回自动刷新缓存列表。
- [x] 4.4 编写新日记默认画布的记忆推荐逻辑，记忆上一篇日记使用的画布 ID 与比例。
- [x] 4.5 在 Android 贴纸拖动逻辑和比例切换代码中加入物理最远端截断公式（`y_new = min(y_old, logicalHeight - 56)`），限制贴纸任何像素绝不出格。

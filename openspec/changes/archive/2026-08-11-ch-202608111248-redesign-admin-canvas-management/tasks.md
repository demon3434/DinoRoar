- [x] 后端 API 拖拽排序端点扩展 (`backend/app/routers/canvases.py`)
    - [x] 实现画布系列排序接口 (`PUT /api/canvases/admin/series/sort`)，批量更新 `sort_order`。
    - [x] 实现系列内商品套套件排序接口 (`PUT /api/canvases/admin/sets/sort`)，批量更新 `sort_order`。
    - [x] 确保 `GET /api/canvases/admin/config` 保持根据 `sort_order.asc()` 进行拉取排序。

- [x] 管理后台主页面卡片文件夹重构 (`backend/app/templates/admin_canvases.html`)
    - [x] 撤销原有双栏 sidebar 侧边栏布局，改用全局卡片平铺网格。
    - [x] 定义文件夹卡片内“田字格”预览样式（`.tianzi-grid`, `.tianzi-cell`）。
    - [x] 引入 `draggable="true"` 相关拖拽高亮 CSS 效果（`.over`）。
    - [x] 修改商品套详情弹窗（详情 Modal 采用平铺卡片展现形式）。
    - [x] 集成行内直接重命名 Pencil ✏️ 输入小框和状态开关/删除按键。

- [x] 管理后台前端 JS 开发与事件拖拽绑定 (`backend/app/static/js/admin_canvases.js`)
    - [x] 渲染系列文件夹网格：检索旗下前 4 个套件首图拼装“田字格”。
    - [x] 绑定分类系列原生 HTML5 拖拽事件（`dragstart`, `dragover`, `drop` 等），拖拽结束即刻触发系列排序 API 并重新拉取列表。
    - [x] 点击系列文件夹打开详情 Modal，以卡片化网格平铺展示当前系列下所有套件。
    - [x] 给详情层中的套件卡片绑定 HTML5 原生拖动排序事件，拖动结束即刻触发套件排序 API 并刷新。
    - [x] 商品套卡片内图片下方增加四个分辨率（`16:9`, `4:3`, `1:1`, `2:1`）切换器；点击切换当前预览图及未上传占位符底图；点击预览图调起 Lightbox。
    - [x] 绑定商品套的属性编辑、状态启用/停用、删除按钮逻辑。
    - [x] 修改图片上传裁剪逻辑：支持读取套件卡片上“当前所选宽高比”，点击上传裁剪时直接锁定此比例，裁剪完成后转码 1440px 宽度上传。

- [x] 双端拖拽排序与交互测试验证
    - [x] 测试拖拽分类系列，刷新前台和后台确认顺序永久更新。
    - [x] 双击分类打开弹窗，拖拽商品套，校验弹窗内排序 and 前台商城展示顺序是否永久更新。
    - [x] 验证套件卡片各比例切换按钮，图片是否成功按真实比例加载点阵网格背景，裁剪后是否成功转码为 1440px 分辨率。

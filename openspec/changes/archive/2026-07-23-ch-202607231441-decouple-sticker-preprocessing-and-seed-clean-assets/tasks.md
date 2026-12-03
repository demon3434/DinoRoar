## 1. 静态透明贴纸基线预置

- [x] 1.1 创建内置静态贴纸资产目录 `backend/app/static/images/default_stickers/`
- [x] 1.2 将经过精准去背景与去阴影的 11 张 256x256 RGBA 透明 3D 恐龙贴纸保存并提交至该目录

## 2. 抠图与图像处理服务模块下沉

- [x] 2.1 新建 `backend/app/services/stickers/image_processor.py` 模块
- [x] 2.2 封装 `remove_background_and_shadow(input_path, output_path, tolerance)` 方法，支持自动识别背景与脚下灰色阴影

## 3. 重构应用启动播种逻辑 (`main.py`)

- [x] 3.1 移除 `backend/app/main.py` 启动期（`lifespan`）中现场运行的动态 BFS 抠图代码
- [x] 3.2 实现极简纯文件复制逻辑，将 `default_stickers/` 目录下的静态透明贴纸拷贝同步至 `uploads/stickers/series_1/`

## 4. 扩展自定义贴纸上传 API

- [x] 4.1 在 `backend/app/routers/stickers.py` 贴纸创建与上传接口中增加 `remove_background` 可选布尔参数
- [x] 4.2 当参数为 `True` 时，在存储贴纸前自动调用 `image_processor` 模块进行背景清理

## 5. 验证与构建部署

- [x] 5.1 运行自动化测试与部署验证，确保服务秒级启动且贴纸 100% 保持 RGBA 透明

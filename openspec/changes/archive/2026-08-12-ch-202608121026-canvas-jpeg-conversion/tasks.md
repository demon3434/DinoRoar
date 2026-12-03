## 1. 单张上传改 JPEG（canvases_service.py）

- [x] 1.1 修改 `process_and_save_canvas_instance()` 中文件名生成逻辑：将 `f"canvas_{cset.id}_{ratio_suffix}.png"` 改为 `f"canvas_{cset.id}_{ratio_suffix}.jpg"`
- [x] 1.2 修改 `resized_img.save()` 调用：将 `format="PNG", optimize=True` 改为 `format="JPEG", quality=90`
- [x] 1.3 在保存前将图片转换为 RGB 模式（PIL 保存 JPEG 要求 RGB，防止 RGBA/P 模式图片报错）：`resized_img = resized_img.convert("RGB")`
- [x] 1.4 验证 `image_url` 变量使用新文件名（`.jpg` 后缀），确认数据库写入正确

## 2. 批量导入跳过压缩（import_export.py）

- [x] 2.1 定位 `confirm_import_canvases()` 中对原图执行 PIL resize 和 PNG 保存的代码块（第 346–356 行）
- [x] 2.2 删除整块 PIL resize/save 逻辑，改为直接 `shutil.copy(src_img_path, dest_path)` 拷贝原图
- [x] 2.3 修改目标文件名生成逻辑：读取原始图片文件的实际后缀（`src_img_path.suffix`），
  目标文件名改为 `f"canvas_{cset_id}_{ratio_suffix}{src_ext}"`，不再硬编码 `.png`
- [x] 2.4 更新 `final_image_url` 变量使用新的含原始后缀的文件名
- [x] 2.5 确保 `import_export.py` 中保留 `shutil` 的导入（已有），移除不再使用的 `from PIL import Image` 动态导入（第 347 行）

## 3. 新增历史 PNG 转换运维脚本

- [x] 3.1 新建文件 `backend/convert_canvas_png_to_jpeg.py`（与其他运维脚本保持一致，放在 backend/ 根目录）
- [x] 3.2 脚本入口：解析命令行参数，支持 `--dry-run` 开关
- [x] 3.3 实现扫描逻辑：遍历 `settings.upload_dir/canvases/series_*/canvas_*.png`，收集待转换文件列表
- [x] 3.4 打印预览列表：在正式转换前输出所有将要处理的文件路径
- [x] 3.5 实现转换函数：用 PIL 打开 PNG，转 RGB，保存为同名 `.jpg`（quality=90），删除原 `.png`
- [x] 3.6 实现数据库更新：根据文件路径反推 image_url，查询并更新 `canvas_instances.image_url`（`.png` → `.jpg`）
- [x] 3.7 异常处理：单个文件失败不中断整体，记录并最终汇总打印失败列表
- [x] 3.8 打印最终统计：总处理数、成功数、失败数
- [x] 3.9 确认脚本可在 Docker 容器内或宿主机挂载路径下运行（读取 .env 配置的 UPLOAD_DIR 和 DATABASE_URL）

## 4. 验证

- [x] 4.1 本地测试：通过管理后台上传一张 PNG 画布，确认服务端保存为 `.jpg`，数据库 URL 后缀为 `.jpg`
- [x] 4.2 本地测试：通过批量导入包含 JPEG 和 PNG 图片 of ZIP 包，确认文件原样落盘，URL 后缀与原图一致
- [x] 4.3 本地测试：执行转换脚本 `--dry-run`，确认只打印文件列表，不执行写入
- [x] 4.4 本地测试：在测试目录模拟历史 PNG 画布文件，运行转换脚本，确认 PNG→JPEG 转换正确、URL 更新、原 PNG 删除
- [x] 4.5 在 194 服务器 Docker 容器内执行 `--dry-run` 预览待转换文件列表（`docker exec dinoroar-app python /workspace/convert_canvas_png_to_jpeg.py --dry-run`）
- [x] 4.6 在 194 服务器 Docker 容器内正式执行转换脚本，确认所有 `canvas_instances.image_url` 均已更新为 `.jpg`（`docker exec dinoroar-app python /workspace/convert_canvas_png_to_jpeg.py`）

## 5. 修复种子数据初始化（main.py）

- [x] 5.1 定位 `main.py` 中 `canvas_ratios` 列表（约第 358–363 行），将四个比例的目标文件名由 `.png` 后缀改为 `.jpg`（如 `canvas_3001_16_9.png` → `canvas_3001_16_9.jpg`）
- [x] 5.2 确认 `rel_url` 变量（约第 376 行）使用新文件名，数据库种子 `image_url` 后缀为 `.jpg`
- [x] 5.3 重新部署并验证：全新初始化时数据库中 canvas_instance 4001–4004 的 `image_url` 均为 `.jpg` 后缀

## 6. 双端内置画布图片替换为压缩后的 JPEG

- [x] 6.1 将后端已压缩的 `canvas_fallback_*.jpg` 物理文件拷贝覆盖 Android 客户端 `res/drawable` 对应资源，大幅优化打包体积
- [x] 6.2 清理 Android 客户端中任何可能多余的 PNG 格式 fallback 资源



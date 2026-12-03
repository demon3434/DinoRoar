# 设计与实现方案

## 1. 源图片路径与格式
服务端的 11 张最新 3D 恐龙系列图片（256x256 像素，PNG 格式）位于：
`E:\home\lyc\Documents\code\DinoRoar\backend\app\static\images\default_stickers\`

## 2. 目标路径与格式
Android 本地对应的 11 张贴纸图片（WEBP 格式）位于：
`E:\home\lyc\Documents\code\DinoRoar-Android\app\src\main\res\drawable\`

## 3. 同步转换机制
为了避免像素失真及引入有损压缩噪点，采用 Python 的 Pillow 库以 `lossless=True`（无损模式）保存 WebP，确保可见像素（Alpha > 0 的区域）的像素差异率降低至绝对的 **0.00%**。

执行脚本位于 `scratch/sync_stickers.py`，其关键转换保存逻辑为：
```python
img = Image.open(png_file).convert("RGBA")
resized_img = img.resize((256, 256), Image.Resampling.LANCZOS)
resized_img.save(webp_file, "WEBP", lossless=True)
```
此方法在保证像素无损的同时，相较于原 PNG 文件大小能够优化减少 20%~30% 的文件体积，十分符合 Android App 轻量化要求。

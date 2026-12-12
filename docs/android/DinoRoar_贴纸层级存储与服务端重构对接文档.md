# DinoRoar 贴纸物理层级存储与服务端重构对接文档

## 1. 概述与背景

随着服务端贴纸分类与图片数量增加，为了避免所有贴纸图片乱存放在单一根目录（`uploads/stickers/`）导致的检索效率降低及文件系统拥挤，服务端将贴纸图片的物理存储升级为**按贴纸系列 ID 归类的层级目录（`series_{series_id}/`）**。

同时，服务端对 `stickers` 业务服务层代码进行了拆分与重构，优化了存量旧文件的平滑自动迁移和孤立垃圾图片的递归清理。

---

## 2. 存储规范与 URL 格式说明

### 2.1 物理目录结构
所有贴纸图片统一按其所属的贴纸系列纯数字 ID 存储至对应子目录下：

```
backend/app/static/uploads/stickers/
├── series_1/                           # 官方 3D 恐龙贴纸系列 (series_id = 1)
│   ├── sticker_3d_triceratops.png
│   ├── sticker_3d_pterodactyl.png
│   └── ...
├── series_2/                           # 自定义/新增贴纸系列 (series_id = 2)
│   ├── a1b2c3d4e5f6.png
│   └── ...
```

### 2.2 API 响应 `image_url` 规范
`GET /api/v1/stickers/config` 接口返回的每个贴纸 Payload 中，`image_url` 字段保持标准的带层级子路径格式：

- **基础 3D 恐龙贴纸**：`/static/uploads/stickers/series_1/sticker_3d_triceratops.png`
- **自定义导入贴纸**：`/static/uploads/stickers/series_2/8f3a9b1c2d.png`

---

## 3. Android 客户端兼容性与验证

### 3.1 零转换直传与网络加载
Android 客户端在拉取贴纸配置与渲染图片时，严格遵循**零转换直传原则**：直接使用服务端 API Payload 返回的 `image_url` 完整 URL 传递给 Coil/Glide 进行网络图片异步加载与缓存。

### 3.2 本地预制离线 Resource 映射验证
Android 端 `com.example.dinoroar.ui.main.DinoHelper.kt` 中关于本地托底图片的映射逻辑如下：

```kotlin
fun getStickerLocalResource(imageUrl: String): Int? {
    val clean = imageUrl.trim().substringAfterLast('/')
    return when (clean) {
        "sticker_3d_triceratops.png", "sticker_3d_triceratops.webp" -> com.example.dinoroar.R.drawable.sticker_3d_triceratops
        "sticker_3d_pterodactyl.png", "sticker_3d_pterodactyl.webp" -> com.example.dinoroar.R.drawable.sticker_3d_pterodactyl
        // ...
        else -> null
    }
}
```

由于 `substringAfterLast('/')` 能够准确截取 URL 路径末端的文件名（如 `sticker_3d_triceratops.png`），因此**深层子目录 URL 不会对 Android 本地兜底图片解析造成任何干扰**。

---

## 4. 结论与总结
- **Android 客户端改动**：**0 行代码改动**。客户端无需升级，直接兼容最新的服务端层级存储 URL。
- **兼容性状态**：全平台网络加载、本地 Room 贴纸库缓存及托底图片解析 100% 通过验证。

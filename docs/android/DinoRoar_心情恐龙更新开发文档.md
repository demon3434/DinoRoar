# DinoRoar 心情恐龙与贴纸更替协同开发文档

## 1. 变更背景与目的
由于心情配置中第 6 档“一般”的心情恐龙（原名“懒懒甲龙”）与第 7 档“紧张”的“缩壳甲龙”品种发生了重复，且原“缩壳甲龙”的 3D 图片存在形态学错误（多出了前肢，且缺乏明显的甲片和尾锤特征）。
为了提升产品的艺术审美与恐龙知识的规范性，本次变更将：
1. **替换**：第 6 档心情恐龙及其贴纸更替为 **“佛系迅猛龙”（Velociraptor）**。
2. **重绘**：重新设计第 7 档 **“缩壳甲龙”（Ankylosaurus_scared）**，去掉前爪，增加了厚重的骨质甲壳与尾锤，使其符合缩进壳里的紧张委屈形象。

---

## 2. 服务端接口与数据库调整
FastAPI 服务端已完成对 `dino_config` 和 `sticker_configs` 预设数据的更新：
1. **DinoConfig 变动 (ID: 6)**:
   * `legacy_key`: `Ankylosaurus` $\rightarrow$ `Velociraptor`
   * `name`: `懒懒甲龙` $\rightarrow$ `佛系迅猛龙`
   * `image_url`: `mood_ankylosaurus.png` $\rightarrow$ `mood_velociraptor.png`
2. **StickerConfig 变动 (ID: 1006)**:
   * `name`: `甲龙` $\rightarrow$ `迅猛龙`
   * `image_url`: `mood_ankylosaurus.png` $\rightarrow$ `mood_velociraptor.png`
3. **StickerConfig 变动 (ID: 1007)**:
   * `name`: `甲龙` (贴纸的名称叫 `甲龙`，而心情恐龙 ID 7 依旧叫 `缩壳甲龙`)
4. **接口兼容性 (向下兼容)**:
   * 后端在日记上传与同步接口（`/api/logs/sync`）中，在 `LEGACY_REDIRECT` 对接字典中新增了 `"Ankylosaurus": "Velociraptor"`。老版本客户端若依然上传 `"Ankylosaurus"` 字符串，服务端在入库时会自动将其重定向并存储为迅猛龙对应的 `mood_dino_id = 6`。

---

## 3. Android 客户端改造细则

### 3.1 本地静态资源 (Res) 更新
引入了全新的 3D 黏土风格、无影子纯白背景图片，其尺寸与原恐龙资源规格完美对齐：
* **心情恐龙图片规范**：`509 x 509` 像素。
  * 新增 `app/src/main/res/drawable/mood_velociraptor.webp`
  * 覆盖 `app/src/main/res/drawable/mood_ankylosaurus_scared.webp` (重绘版)
* **普通立姿贴纸规范**：`1024 x 1024` 像素。
  * 新增 `app/src/main/res/drawable/velociraptor.webp`

### 3.2 离线数据库种子资产更新
修改了 `app/src/main/assets/dinos_init.json`，确保在断网首次冷启动时，Room 初始化建立的 `dino_config` 表中，ID 为 6 的记录与服务端一致：
```json
  {
    "id": 6,
    "legacyKey": "Velociraptor",
    "name": "佛系迅猛龙",
    "moodLabel": "😐 一般",
    "moodTip": "平静的一天也很美好，休息一下吧！",
    "imageUrl": "mood_velociraptor.png",
    "moodScore": 5,
    "sortOrder": 6,
    "isActive": 1
  }
```

### 3.3 业务代码对齐 (代码段修改)
1. **DinoHelper.kt**:
   * 将 `moodId = 6` 和贴纸 ID `1006` 对应的 Drawable 返回路由，变更为 `R.drawable.mood_velociraptor`。
   * 在字符串映射 `getStickerLocalResource(imageUrl: String)` 中，增加 `"mood_velociraptor.png"` 及 `"Velociraptor"` 到 `R.drawable.mood_velociraptor` 的转换。
   * **历史兼容**：在 `getStickerLocalResource` 映射中，保留对旧版键 `"Ankylosaurus"` 的支持，但将其 Drawable 降级重定向至新版 `R.drawable.mood_velociraptor`。
2. **LogCreateScreen.kt**:
   * 将日记创建页面的下拉配置 fallback 数组中，第 6 档的 Triple 绑定更新为佛系迅猛龙。
   * 在 `legacyToIdMap` 中注入 `"Velociraptor" to "1006"`，以便对新贴纸的离线解析。
3. **LogDetailScreen.kt 和 DiaryLogCard.kt**:
   * 同步更新 `legacyToIdMap` 贴纸转换字典，添加对新版 `"Velociraptor"` 字符串的解析支持。

---

## 4. 双端数据同步与最终一致性说明
Android 客户端启动与同步服务在登录时，会自动拉取服务端的 `/api/dino/config` 配置。Room 的 `dino_config` 本地缓存表会随之做 upsert 覆盖。这意味着即使用户处于老版本升级上来的脏数据环境中，一旦发生首次网络连接，本地的“懒懒甲龙”缓存就会自动热更新为“佛系迅猛龙”，双端数据保持 100% 一致。

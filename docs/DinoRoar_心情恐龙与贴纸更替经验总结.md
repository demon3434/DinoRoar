# DinoRoar 心情恐龙与贴纸更替经验总结与规范指南

为保证未来对系统内的“心情恐龙”及“配套贴纸”进行增、删、改等维护操作时，能够高效对接、平滑过渡并规避历史教训，特整理此避坑与实战指南。

---

## 1. 核心教训与规范

### 1.1 图像背景“去影子（软阴影）”教训
* **教训**：AI 渲染生成的 3D 卡通恐龙原画通常自带精美的柔和阴影（Soft Shadow）和微灰的白背景。若不进行去影直接存盘，在 Android 端或 Web 端的日记流、心情大屏中渲染时，会由于背景色与纯白卡片不匹配而出现“脏边”、“灰色色块悬浮”或“排版撕裂”等尴尬视觉效果。
* **规范**：今后所有新增或更替的心情恐龙与贴纸图片，在发布落盘前**必须**执行“去影子底色”处理。
* **解决方案**：使用 Python 脚本分析图像的 RGBA 通道，将 RGB 亮度均高于阈值（如 $230 \sim 238$）的背景软阴影区域强行设为纯白色（$255, 255, 255$），保留完全纯净的纯白底色，以完美融合 UI。

### 1.2 分辨率与尺寸强约束规范
不同业务场景下的恐龙图片尺寸有严格的标准对齐：
* **心情恐龙表情图片**（用于日记记录心情、大屏天气折线图等）：分辨率必须严格采用 **`509 * 509` 像素**。
* **系统预设贴纸图片**（用于贴纸商城、日记排版）：分辨率必须严格采用 **`1024 * 1024` 像素**。
* **用户 Web 自定义裁剪贴纸**：裁剪导出分辨率固定为 **`256 * 256` 像素**（通过 Cropper.js 裁剪参数控制）。
* **格式对齐**：服务端静态文件夹中统一保存 `.png` 格式；Android 客户端对应资源中必须通过格式压缩另存为高效的 `.webp` 格式以压缩包体积。

---

## 2. 数据库迁移与历史兼容性原则

### 2.1 历史数据的平滑重定向（向下兼容）
* **痛点**：若将已存在的心情恐龙 `legacy_key` 从 `"Ankylosaurus"` 变更为 `"Velociraptor"`，存量历史日记数据库里依然存储着旧的英文字符串标识。如果旧客户端未更新强制上传旧 key，或者服务端在加载历史记录解析旧 key 时找不到对应恐龙，会导致**空指针异常或界面闪退**。
* **策略**：
  1. **服务端兼容层**：在后端 `migrate_mood_dino.py` 和日记同步接口中设立重定向字典 `LEGACY_REDIRECT`，如 `"Ankylosaurus": "Velociraptor"`。老数据在做大屏心情分值及日记统计时，会自动进行平滑重定向，不需要物理改写历史日志的文本列。
  2. **客户端兼容层**：在 Android 端的 `DinoHelper.kt` 中保留对老 key `"Ankylosaurus"` 的获取逻辑，使其 Drawable 依然能成功获取并指向新版迅猛龙的 `R.drawable.mood_velociraptor`，防止历史日记崩盘。

### 2.2 数据库 Seeding 强更新（自愈性）
* **痛点**：在已初始化的老数据库上运行迁移脚本时，通常开发者只写了 `INSERT OR IGNORE` 逻辑。这会导致即使代码更新了，数据库里的老配置（如 ID=6 的“懒懒甲龙”）仍然保留，无法完成热升级。
* **策略**：迁移脚本和初始化入口在 `INSERT OR IGNORE` 之外，必须显式对更名/变更图像路径的 ID 执行特定的 `UPDATE` 语句：
  ```sql
  UPDATE dino_config SET legacy_key = 'Velociraptor', name = '佛系迅猛龙', image_url = 'mood_velociraptor.png' WHERE id = 6;
  UPDATE sticker_configs SET name = '迅猛龙', image_url = 'mood_velociraptor.png' WHERE id = 1006;
  ```

---

## 3. 双端代码修改检查清单 (Cheat Sheet)

若今后需要对某档心情/贴纸进行增删改，必须同步调整以下文件：

### 3.1 后端服务 (dino-backend)
1. **静态资源**：`backend/app/static/images/dinosaurs/`
2. **升级迁移**：`backend/migrate_mood_dino.py`（更新初始化列表、增加重定向项，以及底层的 UPDATE 强刷逻辑）。
3. **种子同步**：`backend/app/main.py`（`initial_dinos` 种子列表，`default_stickers` 贴纸初始化列表）。
4. **前端模板与逻辑**：
   * `backend/app/templates/diary.html` （日记心情下拉框选项名/值）。
   * `backend/app/static/js/` 目录下的 `diary.js`, `diary_detail.js`, `overview.js` （静态 fallback 数据更新）。

### 3.2 客户端服务 (DinoRoar-Android)
1. **静态资源**：`app/src/main/res/drawable/`（落盘 `.webp` 心情图与贴纸图）。
2. **种子配置**：`app/src/main/assets/dinos_init.json`（更新初始离线数据属性以保证首次冷启动一致性）。
3. **Drawable 与名称绑定**：`app/src/main/java/com/example/dinoroar/ui/main/DinoHelper.kt`。
   * `getDinoResource()` 心情和贴纸 Drawable 映射；
   * `getDinoName()` 恐龙中文名硬编码函数更新；
   * `getStickerLocalResource()` 文字/图片名向 Drawable 转化函数（增加新 key 匹配并加入老 key 的降级映射）。
4. **逻辑页面**：
   * `LogCreateScreen.kt`（日记创建页的心情 Triple 数组及 `legacyToIdMap`）。
   * `LogDetailScreen.kt` & `DiaryLogCard.kt`（`legacyToIdMap` 贴纸转换表）。

---

## 4. 架构与性能防范约束

1. **单个文件行数强上限 (< 500 行)**：
   * **准则**：根据项目规范（`AGENTS.md`），禁止在 Python 或 Web 页面中编写超过 500 行的巨型文件。
   * **实战案例**：本次重构中，`main.py` 膨胀到了 509 行。我们及时将 mDNS 广播机制与 UDP 发现响应服务完全抽离、解耦至 `backend/app/services/mdns_discovery.py`，使主模块文件缩减至 412 行，成功优化了代码可读性与后期维护度。未来开发必须时刻遵循此职责单一原则进行模块解耦。

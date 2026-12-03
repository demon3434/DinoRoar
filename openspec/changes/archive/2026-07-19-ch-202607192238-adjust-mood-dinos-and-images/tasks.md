## 1. 图像资源处理与格式转换

- [x] 1.1 使用 Pillow 库将 `mood_velociraptor_sitting_no_shadow_1784472553666.png` 缩放至 `509 x 509` 像素，另存为 `mood_velociraptor.png`；同时转换为 `.webp` 格式并命名为 `mood_velociraptor.webp`。
- [x] 1.2 将 `velociraptor_no_shadow_1784472170973.png` 缩放至 `1024 x 1024` 像素，另存为 `velociraptor.png`；同时转换为 `.webp` 格式并命名为 `velociraptor.webp`。
- [x] 1.3 将 `mood_ankylosaurus_scared_1784471259623.png` 缩放至 `509 x 509` 像素，覆盖保存为 `mood_ankylosaurus_scared.png`；同时转换为 `.webp` 格式并覆盖保存为 `mood_ankylosaurus_scared.webp`。
- [x] 1.4 将生成好的 `.png` 新图片全部复制拷贝至服务端的静态文件夹：`backend/app/static/images/dinosaurs/`。
- [x] 1.5 将转换出的 `.webp` 新图片全部复制拷贝至 Android 端的资源文件夹：`app/src/main/res/drawable/`。

## 2. 服务端数据库与代码修改

- [x] 2.1 修改服务端的 `backend/migrate_mood_dino.py`：更新初始恐龙列表中第 6 档心情配置（将 `Ankylosaurus` 替换为 `Velociraptor`，更名为“佛系迅猛龙”，图片地址改为 `mood_velociraptor.png`），在 `LEGACY_REDIRECT` 字典中注入 `"Ankylosaurus": "Velociraptor"`。
- [x] 2.2 修改 `backend/app/main.py`：在 `default_stickers` 中将贴纸 ID 1006 对应的图片设为 `mood_velociraptor.png`，名称变更为“迅猛龙”；更新自增种子配置 `initial_dinos` 中的第 6 档条目。
- [x] 2.3 重构服务端的 `backend/app/main.py`：解耦剥离部分长函数（如 mDNS 广播机制），确保重构后 `main.py` 的行数降至 500 行以内。
- [x] 2.4 在本地执行 `migrate_mood_dino.py` 以纠正开发环境下的 SQLite 数据库 `dinoroar.db` 并完成验证。

## 3. Web 前端代码更新

- [x] 3.1 修改 `backend/app/templates/diary.html`：将日记心情选择下拉框中的选项值由 `Ankylosaurus` 变更为 `Velociraptor`，并更新其中文名字为“佛系迅猛龙”。
- [x] 3.2 修改 `backend/app/static/js/` 目录下的 `diary.js`、`diary_detail.js` 和 `overview.js`，将写死的 `Ankylosaurus` 配置值及图片路径同步更改为 `Velociraptor` 与 `mood_velociraptor.png`。

## 4. Android 客户端代码更新

- [x] 4.1 修改离线数据资产 `app/src/main/assets/dinos_init.json`，把 id=6 恐龙对应的属性（`legacyKey` 设为 `Velociraptor`，`name` 设为 `佛系迅猛龙`，`imageUrl` 设为 `mood_velociraptor.png`）。
- [x] 4.2 修改 `app/src/main/java/com/example/dinoroar/ui/main/DinoHelper.kt`，将配置 ID 6 以及贴纸 ID 1006 的图片 Drawable 绑定指向 `R.drawable.mood_velociraptor`；并分别追加对字符串 `"Velociraptor"` 以及历史兼容对齐项 `"Ankylosaurus"` 映射至 `R.drawable.mood_velociraptor` 的逻辑。
- [x] 4.3 修改 `app/src/main/java/com/example/dinoroar/ui/diary/LogCreateScreen.kt`：把日记心情选择 Triple 数组中第 6 档的图标换为 `R.drawable.mood_velociraptor`，名称换为“佛系迅猛龙 😐 一般”；在 `legacyToIdMap` 中新增 `"Velociraptor" to "1006"`。
- [x] 4.4 修改 `LogDetailScreen.kt` 和 `DiaryLogCard.kt` 中的 `legacyToIdMap` 静态映射，同步加入对 `"Velociraptor"` 的支持。
- [x] 4.5 在 `DinoRoar-Android/docs/` 目录下，用中文撰写详细的开发同步与接口对接文档，并命名为 `DinoRoar_心情恐龙更新开发文档.md`。

## 5. 部署与编译发布

- [x] 5.1 本地终端运行 `./deploy.ps1` 脚本，将修改后的代码和数据库打包，自动通过 SCP 传输并用 Docker 重新部署到 186 服务端上。
- [x] 5.2 访问网页管理端 `http://192.168.7.186:8080/login`，检查佛系迅猛龙和重绘后的缩壳甲龙在前端显示正常。
- [x] 5.3 在 Android 项目根目录下执行 `gradlew.bat assembleRelease` 编译出 release-apk。
- [x] 5.4 在手机端运行新编译包，测试冷启动与登录，验证 Room 本地表同步拉取到了新版迅猛龙数据，且心情大屏和贴纸包均能正确无误地渲染显示新图。

# ch-202607121501-ui-refinement-and-uploading-states tasks

## 1. 数据库 Room Schema 迁移
- [x] 1.1 `Entities.kt` 的 `LogEntity` 添加 `isLocalOnly: Boolean = false` 字段
- [x] 1.2 `DinoDatabase.kt` 版本号升至 6，增加并注册 `MIGRATION_5_6`
- [x] 1.3 `DatabaseModule.kt` 注册该迁移逻辑
- [x] 1.4 `Daos.kt` 升级 `LogDao.markSynced` SQL 语句同时重置 `isLocalOnly` 为 0

## 2. 同步器业务漏损修补
- [x] 2.1 `SyncManager.kt` 过滤待同步日志 payload，过滤掉 `isLocalOnly == true` 的树洞日记
- [x] 2.2 `SyncManager.kt` 拉取合并云端日志时将 `isLocalOnly` 设为 `false`

## 3. 编辑页面 UI 按钮重构与配色线条精修
- [x] 3.1 `LogCreateScreen.kt` 网格重排为“本机在左，录制在右”的 3x2 行列布局
- [x] 3.2 优化霓虹渐变框线剔除透明以防线条融入背景，并且为 `isLight` 按钮提供明亮的彩色霓虹半透底色，提高文字可读性
- [x] 3.3 附件更名 BasicTextField 提示词改“证据”为“留念”，并加设明显可见的边框线
- [x] 3.4 清理 `LogCreateScreen.kt` 里面所有的“证据”中文字眼改为“留念”
- [x] 3.5 在 `performSaveDiary` 中将 `isLocalOnly` 设为 `skipSync` 进行存盘

## 4. 主页状态与精确时间格式对齐
- [x] 4.1 `MainScreen.kt` 日记条目云朵状态增加“正在保存，请等待...”的⏳动态上传提示
- [x] 4.2 清洗 `MainScreen.kt` Toast 与提示话术中所有的“证据”字样为“留念”
- [x] 4.3 `MainScreen.kt` 与 Web 端 `dashboard.html` 精确时间到秒格式为 `YYYY-MM-DD HH:mm:ss`

## 5. 编译、部署与测试验证
- [x] 5.1 运行 Android 单元测试
- [x] 5.2 重新部署 186 服务端并重新编译 Release APK

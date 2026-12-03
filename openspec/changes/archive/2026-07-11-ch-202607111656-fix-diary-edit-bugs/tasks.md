## 1. 优化锁屏拦截与九宫格安全防窥

- [x] 1.1 修改 `Navigation.kt` 中的生命周期观察器逻辑，当 `event == Lifecycle.Event.ON_STOP` 时，同时判断并跳过 `securePrefs.isCameraActive` 与 `securePrefs.isExternalActivityActive` 两种状态，拦截误触锁屏。
- [x] 1.2 修改 `NineGridLockScreen.kt` 中 `DinoImageCard` 的 `borderColor` 设置，去除被选中高亮状态。使九宫格卡片边框在点击后始终保持哑光的 `cardBorderDefault`，消除红框/蓝框高亮。
- [x] 1.3 重构 `NineGridLockScreen.kt`。在 `NineGridLockScreen` 组件内引入用于混淆进度的 `displaySequence` 列表。点击恐龙时，在 `inputSequence` 存入真实值的同时向 `displaySequence` 存入一个随机的 `1~5` 恐龙 ID。
- [x] 1.4 在 `NineGridLockScreen.kt` 中添加重合碰撞避免：当输入达到 3 位且发现 `displaySequence` 与密码序列 `correctList` 完全重合时，强行将最后一项替换为与密码最后一位不同的其他恐龙 ID。使上方 3 个槽位绑定 `displaySequence` 展示，且在 `isError` 重置时同步清理。

## 2. 恐龙心情图标设计与双端同步

- [x] 2.1 使用 `generate_image` 工具生成这 5 只心情恐龙的全新 3D 萌系卡通图标（`Triceratops`, `Pterodactyl`, `T-Rex`, `Brachiosaurus`, `Stegosaurus`）。
- [x] 2.2 将生成的心情恐龙图标保存覆盖到手机端本地项目资源：`app/src/main/res/drawable/` 目录下的 `.jpg` 文件（`triceratops.jpg` 等）。
- [x] 2.3 将生成的心情恐龙图标以 `.png` 格式写入 Web 端本地项目资源：`e:\home\lyc\Documents\code\DinoRoar\backend\app\static\images\dinosaurs/` 目录下的同名文件。

## 3. 修复视频预览与安全播放

- [x] 3.1 修改 `LogCreateScreen.kt` 中已选视频列表的点击事件。当播放视频时，先判断视频 `uri` 的 scheme 是否为 `file`，若是，则调用 `FileProvider.getUriForFile` 包装成安全的 `content://` 协议 Uri 传入外部播放器 Intent，预防 `FileUriExposedException` 闪退。
- [x] 3.2 优化 `LogCreateScreen.kt` 里的视频缩略图获取逻辑 `rememberVideoThumbnail`。将硬编码的 `1000` 微秒获取帧改为 `-1` 以寻找任意可用帧；并将 `retriever.setDataSource` 数据源加载逻辑改为通过 `context.contentResolver.openFileDescriptor` 读取 FD 传入，从而避开读取权限障碍。

## 4. 规范多媒体附件生命周期管理（增量去重与延迟删除）

- [x] 4.1 在 `LogCreateScreen.kt` 的 `LogCreateScreen` 组件中，使用 `remember` 声明并初始化一个包含初始附件实体数据的副本列表 `initialAttachments`。在日记信息首次加载时（即从数据库读取已有附件时），将已加载到的 `AttachmentEntity` 记录填入 `initialAttachments` 中。
- [x] 4.2 优化 UI 删除音频附件按钮的 `onClick` 逻辑。删除时判断该音频文件绝对路径是否在 `initialAttachments` 之中。若是已有附件，则仅将其从当前 `recordedFiles` 列表中 `remove` 移出（保留本地物理文件，在保存时统一处理）；若为新录制的音频，则允许其在 UI 移除时同时调用 `voiceFile.delete()`。
- [x] 4.3 重构日记保存逻辑 `performSaveDiary`，进行增量附件保存与删除：
  - 通过比对绝对路径，对比 `initialAttachments` 与当前的 `selectedImageUris`、`selectedVideoUris`、`recordedFiles`。对于任何包含在 `initialAttachments` 中、但已不再存在于当前选择列表中的旧附件实体，在数据库中调用 `repository.deleteAttachment(uuid)`，并在 IO 协程中执行 `File(localFilePath).delete()` 物理删除。
  - 保存时，比对当前待保存的文件路径。凡是其绝对路径已存在于 `initialAttachments` 中，说明是已有附件，直接跳过不压缩且不再插入数据库；只有那些绝对路径不匹配 initialAttachments 的文件，才判定为新附件，对其执行压缩并生成 AttachmentEntity 写入数据库。
- [x] 4.4 确保 `LogCreateScreen.kt` 在 `LaunchedEffect(Unit)` 和 `onDispose` 中，将 `securePrefs.isCameraActive` 与 `securePrefs.isExternalActivityActive` 状态都安全归位为 `false`。

## 5. 心情恐龙二级单选页面开发与主页面改动

- [x] 5.1 在 `LogCreateScreen.kt` 中设计并开发全屏覆盖的心情单选二级页面视图（可设计为一个名为 `LogMoodSelectView` 的 Composable 组件，由 `showMoodSelectScreen` 状态控制其显隐）。在此二级页面中，以精美网格的形式展示新生成的 3D 卡通心情恐龙小图标以及对应的心情文字描述，点击某一项后更新 `selectedMoodDino` 并自动关闭二级页面。
- [x] 5.2 修改 `LogCreateScreen.kt` 的日记编辑主页面，将原本的横向心情平铺选块改为“当前选择心情展示卡片”，点击该卡片能够将 `showMoodSelectScreen` 设为 `true` 以拉起二级心情选择页面。

## 6. 部署与同步验证

- [x] 6.1 运行本地 `e:\home\lyc\Documents\code\DinoRoar` 目录下的 `deploy.ps1` 脚本，打包最新的 backend 项目（含更新后的 dinosaurs 静态图标），将其一键部署至 `192.168.7.186` 远程 Docker 服务器。
- [x] 6.2 验证在日记编辑界面中，点击“实时拍照”、“实时录像”、打开相册、播放视频等操作时，退后台重新进入时不会再误进入“恐龙伪装/九宫格”解锁界面。
- [x] 6.3 验证在日记编辑模式下，实时录像的视频能正常渲染预览缩略图，点击播放能够拉起外部播放器且无卡死或闪退。
- [x] 6.4 验证在编辑日记时，多次点击“暂存到树洞”或“存入秘密基地”进行保存，数据库中的多媒体附件记录数量正确，不会无故翻倍。
- [x] 6.5 验证删除某个已有音频/视频后点击保存，该附件被正常删除且在本地物理删除；而若是删除后取消编辑直接退出，原有物理文件不会丢失且数据库附件完整。
- [x] 6.6 验证 Web 端日记预览页面（部署在 186 服务器）中的多媒体附件和恐龙心情小图标能够与手机端同步呈现，且全新 3D 图标无偏差加载。
- [x] 6.7 验证九宫格解锁在点击恐龙时卡片无红框/蓝框高亮色框。
- [x] 6.8 验证九宫格解锁上方指示槽中显示的恐龙图案为随机混淆图案，即使输入完全正确的密码，上方的恐龙序列也与密码不一致，但在输入完 3 个且密码正确时仍能成功解锁。

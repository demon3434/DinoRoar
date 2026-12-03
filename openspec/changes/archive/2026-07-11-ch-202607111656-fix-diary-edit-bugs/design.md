## Context

在目前的 DinoRoar-Android 客户端中，日记编辑（`LogCreateScreen.kt`）和页面导航锁定监听（`Navigation.kt`）存在以下设计与实现层面的缺陷，导致用户体验不佳且伴有 App 闪退：
1. **解锁误触发**：锁屏监听仅跳过 `isCameraActive == true`。但对于启动系统录音器、播放本地视频、选择本地文件等其他唤起系统或外部应用的场景，虽然将 `isExternalActivityActive` 设为了 `true`，却没有在 Navigation 锁定逻辑中被放行。这导致只要 these 外部 Activity 一启动，主 Activity 走 `ON_STOP` 时便会向导航栈推入解锁页面，使用户返回时被迫重新解锁。
2. **本地视频播放闪退**：日记重新加载时，本地多媒体附件是以 `file://` 协议的 `Uri.fromFile(file)` 形式重新装载的。当调用系统播放器播放本地视频时，直接在 Intent 中传递了 `file://` 协议的 Uri，这在 Android 7.0 (TargetSDK >= 24) 系统上直接触发了 `FileUriExposedException` 导致闪退。
3. **视频缩略图提取失败**：`rememberVideoThumbnail` 硬编码获取 `1000` 微秒（1毫秒）处的帧，极易因为视频初期无有效帧而返回 `null`。同时，在后台协程中解码 FileProvider Uri 的数据源时可能会遇到读取权限限制。
4. **多媒体附件数加倍与误删**：保存日记逻辑采用遍历 UI 列表全部插入的方式。在编辑已有日记时，没有区分“已存在附件”与“新附件”，造成每次保存都重复压缩与在数据库里生成全新 UUID 的记录，且同时指向同一个本地文件。在 UI 上删除加倍的冗余项时，点击删除音频按钮直接调用了 `voiceFile.delete()` 删除了本地物理文件，由于数据库里的多条记录其实指向同一个文件，这导致其他正常附件的物理文件也随之消失。此外，在 UI 上一删除就立刻物理删除原有文件的做法，若用户随后选择取消编辑退出，也会造成已有文件的永久丢失。
5. **心情展示拥挤且占空间**：日记编辑主界面的头部平铺展示心情恐龙，在恐龙增多或横屏时展示受阻（横向强行挤下 5 个），且大幅度抢占了编辑区域空间，需要收纳到二级单选页面下，且恐龙图标需要替换和与 Web 端同步发布。
6. **九宫格解锁易被窥视**：当前九宫格输入时，被点击的卡片会显示明显的亮色高亮框，且上方指示器会显示用户输入的真实恐龙图案，易造成密码泄露，安全等级不足。

## Goals / Non-Goals

**Goals:**
- 拦截并在调用外部 Activity 期间屏蔽恐龙锁屏/解锁界面的出现，确保日记编辑与浏览的连贯体验。
- 修复视频缩略图失效与本地视频播放卡死闪退的问题。
- 规范日记多媒体附件的生命周期：实现保存时自动去重，只保存新增附件；实现删除的事务性，点击保存时才物理清理已删除的旧附件；删除已有附件时避免物理文件误删；用户放弃编辑时原有文件安全保留。
- 优化心情选择界面体验：改为主页面显示所选心情，点击拉起局部全屏的心情选择二级视图进行单选；设计一套精美的 3D 卡通心情恐龙小图标，并与 Web 端展示同步，重新部署至远程测试服务器。
- 升级解锁交互安全性：移除九宫格卡片的点击选中高亮框，且使上方进度指示框显示的恐龙图案完全随机生成，实现视觉防窥机制。

**Non-Goals:**
- 重新设计或改变锁屏本身（九宫格或跑酷小游戏）的解锁校验逻辑。
- 改变数据库同步（`SyncManager`）与后端接口的数据传输字段。

## Decisions

### 1. 外部 Activity 下的锁屏豁免机制
- **选择**：修改 `Navigation.kt` 中生命周期 ON_STOP 状态下的锁定逻辑。不仅拦截 `securePrefs.isCameraActive`，也拦截 `securePrefs.isExternalActivityActive`。
- **Rationale**：只要这两个状态中有一个为 `true`，就意味着当前虽然走到了 ON_STOP，但实际上是因为 App 调用了系统相机、录像机、播放器或文件管理器。此时不推入锁定栈，待用户操作完毕返回时能够无缝继续。

### 2. 视频安全播放与缩略图提取优化
- **选择**：
  - 视频播放：当点击视频附件播放时，判断 `uri.scheme`。如果为 `file`，使用 `FileProvider.getUriForFile(context, "com.example.dinoroar.fileprovider", File(uri.path!!))` 将其包装为 content 类型的 Uri 传递给播放器 Intent。
  - 缩略图获取：在 `rememberVideoThumbnail` 中，改用 `retriever.getFrameAtTime(-1)`（自适应寻找第一个可用关键帧）。为了彻底规避不同系统版本下 FileProvider Uri 在后台协程的读取权限问题，使用 `context.contentResolver.openFileDescriptor(uri, "r")` 获取 `ParcelFileDescriptor`，然后利用 `retriever.setDataSource(pfd.fileDescriptor)` 设置数据源。

### 3. 多媒体附件增量去重与延迟删除机制
- **选择**：在 `LogCreateScreen.kt` 中建立初始附件状态对比机制。
  - **加载时**：定义 `initialAttachments: List<AttachmentEntity>` 保存加载日记时的初始附件实体列表。
  - **删除时（UI 操作）**：
    - 当点击删除音频时，检查被删音频的路径是否属于 `initialAttachments`。如果是已有的，不调用 `delete()`，仅从 `recordedFiles` 移除，等待用户确认保存时统一删除；若是此界面新录制的，在 UI 删除时直接调用 `delete()` 清理物理文件以防止未保存时残留。
  - **保存时（`performSaveDiary`）**：
    - **识别已删除的旧附件**：遍历 `initialAttachments`。对于任何在当前 `selectedImageUris`、`selectedVideoUris` 和 `recordedFiles` 中都不存在其路径的初始附件，说明被用户在界面中移除了。在数据库中调用 `repository.deleteAttachment(att.uuid)` 删除该附件，并安全删除本地物理文件（`File(att.localFilePath).delete()`）。
    - **去重新增的附件**：保存时不再无脑处理全部 UI 列表。我们将当前列表与 `initialAttachments` 比对：对于那些物理绝对路径已存在于 `initialAttachments` 列表里的项，直接忽略，不进行压缩也不再插入数据库；只有那些物理路径不在 initialAttachments 中的新加项（包括 content 协议 of 临时 Uri 和新录音），才进行压缩，生成全新的 `AttachmentEntity` 写入数据库。

### 4. 心情选择二级页面与小图标同步及部署方案
- **选择**：
  - **组件化局部全屏二级页面**：在 `LogCreateScreen.kt` 内部建立一个由局部 `MutableState<Boolean>`（如 `showMoodSelectScreen`）控制的覆盖全屏 `Box` 视图。该视图顶层展示，带有统一的“返回”按钮、列表展示所有恐龙心情，点击某一项后直接更新外层的 `selectedMoodDino` 并重置状态为 `showMoodSelectScreen = false`。
  - **小图标升级生成**：针对 `Triceratops`（三角龙）、`Pterodactyl`（翼手龙）、`T-Rex`（霸王龙）、`Brachiosaurus`（雷龙）、`Stegosaurus`（剑龙），使用 `generate_image` 生成萌系可爱的 3D 风格卡通恐龙心情图标，生成后覆盖：
    1. 客户端本地：`app/src/main/res/drawable/` 下的同名 `.jpg` 图标。
    2. Web 端本地：`e:\home\lyc\Documents\code\DinoRoar\backend\app\static\images\dinosaurs/` 下的同名 `.png` 图标。
  - **部署与同步**：由于 Web 端的静态资源发生了更改，并且要求部署到远程 186 服务器。在完成资源替换后，在本地终端的 `e:\home\lyc\Documents\code\DinoRoar` 下运行部署脚本 `powershell -ExecutionPolicy Bypass -File deploy.ps1`，自动将更新后的 Web 代码与小图标打包上传并使用 Docker Compose 重新构建与启动。

### 5. 九宫格防窥混淆交互方案
- **选择**：
  - **九宫格高亮去除**：在 `NineGridLockScreen.kt` 的 `DinoImageCard` 中，弃用 `isSelected` 驱动的 `borderColor` 动态高亮逻辑。无论点击与否，除按压回弹以外，其卡片边框在默认及选中时均保持为哑光的 `cardBorderDefault`，去除一切明亮红框或蓝框视觉反馈。
  - **指示器槽图案随机混淆**：
    - 在 `NineGridLockScreen` 中，除了存储真实输入序列的 `inputSequence` 之外，引入一个同样长度的 `displaySequence: SnapshotStateList<Int>`。
    - 当用户点击一个恐龙输入时，`inputSequence` 压入真实的 `dinoId`，而 `displaySequence` 则随机压入一个 `1~5` 范围的随机恐龙 ID。
    - **防止偶然完全一致**：当 `displaySequence.size == correctList.size`（即输满 3 位时），比对两组序列：如果 `displaySequence` 的 3 个恐龙与 `correctList`（即解锁密码）完全一致，强行将 `displaySequence` 最后一个元素替换为与 `correctList` 最后一个元素不同的恐龙 ID，从而确保视觉展现绝对不等于正确答案。
    - 在出错重置（`isError == true` 时延迟 1 秒触发清空）和解锁成功时，将 `displaySequence` 进行 `.clear()`，确保生命周期与 `inputSequence` 严格同步。

## Risks / Trade-offs

- **[Risk 1]**：外部 Activity 被异常强杀或调用失败，导致 `isExternalActivityActive` 状态泄漏（一直为 true），从而使用户即便不操作手机也无法锁屏。
  - **Mitigation**：在 `LogCreateScreen` 启动时的 `LaunchedEffect(Unit)` 以及退出时的 `onDispose` 两个关键生命周期节点中，都强制将 `isCameraActive` 与 `isExternalActivityActive` 设为 `false`。由于用户必须从 `LogCreateScreen` 退出或进入才能涉及此类多媒体操作，这保证了状态能在返回时瞬间重置。
- **[Risk 2]**：使用 FileProvider 转换 file Uri 时可能因为文件路径超出 Provider 配置的配置项而抛出异常。
  - **Mitigation**：经核对 `DinoRoar` 的 FileProvider 路径。本地文件存放在 `uploads` 或 `cache` 下，属于 app 的 files-path 或 cache-path，均已被配置。我们将使用标准的 `FileProvider.getUriForFile` 并确保文件对象转换准确。

## 1. 优化页面跳转过渡动画

- [x] 1.1 修改 `app/src/main/java/com/example/dinoroar/Navigation.kt` 中的过渡偏移，将 `-it / 3` 修改为 `-it` 或 `it` 对应的全屏幕水平滑入滑出逻辑。

## 2. 丰富设置页面二级菜单项指示

- [x] 2.1 修改 `app/src/main/java/com/example/dinoroar/ui/settings/SettingsScreen.kt`，在一级菜单中所有带有下级子界面的设置行（“恐龙解锁设置”、“守护基舱主题色”、“秘密基地服务器配置”、“多媒体附件管理”）右侧添加向右简约指示箭头。
- [x] 2.2 在二级菜单“绘制修改恐龙解锁手势”和“视频压缩品质”的列表项右侧增加向右简约指示箭头。

## 3. 修复与优化局域网 mDNS 服务发现

- [x] 3.1 修改 Android 客户端的 `app/src/main/java/com/example/dinoroar/network/NsdHelper.kt`，将 `SERVICE_TYPE` 改为 `_dinoroar._tcp`，且在 `onServiceFound` 中对类型进行 trim 点号过滤匹配。
- [x] 3.2 修改服务端 `e:/home/lyc/Documents/code/DinoRoar/backend/app/main.py` 中的 `get_mdns_settings_and_start`，在获取到的 `host` 为空或空白字符时自动检测并采用本机的局域网 IP 作为默认广播 IP。

## 4. 登录页面服务自动发现与返回栈泄漏修复

- [x] 4.1 在 `app/src/main/java/com/example/dinoroar/ui/auth/LoginScreen.kt` 页面内网服务器输入框下方增加“自动发现内网服务”按钮，点击后主动触发扫描并回填探测到的内网 URL。
- [x] 4.2 在 `app/src/main/java/com/example/dinoroar/Navigation.kt` 中的登录成功回调 `onLoginSuccess` 内增加 `backStack.removeLastOrNull()` 出栈登录页操作，解决九宫格解锁成功后回退至登录页的死循环 Bug。

## 5. 局域网连接与设置页面菜单切换过渡修复

- [x] 5.1 在 `AndroidManifest.xml` 中申请多播与 Wi-Fi 状态权限，并开启 `usesCleartextTraffic` 支持局域网明文握手检测，解决只填内网无法登录的 Bug。
- [x] 5.2 在 `NsdHelper.kt` 启动扫描时获取 `MulticastLock` 锁，避免系统因省电策略在硬件级过滤 mDNS 组播通告。
- [x] 5.3 在 `SettingsScreen.kt` 中将服务配置二级页面与登录页的字段统一为 `intranetUrl` / `extranetUrl`，实现设置内的回显。
- [x] 5.4 在 `SettingsScreen.kt` 内部二级与三级菜单切换时引入 `AnimatedContent` 滑屏效果，完美覆盖子菜单返回上一级时的平滑滑动特效。

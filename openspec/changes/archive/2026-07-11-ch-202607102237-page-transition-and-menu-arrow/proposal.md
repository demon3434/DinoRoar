## 动机

当前应用的页面过渡动画左右平移程度受限，设置菜单在进入子菜单时缺少视觉引导，且 Android 端的局域网内网发现服务因匹配格式和点号处理等问题导致始终无法发现服务端。
此外，用户反馈在首次打开应用时，登录页面缺乏可以主动触发的局域网自动发现按钮；且在登录成功进入伪装游戏并完成九宫格解锁后，由于登录页面（`Login`）仍积压在返回栈底，导致解锁成功后又回退到了登录页面，引发死循环。

## 变更内容

- 移除或调整 `Navigation.kt` 中自定义的过渡动画偏移限制，使其页面在进入和返回时的平移更具张力，更加符合系统的默认侧滑流畅过渡。
- 在 `SettingsScreen.kt` 的所有带子菜单或次级配置界面的设置项右侧添加简约风格的箭头指示器图标（`KeyboardArrowRight`）。
- 修复 Android 客户端 `NsdHelper.kt` 在部分系统上解析带有前导/尾随点号的 `serviceType` 时无法成功匹配的问题。
- 优化服务端 `main.py`，若数据库中未配置或无 `host_ip`，在启动时自动获取并采用本机的局域网 IP 作为广播地址，避免服务处于 idle 状态。
- 在 `LoginScreen.kt` 页面中，为“内网服务器 URL”输入框下方增加一个主动触发的“自动发现内网服务”按钮，支持一键扫描与回填。
- 修复 `Navigation.kt` 中的登录返回栈泄漏 Bug，在登录成功回调中先将登录页出栈（`backStack.removeLastOrNull()`），以防解锁成功后退回登录页造成无限循环。

## 能力

### 新增能力
- `navigation-and-menu`: 提供更流畅自然的页面水平过渡效果，并为设置菜单的子菜单项添加向右箭头提示，增强导航引导性。
- `lan-discovery-fix`: 修复并优化局域网 mDNS 服务发现功能，通过清洗点号格式确保客户端在各类 Android 系统上正常匹配，且服务端在未配置时可自动获取局域网 IP 进行广播。
- `login-stack-and-discovery-fix`: 优化登录界面的自动发现交互，并彻底修复登录后解锁跳转页面的栈循环 Bug。

### 修改能力
<!-- 暂无修改能力 -->

## 影响范围

- `app/src/main/java/com/example/dinoroar/Navigation.kt`
- `app/src/main/java/com/example/dinoroar/ui/settings/SettingsScreen.kt`
- `app/src/main/java/com/example/dinoroar/network/NsdHelper.kt`
- `e:/home/lyc/Documents/code/DinoRoar/backend/app/main.py`
- `app/src/main/java/com/example/dinoroar/ui/auth/LoginScreen.kt`

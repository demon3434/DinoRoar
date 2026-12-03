# 详细设计说明

## 1. 页面过渡切换效果优化

在 [Navigation.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/Navigation.kt) 中：
- 修改自定义动画的 `ContentTransform` 实现，移除之前的缩放/位移局限。
- 在 `targetContentEnter` 和 `initialContentExit` 中使用 `slideInHorizontally` / `slideOutHorizontally` 进行全屏幕偏移（`-it` 或 `it` ），实现自然的左右整屏滑屏切换效果。

## 2. 设置界面简约箭头指示器

在 [SettingsScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/settings/SettingsScreen.kt) 中：
- 在一级菜单所有子选项行中添加右侧简约指示箭头。
- 在二级菜单中用 `Icons.AutoMirrored.Filled.KeyboardArrowRight` 图标按钮替换原有的“去修改”或“配置”文字按钮。

## 3. 局域网服务发现与广播自动兜底

- **客户端**: 
  在 [NsdHelper.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/network/NsdHelper.kt) 中，将 `SERVICE_TYPE` 去除尾部点号。并在 `onServiceFound` 内对扫描到的 `serviceInfo.serviceType` 调用 `trim('.')` 进行清洗、以及 `lowercase()` 转小写后再执行 `.contains()` 模糊匹配，确保在所有 Android 系统上匹配无偏差。
- **服务端**:
  在 [main.py](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/main.py) 中启动服务发现广播时，检查若 IP 字段为空，则通过建立 UDP 通信连接获取当前的本地局域网 IP，并将其绑定发布出去。

## 4. 登录页面服务自动发现按钮

在 [LoginScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/auth/LoginScreen.kt) 中：
- 引入 `LocalContext` 以便在点击自动发现时弹出 Toast 提示。
- 在“内网服务器 URL”输入框下方增加“自动发现内网服务”的按钮（`neonGreen` 琥珀色调），点击时启动 `nsdHelper.startDiscovery()` 并主动回填已发现的内网地址。

## 5. 登录返回栈泄漏修复

在 [Navigation.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/Navigation.kt) 中：
- 修改 `entry<Login>` 下的 `onLoginSuccess` 逻辑。
- 在成功登录时，首先从导航栈中弹出 `Login` 页面（`backStack.removeLastOrNull()`），防止其积压在栈底，避免从九宫格解锁页面返回时出现无限登录页的死循环 Bug。

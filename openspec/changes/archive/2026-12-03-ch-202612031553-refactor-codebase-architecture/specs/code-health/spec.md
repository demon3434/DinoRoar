# Spec Delta

## MODIFIED Requirements

### Requirement: 重构代码文件行数限制
除自动生成的静态字体声明表（如 `fonts.css`）及确实不适合拆分的底层音视频硬转码文件外，全仓三端（Backend Python/Web、Frontend Vue 3、Android Kotlin）所有在用手写源码文件，其单文件总行数必须严格控制在 500 行以内，并清除已无任何路由或模块引用的废弃死代码文件。

#### Scenario: 自动扫描检查文件行数
- **WHEN** 对 `backend/app/`、`frontend/src/` 与 `android/app/src/main/java/` 运行代码行数静态扫描工具
- **THEN** 所有在用手写源文件（`.py`、`.vue`、`.ts`、`.js`、`.css`、`.html`、`.kt`）物理行数均不超过 500 行

#### Scenario: 静态巡检零引用死代码清理
- **WHEN** 对后端路由与前端模块依赖执行全仓引用扫描
- **THEN** 仓库中不存在无路由指向的旧版 Admin 模板或零 `import` 引用的前端孤儿文件

## ADDED Requirements

### Requirement: Android 外部跳转运行时状态严格内存隔离
Android 客户端所有涉及外部 Activity 或系统文档/媒体选择器跳转的防误锁屏状态，必须完全托管于内存级原子引用计数单例，严禁读写持久化存储字段，防止应用重启或返回编辑页时误触恐龙锁屏。

#### Scenario: 从日记编辑页调起外部媒体播放器或系统音频选择器返回
- **WHEN** 用户在日记编辑页点击播放外部视频或选择系统音频文件并返回编辑页时
- **THEN** 跳转状态仅通过内存态引用计数维护，不写入 `SharedPreferences`，返回时不会误触发恐龙锁屏

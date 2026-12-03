## 1. 业务状态 ViewModel 开发

- [x] 1.1 创建 LogCreateViewModel.kt 文件，声明表单字段、多媒体附件列表以及依据 Session UUID 会话进行加载和重置的状态自愈逻辑

## 2. 日记编辑主界面 LogCreateScreen 重构

- [x] 2.1 修改 LogCreateScreen.kt，引入并初始化 LogCreateViewModel 实例，使其生命周期与宿主 Activity 绑定
- [x] 2.2 将 Composable 内部的原表单 remember 局部变量全部替换为 ViewModel 的属性代理引用
- [x] 2.3 彻底删除 mediaCacheMap 静态全局变量以及页面内原用于备份/恢复草稿的 LaunchedEffect(Unit) 与 DisposableEffect(Unit) 代码
- [x] 2.4 在跳转到关系人选择页、保存成功或确认放弃退出时，适配更新后的 ViewModel 状态读写以及显式的会话 Session 清理逻辑

## 3. 视觉规范与代码正确性验证

- [x] 3.1 编译运行 App 并验证日记新建、编辑保存等功能完整正确
- [x] 3.2 验证从 PersonSelectScreen 关联人物页面返回时，状态百分百成功被保留且更新，确保无竞态丢失数据，同时侧滑/物理后退时满足平滑的左右 Slide 水平划屏动画规范

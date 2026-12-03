# 任务列表：双手触控按键、下蹲机制与翼龙躲避复刻 (ch-202607161127-crouching-dino-crouch-jump)

## 📝 实现任务安排

### 阶段 1：点阵资产扩展
- [x] 在 [DinoCanvasSprites.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/DinoCanvasSprites.kt) 中添加恐龙下蹲帧点阵数据 `FRAME_DUCK1` 与 `FRAME_DUCK2`
- [x] 在 [DinoCanvasSprites.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/DinoCanvasSprites.kt) 中添加翼龙动作帧点阵数据 `FRAME_PTERO1` 与 `FRAME_PTERO2`
- [x] 在 [DinoCanvasSprites.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/DinoCanvasSprites.kt) 中添加加血红心点阵数据 `FRAME_HEART` 并完美还原

### 阶段 2：ViewModel 物理状态机重构
- [x] 在 [CamouflageGameViewModel.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/CamouflageGameViewModel.kt) 中定义并集成 `DinoState` 恐龙运动状态机
- [x] 在 ViewModel 中实现 `onDuckPressed()`, `onDuckReleased()` 事件处理器，处理下蹲逻辑和空中坠地物理模拟
- [x] 在 ViewModel 的障碍物生成中加入翼龙实体（低/中/高三空分配，独立的振翅动效时钟计数）
- [x] 更新碰撞检测算法以支持下蹲态碰撞包围盒折半，以及翼龙的精细碰撞盒判定

### 阶段 3：UI 重构与双手按钮引入
- [x] 新建 `components/GameControls.kt` 放置符合人体工程学的大拇指双手半透明按钮组件（带有压感缩放动画）
- [x] 重构 [CamouflageGameScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/CamouflageGameScreen.kt)，在 Canvas 中绘制左右安全收窄边距（`trackMargin`），使用 `clipRect` 将地平线、障碍物完全限制在中间清晰区
- [x] 移除 Screen 原有全屏跳转监听，替换为底部的双触控键控制，同时在 Canvas 中按状态渲染下蹲和飞行的点阵图
- [x] 拆分 [CamouflageGameScreen.kt](file:///e:/home/lyc/Documents/code/DinoRoar-Android/app/src/main/java/com/example/dinoroar/ui/lock/CamouflageGameScreen.kt) 的 START 与 GAME_OVER 面板组件，使其符合 500 行的行数限制及单一职责规则
- [x] 重构 Canvas 中的加血道具，将其用 15x12 的像素红心进行完全像素级自绘制

### 阶段 4：单元测试与验证
- [x] 编写或更新单元测试，验证下蹲、加速坠地、翼龙碰撞等物理计算是否符合预期

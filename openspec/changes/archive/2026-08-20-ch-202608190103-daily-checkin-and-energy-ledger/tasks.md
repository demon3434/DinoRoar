# Tasks: 每日签到激励系统与通用蛋能量明细账本引擎

## 阶段一：服务端数据库升级与维度元数据初始化 (Database & Models)

- [x] 1.1 创建数据表模型与 DDL 定义
  - 创建 `egg_energy_target_types`（实体元数据维度表）
  - 创建 `egg_energy_event_types`（行为事件维度表）
  - 创建 `check_in_records`（签到流水历史表，含 `(user_id, check_in_date)` 唯一索引）
  - 创建 `check_in_configs`（签到算法参数配置表）
  - 创建 `egg_energy_transactions`（蛋能量流水事实表，`target_id` 严格为 `INTEGER NOT NULL`）
- [x] 1.2 初始化元数据字典数据
  - 录入初始实体类型：`SHOP_ITEM` (1), `CHECK_IN` (2), `LOG` (3), `PRIZE` (4)
  - 录入初始事件类型：`DAILY_CHECKIN` (101), `LOG_REWARD` (201), `SHOP_EXCHANGE` (301), `PRIZE_CHEST` (401)
  - 录入默认签到配置（基础 5~15 能量，15% 暴击率，暴击 30~66 能量，连签 3/7 天加成）

---

## 阶段二：服务端核心领域引擎与业务重构 (Server Energy Engine)

- [x] 2.1 实现 `EnergyEngineService` 核心事务引擎
  - 实现基于 `request_uuid` 的原子幂等防重放校验
  - 实现余额充足性断言（扣减时检查余额不足即时回滚）
  - 实现单次事务内同时插入流水记录与原子更新 `users.egg_energy`
- [x] 2.2 实现动态元数据解析器 (`MetadataResolver`)
  - 根据 `target_type_id` 和 `target_id` 动态 JOIN / 查询目标业务表
  - 组装包含 `title`、`badge_label`、`image_url`、`theme_color` 的富媒体 DTO
- [x] 2.3 实现签到核心逻辑与 API 路由
  - 实现 `calculate_streak_days()` 连续签到天数推算逻辑
  - 实现 `roll_checkin_energy()` 随机能量与欧皇暴击生成逻辑
  - 暴露 `GET /api/checkin/status` 与 `POST /api/checkin` 接口
  - 暴露 `GET /api/energy/transactions` 账本明细分页接口
- [x] 2.4 重构现有资产扣减与奖励链路
  - 重构手账商城贴纸与画布兑换逻辑，底层统一调用 `EnergyEngineService`
  - 重构日记同步奖励逻辑，日记落库后统一调用 `EnergyEngineService`，并回传 `logs.id`
- [x] 2.5 实现管理员签到配置接口
  - 暴露 `GET /api/admin/checkin/config` 与 `POST /api/admin/checkin/config`

---

## 阶段三：Admin Web 管理控制台升级 (Web Admin Panel)

- [x] 3.1 在 `backend/app/templates/admin_checkin.html` 与 Vue3 SPA 嵌入【🥚 每日签到与蛋能量调控面板】
  - 编写基础区间、暴击概率、暴击区间与连签阶梯设置卡片（暗黑玻璃拟物风格）
  - 编写表单输入合法性校验 JavaScript / TypeScript 脚本
- [x] 3.2 实现蒙特卡洛/期望收益实时测算模拟器
  - 编写前端 1000 次随机抽样演算脚本，实时输出单次平均收益与每周全勤总能量
- [x] 3.3 联调即时热更新保存功能

---

## 阶段四：Android 客户端数据层改造 (Android Data Layer)

- [x] 4.1 扩展 Room 数据库实体
  - 修改 `app/src/main/java/com/example/dinoroar/data/local/Entities.kt` 中的 `LogEntity`，添加 `val serverId: Int = 0`
  - 升级 Room Database 版本至 17 并提供 `MIGRATION_16_17`
- [x] 4.2 扩展网络 API 契约 (`DinoApiService.kt`)
  - 定义 `CheckInStatusResponse`、`CheckInResultResponse`、`EnergyTransactionDto`、`EnergyTransactionPageResponse`
  - 声明 `getCheckInStatus()`、`performCheckIn()`、`getEnergyTransactions()` 挂起函数
- [x] 4.3 改造 `DiaryLogSyncer.kt`
  - 日记同步成功后，自动提取服务端返回的 `LogResponse.id` 并回填至本地 `LogEntity.serverId`

---

## 阶段五：Android 客户端 UI/UX 组件开发 (Android UI/UX)

- [x] 5.1 独立封装敲蛋领奖弹窗 (`CheckInDialog.kt`)
  - 放置于 `app/src/main/java/com/example/dinoroar/ui/main/components/CheckInDialog.kt`
  - 实现未敲蛋时的呼吸晃动动效与点击轻触震动
  - 实现破壳动画、欧皇暴击金色粒子特效与 7 天连续签到脚印胶囊条
- [x] 5.2 独立封装生动图鉴式流水抽屉 (`EnergyHistorySheet.kt`)
  - 放置于 `app/src/main/java/com/example/dinoroar/ui/main/components/EnergyHistorySheet.kt`
  - 呈现富媒体时间轴卡片：直观显示贴纸缩略图、画布缩略图、宝箱图标与打卡小蛋图
- [x] 5.3 改造首页蛋能量储蓄罐面板 (`StickerEnergyPouchPanel.kt`)
  - 右侧嵌入卡通恐龙蛋签到按钮（未签到发光脉冲，已签到打卡微标）
  - 增加“📜 明细”入口，点击弹出 `EnergyHistorySheet`
- [x] 5.4 扩展 `MainScreenViewModel.kt` 状态流
  - 维护 `checkInStatus: StateFlow<CheckInStatusResponse?>`
  - 维护 `energyTransactions: StateFlow<List<EnergyTransactionDto>>`
  - 编写断网前置拦截与友好提示逻辑

---

## 阶段六：集成测试与发版规范检查 (Testing & Verification)

- [x] 6.1 服务端自动化测试
  - 验证并发重复签到幂等拦截
  - 验证余额不足时商城兑换事务回滚
  - 验证暴击概率分布与连续签到加成准确性
  - 完成 186 自动化端到端测试套件执行通过
- [x] 6.2 Android 编译与规范检查
  - Kotlin 编译通过（`gradlew compileDebugKotlin` 100% SUCCESS）
  - 单文件大小全部严格控制在 500 行以内，组件全部独立拆分至 `components/`
- [x] 6.3 检查与同步清理备查表
  - 确认无调试标志位残留，未新增未经管理的日志输出


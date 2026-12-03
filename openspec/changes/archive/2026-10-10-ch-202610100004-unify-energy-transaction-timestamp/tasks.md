## 1. 服务端流水记账时间戳规范化

- [x] 1.1 修改 `backend/app/services/log_service.py`，移除将 `new_log.incident_date` 作为能量流水记账时间的逻辑，统一采用当前服务器系统时间 `datetime.datetime.now()` 记账
- [x] 1.2 检查并确保 `backend/app/routers/attachments.py` 中的 `_reward_media_bonus_if_first_attachment` 补发奖励时间戳同样遵循当前物理时间入账规范

## 2. 历史倒挂流水自愈修复

- [x] 2.1 在 `backend/app/services/energy_repair.py` 中编写 `repair_inverted_log_reward_timestamps` 函数，扫描并自动校正存量中因手机/服务器时钟偏差导致创建时间倒挂的流水对
- [x] 2.2 在系统自愈或维护入口中挂载该修复逻辑，确保在服务器启动或执行对账时能平滑自愈

## 3. 测试与验证

- [x] 3.1 编写单元测试，模拟客户端带有历史 `incident_date` 同步日记并随后上传附件的场景，断言两笔流水的 `created_at` 与 `id` 单调递增，且倒序查询时加成奖励排在基础奖励上方、结余递进正常
- [x] 3.2 运行后端测试集，确保能量引擎所有历史回归测试 100% 通过

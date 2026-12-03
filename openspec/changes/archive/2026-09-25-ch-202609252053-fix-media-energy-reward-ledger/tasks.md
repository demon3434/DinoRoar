## 1. 服务端多媒体补发能量事务修复

- [x] 1.1 修改 `backend/app/routers/attachments.py` 中的 `_reward_media_bonus_if_first_attachment` 函数，改用 `EnergyEngineService.apply_transaction` 写入流水，幂等键设为 `log_media_reward_{log.uuid}`，变更值 `+20`，彻底移除直接赋值 `current_user.egg_energy` 的行为
- [x] 1.2 编写或更新服务端单元测试，验证在日记新建后调用附件上传接口时，能正确生成流水记录且多次上传同一日记附件具备严格幂等性

## 2. 流水账本与富媒体展示增强

- [x] 2.1 在 `backend/app/services/energy_service.py` 的 `resolve_transaction_asset` 中添加对 `log_media_reward_` 前缀的解析分支，标题格式化为“日记配图加成奖励”，展示关联日记标题
- [x] 2.2 验证 Web 端账本与移动端 API 返回的 DTO 中包含准确的展示文案与图标

## 3. 历史数据对齐与生产实机修复

- [x] 3.1 编写历史对账修复脚本，扫描生产库中所有 `media_rewarded = True` 但在 `egg_energy_transactions` 中缺失对应 `+20` 流水的记录，根据差额安全回填流水，确保流水总和与 `users.egg_energy` 完全闭环
- [x] 3.2 针对李润遥（user_id=2）的《快乐野营》日记进行对齐验证，确认其 733 余额与 106 笔流水及回填流水无缝吻合

## 4. 生产部署与最终验证

- [x] 4.1 依照 `docs/server_info.md` 规范将后端更新部署至 194 正式服务器，执行 `docker compose --env-file .env -f docker-compose.yaml up -d`
- [x] 4.2 实机在 Android 客户端与 Web 控制台【蛋能量流水账本】中查看李润遥的明细，确认能够清晰展示日记基础奖励（+10）与配图加成奖励（+20）


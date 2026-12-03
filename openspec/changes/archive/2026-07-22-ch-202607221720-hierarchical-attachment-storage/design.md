## Context

当前 DinoRoar 后端将所有日记媒体附件平铺保存在 `uploads/attachments/` 根目录下，文件名为 `{uuid}.{ext}`。随着日记与媒体附件暴增，单目录包含过万文件将导致底层文件系统（NTFS/ext4）在索引、列举（如 `os.listdir`）时产生严重的性能瓶颈，且不利于物理文件的按月/年增量归档与冷热存储分离。

## Goals / Non-Goals

**Goals:**
- **年月分层存储**：附件上传时根据当前 UTC 上传时间动态创建 `uploads/attachments/YYYY/MM/` 目录，将新文件落盘在子目录中。
- **孤儿清理递归化**：将 `cleanup.py` 从原本的单层 `os.listdir` 升级为 `os.walk` 递归扫描，并自动回收空子目录。
- **平滑无缝迁移**：提供平滑迁移机制，将根目录下既有的历史存量附件依其创建时间挪动至对应的 `YYYY/MM/` 子目录下，同步更新数据库中 `attachments` 表的 `file_path` 记录。
- **保持 API 零感知**：客户端调用的下载 API（`/api/attachments/download/{uuid}`）及删除 API 均无需调整参数与 URL 规范。

**Non-Goals:**
- 不按日记发生日期划分目录（避免预上传无 log_id 场景、日记日期修改引发动机跨目录 move、多日记秒传共享冲突等难题）。
- 不改变数据库 `attachments` 表的主键与 UUID 逻辑。

## Decisions

### 1. 存储目录架构决策：基于上传 UTC 年月分层 (`YYYY/MM`)
- **设计**：`uploads/attachments/{YYYY}/{MM}/{uuid}.{ext}`。
- **替代方案对比**：
  - *按 UUID 散列前缀 (`ab/cd/`)*：散列分布均匀但缺少人类可读时间含义，归档困难。
  - *按日记日期*：存在预上传无 `log_id`、用户修改日记日期导致文件物理移动、秒传共享混乱等严重缺陷。
- **结论**：采用上传 UTC 年月划分，兼顾性能、时间顺序归档便利性与实现稳健性。

### 2. 存量文件平滑迁移方案 (`migrate_attachments.py`)
- **设计**：编写独立且幂等的迁移服务与 CLI / 启动钩子。
- **流程**：
  1. 检索 `uploads/attachments/` 根目录下所有直接存放的文件（排除子文件夹）。
  2. 对每个文件匹配数据库 `Attachment` 记录：
     - 若找到 DB 记录，依据 `created_at`（无 `created_at` 则取文件修改时间）推算 `YYYY/MM`。
     - 若未找到 DB 记录（孤儿文件），依据文件修改时间推算 `YYYY/MM`。
  3. 创建目标子目录 `uploads/attachments/YYYY/MM/`，使用 `shutil.move` 移动物理文件。
  4. 更新 DB 对应记录的 `file_path` 为新的绝对路径，提交事务。
  5. 若移动或更新失败，做日志记录并抛出警报，确保迁移过程可重复安全执行（幂等性）。

### 3. 定时清理服务升级 (`cleanup.py`)
- **设计**：使用 `os.walk` 代替 `os.listdir`。
- **流程**：
  1. 递归收集 `uploads/attachments/` 下的所有物理文件全路径。
  2. 对比数据库中所有 `Attachment.file_path` 的规范化路径（`os.path.normpath`），删除所有磁盘上存在但 DB 中无记录的孤儿文件。
  3. 清理创建超过 24 小时且 `log_id` 为空的废弃临时附件记录与物理文件。
  4. 自动移除清理后变为空的 `YYYY/MM` 子目录。

## Risks / Trade-offs

- **[Risk] 迁移过程中文件被并发读取或写入** → **Mitration**: 迁移服务使用文件锁定或检查 `os.path.exists()`，对于找不到 DB 记录或正在写入的文件做延迟跳过处理；`shutil.move` 在同卷移动为原子重命名操作。
- **[Risk] 磁盘路径跨平台分割符不一致 (`\` vs `/`)** → **Mitration**: 所有路径对比与组合均统一使用 `os.path.normpath` 进行规范化处理。

## Migration Plan

1. **部署后初始化执行平滑迁移**：系统启动或执行迁移指令，自动将根目录所有历史附件迁移至对应的 `YYYY/MM` 文件夹并更新 DB。
2. **校验新旧附件可达性**：访问现有日记媒体资源，确认下载/播放功能正常。
3. **回滚策略**：若发生异常，可通过反向迁移脚本将子目录下的文件移回根目录并更新 DB `file_path`。

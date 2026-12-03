# OpenSpec Delta: Safeguard Unsynced Edit

## MODIFY: Fetch-Before-Edit 预拉取防旧覆盖自卫加固

### 需求描述
在单篇日记云端拉取持久化方法（`fetchAndPersistLatestLog`）中，引入本地未同步修改的自卫检查，防止在设备刚恢复网络连接时，因服务端尚未收到本地离线修改而将陈旧数据覆盖本地未同步心血。

### 验收标准
1. **离线刚改完点编辑场景**：
   - 用户离线修改并保存日记后，立即连网并点击编辑；
   - 系统检测到本地处于 `!isSynced` 状态且版本/时间戳不落后于云端返回的版本，放弃云端落库覆盖，完整保留本地最新编辑内容；
   - 用户在表单中继续看到自己离线修改的内容。
2. **多端正常更新场景**：
   - 当其他设备在云端真正提交了更新版本（`serverLog.version > localLog.version` 或 `serverLog.updated_at > localLog.updatedAt`）时，系统正常拉取并覆盖落库，保证在线获取到最新版本。
3. **零回归风险**：
   - 全量编译 0 错误，不影响其他同步功能与已有测试用例。

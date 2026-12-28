# asset-io-limits Specification

## Purpose

定义手账资产包（贴纸 / 画布 / 主题合集）导入导出文件体积上限的 SQLite 持久化配置、默认初始值（`50/50/100 MB`）、导出 `0 = 不限制` 语义、热更新 API、系统维护页可视化配置卡片与前端上传前本地秒级预检规范。

## Requirements

### Requirement: 分品类导入导出文件体积上限持久化与默认值
系统 MUST 在 SQLite 独立表 `asset_io_configs`（自增整型主键 `id = 1`）中持久化贴纸包、画布包与主题合集包的导入/导出文件体积上限（单位 MB），并在服务启动时幂等初始化默认值：贴纸包导入/导出 `50 MB`、画布包导入/导出 `50 MB`、主题合集包导入/导出 `100 MB`。导入上限合法范围为 `1 ~ 10240 MB`，导出上限合法范围为 `0 ~ 10240 MB`（其中 `0` 表示「不限制」）。

#### Scenario: 冷启动初始化默认体积上限
- **WHEN** 服务端连接尚无 `asset_io_configs` 表的数据库启动时
- **THEN** 系统 SHALL 自动建表并插入 `id = 1` 的默认记录：`sticker_import_max_mb = 50`、`sticker_export_max_mb = 50`、`canvas_import_max_mb = 50`、`canvas_export_max_mb = 50`、`collection_import_max_mb = 100`、`collection_export_max_mb = 100`。

#### Scenario: 管理员查询、热更新与恢复默认体积上限
- **WHEN** 管理员调用 `GET/PUT /api/admin/asset-io/config` 或 `POST /api/admin/asset-io/config/reset`（须通过 `Depends(get_current_admin)` 鉴权）时
- **THEN** 修改 SHALL 立即写入数据库并对后续导入导出请求实时生效，无需重启容器；非管理员或未登录请求 MUST 返回 HTTP 401/403。

#### Scenario: 非法上限数值被拒绝
- **WHEN** 管理员提交导入上限 `< 1`、导出上限 `< 0` 或任意项 `> 10240` 时
- **THEN** 服务端 MUST 返回 HTTP 400/422 校验错误且不修改既有配置。

### Requirement: 导出上限填 0 表示不限制与预检拦截
系统在执行贴纸、画布或主题合集导出打包前，MUST 根据待打包物理文件字节数预估总大小并与对应品类的导出上限比较：若上限为 `0` 则放行；若上限 `> 0` 且预计体积超出上限，则立即拒绝打包并返回包含预计体积、当前上限及「可设为 0 表示不限制」说明的 HTTP 400 错误。

#### Scenario: 导出体积超过配置上限被前置拦截
- **WHEN** 管理员导出原始文件总大小约 `60 MB` 的画布包，且当前 `canvas_export_max_mb = 50` 时
- **THEN** 服务端 SHALL 在开始打包前直接返回 HTTP 400 并提示预计大小超出 `50 MB` 上限，避免无效压缩浪费资源。

#### Scenario: 导出上限设置为 0 时放行大包导出
- **WHEN** 管理员将 `collection_export_max_mb` 更新为 `0` 后再次导出超过原上限的主题合集时
- **THEN** 服务端 SHALL 跳过导出体积上限拦截并正常完成打包与下载票据签发。

### Requirement: 系统维护页可视化配置与前端本地秒级预检
管理后台「系统维护」页 MUST 提供独立的「导入导出文件体积上限配置」卡片（支持 3×2 矩阵输入、标注默认值与 `0 = 不限制`、保存与二次确认恢复默认，以及外网 Nginx/WAF `client_max_body_size` 提示）。前端上传 ZIP 导入包前 SHALL 先读取最新配置执行本地体积预检，超限时立即提示拦截而无需等待上传。

#### Scenario: 前端上传超大 ZIP 时秒级本地拦截
- **WHEN** 管理员在贴纸/画布/主题合集页选择超过对应导入上限的 `.zip` 文件时
- **THEN** 前端 SHALL 在发起上传请求前立即弹出 Toast 提醒当前文件体积与配置上限并中止上传。


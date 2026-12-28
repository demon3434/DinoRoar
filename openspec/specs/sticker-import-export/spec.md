# sticker-import-export Specification

## Purpose
贴纸导入/导出功能规格，支持管理员将贴纸系列打包为标准 ZIP 压缩包导出，以及从外部 ZIP 贴纸包安全导入并落库。

## Requirements

### Requirement: 贴纸系列批量打包导出
系统 SHALL 提供按系列勾选并导出为符合标准规范的 ZIP 贴纸压缩包的能力。

#### Scenario: 管理员导出所选贴纸系列
- **WHEN** 管理员勾选一个或多个贴纸系列并点击"导出选中的系列"按钮
- **THEN** 系统发起请求生成打包 ZIP 文件，ZIP 根目录包含 `pack_info.json` 且每个系列对应独立子目录及 `series.json`，并自动触发浏览器文件下载。

#### Scenario: 单个贴纸系列导出标准规范一致性
- **WHEN** 管理员仅勾选并导出 1 个贴纸系列
- **THEN** 系统导出的 ZIP 包仍然包含根目录 `pack_info.json` 和该系列的子目录及 `series.json`，与多系列包目录结构保持完全一致。

### Requirement: 贴纸包上传解压与安全预检
系统 SHALL 提供上传贴纸 ZIP 包、安全解压、结构校验与同名预警解析的能力。

#### Scenario: 贴纸包解压预检成功
- **WHEN** 管理员上传有效的贴纸 ZIP 压缩包
- **THEN** 系统安全解压至临时目录，校验 `pack_info.json` 和各 `series.json` 合法性，并返回包含所有系列明细、贴纸预览及同名检测结果的预览 JSON 数据。

#### Scenario: 非法贴纸包路径穿越拦截
- **WHEN** 管理员上传包含 `../` 等越权路径的恶意 ZIP 压缩包
- **THEN** 系统拒绝解压并提示"贴纸包格式非法或存在安全风险"，同时强行清理临时资源。

### Requirement: 精细化可选择导入与冲突落库
系统 SHALL 允许管理员在 UI 上二次勾选需要导入的系列，将同名系列冲突检测范围收口至**目标主题合集内部**，并依据冲突策略写入数据库与存盘图片至 `series_{series_id}/` 子目录中，同时关联写入所属主题合集的 `collection_id` 与有效启用态下的 `shop_items` 记录。

#### Scenario: 确认选择性导入与生成全新独立自增 ID
- **WHEN** 管理员在导入预检弹窗中选定目标合集并勾选部分系列点击"确认导入"
- **THEN** 系统仅将勾选的系列及其贴纸导入，为系列与贴纸生成当前服务端数据库全新的自增数字 ID 并绑定目标合集 `collection_id`，将贴纸图片转存至 `uploads/stickers/series_{series_id}/` 子目录并清空临时缓存文件。

#### Scenario: 导入重名系列自动重命名处理
- **WHEN** 目标主题合集内已存在同名贴纸系列且冲突策略选择"自动重命名"时
- **THEN** 系统在导入时将新建贴纸系列名称自动调整为"名称_1"（或带序号重命名）避免同合集内系列混淆；若同名系列仅存在于其他无关合集中，当前目标合集 SHALL 允许以原名直接导入而不误触发重名冲突。

### Requirement: 贴纸包多帧动图原样导入与预览保留
系统在处理包含多帧动图贴纸（`.webp` / `.gif`）的 ZIP 贴纸包导入与预检时，MUST 保证动画帧完整性与高容量资产包导入稳定性：
1. 上传预检阶段允许的单包文件大小上限 MUST 读取数据库 `asset_io_configs.sticker_import_max_mb` 动态可配置上限（默认初始值 `50MB`），严禁硬编码固定上限；
2. 预检生成 `image_b64` 预览数据时，若源贴纸为多帧动图且单文件体积在合理预览阈值内（如 `<= 512KB`），且当前累计未超出单次预览动图直出预算（`12MB`），系统 SHALL 保留原格式动态预览 Data URL（如 `data:image/webp;base64,...`）；超出预算后仅预览缩略图降级为静态 PNG；
3. 确认导入落库阶段检测到源贴纸文件为多帧动图（动画帧数大于 `1`）时，系统 SHALL 直接将 ZIP 内原始多帧图片字节拷贝至 `uploads/stickers/series_{series_id}/` 并保留原扩展名（`.webp` 或 `.gif`），严禁经单帧图像重编码覆盖导致动画丢失。

#### Scenario: 导入包含多帧 Animated WebP 的贴纸包后动画完整保留
- **WHEN** 管理员上传大小不超过当前 `sticker_import_max_mb` 配置（默认 `50MB`）、内含多帧 `.webp` 动图贴纸的 ZIP 贴纸包，经预览确认并执行导入落库时
- **THEN** 系统 SHALL 在预览阶段展示动态缩略图，并在确认落库后将完整的多帧 `.webp` 原文件写入 `uploads/stickers/series_{series_id}/`，数据库 `image_url` 使用 `.webp` 后缀，导入后的贴纸在三端均正常循环播放动画。

#### Scenario: 导出含动图贴纸的系列包时无损打包原动画文件
- **WHEN** 管理员勾选包含 `.webp` 动图贴纸的系列并执行 ZIP 导出时
- **THEN** 系统导出的 ZIP 压缩包中 SHALL 以 `ZIP_STORED` 方式包含原始多帧 `.webp` 物理文件及匹配的 `series.json` 引用，再次导入后仍保持全部动画帧完好无损。

### Requirement: ZIP 规范 2.0 携带主题合集元数据与封面文件无损导出
贴纸包与画布包 ZIP 导出引擎 MUST 升级为 `spec_version: "2.0"`：导出的 `pack_info.json` 必须包含所涉去重后的 `collections` 元数据数组（含 `name`、`description`、`sort_order`、`cover_file`），同时 `series_list[*]` 与各系列目录内 `series.json` 必须携带 `collection_name` 字段，并将有有效封面文件的合集封面物理图片打包写入 ZIP 内 `collections/` 子目录，实现跨服务器一键迁移。

#### Scenario: 跨合集批量导出贴纸包或画布包生成完整 2.0 ZIP
- **WHEN** 管理员在后台勾选属于 `8002 新仙剑奇侠传` 与 `8003 仙剑奇侠传二` 的若干贴纸或画布系列并点击导出（或整合集一键导出）时
- **THEN** 导出 ZIP 根目录 `pack_info.json` 的 `spec_version` SHALL 为 `"2.0"`，包含 `collections`（含两个合集的描述、排序与封面相对路径）且每个系列对象均标注 `collection_name`，同时 ZIP 压缩包内 `collections/` 目录下 SHALL 完整包含对应封面图片文件。

### Requirement: 导入阶段支持 2.0 自动匹配新建合集与 1.0 老包强制归属
贴纸包与画布包上传预检与确认落库流程 MUST 同时兼容 `2.0` 与历史 `1.0` 格式，且落库后所有导入系列的 `collection_id` 必须非空：
1. 上传 `2.0` 包预检时，系统 SHALL 解析 `collections` 与各系列 `collection_name`，自动按名称匹配本库既有合集或标记为「将自动新建合集（附随包封面）」，并允许管理员在导入确认弹窗中覆盖改选或新建目标合集；
2. 上传不包含合集元数据的 `1.0` 老包预检时，预览响应 SHALL 标记 `spec_version: "1.0"` 且缺失合集信息，导入确认弹窗 MUST 强制管理员选定已有目标合集或现场新建合集后才允许提交落库；若确认请求未传入有效目标合集，服务端 MUST 返回 HTTP 400 拒绝。

#### Scenario: 导入 2.0 包自动按包内合集名称新建或匹配合集
- **WHEN** 管理员上传一个 `spec_version: "2.0"` 的画布或贴纸包，其中系列 S 声明 `collection_name = "星际漫游"` 且本库尚无该合集，管理员未改选直接点击确认导入时
- **THEN** 服务端 SHALL 自动创建名为「星际漫游」的新主题合集（若包内含封面文件则一并拷贝落地至 `uploads/collections/`），并将导入系列归属于该新建合集。

#### Scenario: 导入 1.0 老包未指定目标合集时被阻断并引导选择或新建
- **WHEN** 管理员上传一个历史 `spec_version: "1.0"`（无 `collection_name`）的贴纸或画布 ZIP 包并在确认弹窗中直接点击确认而未选择目标合集时
- **THEN** 前端确认按钮拦截提交并提示选择或新建目标主题合集；若直接调用 `confirm` 接口且未提供有效目标合集参数，服务端 MUST 拒绝导入并返回 HTTP 400。

### Requirement: 离线打包工具链支持可选主题合集元数据写入
离线素材打包工具（`scripts/animated_sticker_toolkit/zip_packager.py`）在生成导入 ZIP 包时 SHALL 支持接收可选的主题合集元数据（合集名称、简介、排序、封面路径），当提供合集数据时自动产出带 `collections` 与 `collection_name` 的 `2.0` 包，未提供时保持既有的 `1.0` 产出兼容。

#### Scenario: 使用离线打包工具传入合集信息输出 2.0 标准包
- **WHEN** 离线策展脚本向打包函数传入合集元数据及各系列的 `collection_name` 并写入 ZIP 时
- **THEN** 生成的 `pack_info.json` 与 `series.json` SHALL 包含合规的 `spec_version: "2.0"`、`collections` 元数据及 `collections/` 封面资源，可直接通过后台 `/import/preview` 零人工干预自动归类导入。

### Requirement: 贴纸与画布导入入口兼容提取主题综合包对应子域
贴纸管理页导入接口（`/api/stickers/admin/import/*`）与画布管理页导入接口（`/api/canvases/admin/import/*`）MUST 自动识别 `type: "collection_bundle"` 的主题综合包：贴纸页仅解析并导入 `stickers/` 子域下的贴纸系列，画布页仅解析并导入 `canvases/` 子域下的画布系列；若综合包内不包含对应品类数据，服务端 SHALL 清理临时目录并返回明确的 HTTP 400 提示。

#### Scenario: 在贴纸页导入主题综合包仅提取贴纸系列
- **WHEN** 管理员在贴纸管理页上传同时包含贴纸与画布的 `collection_bundle` 综合包并确认导入时
- **THEN** 预览响应 SHALL 仅返回 `stickers/` 子域的贴纸系列，确认后仅落库贴纸数据与关联主题合集且不导入画布数据。

#### Scenario: 在画布页导入主题综合包仅提取画布系列
- **WHEN** 管理员在画布管理页上传同时包含贴纸与画布的 `collection_bundle` 综合包并确认导入时
- **THEN** 预览响应 SHALL 仅返回 `canvases/` 子域的画布系列，确认后仅落库画布数据与关联主题合集且不导入贴纸数据。

## ADDED Requirements

### Requirement: 管理后台画布图片上传与处理格式规范
管理员通过后台上传画布图片时，系统 SHALL 将图片裁剪并缩放至目标分辨率（宽 1440 像素，
高度按宽高比计算），然后以 **JPEG 格式、quality=90** 保存到服务端物理存储目录
`canvases/series_{series_id}/canvas_{set_id}_{ratio_suffix}.jpg`，
并将数据库 `canvas_instances.image_url` 字段记录为对应的 `.jpg` URL。
系统 SHALL NOT 以 PNG 格式保存任何新上传或新导入的画布图片。

#### Scenario: 管理员上传 16:9 画布后存储为 JPEG
- **WHEN** 管理员通过 `POST /api/canvases/admin/upload` 上传一张 PNG 格式的原始画布图片并选择比例 16:9 时
- **THEN** 系统 SHALL 将图片缩放至 1440×810，以 JPEG quality=90 保存为 `canvas_{set_id}_16_9.jpg`，
  并在数据库中记录 `image_url` 为 `/static/uploads/canvases/series_{series_id}/canvas_{set_id}_16_9.jpg`

#### Scenario: 管理员上传 1:1 画布后存储为 JPEG
- **WHEN** 管理员上传 1:1 宽高比画布图片时
- **THEN** 系统 SHALL 将图片缩放至 1440×1440，以 JPEG quality=90 保存为 `canvas_{set_id}_1_1.jpg`，
  并更新数据库 `image_url` 后缀为 `.jpg`

### Requirement: 批量导入画布包时直接使用原图（不执行二次压缩）
系统在执行画布批量导入确认（`confirm_import_canvases`）时，SHALL 直接将 ZIP 包中的原始图片
文件（不论其格式为 JPEG 或 PNG）原样拷贝至服务端目标目录，
文件名 SHALL 保留原图的后缀名（`.jpg` 或 `.png`），
数据库 `canvas_instances.image_url` SHALL 使用与实际文件名相匹配的 URL。
系统 SHALL NOT 对导入的画布图片执行任何二次缩放、格式转换或重采样操作。

#### Scenario: 批量导入含 JPEG 画布包时直接落盘
- **WHEN** 管理员上传并确认一个 ZIP 画布包，其中某画布实例图片为 `canvas_3001_16_9.jpg` 时
- **THEN** 系统 SHALL 将该文件直接拷贝到目标目录，保持 `.jpg` 后缀，
  并在数据库中记录 `image_url` 为 `/static/uploads/canvases/series_{series_id}/canvas_{set_id}_16_9.jpg`

#### Scenario: 批量导入含 PNG 画布包时直接落盘
- **WHEN** 管理员上传并确认一个 ZIP 画布包，其中某画布实例图片为 `canvas_3001_16_9.png` 时
- **THEN** 系统 SHALL 将该文件直接拷贝到目标目录，保持 `.png` 后缀，
  并在数据库中记录 `image_url` 为 `/static/uploads/canvases/series_{series_id}/canvas_{set_id}_16_9.png`

### Requirement: 系统内置 fallback 画布种子数据文件名规范
系统在应用启动初始化种子数据时，将内置静态 fallback 画布图片（已为 JPEG 格式）复制到
uploads 目录时，目标文件名 SHALL 使用 `.jpg` 后缀（如 `canvas_3001_16_9.jpg`），
数据库 `canvas_instances.image_url` 的种子值 SHALL 与目标文件名保持一致（`.jpg` 后缀）。
系统 SHALL NOT 将 `.jpg` 源文件以 `.png` 后缀写入 uploads 目录或数据库。

#### Scenario: 首次部署后种子 fallback 画布路径为 JPEG
- **WHEN** 系统在首次启动时执行种子数据初始化时
- **THEN** 系统 SHALL 将 `canvas_fallback_16_9.jpg` 等四个比例的 fallback 图
  复制为 `canvas_3001_16_9.jpg`（`.jpg` 后缀），
  并在数据库 `canvas_instances` 中记录 `image_url` 为 `.jpg` 后缀的 URL

### Requirement: 服务器历史 PNG 画布图片批量转换为 JPEG
系统 SHALL 提供一次性运维脚本，扫描上传目录下所有
`canvases/series_*/canvas_*.png` 文件（包含种子数据产生的历史文件和用户上传的历史文件），
将其转换为 JPEG quality=90，同时更新数据库对应 `canvas_instances.image_url` 字段为新的 `.jpg` URL，
并删除原 PNG 物理文件。脚本 SHALL 在转换前打印将操作的文件列表，
支持 `--dry-run` 参数仅打印不实际写入。
脚本 SHALL 在 Docker 容器内执行，路径映射至宿主机挂载目录 `/mnt/sata/dinoroar/uploads`。

#### Scenario: 运行转换脚本后 PNG 被替换为 JPEG
- **WHEN** 运维人员在 194 服务器的 Docker 容器内执行 `python convert_canvas_png_to_jpeg.py` 时
- **THEN** 系统 SHALL 将容器内 `/workspace/uploads/canvases/series_*/canvas_*.png`（含种子文件和用户上传文件）
  全部转换为对应的 `.jpg`（quality=90），更新数据库 `image_url`，并删除原 `.png` 文件；
  脚本 SHALL 在结束时打印处理文件总数和成功/失败数量

#### Scenario: 使用 --dry-run 仅预览不写入
- **WHEN** 运维人员执行 `python convert_canvas_png_to_jpeg.py --dry-run` 时
- **THEN** 系统 SHALL 打印将要转换的所有 PNG 文件路径，但 SHALL NOT 执行任何文件写入、删除或数据库更新操作

# 变更提案：动态语音模型管理与双端零改码热更新

## Why

当前服务端托管的手机端中文语音识别模型（`SenseVoiceSmall` 与 `Paraformer`）的元数据、所需文件清单与下载镜像 URL 均硬编码在后端 Python 代码中；同时 Android 端推理引擎仅硬编码了两种加载分支，且缺少服务端模型权重更新后的 SHA256 增量检测机制。未来一旦上游镜像 URL 失效、出现更新的量化权重，或需要引入第 3、第 4 个开源离线语音模型（如 Whisper、Zipformer、FireRedASR、Dolphin 等），都必须修改代码并重新构建 Docker 镜像或 Android APK，无法通过 UI 独立运维与演进。

## What Changes

- **服务端模型目录配置外置化与持久化**：将端侧模型目录（ID、展示名称、版本号/更新时间、引擎家族 `engine_type`、所需文件清单 `required_files`、多级单文件镜像源与归档镜像源 URL、最小字节校验阈值等）从硬编码升级为「内置默认模板 + `data/settings.json` 动态配置」机制，支持按需新增、修改、删除模型及一键恢复默认清单。
- **远端模型清单 `stt_models_manifest.json` 订阅与一键检查更新**：在仓库根目录/文档目录维护标准化的 `stt_models_manifest.json`（含推荐模型与国内高速镜像源），服务端支持配置清单订阅 URL（默认内置国内加速镜像与原始仓库兜底），管理员可在 Web Admin 后台一键「检查远端清单更新」，对比出新增模型、新版 URL 或版本号差异后，按需一键合并应用并触发拉取，无需重打 Docker 镜像即可感知上游新版模型 URL。
- **服务端通用多文件提取与手动上传兜底**：升级后台拉取与打包服务，支持按每个模型的 `required_files` 通用校验与提取（兼容单 `.onnx` 及多 `.onnx` 架构如 `encoder + decoder + joiner`），并新增管理员手动上传 `.zip` 模型包接口，彻底兜底公网镜像全挂场景。
- **Web Admin 后台新增「语音模型管理」UI**：在 Vue 3 管理端新增独立路由与管理页面，管理员可通过纯 UI 查看各模型就绪状态/体积/SHA256/实时下载进度与报错，支持一键检查远端清单更新、新增模型、编辑镜像 URL、强制重新拉取、手动上传本地 ZIP 包、删除缓存与恢复默认清单（全站禁用原生 `alert`/`confirm`/`prompt`，严格遵守自定义弹窗与防拖拽误触约定）。
- **Android 端一次性扩展多家族推理与存量模型热更新**：
  - 在 `LocalSherpaEngine.kt` 中一次性接通当前内置 `sherpa-onnx-2.0.3.aar` 支持的全部主流离线 ASR 引擎家族（`offline_sensevoice`、`offline_paraformer`、`offline_whisper`、`offline_transducer`、`offline_fire_red_asr`、`offline_fire_red_asr_ctc`、`offline_dolphin`、`offline_zipformer_ctc`），实现新增上述任意家族新模型时手机端零改码自动兼容；
  - 在 `SttModelManager.kt` 与「语音识别设置」页面中增加基于 SHA256 的版本比对，当服务端更新了存量模型权重时，手机端自动展示「有新版本」标识与一键「更新」按钮，支持纯 UI 热更新本地模型缓存。

## Capabilities

### New Capabilities

（无，全部需求均属于现有混合语音识别与端侧模型托管能力的演进扩展）

### Modified Capabilities

- `hybrid-stt-model-hosting`:
  - 服务端端侧模型目录从硬编码演进为持久化动态配置（支持 Admin CRUD、修改镜像源、手动上传 `.zip` 兜底、强制重拉与恢复默认）；
  - 后台拉取与校验机制演进为通用多文件架构支持（兼容单文件与多 `.onnx` 文件模型家族）；
  - 新增 Web Admin 端语音模型可视化管理界面需求；
  - Android 客户端推理引擎扩展支持主流多家族离线 ASR 模型，并新增基于 SHA256 的存量模型热更新检测与一键更新能力。

## Impact

- **后端 (`backend/`)**：
  - `backend/app/services/stt_model_catalog.py`、`backend/app/services/stt_model_bootstrap.py`、`backend/app/services/settings_service.py`（或新增独立 `stt_model_store.py` 控制单文件 ≤ 500 行规范）
  - `backend/app/routers/stt.py`（新增 Admin 专属模型配置 CRUD、强制重拉、删除缓存、手动上传 ZIP 与恢复默认接口）
  - `backend/tests/test_stt_hybrid.py`（补充动态目录管理、通用多文件校验、上传 ZIP 校验与权限拦截单元测试）
- **Web 管理端 (`frontend/`)**：
  - 新增 `frontend/src/api/sttModels.ts`、`frontend/src/views/settings/SttModelsView.vue` 及弹窗表单组件（遵守单文件 ≤ 500 行与弹窗交互规范）
  - 更新 `frontend/src/router/index.ts` 与侧边栏导航组件，增加「语音模型」入口
- **Android 移动端 (`android/`)**：
  - `android/app/src/main/java/com/example/dinoroar/stt/LocalSherpaEngine.kt`（通用多家族模型加载与文件解析）
  - `android/app/src/main/java/com/example/dinoroar/stt/SttModelManager.kt`、`SttModels.kt`（记录本地已下载模型的 SHA256，识别 `hasUpdate` 并支持一键覆盖更新）
  - `android/app/src/main/java/com/example/dinoroar/ui/screens/SttSettingsScreen.kt`（展示「有新版本」徽标与一键更新按钮）
- **文档 (`docs/android/`)**：
  - 同步更新 `docs/android/DinoRoar_STT语音输入Android端开发与接口文档.md`，补充多引擎家族契约与 SHA256 热更新对接说明。


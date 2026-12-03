# 实现任务清单：动态语音模型管理与双端零改码热更新

## 1. 远端模型清单与后端持久化配置引擎

- [x] 1.1 在仓库根目录创建标准远端模型清单文件 `stt_models_manifest.json`（包含当前已验证的 `sensevoice_small_int8` 与 `paraformer_zh_small_int8` 魔搭高速源及多级兜底源），验证 JSON 语法合法且字段与设计 Schema 一致。
- [x] 1.2 新建 `backend/app/services/stt_model_store.py`（单文件 ≤ 500 行），实现基于 `data/settings.json` 的 `stt_model_registry` 线程安全读写、内置默认清单迁移初始化、模型条目合法性校验（`id` 格式、`engine_type` 白名单、`required_files` 非空、URL 合法性）、CRUD 与恢复默认功能；编写单元测试验证读写持久化与非法输入拦截。
- [x] 1.3 重构 `backend/app/services/stt_model_catalog.py` 与 `backend/app/services/stt_model_bootstrap.py`，消除硬编码清单改为统一读取 `stt_model_store.py`，并将下载与校验逻辑升级为支持 `required_files` 通用多权重文件（单 `.onnx` / 多 `.onnx` 总字节阈值校验）与指定 `model_id` 强制重新拉取；运行 `pytest` 验证现有及新增多文件校验用例通过。

## 2. 服务端 Admin 模型管理 API、手动上传兜底与远端清单订阅

- [x] 2.1 新建 `backend/app/services/stt_manifest_service.py`（单文件 ≤ 500 行），实现远端 `stt_models_manifest.json` 多源拉取（支持自定义清单 URL 与内置备用源回退）、Schema 校验、与本地配置的逐项差异对比（`added` / `updated` / `unchanged`）及按勾选条目合并应用并触发拉取；编写单元测试验证差异计算、合并策略与远端不可达优雅降级。
- [x] 2.2 在 `backend/app/services/stt_model_bootstrap.py`（或独立上传辅助函数）中实现流式分块接收、Zip Slip 路径穿越防护、`required_files` 与最小体积校验及原子替换落盘的手动上传 `.zip` 兜底服务；编写单元测试覆盖合法 ZIP 替换与缺文件/损坏/路径穿越拦截。
- [x] 2.3 在 `backend/app/routers/stt.py` 新增管理员专属接口（严格校验管理员权限，普通用户返回 `403`）：
  - `GET /api/stt/admin/models`（返回含镜像源、清单订阅地址、实时进度与就绪状态的完整管理视图）
  - `POST /api/stt/admin/models` / `PUT /api/stt/admin/models/{model_id}` / `DELETE /api/stt/admin/models/{model_id}`
  - `POST /api/stt/admin/models/{model_id}/redownload`（强制重新拉取）与 `DELETE /api/stt/admin/models/{model_id}/cache`（仅清理本地缓存）
  - `POST /api/stt/admin/models/{model_id}/upload`（流式手动上传本地 `.zip`）
  - `POST /api/stt/admin/models/reset-defaults`（恢复默认清单）
  - `GET/PUT /api/stt/admin/manifest-urls`、`POST /api/stt/admin/manifest/check`、`POST /api/stt/admin/manifest/apply`
  编写 API 集成测试验证管理员权限放行、普通用户 `403` 拦截及全部接口契约。

## 3. Web Admin 管理端「语音模型管理」UI

- [x] 3.1 新建 `frontend/src/api/sttModels.ts`，封装全部 Admin 语音模型管理接口调用及 ZIP 上传进度回调，验证 TypeScript 类型定义无报错。
- [x] 3.2 拆分实现自定义弹窗组件（单文件 ≤ 500 行，严禁原生 `alert`/`confirm`/`prompt`，均需具备 `mousedown + click` 防拖拽误触遮罩关闭与 `Escape` 逐层关闭）：
  - `frontend/src/components/stt/SttModelFormModal.vue`（新增/编辑模型：引擎家族下拉、版本、标签、必需文件清单、多行镜像源 URL 配置）
  - `frontend/src/components/stt/SttManifestUpdateModal.vue`（远端清单 URL 配置、一键检查更新、新增/变更差异对比勾选与应用）
  - `frontend/src/components/stt/SttUploadZipModal.vue`（选择本地 `.zip` 文件上传与实时进度条）
- [x] 3.3 新建 `frontend/src/views/settings/SttModelsView.vue` 主页面并在 `frontend/src/router/index.ts` 及侧边栏导航注册「语音模型」入口，支持模型状态大屏、下载中自动轮询刷新进度、强制重拉、上传 ZIP、删除缓存、恢复默认清单与自定义确认弹窗；在 `frontend/` 目录运行 `npm run build` 验证 `vue-tsc` 与 Vite 编译零报错。

## 4. Android 客户端多家族推理扩展与 SHA256 热更新

- [x] 4.1 核对 `android/app/libs/sherpa-onnx-2.0.3.aar` 中各 `Offline*ModelConfig` 类签名，升级 `android/app/src/main/java/com/example/dinoroar/stt/LocalSherpaEngine.kt`，一次性接通 `offline_sensevoice`、`offline_paraformer`、`offline_whisper`、`offline_transducer`、`offline_fire_red_asr`、`offline_fire_red_asr_ctc`、`offline_dolphin`、`offline_zipformer_ctc` 全部主流离线家族，支持单 `.onnx` 及多 `.onnx`（encoder/decoder/joiner）文件自动匹配加载。
- [x] 4.2 升级 `SttModels.kt` 与 `SttModelManager.kt`：下载解压成功后写入本地 `.sha256` 标记文件；在 `mergeCatalogWithLocal()` 中比对 `localSha256` 与服务端 `sha256` 计算 `hasUpdate` 字段（兼容旧版无 `.sha256` 目录不误报）；实现 `updateModel()` 流程（流式下载校验 → 释放当前推理句柄 → 原子替换目录并更新 `.sha256`）。
- [x] 4.3 升级 `SttSettingsScreen.kt` 展示「有新版本」提示徽标与一键「更新」按钮，保持在更新期间或下载失败时旧版可用模型不受破坏；同步更新 `docs/android/DinoRoar_STT语音输入Android端开发与接口文档.md` 补充多引擎家族契约与 SHA256 热更新说明；执行 `scripts/build_apk.bat debug` 验证 Android 编译打包通过。

## 5. 联调验证与默认测试服部署

- [x] 5.1 在本地运行全量后端单元测试与前端构建，确认零错误且所有修改的 Python/前端单文件符合 ≤ 500 行与职责单一规范。
- [x] 5.2 部署最新服务端至 186 测试服（`192.168.7.186:8081`），实测验证：Admin Web 端检查远端清单、编辑模型 URL、强制重新拉取、手动上传 ZIP、以及 Android 端动态展示新模型与触发 SHA256 一键更新全流程。


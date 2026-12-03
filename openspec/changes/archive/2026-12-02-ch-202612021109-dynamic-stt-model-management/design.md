# 技术设计方案：动态语音模型管理与双端零改码热更新

## Context

详见 [proposal.md](proposal.md) 的背景动机。当前现状与约束如下：
- 后端已有 `data/settings.json` 持久化系统配置基础设施（`system-settings-json-management`），且遵守 Python 单文件 ≤ 500 行、路由/服务职责分离规范。
- 后端 `stt_model_bootstrap.py` 已在近期引入 HTTP Range 断点续传与 6 次重试下载器，但模型目录仍硬编码在 `stt_model_catalog.py` 与 `stt_model_bootstrap.py` 两处，存在重复维护风险。
- Web 管理端为 Vue 3 + Vite + TypeScript SPA，严禁使用原生 `alert/confirm/prompt`，所有自定义 Modal 必须实现 `mousedown + click` 防拖拽误触遮罩关闭与 `Escape` 逐层关闭。
- Android 端已引入 `sherpa-onnx-2.0.3.aar`，经实测其内部已原生包含 `OfflineSenseVoiceModelConfig`、`OfflineParaformerModelConfig`、`OfflineWhisperModelConfig`、`OfflineTransducerModelConfig`、`OfflineFireRedAsrModelConfig`、`OfflineFireRedAsrCtcModelConfig`、`OfflineDolphinModelConfig`、`OfflineZipformerCtcModelConfig` 等完整 ASR 家族类。

## Goals / Non-Goals

**Goals:**
- 将端侧语音模型目录（元数据 + 多级下载源 + 校验规则）统一收敛至单一事实配置源（`data/settings.json` 中的 `stt_models` 字段），彻底消除代码硬编码。
- 在仓库内维护标准化的 `stt_models_manifest.json`，并通过 Admin 后台「检查远端清单更新」实现旧版 Docker 镜像无需重新构建即可发现新版模型 URL 与新推荐模型。
- 提供 Web Admin 端全链路纯 UI 运维能力（状态大屏、远端清单同步、模型 CRUD、强制重拉、本地 ZIP 上传兜底、恢复默认）。
- 一次性升级 Android 端 `LocalSherpaEngine.kt` 支持当前 `sherpa-onnx` 内置的主流离线 ASR 家族，并在 `SttModelManager.kt` 中实现基于 SHA256 的存量模型热更新检测与一键替换。

**Non-Goals:**
- 不改造服务端独立 `dinoroar-stt` 推理容器（云端容器仍专责满血 FP32 SenseVoice，且本变更聚焦于主服务托管给手机端的离线模型体系）。
- 不做后台无人值守的“静默自动覆盖本地模型配置”，远端清单更新必须经管理员在 UI 查看差异后手动确认应用，避免上游误推送破坏现网可用模型。
- 不承诺在 `sherpa-onnx` C++ 底层尚不支持的未来全新神经网络架构上实现 Android 端免升级 APK（该边界已明确告知用户）。

## Decisions

### 1. 配置存储选型：复用 `data/settings.json` 而非新增 SQLite 表
- **决策**：在现有的 `data/settings.json` 中新增顶级配置段 `stt_model_registry`（包含 `manifest_urls` 订阅地址列表与 `models` 动态模型配置数组），由独立模块 `backend/app/services/stt_model_store.py` 负责线程安全读写、Schema 校验与默认值迁移。
- **理由**：
  - 语音模型目录属于全局低频运维配置（通常 2~10 条），嵌套着 `required_files`、`file_mirror_bases`、`fallback_tar_bz2_urls` 等多层数组结构，JSON 表达天然简洁直观；
  - 无需编写数据库表迁移脚本，直接随 `HOST_DATA_DIR` 持久化，用户亦可直接备份/编辑 `settings.json`。
- **备选方案**：在 SQLite 中建 `stt_models` 表。缺点是需要把多个 URL 列表序列化为 JSON 列且增加 Alembic/手写迁移复杂度，收益不如 `settings.json`。

### 2. 统一模型配置 Schema 与远端 `stt_models_manifest.json` 契约
在仓库根目录提供标准清单文件 `stt_models_manifest.json`（与 `settings.json` 中 `stt_model_registry.models` 字段 100% 同构，零转换直传）：
```json
{
  "schema_version": 1,
  "updated_at": "2026-12-02",
  "models": [
    {
      "id": "sensevoice_small_int8",
      "name": "SenseVoiceSmall 中文增强版",
      "version": "2024-07-17",
      "engine_type": "offline_sensevoice",
      "badge": "推荐 · 中文高精",
      "description": "阿里通义多语种中文语音模型...",
      "archive_name": "sensevoice_small_int8.zip",
      "approx_size_mb": 228,
      "recommended": true,
      "required_files": ["model.int8.onnx", "tokens.txt"],
      "min_total_onnx_bytes": 157286400,
      "file_mirror_bases": [
        "https://modelscope.cn/models/mariolux/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/master",
        "https://hf-mirror.com/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main"
      ],
      "fallback_tar_bz2_urls": [
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2"
      ],
      "prefer_tar_first": false
    }
  ]
}
```
- **远端清单订阅地址**：默认内置国内可直达的加速镜像列表（如 GitHub Raw + 国内加速代理 / 镜像站），并允许管理员在 Web UI 中自定义或替换订阅 URL。
- **差异对比规则**：按 `id` 匹配本地与远端条目，标记为 `added`（远端新增）、`updated`（`version`、`file_mirror_bases`、`fallback_tar_bz2_urls`、`required_files` 任一变化）或 `unchanged`，仅对管理员勾选确认的条目执行合并写入。

### 3. 通用多文件校验与 ZIP 安全上传机制
- **通用文件校验**：将原有写死 `model.int8.onnx` 的单文件体积校验，升级为：
  - 检查 `required_files` 中每个文件是否存在；
  - 汇总所有 `.onnx` 文件总字节数 `>= min_total_onnx_bytes`（支持单 `.onnx` 与多 `.onnx` 架构）；
  - `tokens.txt` 体积 `>= 512` 字节。
- **手动上传 ZIP 安全防线**：
  - 限制上传文件扩展名为 `.zip` 并以流式写入临时文件（防大文件撑爆玩客云 1GB 内存）；
  - 使用 `zipfile.ZipFile` 校验归档完整性，拒绝任何包含 `..` 或绝对路径的成员（防 Zip Slip 路径穿越）；
  - 提取/检查顶层或单层子目录中的 `required_files` 全部齐全且体积达标后，规范化扁平打包（确保 `tokens.txt` 与 `.onnx` 位于压缩包根目录）并原子替换目标 `.zip`。

### 4. Android 端通用多家族引擎映射与 SHA256 热更新
- **多家族加载器（`LocalSherpaEngine.kt`）**：
  - 统一抽取按前缀/关键字匹配目录内权重文件的辅助方法（例如 `findOnnxByKeyword(dir, "encoder")`、`findOnnxByKeyword(dir, "decoder")`、`findOnnxByKeyword(dir, "joiner")`、`resolveSingleOnnx(dir)`）；
  - 按 `engineType` 分发装配 `OfflineModelConfig`：
    - `offline_sensevoice` → `OfflineSenseVoiceModelConfig(model, language="auto", useInverseTextNormalization=true)`
    - `offline_paraformer` → `OfflineParaformerModelConfig(model)` + `modelType="paraformer"`
    - `offline_whisper` → `OfflineWhisperModelConfig(encoder, decoder, language="zh", task="transcribe")`
    - `offline_transducer` → `OfflineTransducerModelConfig(encoder, decoder, joiner)`
    - `offline_fire_red_asr` → `OfflineFireRedAsrModelConfig(encoder, decoder)`
    - `offline_fire_red_asr_ctc` → `OfflineFireRedAsrCtcModelConfig(model)`
    - `offline_dolphin` → `OfflineDolphinModelConfig(model)`
    - `offline_zipformer_ctc` → `OfflineZipformerCtcModelConfig(model)`
- **SHA256 热更新机制（`SttModelManager.kt`）**：
  - 下载解压校验通过后，在本地模型目录写入一个 `.sha256` 标记文件（记录本次解压包的服务端 SHA256）；
  - `mergeCatalogWithLocal()` 比对 `localSha256` 与服务端返回的 `dto.sha256`：若本地已下载且服务端就绪且两者非空不一致，则置 `hasUpdate = true`；
  - 点击「更新」时复用现有流式下载与解压流程：下载至 `.tmp` → 校验新 SHA256 → 若当前已加载该模型则先 `localSherpaEngine.release()` → 原子替换目录并更新 `.sha256` 文件。

### 5. 前端组件拆分规范（单文件 ≤ 500 行）
- `frontend/src/api/sttModels.ts`：封装全部 Admin STT 模型管理 API（含大文件上传进度回调）。
- `frontend/src/views/settings/SttModelsView.vue`：主页面（状态统计条、模型卡片/列表、轮询刷新进度、操作按钮）。
- `frontend/src/components/stt/SttModelFormModal.vue`：新增/编辑模型配置自定义弹窗（含防拖拽误触遮罩与 ESC 关闭）。
- `frontend/src/components/stt/SttManifestUpdateModal.vue`：检查远端清单差异对比与勾选应用弹窗。
- `frontend/src/components/stt/SttUploadZipModal.vue`：手动上传本地 `.zip` 模型包及上传进度弹窗。

## Risks / Trade-offs

- **[Risk] 玩客云（1GB RAM）手动上传 200MB ZIP 文件时内存溢出** → **Mitigation**：后端上传接口严禁 `await file.read()` 全量读入内存，必须采用 512KB 分块流式写入磁盘临时文件，校验与重打包全程流式处理。
- **[Risk] 管理员误删或误改内置模型 URL 导致所有模型不可用** → **Mitigation**：提供「恢复默认清单」一键回退按钮，且恢复默认仅重置配置条目、不破坏已就绪的本地 `.zip` 缓存。
- **[Risk] Android 端本地旧模型目录（升级前下载的）尚未写入 `.sha256` 标记文件** → **Mitigation**：当本地目录有效但缺失 `.sha256` 文件时，不误报 `hasUpdate = true`（视为已就绪且兼容旧版），避免升级 App 后强制所有用户重下一次模型；仅当服务端有新版本更新或用户主动重下后启用精确比对（或在首次空闲时本地计算一次或以服务端元数据对齐）。
- **[Risk] 不同 `sherpa-onnx` 家族对词表或配置字段有细微差异** → **Mitigation**：在实现阶段直接对照 `sherpa-onnx-2.0.3.aar` 反编译/反射签名核验每个 `Offline*ModelConfig` 的准确构造字段，并编写单元测试与实机验证。

## Migration Plan

1. **后端平滑兼容**：老版本 `data/settings.json` 中不含 `stt_model_registry` 字段时，首次读取自动以当前内置的 `sensevoice_small_int8` 与 `paraformer_zh_small_int8` 默认配置补齐，已下载在 `data/stt_models/` 中的 `.zip` 归档包零损直接复用。
2. **Android 端向后兼容**：现有已发布的旧版 Android 客户端仍能正常调用 `GET /api/stt/status` 与 `GET /api/stt/models/{id}/download`（接口路径与既有核心字段保持 100% 兼容，仅向后兼容追加字段）。
3. **部署验证**：先在 186 测试服构建验证全链路，再按需推送多架构镜像并部署至 194。


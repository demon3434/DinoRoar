# Tasks

## 1. 部署编排与服务端配置底座

- [x] 1.1 更新 `docker-compose.yml`、`docker-compose.186.yml` 与 `.env.example`，为 `stt` 服务配置 `profiles: ["stt"]` 并补充 `STT_ENABLED`、`STT_AUTO_DOWNLOAD_MODELS`、`STT_MODELS_DIR` 环境变量说明，验证配置文件语法合法且兼容单容器与双容器两种启动模式
- [x] 1.2 扩展 `backend/app/config.py`，新增 `stt_enabled`、`stt_models_dir`、`stt_auto_download_models` 配置项并确保模型托管目录自动创建，通过导入配置模块验证默认值与环境变量覆盖正常生效

## 2. 服务端模型托管、多源预拉取与 STT 接口层

- [x] 2.1 新建 `backend/app/services/stt_model_catalog.py`，定义 `sensevoice_small_int8` 与 `paraformer_zh_small_int8` 两款端侧中文模型规格、归档查找及带文件状态缓存的 SHA256 计算逻辑，确认单文件行数不超过 500 行
- [x] 2.2 新建 `backend/app/services/stt_model_bootstrap.py`，实现基于魔搭 ModelScope、HF-Mirror、GitHub 加速代理与官方源的 4 级回退后台守护线程下载、挂载盘 `.staging` 流式打包 `.zip`、原子重命名及实时下载进度跟踪，并在 `backend/app/main.py` 的 `lifespan` 中挂载启动钩子
- [x] 2.3 新建 `backend/app/services/stt_service.py` 并重构 `backend/app/routers/stt.py`，实现带 TTL 缓存的服务端 STT 健康探测、`GET /api/stt/status`、`GET /api/stt/models/{model_id}/download`、`POST /api/stt/models/sync` 以及受 `stt_enabled` 控制的 `POST /api/stt/transcribe` 快速失败逻辑
- [x] 2.4 编写服务端 STT 单元与接口测试 `backend/tests/test_stt_hybrid.py`（覆盖启用/禁用云端 STT 时的状态探测、流式下载头校验、手动触发同步及转写快速失败），运行 `pytest` 验证全部通过
- [x] 2.5 撰写中文协同开发文档 `docs/android/语音识别双模架构与端侧模型托管对接文档.md`，详细说明接口契约、模型归档结构与双端仲裁规则，验证文件已存放在 `docs/android/` 目录

## 3. Android 客户端本地离线推理、系统沙箱与模型管理器

- [x] 3.1 获取并集成官方 `sherpa-onnx` Android 预编译依赖（限定 `arm64-v8a` 与 `armeabi-v7a` ABI），更新 `android/app/build.gradle.kts` 并提升应用版本号，执行 Gradle 编译验证原生库与 Kotlin API 正常解析
- [x] 3.2 扩展 `SecurePrefs.kt` 与 `DinoApiService.kt`，新增用户维度的 `isSttEnabled`、`selectedSttEngine` 持久化字段及 `/api/stt/status`、`/api/stt/models/sync`、流式下载接口定义，通过编译校验序列化模型匹配服务端响应
- [x] 3.3 新建 `PcmAudioRecorder.kt` 与 `LocalSherpaEngine.kt`，实现 16kHz 单声道 PCM 采集（含实时音量振幅回调）及 `SenseVoiceSmall` / `Paraformer` 本地离线推理、标签剥离与静音幻觉词过滤，使用 `Mutex` 保证加载、解码与释放线程安全
- [x] 3.4 新建 `SystemSttEngine.kt`，实现具备双层 `RecognitionService` 预检、无外部 Activity 服务绑定、主线程调度、3.5 秒超时看门狗及句柄即用即毁的国产手机安全沙箱，编译验证无外部跳转风险
- [x] 3.5 新建 `SttModelManager.kt` 与 `SttCoordinator.kt`，实现服务端状态同步、`.zip` 流式下载进度与 SHA256 校验解压、缓存清理以及“云端 / 本地离线 / 系统兜底”动态仲裁与统一录音转写调度，验证切换或删除模型时自动释放底层实例

## 4. Android 设置菜单收口与写日记页集成

- [x] 4.1 新建 `SettingsVoiceSttSection.kt` 并接入 `SettingsScreen.kt` 的 `SettingMenuState.VOICE_STT` 二级菜单及 `BackHandler` 返回链，实现语音总开关、按服务端 `enabled` 动态显隐云端服务、离线模型下载/启用/清理缓存及国产手机系统语音置灰保护，确认单文件行数合规
- [x] 4.2 改造 `LogCreateSttComponents.kt`、`LogCreateSections.kt`、`LogCreateScreen.kt` 及导航注入链，使写日记页麦克风受总开关控制、接入 `SttCoordinator` 统一调度并支持动态音浪振幅反馈与无可用引擎时的友好引导提示

## 5. 186 测试服部署联调与 Release APK 构建交付

- [x] 5.1 将最新服务端部署至 `192.168.7.186:8081` 测试服务器，检查容器日志及 `GET http://192.168.7.186:8081/api/stt/status` 响应，验证未部署 `stt` 容器时准确返回 `server_stt.enabled = false` 且后台成功从国内镜像拉取并就绪端侧中文模型 `.zip` 包
- [x] 5.2 执行 `scripts\build_apk.bat release` 编译打包签名版 Android Release 安装包，验证 `android/app/build/outputs/apk/release/app-release.apk` 成功生成且文件完整非空

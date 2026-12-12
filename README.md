<p align="center">
  <img src="backend/app/static/images/default_stickers/sticker_3d_triceratops.png" width="128" height="128" alt="DinoRoar Icon">
</p>

# 🦖 DinoRoar - 恐龙手账全栈工程 (Fullstack Monorepo)

DinoRoar 是专为亲子与手账爱好者打造的**全栈情绪日记与手账贴纸系统**。项目采用工业级单体大仓库（Monorepo）架构，统筹维护 **Android 客户端**、**FastAPI 后端**、**Vue 3 Web 管理平台**与**自托管语音识别微服务（STT）**，实现跨端数据强一致性与全链路开发无缝协同。

---

## ✨ 核心全栈架构与特性

### 📱 Android 移动端 (Mobile App)
- **原生现代体验**：基于 100% Kotlin + Jetpack Compose 响应式 UI 开发。
- **离线优先设计**：Room 本地数据库持久化缓存，断网也能畅快写日记；连网后基于 LWW 乐观并发策略与增量版本原子同步。
- **趣味恐龙锁屏**：内置恐龙伪装跑酷小游戏与九宫格恐龙时序解锁，双重 BackHandler 深度拦截，严密防护隐私。
- **手账排版与能量商城**：每篇日记支持自由摆放手账贴纸与背景画布，支持每日签到与银行风格蛋能量账本流水结算。

### 💻 Web 管理控制台 (Admin Web)
- **现代化技术栈**：Vue 3 + Vite + TypeScript 纯前端工程架构。
- **全要素资产管家**：支持手账贴纸商城（静态图 `512×512` 裁切、`Animated WebP / GIF` 动图直传、多帧序列在线合成像素放大与去黑底发光、卡片原地修改替换）、背景画布大屏、节日促销统一调价与数据可视化统计。
- **零原生弹窗规范**：全站统一自定义精美弹窗与防拖拽误触交互守卫。

### 🚀 后端与业务引擎 (Backend & APIs)
- **异步高性能**：基于 Python 3.11+ 与 FastAPI 构建，统一 RESTful API 契约与 Pydantic 强类型校验。
- **零转换直传设计**：移动端实体、网络 API Payload 与云端数据库字段 1:1 绝对对齐，从源头斩断命名与时序 BUG。
- **局域网自动发现**：内置 mDNS Zeroconf 广播协议，手机与服务端在同一 Wi-Fi 下无需手动配 IP 即可秒级自连。

### 🎙️ 双模语音转文字服务 (Hybrid STT)
- **云端按需可选**：强性能服务器可运行独立 `SenseVoice-Small` FP32 全精度容器；玩客云等低功耗轻量主机可关闭服务端 STT（零推理内存负担），由主服务自动从国内镜像站托管分发中文离线模型包。
- **动态模型管理与热更新**：Web Admin 后台支持纯 UI 新增/编辑模型、一键检查远端 `stt_models_manifest.json` 清单更新、HTTP Range 断点续传拉取及本地 ZIP 上传兜底，无需改代码重打包。
- **手机端多家族离线识别**：Android 端集成 `sherpa-onnx` 原生引擎，一次性接通 SenseVoice / Paraformer / Dolphin / FireRedASR / Whisper / Zipformer 等 8 大离线 ASR 家族，支持 SHA256 自动检测一键热更新及云端故障无缝降级至手机本地识别。

📖 完整的混合 STT 架构、8 大模型家族选型推荐、Web Admin 动态管理与手机端热更新指南，请查阅专门文档：
👉 **[《DinoRoar 混合语音识别（STT）与端侧模型动态托管指南》](docs/hybrid_stt_guide.md)**

---

## 🛠️ 全栈技术栈

| 模块 | 技术选型 | 说明 |
| :--- | :--- | :--- |
| **移动端 (Android)** | Kotlin, Jetpack Compose, Material3, Room, Retrofit2, Hilt | 原生 Android 客户端 |
| **管理端 (Web)** | Vue 3, Vite, TypeScript, Pinia, Vue Router | 独立现代化 SPA 管理后台 |
| **服务端 (Backend)** | Python 3.11+, FastAPI, SQLAlchemy, Pydantic v2, Zeroconf | 核心 API 路由与业务中枢 |
| **语音引擎 (STT)** | SenseVoice-Small, ONNX Runtime, Python | 容器化语音识别微服务 |
| **容器编排 (DevOps)** | Docker, Docker Compose | 跨平台环境与持久化存储隔离 |

---

## 📁 Monorepo 目录结构

```text
DinoRoar/
├── android/                         # Android 移动客户端工程 (Kotlin / Compose)
│   ├── app/                         # App 源码、资源文件与 Room 数据库
│   ├── gradle/                      # Gradle Wrapper 与依赖版本目录
│   ├── build.gradle.kts             # 模块构建配置
│   ├── settings.gradle.kts          # 工程设置
│   └── local.properties             # 本地 Android SDK 路径配置
│
├── backend/                         # FastAPI 后端服务
│   ├── app/                         # 业务路由、数据模型、服务层与静态资源
│   ├── Dockerfile                   # 后端 Docker 镜像定义
│   └── requirements.txt             # Python 依赖清单
│
├── frontend/                        # Web 管理端工程 (Vue 3 + Vite + TypeScript)
│   ├── src/                         # Vue 组件、视图路由与 API 服务
│   ├── package.json                 # 前端依赖配置
│   └── vite.config.ts               # Vite 打包配置
│
├── stt/                             # 语音转文字独立微服务 (SenseVoice ONNX)
│   ├── main.py                      # 独立转写 API 接口
│   └── Dockerfile                   # STT 容器构建定义
│
├── docs/                            # 统一全栈文档中心
│   ├── android/                     # Android 权威设计与接口对接文档
│   ├── adr/                         # 关键架构决策记录 (ADR，含 0004 全栈模块化与复用标准)
│   ├── reusable_modules_guide.md    # 全栈可复用模块与工具开发手册（开发前必查）
│   └── ...                          # 部署与开发指南
│
├── openspec/                        # 统一 OpenSpec 规格说明与变更归档
│   ├── specs/                       # 核心业务能力规格 (全端统筹)
│   └── changes/                     # 历史变更记录与演进任务
│
├── scripts/                         # 快捷运维与辅助脚本
│   └── build_apk.bat                # Android 免 Studio 一键编译打包工具
│
├── docker-compose.yml               # 源码编译多容器服务编排模板 (本地构建标签 :latest)
├── docker-compose.onecloud.yml      # 玩客云等 ARMv7 轻量主机阿里云镜像模板 (dinoroar-app:0.2)
├── .env.example                     # 环境变量配置参考示例
└── .gitignore                       # 全栈工业级 Git 忽略防护规范
```

---

## ⚡ 高性能 SQLite 架构与毫秒级查询设计

为了应对未来数年内持续暴涨的日记数量、多媒体附件以及高频的蛋能量账本流水，DinoRoar 针对 SQLite 单机嵌入式引擎进行了工业级的深度优化，即便在低配置 NAS/云主机上也能实现**全量核心接口 < 5ms 的极速查询响应**。

详细的技术设计体系、选型深度剖析与生产迁移实战，请参阅专门编写的技术专栏：
📖 **[《DinoRoar 高性能 SQLite 数据库架构与查询优化指南》](docs/sqlite_high_performance_guide.md)**

### 核心优化举措概括：
1. **WAL 并发引擎配置**：显式启用 `PRAGMA journal_mode = WAL`、`synchronous = NORMAL` 与 `busy_timeout = 5000`，彻底解除传统数据库读写互斥，写吞吐提升 3~5 倍并彻底告别 `database is locked`。
2. **大字段（TEXT/BLOB）I/O 隔离**：在日志列表分页查询中使用延迟加载（`defer(content), defer(own_thoughts)`），将大文本隔离在溢出页（Overflow Pages）外，单页 I/O 吞吐减少 90% 以上。
3. **复合覆盖索引设计**：针对高频时序排序与用户隔离，建立 `(user_id, id DESC)` 与 `(user_id, is_deleted, incident_date DESC)` 索引，消除临时排序文件（Temporary B-Trees）并支持索引覆盖扫描（Index Covering）。
4. **原生 SQL 条件聚合下沉**：彻底淘汰 Python 内存层 `all()` 循环求和，改用 SQLite 内置 `func.coalesce(func.sum(case(...)))`，数十万条账本流水的统计计算在引擎层 1ms 内瞬时完成。
5. **空间换时间预聚合**：新增 `daily_summary` 模型与复合唯一索引，记录每人每日的日记总数与收益能量，日历视图与统计面板实现 $O(1)$ 复杂度直接读取。
6. **生产数据无感平滑升级**：设计了隔离沙箱迁移（Staging Sandbox）、多重冷备与 PRAGMA 物理完整性自检防线，确保生产环境用户心血数据 100% 完好无损。

---

## 🚀 快速上手与运行指南

### 1. 服务端与 Web 管理端启动 (Docker Compose)

服务端支持 **源码本地编译部署** 与 **阿里云预构建多架构镜像部署**，且 `dinoroar-stt` 语音推理容器为**可选项**（通过 `.env` 中的 `COMPOSE_PROFILES` 与 `STT_ENABLED` 一键切换完整模式或玩客云等低配主机的轻量模式）：

- **阿里云预构建镜像版本标签**（同时提供 `:latest` 与具体版本号双标签）：
  - 主服务（`linux/amd64` / `linux/arm64` / `linux/arm/v7`）：`crpi-tyyqcg8a2rpatesk.cn-shanghai.personal.cr.aliyuncs.com/zixidaxian/dinoroar-app:latest`（同 `:0.2`）
  - 语音识别 STT（`linux/amd64` / `linux/arm64`，可选）：`crpi-tyyqcg8a2rpatesk.cn-shanghai.personal.cr.aliyuncs.com/zixidaxian/dinoroar-stt:latest`（同 `:0.1`）
- **本地源码编译标签**：`docker-compose.yml` 中的 `dinoroar-app:latest` / `dinoroar-stt:latest` 仅用于本地 `--build` 编译命名。

```bash
# 复制环境变量模板（按需配置完整模式或轻量无 STT 模式）
cp .env.example .env

# 方式一：本地源码编译启动（如需更新前端，请先在 frontend/ 执行 npm run build）
docker compose --env-file .env -f docker-compose.yml up -d --build

# 方式二：玩客云（OneCloud / ARMv7）等轻量主机直接使用阿里云 dinoroar-app:0.2 启动
docker compose --env-file .env -f docker-compose.onecloud.yml up -d
```

> 💡 如需在 `amd64` / `arm64` 主机上直接使用阿里云预构建镜像启动（含可选 STT 服务），请参考下方部署指南中的完整 `docker-compose.aliyun.yml` 模板。

📖 完整部署步骤、阿里云镜像编排模板、STT 可选模式对照及跨架构轻量主机说明，请查阅专门文档：
👉 **[《DinoRoar 服务端部署指南（源码编译 / 阿里云镜像 / STT 按需可选）》](docs/deployment_guide.md)**

启动成功后，浏览器访问控制台：
- **访问地址**：`http://<服务器IP>:8080`
- **默认管理员账号**：`admin`
- **默认管理员密码**：`admin_123`

> 💡 **安全提示**：首次部署成功登录后，建议前往「个人设置」修改默认管理员密码。

### 2. Android 移动端本地打包 (无需 Android Studio)

本项目支持在终端中一键自动调用 Gradle 构建（默认仅打包 64 位 `arm64-v8a` 精简包），无需打开沉重的 Android Studio：

```cmd
:: 构建正式签名 Release 版 APK (arm64-v8a)
scripts\build_apk.bat release

:: 构建测试 Debug 版 APK (arm64-v8a)
scripts\build_apk.bat debug
```

构建成功后，生成的 APK 将自动保存在：
- **Release 版**：`android/app/build/outputs/apk/release/app-arm64-v8a-release.apk`
- **Debug 版**：`android/app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`
# DinoRoar 服务端部署指南（源码编译 / 阿里云镜像 / STT 按需可选）

本指南提供 DinoRoar 服务端的完整部署说明，涵盖 **源码本地编译部署** 与 **预构建阿里云镜像一键部署** 两种方式，并重点说明如何根据宿主机硬件性能决定是否启用服务端 STT（语音转文字）容器。

---

## 一、部署形态选择：STT 服务为可选项

DinoRoar 采用 **「云端可选 + 服务端模型托管 + 手机端离线推理」** 双模语音架构，`dinoroar-stt` 推理容器**并非必需**：

| 部署形态 | 适用硬件 | 运行容器 | 内存占用 | 语音识别体验 |
| :--- | :--- | :--- | :---: | :--- |
| **完整模式（开启服务端 STT）** | 性能较强主机（x86 NAS、软路由、N100、≥ 4GB 内存服务器） | `dinoroar-app` + `dinoroar-stt` | ~1.5 ~ 2.0 GB | 手机端设置菜单中可自由切换：**服务器满血 FP32 SenseVoice 识别** 或 **手机本地离线模型**；云端突发故障时自动无缝切回手机本地模型 |
| **轻量模式（不部署服务端 STT）** | 轻量/低配主机（玩客云 S805、树莓派、1GB 内存小主机） | **仅 `dinoroar-app`** | **~100 MB** | 服务端零推理负担，自动从国内镜像站托管中文离线模型包；手机端在设置页一键局域网下载模型，纯手机本地极速离线识别（亦支持兼容机型的系统自带语音兜底） |

> 💡 **工作原理**：无论是否部署 `dinoroar-stt` 容器，主服务 `dinoroar-app` 首次启动时都会在后台守护线程自动从国内镜像站（魔搭 ModelScope → HF-Mirror → HuggingFace → GitHub 兜底）拉取供手机端使用的中文离线模型包（`SenseVoiceSmall 中文增强版` 与 `Paraformer 纯中文轻量版`），并保存在 `${HOST_DATA_DIR}/stt_models/` 中供手机局域网高速下载。

### 预构建镜像支持架构矩阵

| 镜像服务 | 阿里云预构建镜像地址 | `linux/amd64` (x86_64) | `linux/arm64` (ARMv8) | `linux/arm/v7` (ARMv7 / 玩客云) | 说明 |
| :--- | :--- | :---: | :---: | :---: | :--- |
| **`dinoroar-app`**（主服务） | `crpi-tyyqcg8a2rpatesk.cn-shanghai.personal.cr.aliyuncs.com/zixidaxian/dinoroar-app:latest`（同 `:0.2`） | ✅ 支持 | ✅ 支持 | ✅ 支持 | 全架构覆盖，支持 PC / NAS / 树莓派 / 玩客云直接拉取运行 |
| **`dinoroar-stt`**（服务端 STT） | `crpi-tyyqcg8a2rpatesk.cn-shanghai.personal.cr.aliyuncs.com/zixidaxian/dinoroar-stt:latest`（同 `:0.1`） | ✅ 支持 | ✅ 支持 | ❌ **不提供** | **ARMv7 部署不提供 ARMv7 版本的 STT 服务** |

> 🏷️ **镜像标签说明**：阿里云镜像仓库同时维护明确版本号标签（`dinoroar-app:0.2`、`dinoroar-stt:0.1`）与指向最新版本的 `:latest` 标签，可按需直接使用 `:latest` 追新或锁定具体版本号。

> ⚠️ **ARMv7（如玩客云 S805 等 32 位 ARM 设备）部署特别说明**：
> 鉴于 ARMv7 设备的内存与算力限制，本项目**不提供 ARMv7 版本的 `dinoroar-stt` 镜像**。在 ARMv7 设备上部署时，请**务必使用轻量模式**（在 `.env` 中将 `COMPOSE_PROFILES=` 留空，并设置 `STT_ENABLED=false`），仅部署 `dinoroar-app` 主服务。手机端语音输入可直接从主服务局域网下载离线中文模型，在手机本地极速完成识别。

---

## 二、环境准备

1. **操作系统**：Linux（Ubuntu 20.04+ / Debian 11+ / Armbian 等）
2. **容器引擎**：Docker Engine 20.10+ 与 Docker Compose v2.0+
3. **目录权限**：提前准备持久化挂载目录，确保容器具备读写权限：

```bash
mkdir -p /opt/docker/dinoroar/data /opt/docker/dinoroar/uploads /opt/docker/dinoroar/stt_models
chmod -R 777 /opt/docker/dinoroar
```

---

## 三、核心环境变量配置 (`.env`)

复制根目录模板 `cp .env.example .env`，按需修改以下关键参数：

| 环境变量 | 默认值 | 说明 |
| :--- | :--- | :--- |
| `APP_HTTP_PORT` | `8080` | 宿主机对外访问端口（Web 管理端 + API 共用单端口） |
| `COMPOSE_PROFILES` | `stt` | 设为 `stt` 时自动启动 `dinoroar-stt` 容器；**留空**则不启动 STT 容器 |
| `STT_ENABLED` | `true` | 是否向客户端开放服务端云端语音识别；**不部署 STT 容器时务必设为 `false`** |
| `STT_AUTO_DOWNLOAD_MODELS` | `true` | 启动时是否后台自动从国内镜像预拉取手机端离线中文模型包 |
| `HOST_DATA_DIR` | `/opt/docker/dinoroar/data` | SQLite 数据库及手机端托管语音模型归档持久化目录 |
| `HOST_UPLOADS_DIR` | `/opt/docker/dinoroar/uploads` | 日记图片、视频、音频及贴纸画布上传持久化目录 |
| `HOST_STT_MODELS_DIR` | `/opt/docker/dinoroar/stt_models` | 仅完整模式生效：服务端 `dinoroar-stt` 满血模型缓存目录 |
| `SERVICE_ADVERTISE_HOST` | 留空 | 可选：手动指定局域网 mDNS 广播的宿主机物理 IP（留空则自动探测） |

### 两种典型 `.env` 速配片段

**① 强性能主机（完整模式，启用云端 STT）：**
```ini
COMPOSE_PROFILES=stt
STT_ENABLED=true
STT_AUTO_DOWNLOAD_MODELS=true
```

**② 玩客云 / 低配主机（轻量模式，关闭云端 STT）：**
```ini
COMPOSE_PROFILES=
STT_ENABLED=false
STT_AUTO_DOWNLOAD_MODELS=true
```

---

## 四、方式一：使用阿里云预构建镜像快速部署（推荐）

无需本地拉取源码或安装 Node.js / Python 构建环境，直接通过阿里云多架构镜像（`dinoroar-app:latest` / `:0.2` 与 `dinoroar-stt:latest` / `:0.1`）拉取运行，Docker 会自动根据宿主机 CPU 架构匹配 `amd64`、`arm64` 或 `arm/v7` 镜像。

> ⚠️ 再次提醒：**ARMv7（如玩客云）环境不提供 ARMv7 版本的 STT 镜像**，请确认 `.env` 中 `COMPOSE_PROFILES=` 已留空且 `STT_ENABLED=false`，仅拉取启动 `dinoroar-app`。

### 1. 准备 `docker-compose.aliyun.yml` 与 `.env`
在服务器部署目录（如 `/opt/docker/dinoroar`）下复制仓库 `.env.example` 为 `.env` 并按需修改（或保存如下 `docker-compose.aliyun.yml` 模板）：

```yaml
services:
  # DinoRoar 主后端服务（amd64 / arm64 / arm/v7 全架构）
  app:
    image: crpi-tyyqcg8a2rpatesk.cn-shanghai.personal.cr.aliyuncs.com/zixidaxian/dinoroar-app:0.2
    container_name: dinoroar-app
    restart: unless-stopped
    ports:
      - "${APP_HTTP_PORT:-8080}:8080"
    environment:
      - TZ=${TZ:-Asia/Shanghai}
      - SERVICE_ADVERTISE_HOST=${SERVICE_ADVERTISE_HOST:-}
      - DATABASE_URL=sqlite:////workspace/data/dinoroar.db
      - STT_ENABLED=${STT_ENABLED:-true}
      - STT_API_URL=http://stt:18000/api/transcribe
      - STT_MODELS_DIR=/workspace/data/stt_models
      - STT_AUTO_DOWNLOAD_MODELS=${STT_AUTO_DOWNLOAD_MODELS:-true}
      - UPLOAD_DIR=/workspace/uploads
      - DATA_DIR=/workspace/data
    volumes:
      - ${HOST_DATA_DIR:-/opt/docker/dinoroar/data}:/workspace/data
      - ${HOST_UPLOADS_DIR:-/opt/docker/dinoroar/uploads}:/workspace/uploads
      - /etc/localtime:/etc/localtime:ro
    logging:
      driver: "json-file"
      options:
        max-size: "${DOCKER_LOG_MAX_SIZE:-10m}"
        max-file: "${DOCKER_LOG_MAX_FILE:-3}"
    networks:
      - dinoroar_net
      - dinoroar_mdns

  # DinoRoar STT 语音识别服务（仅 amd64 / arm64，通过 COMPOSE_PROFILES=stt 按需启用）
  stt:
    profiles:
      - stt
    image: crpi-tyyqcg8a2rpatesk.cn-shanghai.personal.cr.aliyuncs.com/zixidaxian/dinoroar-stt:0.1
    container_name: dinoroar-stt
    restart: unless-stopped
    environment:
      - TZ=${TZ:-Asia/Shanghai}
    volumes:
      - ${HOST_STT_MODELS_DIR:-/opt/docker/dinoroar/stt_models}:/app/models
      - /etc/localtime:/etc/localtime:ro
    logging:
      driver: "json-file"
      options:
        max-size: "${DOCKER_LOG_MAX_SIZE:-10m}"
        max-file: "${DOCKER_LOG_MAX_FILE:-3}"
    networks:
      - dinoroar_net

networks:
  dinoroar_net:
    name: dinoroar_net
    driver: bridge
  dinoroar_mdns:
    name: dinoroar_mdns
    driver: bridge
    driver_opts:
      com.docker.network.bridge.name: br-dinoroar
```

### 2. 启动服务
> ⚠️ 请务必显式传入 `--env-file .env`，确保持久化挂载路径与 `COMPOSE_PROFILES` 准确生效：

```bash
cd /opt/docker/dinoroar

# 启动服务（根据 .env 中的 COMPOSE_PROFILES 自动决定是否拉起 stt 容器）
docker compose --env-file .env -f docker-compose.aliyun.yml up -d
```

- 若 `.env` 中 `COMPOSE_PROFILES=stt`，会自动拉取并启动 `dinoroar-app` 与 `dinoroar-stt`。
- 若 `.env` 中 `COMPOSE_PROFILES=`（留空），仅会拉取并启动轻量的 `dinoroar-app` 单容器。

---

## 五、方式二（推荐轻量主机）：玩客云（OneCloud）等弱性能主机专项部署（无 STT + 桥接内网发现）

针对 **玩客云（S805 / `linux/arm/v7` / 1GB 内存 / 8GB eMMC）** 等低功耗轻量主机，推荐使用仓库提供的精简编排文件 [docker-compose.onecloud.yml](../docker-compose.onecloud.yml)：

1. **无 STT 容器**：直接移除 `stt` 服务，默认关闭 `STT_ENABLED=false` 与 `STT_AUTO_DOWNLOAD_MODELS=false`（如需手机端离线语音识别，可按需改为 `STT_AUTO_DOWNLOAD_MODELS=true`），内存占用仅约 100 MB。
2. **外接 USB 存储挂载（避免撑爆 eMMC）**：
   - 将数据库与上传目录挂载至外接硬盘（如 `/mnt/usb/dinoroar/data` 与 `/mnt/usb/dinoroar/uploads`）。
   - 建议在宿主机配置 Docker 启动依赖，防止断电重启时 USB 盘尚未就绪导致容器在 eMMC 上新建空白库：
     ```bash
     sudo mkdir -p /etc/systemd/system/docker.service.d
     printf '[Unit]\nRequiresMountsFor=/mnt/usb\n' | sudo tee /etc/systemd/system/docker.service.d/wait-usb.conf
     sudo systemctl daemon-reload
     ```
3. **桥接模式实现局域网 mDNS 自动发现**：
   - 容器保持与标准部署一致的桥接网络（`dinoroar_net` + `dinoroar_mdns`），在 `.env` 中显式设置 `SERVICE_ADVERTISE_HOST=<玩客云局域网IP>`。
   - Armbian 等精简系统默认未预装 mDNS 反射服务，需在宿主机安装 `avahi-daemon` 并开启反射，将容器网桥 `br-dinoroar` 的组播反射到物理网卡：
     ```bash
     sudo apt-get update && sudo apt-get install -y --no-install-recommends avahi-daemon avahi-utils
     sudo sed -i 's/^#*enable-reflector=.*/enable-reflector=yes/' /etc/avahi/avahi-daemon.conf
     sudo systemctl enable --now avahi-daemon
     ```
4. **一键拉取启动与原地升级**：
   ```bash
   cd /mnt/usb/dinoroar
   # 首次启动（使用仓库根目录 docker-compose.onecloud.yml，内置 dinoroar-app:0.2）
   docker compose --env-file .env -f docker-compose.onecloud.yml up -d
   # 验证局域网 mDNS 广播是否成功反射
   avahi-browse -r -t _dinoroar._tcp

   # 后续版本更新时：拉取最新 0.2 镜像、重建容器并务必清理旧悬空层，避免撑爆机身 8GB eMMC
   docker compose --env-file .env -f docker-compose.onecloud.yml pull app
   docker compose --env-file .env -f docker-compose.onecloud.yml up -d app
   docker image prune -f
   ```
   > ⏱️ **冷启动提示**：玩客云 ARMv7 硬件初始化 Uvicorn 约需 `15–20` 秒，容器显示 `Up` 后稍等片刻再访问 `/api/health`。

---

## 六、方式三：从源码本地编译构建部署

适合二次开发、自定义修改或目标主机架构需本地构建（如 `arm64` / `armv7`）的场景。

### 1. 克隆仓库并构建 Web 管理端静态产物
主后端容器会直接托管 `backend/app/static/dist` 中的 Vue 3 管理端页面（`frontend/vite.config.ts` 已配置 `npm run build` 自动清空并直接输出至 `../backend/app/static/dist`），源码构建前需先编译前端（需 Node.js 18+）：

```bash
git clone <仓库地址> DinoRoar
cd DinoRoar

# 编译 Vue 3 前端管理台（自动直接输出至 backend/app/static/dist）
cd frontend
npm install
npm run build
cd ..
```

### 2. 配置 `.env` 并构建启动容器

```bash
# 复制并按需编辑环境变量（完整模式 / 轻量模式见第三节）
cp .env.example .env

# 构建本地镜像（自动标记为本地 dinoroar-app:latest / dinoroar-stt:latest）并后台启动
docker compose --env-file .env -f docker-compose.yml up -d --build
```

> 💡 **跨架构与国内源构建提示（如为玩客云 32 位 `linux/arm/v7` 构建）**：
> `backend/Dockerfile` 已采用两阶段构建并完全锁定国内源（清华 TUNA Debian + 阿里云 PyPI），彻底脱离海外 `piwheels.org`；针对 `linux/arm/v7` 会在构建阶段原生编译链接 `libwebp7` / `libwebpmux3` / `libwebpdemux2` 并内置 Animated RGBA WebP 编解码校验。不建议直接在 1GB 内存的玩客云上本地编译，可在 PC / x86 服务器上使用 `docker buildx build --network=host --platform linux/arm/v7 -t dinoroar-app:armv7 ./backend --load` 交叉构建后导出镜像至玩客云加载运行，并在 `.env` 中设置 `COMPOSE_PROFILES=` 与 `STT_ENABLED=false`。

---

## 七、部署验证与日常维护

### 1. 检查运行状态与健康接口
```bash
# 查看已启动的容器列表
docker compose --env-file .env -f docker-compose.yml ps

# 检查主服务健康状态
curl http://localhost:8080/api/health
```

- **Web 管理端访问**：`http://<服务器IP>:8080`
- **默认管理员账号**：`admin` / `admin_123`（首次登录后请立即修改密码）

### 2. 手机端语音识别配置
1. 手机端连接服务器登录后，进入 **「设置 → 🎙️ 语音识别设置」**。
2. 服务端开启了 STT 时，页面会同时显示 **「秘密基地服务器语音识别」** 与 **「手机本地离线模型」**，可自由切换。
3. 服务端未开启 STT（轻量模式）时，页面自动隐藏云端服务选项，直接点击下载 **「SenseVoiceSmall 中文增强版」** 或 **「Paraformer 纯中文轻量版」** 至手机本地即可断网极速使用。

### 3. 常用运维命令
```bash
# 查看主服务日志（可观察端侧模型后台拉取进度）
docker logs -f dinoroar-app

# 使用阿里云预构建镜像更新主服务并清理旧悬空镜像层（玩客云等将文件名替换为实际 compose 文件）
docker compose --env-file .env -f docker-compose.aliyun.yml pull app
docker compose --env-file .env -f docker-compose.aliyun.yml up -d app
docker image prune -f

# 修改 .env 后热重载（例如从轻量模式切换开启 STT 容器）
docker compose --env-file .env -f docker-compose.yml up -d

# 停止并移除容器（持久化数据保留在宿主机挂载目录）
docker compose --env-file .env -f docker-compose.yml down
```


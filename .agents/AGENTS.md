# DinoRoar 本地私有运维与 Agent 技能约定

> **说明**：全栈通用研发规范、架构拆分解耦与 500 行上限约定已收口至仓库根目录 [`AGENTS.md`](../AGENTS.md)（随 Git 同步）；本文件仅保留本地私有部署规则与本地 Agent Skills 指引（所有服务器账号、密码与敏感凭证均独立保存在受 `.gitignore` 保护的 `docs/server_info.md` 与 `.env` 中）。

- **Docker 容器部署与持久化挂载规范**：在 194 实机服务器上部署或重启 Docker 容器时，必须遵循 `docs/server_info.md` 中的规范。启动时**必须且只能使用**带 `.env` 的显式部署命令：`docker compose --env-file .env -f docker-compose.yaml up -d`，绝对禁止使用无参数的默认命令，以保证宿主机上传挂载目录（`/mnt/sata/dinoroar/uploads`）正常生效，防止贴纸文件丢失或读写失败。
- **Docker 镜像按需构建与推送优化**：在 194 服务器进行部署时，**必须**对没有发生修改的子模块/微服务（例如 STT 语音输入模块）避免重复打包、重新构建 Docker 镜像与上传推送至云端。只有在特定子模块的物理源码目录（例如 `stt/`）发生实质文件内容修改时，才允许打包、重新构建并推送对应的 Docker 镜像，以缩短部署流程时间并节省服务器带宽和计算资源。
- **阿里云镜像双标签 (`:latest`) 规范**：今后每次构建并推送镜像至阿里云镜像仓库（`dinoroar-app` / `dinoroar-stt`）时，除了保留明确的版本号标签（如 `:0.2`），**必须同步加上 `:latest` 标签**（例如 `docker buildx build ... -t .../dinoroar-app:0.2 -t .../dinoroar-app:latest --push ./backend`），确保远端 `:latest` 始终指向最新稳定构建。
- **默认测试部署（186 服务器）与生产部署（玩客云 52）规范**：
  - **默认测试部署**：修改程序或日常迭代后，**默认且一律部署到 186 测试服务器**（`192.168.7.186:8081`）。**必须**使用标准脚本 `.\venv\Scripts\python.exe deploy_186.py`（底层通过 `docker buildx build --builder dinoroar-builder --network=host --platform linux/amd64 --load` 复用 BuildKit 共享热缓存并仅重启 `app` 容器，**严禁**使用无 builder 的裸 `docker build` 或 `--no-cache` 导致重装运行库，也**严禁**未经用户明确指定自动 push 镜像到阿里云镜像仓库），以实现 2~5 秒增量极速部署。
  - **生产部署控制**：**只有且仅当用户明确指示“部署到正式环境/玩客云”时**，才允许执行多架构构建推送阿里云及生产更新流程。

## Agent skills

### Issue tracker

本项目在 GitHub 上跟踪 Issues（使用 `gh` CLI）。参见 `docs/agents/issue-tracker.md`。

### Triage labels

本项目使用标准的 Triage 标签体系（如 `needs-triage`、`needs-info`、`ready-for-agent` 等）。参见 `docs/agents/triage-labels.md`。

### Domain docs

本项目采用单上下文结构布局（即根目录下单个 `CONTEXT.md` 结合 `docs/adr/` 目录）。参见 `docs/agents/domain.md`。

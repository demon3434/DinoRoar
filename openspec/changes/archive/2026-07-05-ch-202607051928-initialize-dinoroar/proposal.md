## Why

孩子（小学生）时常被家长批评，容易产生沮丧、委屈或害怕的心情。本项目（“恐龙风暴”服务端与 Web 端）旨在开发该系统的后端服务，提供日志存储、语音转文字、全局系统设置及 Web 管理看板，为未来独立开发的 Android 客户端提供 API 支持和网络发现广播，帮助孩子记录冲突、反思自我并提供客观对照的历史数据。

## What Changes

本项目的变更包含以下全新模块的开发：
- **Docker 容器化后端服务**：集成 FastAPI 后端 API 与 Web 管理和看板界面。
- **Web 管理与系统全局设置**：支持用户账号管理（增删、密码重置、重置手机端解锁码）、手动配置宿主机通告 IP 和外部端口以支持局域网自动发现、以及定时或手动扫描清理孤儿媒体附件。
- **自托管 STT 语音识别服务**：使用 SenseVoice-Small ONNX 模型在 CPU (AVX2) 环境下进行局域网内低延迟中文语音转文字。
- **局域网 mDNS 自动发现**：通过容器内 Zeroconf 组播广播及宿主机 Avahi Reflector 转发，向外部 Android 客户端通告真实的宿主机 IP 与映射端口。
- **Web 看板端**：支持可视化情绪天气晴雨表、火苗指数走势、反思与火苗对比等数据呈现，供孩子或管理员在浏览器端浏览。

## Capabilities

### New Capabilities
- `dino-backend`: 提供自托管的 FastAPI 后端服务、Docker 编排配置、管理员 Web 页面（系统配置、用户账号与解锁码重置、孤儿文件清理）及数据看板接口。
- `dino-stt`: 部署独立的 SenseVoice-Small ONNX 语音识别服务容器，支持局域网内 CPU 高效中文转写。

### Modified Capabilities
（全新项目，无修改能力项）

## Impact

全新项目创建。主要新增后端代码（FastAPI）、前端网页（HTML/原生 JS/CSS）、自托管 Docker 编排配置。不包含 Android 客户端的开发（Android 客户端将在独立的工作区 DinoRoar-Android 中进行）。

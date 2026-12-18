# ===== 阶段 1：构建 Python 依赖（100% 使用国内阿里云源，彻底脱离海外 piwheels.org） =====
FROM m.daocloud.io/docker.io/library/python:3.11-slim-bookworm AS builder

WORKDIR /build

# 替换 Debian 软件源为清华 TUNA 国内镜像（避免阿里云 Debian 限速，保持 DEB822 + Trusted: yes）
RUN rm -f /etc/apt/sources.list.d/debian.sources && \
    printf 'Types: deb\nURIs: http://mirrors.tuna.tsinghua.edu.cn/debian\nSuites: bookworm bookworm-updates\nComponents: main\nTrusted: yes\n\nTypes: deb\nURIs: http://mirrors.tuna.tsinghua.edu.cn/debian-security\nSuites: bookworm-security\nComponents: main\nTrusted: yes\n' > /etc/apt/sources.list.d/debian.sources

# 仅 linux/arm/v7 安装轻量 C 编译链，用于从国内阿里云 PyPI 编译 cffi 与 Pillow（含完整 WebP 支持）
# amd64 / arm64 在阿里云 PyPI 均具备完整预编译 wheel，跳过编译链安装
ARG TARGETARCH
RUN if [ "$TARGETARCH" = "arm" ]; then \
        DEBIAN_FRONTEND=noninteractive apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
            gcc \
            libc6-dev \
            pkg-config \
            libffi-dev \
            libjpeg62-turbo-dev \
            zlib1g-dev \
            libwebp-dev \
        && rm -rf /var/lib/apt/lists/*; \
    fi

# 统一锁定国内阿里云 PyPI 镜像（含 PEP 517 隔离构建子进程）
ENV PIP_INDEX_URL=https://mirrors.aliyun.com/pypi/simple/ \
    PIP_TRUSTED_HOST=mirrors.aliyun.com

COPY requirements.txt .
# arm/v7 将 uvicorn[standard] 降级为纯 Python uvicorn（避免 QEMU 下从源码编译庞大的 uvloop/libuv），
# 其余二进制依赖（cryptography/bcrypt/pydantic-core/zeroconf 等）与 sqlalchemy(none-any) 均直接走阿里云预编译 wheel
RUN REQ_FILE=requirements.txt && \
    if [ "$TARGETARCH" = "arm" ]; then \
        sed 's/uvicorn\[standard\]/uvicorn/' requirements.txt > /tmp/requirements-arm.txt && \
        REQ_FILE=/tmp/requirements-arm.txt; \
    fi && \
    pip install --no-cache-dir --prefer-binary --prefix=/install -r "$REQ_FILE"

# ===== 阶段 1.5：轻量中转裁剪纯业务代码（仅在宿主机原生架构执行，不推送至镜像仓库） =====
# 剔除已独立分层的静态大目录与本地开发残留 uploads，既保证后续在 app/ 下新增任意子目录自动生效，
# 又彻底避免顶层代码层重复打包 ~23.5MB 字体与内置图片素材。
FROM --platform=$BUILDPLATFORM m.daocloud.io/docker.io/library/python:3.11-slim-bookworm AS app_code
WORKDIR /src
COPY app ./app
RUN rm -rf ./app/static/fonts ./app/static/images ./app/static/uploads

# ===== 阶段 2：精简运行态镜像（不含 gcc 与头文件，仅保留运行时动态库） =====
FROM m.daocloud.io/docker.io/library/python:3.11-slim-bookworm

WORKDIR /workspace

# 替换 Debian 软件源为清华 TUNA 国内镜像（避免阿里云 Debian 限速，保持 DEB822 + Trusted: yes）
RUN rm -f /etc/apt/sources.list.d/debian.sources && \
    printf 'Types: deb\nURIs: http://mirrors.tuna.tsinghua.edu.cn/debian\nSuites: bookworm bookworm-updates\nComponents: main\nTrusted: yes\n\nTypes: deb\nURIs: http://mirrors.tuna.tsinghua.edu.cn/debian-security\nSuites: bookworm-security\nComponents: main\nTrusted: yes\n' > /etc/apt/sources.list.d/debian.sources

# 安装系统运行时依赖（ffmpeg 用于音视频转码；libwebp* 补齐 Pillow _webp 完整动态链接库）
RUN apt-get update && apt-get install -y --no-install-recommends \
    ffmpeg \
    libjpeg62-turbo \
    zlib1g \
    libwebp7 \
    libwebpmux3 \
    libwebpdemux2 \
    && rm -rf /var/lib/apt/lists/*

# 拷贝构建阶段生成的 Python 依赖包与可执行脚本
COPY --from=builder /install /usr/local

# 构建期强校验：确保所有目标架构下核心模块与 Pillow Animated RGBA WebP 编解码均正常
RUN python -c "import io, fastapi, uvicorn, sqlalchemy, cryptography, bcrypt, jose; from PIL import Image, features; assert features.check('webp'), 'Pillow WebP 不可用'; b = io.BytesIO(); Image.new('RGBA', (4, 4), (255, 0, 0, 128)).save(b, format='WEBP', save_all=True, append_images=[Image.new('RGBA', (4, 4), (0, 255, 0, 255))], duration=100, loop=0); im = Image.open(io.BytesIO(b.getvalue())); assert im.n_frames == 2 and im.mode == 'RGBA', f'Animated WebP 异常: {im.n_frames} {im.mode}'" && uvicorn --version

# 静态大资源独立分层（字体 ~13MB + 内置图片素材 ~10.5MB，极少变动，玩客云长期命中本地缓存）
COPY app/static/fonts ./app/static/fonts
COPY app/static/images ./app/static/images

# 轻量业务代码与前端构建产物层（约 ~1.8MB，压缩后 < 1MB，日常迭代仅需拉取该层）
ARG CACHEBUST=1
COPY --from=app_code /src/app ./app

EXPOSE 8080

CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8080"]

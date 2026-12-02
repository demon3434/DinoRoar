FROM m.daocloud.io/docker.io/library/python:3.11-slim-bookworm

WORKDIR /workspace

# 替换 Debian 软件源为阿里云镜像（DEB822 格式，Trusted: yes 跳过 GPG 校验）
RUN rm -f /etc/apt/sources.list.d/debian.sources && \
    printf 'Types: deb\nURIs: http://mirrors.aliyun.com/debian\nSuites: bookworm bookworm-updates\nComponents: main\nTrusted: yes\n\nTypes: deb\nURIs: http://mirrors.aliyun.com/debian-security\nSuites: bookworm-security\nComponents: main\nTrusted: yes\n' > /etc/apt/sources.list.d/debian.sources

# 安装系统运行时依赖（ffmpeg 用于音视频转码；Python 依赖通过预编译 wheel 安装，免去 build-essential 瘦身提速）
RUN apt-get update && apt-get install -y --no-install-recommends \
    ffmpeg \
    libjpeg62-turbo \
    zlib1g \
    && rm -rf /var/lib/apt/lists/*

COPY requirements.txt .
# 使用阿里云 PyPI 镜像，并附加 piwheels 预编译源与 --prefer-binary，确保 linux/arm/v7（玩客云等）免源码编译高速安装
RUN pip install --no-cache-dir --prefer-binary \
    -i https://mirrors.aliyun.com/pypi/simple/ \
    --extra-index-url https://www.piwheels.org/simple \
    --trusted-host mirrors.aliyun.com \
    --trusted-host www.piwheels.org \
    -r requirements.txt

ARG CACHEBUST=1
COPY . .

EXPOSE 8080

CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8080"]

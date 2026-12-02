FROM m.daocloud.io/docker.io/library/python:3.11-slim-bookworm

WORKDIR /app

# 替换 Debian 软件源为阿里云镜像（DEB822 格式，Trusted: yes 跳过 GPG 校验）
RUN rm -f /etc/apt/sources.list.d/debian.sources && \
    printf 'Types: deb\nURIs: http://mirrors.aliyun.com/debian\nSuites: bookworm bookworm-updates\nComponents: main\nTrusted: yes\n\nTypes: deb\nURIs: http://mirrors.aliyun.com/debian-security\nSuites: bookworm-security\nComponents: main\nTrusted: yes\n' > /etc/apt/sources.list.d/debian.sources

# 安装系统依赖：ffmpeg 用于将各类音频解码为 16kHz 单声道 WAV
RUN apt-get update && apt-get install -y --no-install-recommends \
    ffmpeg \
    libsndfile1 \
    && rm -rf /var/lib/apt/lists/*

COPY requirements.txt .
RUN pip install --no-cache-dir --prefer-binary \
    -i https://mirrors.aliyun.com/pypi/simple/ \
    --trusted-host mirrors.aliyun.com \
    -r requirements.txt

COPY . .

EXPOSE 18000

# 容器启动时先确保模型就绪，再启动转写服务
CMD python model_downloader.py && uvicorn main:app --host 0.0.0.0 --port 18000


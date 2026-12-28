"""
静态资源分级强缓存响应头与选择性 JSON/文本 GZip 压缩中间件。
避免对图片、音视频等已压缩二进制响应执行无效 GZip 压缩，保护轻量主机 CPU。
"""

import gzip
from typing import Iterable, List, Tuple

from fastapi.staticfiles import StaticFiles
from starlette.datastructures import Headers, MutableHeaders
from starlette.responses import Response
from starlette.types import ASGIApp, Message, Receive, Scope, Send

# 允许 GZip 压缩的文本/结构化响应类型白名单
GZIP_MIME_PREFIXES = ("text/",)
GZIP_MIME_EXACT = frozenset({
    "application/json",
    "application/javascript",
    "application/x-javascript",
    "application/xml",
    "image/svg+xml",
})


def resolve_static_cache_control(mount_prefix: str, rel_path: str) -> str:
    """按挂载前缀与相对路径计算分级 Cache-Control 响应头。"""
    prefix = mount_prefix.rstrip("/")
    clean_rel = rel_path.lstrip("/").replace("\\", "/")
    full_path = f"{prefix}/{clean_rel}" if clean_rel else prefix

    # UUID 不可变贴纸资源：30 天强缓存 + immutable
    if full_path.startswith("/static/uploads/stickers/"):
        return "public, max-age=2592000, immutable"
    # 画布与合集封面支持后台同名覆盖：1 天强缓存配合 ETag 校验
    if full_path.startswith("/static/uploads/canvases/") or full_path.startswith(
        "/static/uploads/collections/"
    ):
        return "public, max-age=86400"
    # 内置图片、字体与前端哈希构建产物：7 天强缓存
    if (
        full_path.startswith("/static/images/")
        or full_path.startswith("/static/fonts/")
        or full_path.startswith("/assets/")
    ):
        return "public, max-age=604800"
    # 手写 JS/CSS 静态脚本样式：协商校验确保发布即生效
    if full_path.startswith("/static/js/") or full_path.startswith("/static/css/"):
        return "public, max-age=0, must-revalidate"
    return "public, max-age=3600"


class CachedStaticFiles(StaticFiles):
    """在 Starlette StaticFiles 基础上注入分级 Cache-Control 响应头。"""

    def __init__(self, *args, mount_prefix: str = "/static", **kwargs):
        super().__init__(*args, **kwargs)
        self.mount_prefix = mount_prefix.rstrip("/")

    async def get_response(self, path: str, scope: Scope) -> Response:
        response = await super().get_response(path, scope)
        if response.status_code in (200, 304) and "cache-control" not in response.headers:
            response.headers["Cache-Control"] = resolve_static_cache_control(
                self.mount_prefix, path
            )
        return response


def _is_compressible_content_type(content_type: str) -> bool:
    if not content_type:
        return False
    mime = content_type.split(";", 1)[0].strip().lower()
    if mime in GZIP_MIME_EXACT:
        return True
    if any(mime.startswith(prefix) for prefix in GZIP_MIME_PREFIXES):
        return True
    if mime.endswith("+json") or mime.endswith("+xml"):
        return True
    return False


def _append_vary_accept_encoding(headers: MutableHeaders) -> None:
    existing = headers.get("vary")
    if not existing:
        headers["Vary"] = "Accept-Encoding"
        return
    parts = [p.strip().lower() for p in existing.split(",") if p.strip()]
    if "accept-encoding" not in parts:
        headers["Vary"] = f"{existing}, Accept-Encoding"


class SelectiveGZipMiddleware:
    """
    纯 ASGI 选择性 GZip 压缩中间件：
    仅压缩 >= minimum_size 字节的 JSON/文本类响应，图片与音视频流零拷贝透传。
    """

    def __init__(self, app: ASGIApp, minimum_size: int = 1024, compresslevel: int = 5):
        self.app = app
        self.minimum_size = minimum_size
        self.compresslevel = compresslevel

    async def __call__(self, scope: Scope, receive: Receive, send: Send) -> None:
        if scope["type"] != "http" or scope.get("method") == "HEAD":
            await self.app(scope, receive, send)
            return

        req_headers = Headers(scope=scope)
        accept_encoding = req_headers.get("accept-encoding", "")
        if "gzip" not in accept_encoding.lower():
            await self.app(scope, receive, send)
            return

        initial_message: Message = {}
        body_chunks: List[bytes] = []
        should_buffer = False
        passthrough = False

        async def send_wrapper(message: Message) -> None:
            nonlocal initial_message, should_buffer, passthrough

            if message["type"] == "http.response.start":
                status = message.get("status", 200)
                raw_headers: Iterable[Tuple[bytes, bytes]] = message.get("headers", [])
                resp_headers = Headers(raw=list(raw_headers))
                content_type = resp_headers.get("content-type", "")
                already_encoded = "content-encoding" in resp_headers

                can_compress = (
                    200 <= status < 300
                    and status not in (204, 206)
                    and not already_encoded
                    and _is_compressible_content_type(content_type)
                )
                if can_compress:
                    initial_message = message
                    should_buffer = True
                else:
                    passthrough = True
                    await send(message)
                return

            if message["type"] == "http.response.body":
                if passthrough or not should_buffer:
                    await send(message)
                    return

                chunk = message.get("body", b"")
                if chunk:
                    body_chunks.append(chunk)
                if message.get("more_body", False):
                    return

                raw_body = b"".join(body_chunks)
                headers = MutableHeaders(raw=list(initial_message.get("headers", [])))
                if len(raw_body) >= self.minimum_size:
                    compressed = gzip.compress(raw_body, compresslevel=self.compresslevel)
                    if len(compressed) < len(raw_body):
                        raw_body = compressed
                        headers["Content-Encoding"] = "gzip"
                _append_vary_accept_encoding(headers)
                headers["Content-Length"] = str(len(raw_body))
                initial_message["headers"] = headers.raw
                await send(initial_message)
                await send({"type": "http.response.body", "body": raw_body, "more_body": False})
                return

            await send(message)

        await self.app(scope, receive, send_wrapper)


import os
import sys
import logging
from contextlib import asynccontextmanager
from fastapi import FastAPI, Depends
from fastapi.middleware.cors import CORSMiddleware

from .config import settings
from .database import engine, Base, SessionLocal
from .services.mdns_discovery import broadcaster, get_mdns_settings_and_start
from .services.server_identity import get_server_id
from .services.static_cache import CachedStaticFiles, SelectiveGZipMiddleware
from .services.system_init import init_system_data

# Configure root logger
logger = logging.getLogger("DinoRoar")
logger.setLevel(logging.INFO)

# Setup Console Handler
console_handler = logging.StreamHandler(sys.stdout)
console_handler.setLevel(logging.INFO)
formatter = logging.Formatter(
    "%(asctime)s [%(levelname)s] %(name)s: %(message)s",
    datefmt="%Y-%m-%d %H:%M:%S"
)
console_handler.setFormatter(formatter)
logger.addHandler(console_handler)


@asynccontextmanager
async def lifespan(app: FastAPI):
    # 确保服务器实例指纹就绪并记录日志
    server_id = get_server_id()
    logger.info(f"Server Identity: Active server_id={server_id}")

    # Initialize DB tables & seed default data
    try:
        from . import models
        Base.metadata.create_all(bind=engine)
        logger.info("Database: Tables verified/created successfully.")
        
        db = SessionLocal()
        try:
            init_system_data(db)
            from .services.asset_io_config import ensure_asset_io_config_initialized
            ensure_asset_io_config_initialized(db)
        finally:
            db.close()
    except Exception as e:
        logger.error(f"Database: Failed to check/create tables or seed default data: {e}")

    # Start mDNS Broadcaster in background thread to avoid blocking main event loop
    try:
        import asyncio
        await asyncio.to_thread(get_mdns_settings_and_start)
    except Exception as mdns_err:
        logger.error(f"Lifespan: Error starting mDNS broadcaster: {mdns_err}")

    # Start background task to compress historical uploads (lossless optimization)
    try:
        from .services.compress_historical import start_historical_compression
        start_historical_compression()
    except Exception as compress_err:
        logger.error(f"Error starting historical image compression: {compress_err}")

    # 后台守护线程检查并从国内镜像预拉取供手机端离线使用的中文 STT 模型
    try:
        from .services.stt_model_bootstrap import ensure_stt_models_background
        ensure_stt_models_background()
    except Exception as stt_boot_err:
        logger.error(f"Error starting STT offline model bootstrap: {stt_boot_err}")

    # 初始化独立 AI 专属库（dinoroar_ai.db）并拉起单并发异步调度器
    try:
        from .ai_database import init_ai_database
        from .services.ai.worker import ai_worker
        init_ai_database()
        ai_worker.start()
    except Exception as ai_boot_err:
        logger.error(f"Error initializing AI sidecar database or worker: {ai_boot_err}")
    
    yield
    
    # Shutdown: Stop AI Worker & mDNS Broadcaster
    try:
        from .services.ai.worker import ai_worker
        await ai_worker.stop()
    except Exception as ai_stop_err:
        logger.error(f"Lifespan: Error stopping AI worker: {ai_stop_err}")

    logger.info("Lifespan: Stopping mDNS broadcaster...")
    try:
        import asyncio
        await asyncio.to_thread(broadcaster.stop)
    except Exception as mdns_stop_err:
        logger.error(f"Lifespan: Error stopping mDNS broadcaster: {mdns_stop_err}")


app = FastAPI(
    title=settings.app_name,
    version="1.0.0",
    lifespan=lifespan
)

# Register Routers
from .routers import (
    auth, logs, attachments, admin_users, admin_dashboard,
    pages, persons, categories, dino_config,
    collections, admin_collections, admin_asset_queries, admin_asset_io,
    stickers, admin_stickers_io, admin_stickers,
    stt, canvases, admin_canvases_io, admin_canvases,
    shop, checkin, energy, energy_boosts, app_update, admin_ai, admin_ai_prompts, admin_ai_profiles, ai_child
)
app.include_router(auth.router)
app.include_router(logs.router)
app.include_router(attachments.router)
app.include_router(admin_users.router)
app.include_router(admin_dashboard.router)
app.include_router(pages.router)
app.include_router(persons.router)
app.include_router(categories.router)
app.include_router(dino_config.router)
app.include_router(collections.router)
app.include_router(admin_collections.router)
app.include_router(admin_asset_queries.router)
app.include_router(admin_asset_io.router)
app.include_router(admin_stickers_io.router)
app.include_router(admin_stickers.router)
app.include_router(stickers.router)
app.include_router(stt.router)
app.include_router(admin_canvases_io.router)
app.include_router(admin_canvases.router)
app.include_router(canvases.router)
app.include_router(shop.router)
app.include_router(checkin.router)
app.include_router(energy.router)
app.include_router(energy_boosts.router)
app.include_router(app_update.router)
app.include_router(admin_ai.router)
app.include_router(admin_ai_prompts.router)
app.include_router(admin_ai_profiles.router)
app.include_router(ai_child.router)


# Mount Static Files (分级强缓存响应头)
from pathlib import Path
uploads_dir = Path(settings.upload_dir)
uploads_dir.mkdir(parents=True, exist_ok=True)
static_dir = Path(__file__).resolve().parent / "static"
dist_assets_dir = static_dir / "dist" / "assets"
if dist_assets_dir.exists():
    app.mount(
        "/assets",
        CachedStaticFiles(directory=str(dist_assets_dir), mount_prefix="/assets"),
        name="assets",
    )

app.mount(
    "/static/uploads",
    CachedStaticFiles(directory=str(uploads_dir), mount_prefix="/static/uploads"),
    name="uploads",
)
app.mount(
    "/static",
    CachedStaticFiles(directory=str(static_dir), mount_prefix="/static"),
    name="static",
)

# 选择性 GZip 压缩中间件：仅压缩 >= 1KB 的 JSON/文本，跳过图片与音视频流
app.add_middleware(SelectiveGZipMiddleware, minimum_size=1024)

# Add CORS middleware
app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


@app.get("/api/health")
def health_check():
    """
    系统健康检查接口
    """
    return {
        "status": "healthy",
        "app": settings.app_name,
        "server_id": get_server_id(),
        "mdns_active": broadcaster.zc is not None,
        "advertised_address": f"{broadcaster.active_host}:{broadcaster.active_port}" if broadcaster.active_host else None
    }

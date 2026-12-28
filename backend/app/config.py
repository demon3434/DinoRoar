import os
from pydantic_settings import BaseSettings, SettingsConfigDict

class Settings(BaseSettings):
    # App Settings
    app_name: str = "DinoRoar"
    debug: bool = False
    secret_key: str = "dinoroar-super-secret-default-key-change-in-production"
    algorithm: str = "HS256"
    access_token_expire_minutes: int = 60 * 24 * 30  # 30 days for mobile clients

    # Database
    # Default to sqlite relative to workspace/mount root in ./data/
    data_dir: str = "./data"
    database_url: str = "sqlite:///./data/dinoroar.db"
    # 独立 AI 专属库路径（留空时自动解析为 <data_dir>/dinoroar_ai.db）
    ai_database_url: str = ""

    # LAN Discovery (mDNS) defaults
    service_discovery_name: str = "DinoRoar"
    service_discovery_type: str = "_dinoroar._tcp.local."
    service_advertise_host: str = ""
    service_advertise_port: int = 8080

    # STT Service API & Client Offline Model Hosting
    # stt_enabled=False 时表示轻量主机未部署 stt 推理容器，仅提供端侧模型分发服务
    stt_enabled: bool = True
    stt_api_url: str = "http://stt:18000/api/transcribe"
    stt_models_dir: str = "./data/stt_models"
    stt_auto_download_models: bool = True


    # Default Admin (Father)
    default_admin_username: str = "admin"
    default_admin_password: str = "admin_123"



    # 服务实例指纹 (留空时自动在 data_dir/.server_instance_id 生成并持久化唯一 UUID)
    server_instance_id: str = ""

    # Uploads Dir
    upload_dir: str = "./uploads"

    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore"
    )

settings = Settings()

# Ensure data, uploads, multipart temp, and hosted STT models directories exist
os.makedirs(settings.data_dir, exist_ok=True)
os.makedirs(settings.upload_dir, exist_ok=True)
os.makedirs(os.path.join(settings.upload_dir, "temp", "multipart"), exist_ok=True)
if os.environ.get("TMPDIR"):
    os.makedirs(os.environ["TMPDIR"], exist_ok=True)
os.makedirs(settings.stt_models_dir, exist_ok=True)

"""
Android 应用内自更新与安装包托管 Pydantic Schema 定义。
"""

from typing import Optional
from pydantic import BaseModel, Field


class AppUpdateLatestResponse(BaseModel):
    """公开免登录查询最新版本响应体。"""

    has_release: bool
    version_code: Optional[int] = None
    version_name: Optional[str] = None
    package_name: Optional[str] = None
    abi_list: list[str] = Field(default_factory=list)
    file_name: Optional[str] = None
    file_size: int = 0
    sha256: Optional[str] = None
    release_notes: str = ""
    uploaded_at: Optional[str] = None
    download_url: Optional[str] = None


class AppReleaseAdminResponse(AppUpdateLatestResponse):
    """管理员视角当前托管安装包详情响应体。"""

    cert_sha256: str = ""
    uploaded_by: str = ""
    download_page_path: str = "/app/download"


class AppReleaseNotesUpdateRequest(BaseModel):
    """管理员单独更新版本说明请求体。"""

    release_notes: str = Field(default="", max_length=4000)


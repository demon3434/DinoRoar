"""
资产包导入导出体积上限与主题合集综合包 Schema 定义。
"""

from typing import Dict, List, Optional
from pydantic import BaseModel, Field


class AssetIoConfigResponse(BaseModel):
    sticker_import_max_mb: int
    sticker_export_max_mb: int
    canvas_import_max_mb: int
    canvas_export_max_mb: int
    collection_import_max_mb: int
    collection_export_max_mb: int
    updated_at: Optional[str] = None
    defaults: Dict[str, int]
    min_import_mb: int = 1
    min_export_mb: int = 0
    max_limit_mb: int = 10240


class AssetIoConfigUpdateRequest(BaseModel):
    sticker_import_max_mb: int = Field(..., ge=1, le=10240)
    sticker_export_max_mb: int = Field(..., ge=0, le=10240)
    canvas_import_max_mb: int = Field(..., ge=1, le=10240)
    canvas_export_max_mb: int = Field(..., ge=0, le=10240)
    collection_import_max_mb: int = Field(..., ge=1, le=10240)
    collection_export_max_mb: int = Field(..., ge=0, le=10240)


class CollectionBundleExportRequest(BaseModel):
    collection_ids: List[int] = Field(..., min_length=1)
    include_stickers: bool = True
    include_canvases: bool = True


class CollectionBundleEstimateResponse(BaseModel):
    collection_count: int
    sticker_series_count: int
    sticker_count: int
    canvas_series_count: int
    canvas_set_count: int
    file_count: int
    estimated_bytes: int
    limit_bytes: Optional[int] = None
    limit_mb: int
    limit_kind: str
    pack_mode: str
    exceeds_limit: bool


class ExportPrepareResponse(BaseModel):
    ticket: str
    filename: str
    size_bytes: int
    download_url: str
    pack_mode: str
    estimated_bytes: int


class CollectionBundleImportCancelRequest(BaseModel):
    temp_token: str


class CollectionBundleImportConfirmRequest(BaseModel):
    temp_token: str
    selected_sticker_series_names: List[str] = Field(default_factory=list)
    selected_canvas_series_names: List[str] = Field(default_factory=list)
    selected_canvas_sets_map: Optional[Dict[str, List[str]]] = None
    conflict_resolution: str = "rename"
    target_collection_id: Optional[int] = None
    new_collection_name: Optional[str] = None
    new_collection_description: Optional[str] = None
    use_pack_collections: bool = True


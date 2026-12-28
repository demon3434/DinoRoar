"""
手账资产域 Pydantic 模型：贴纸与背景画布的 C 端及管理端请求/响应定义。
"""

import datetime
from typing import Optional, List, Dict
from pydantic import BaseModel, ConfigDict, Field


# ==========================================
# 一级主题合集模型 (Asset Collection Schemas)
# ==========================================

class AssetCollectionResponse(BaseModel):
    id: int
    name: str
    description: Optional[str] = None
    cover_image_url: Optional[str] = None
    sort_order: int = 0
    is_active: bool = True
    is_deleted: bool = False
    created_at: datetime.datetime
    sticker_series_count: int = 0
    sticker_count: int = 0
    canvas_series_count: int = 0
    canvas_set_count: int = 0
    owned_sticker_count: int = 0
    owned_canvas_set_count: int = 0
    has_active_promo: bool = False

    model_config = ConfigDict(from_attributes=True)


class AssetCollectionCreate(BaseModel):
    name: str = Field(..., min_length=1, max_length=60)
    description: Optional[str] = None
    sort_order: int = 0


class AssetCollectionUpdate(BaseModel):
    name: Optional[str] = Field(None, min_length=1, max_length=60)
    description: Optional[str] = None
    sort_order: Optional[int] = None


class AssetCollectionReorderRequest(BaseModel):
    collection_ids: Optional[List[int]] = None
    ordered_ids: Optional[List[int]] = None

    def get_ids(self) -> List[int]:
        return self.ordered_ids or self.collection_ids or []


class AssetCollectionToggleActiveRequest(BaseModel):
    is_active: Optional[bool] = None


class SeriesMoveCollectionRequest(BaseModel):
    target_collection_id: int


class SeriesBatchMoveCollectionRequest(BaseModel):
    series_ids: List[int] = Field(..., min_length=1)
    target_collection_id: int


# ==========================================
# 贴纸体系模型 (Sticker Schemas)
# ==========================================

class StickerSyncPayload(BaseModel):
    sticker_inventory: str = Field(..., min_length=1, description="本地贴纸库存数据串")
    egg_energy: int = Field(..., ge=0, description="本地累计蛋能量")


class StickerInventoryResponse(BaseModel):
    sticker_inventory: str
    egg_energy: int

    model_config = ConfigDict(from_attributes=True)


class StickerConfigResponse(BaseModel):
    id: int
    series_id: Optional[int] = None
    name: str
    image_url: str
    description: Optional[str] = None
    sort_order: int
    exchange_price: int
    original_price: Optional[int] = None
    is_on_sale: Optional[bool] = False
    is_active: bool = True
    is_deleted: bool = False
    created_at: datetime.datetime

    model_config = ConfigDict(from_attributes=True)


class StickerSeriesResponse(BaseModel):
    id: int
    collection_id: Optional[int] = None
    collection_name: Optional[str] = None
    collection_sort_order: int = 0
    collection_is_active: bool = True
    collection_cover_image_url: Optional[str] = None
    name: str
    sort_order: int
    is_active: bool = True
    is_deleted: bool = False
    created_at: datetime.datetime
    stickers: List[StickerConfigResponse] = []

    model_config = ConfigDict(from_attributes=True)


class StickerSeriesCreate(BaseModel):
    collection_id: int
    name: str
    sort_order: int = 0


class StickerExchangeRequest(BaseModel):
    sticker_id: int


class StickerSortRequest(BaseModel):
    sticker_ids: Optional[List[int]] = None
    ordered_ids: Optional[List[int]] = None

    def get_ids(self) -> List[int]:
        return self.ordered_ids or self.sticker_ids or []


class StickerSeriesRenameRequest(BaseModel):
    name: str
    collection_id: Optional[int] = None
    sort_order: Optional[int] = None


class StickerSeriesToggleActiveRequest(BaseModel):
    is_active: bool


class StickerToggleActiveRequest(BaseModel):
    is_active: Optional[bool] = None


class StickerRenderItemResponse(BaseModel):
    id: int
    name: str
    image_url: str
    is_active: bool = True
    is_deleted: bool = False

    model_config = ConfigDict(from_attributes=True)


class StickerSeriesSortRequest(BaseModel):
    series_ids: Optional[List[int]] = None
    ordered_ids: Optional[List[int]] = None

    def get_ids(self) -> List[int]:
        return self.ordered_ids or self.series_ids or []


class StickerUpdateRequest(BaseModel):
    name: str
    exchange_price: int
    sort_order: int
    description: Optional[str] = None
    image_url: Optional[str] = None


class StickerImportConfirmRequest(BaseModel):
    temp_token: str
    selected_series_names: List[str]
    conflict_resolution: str = "rename"
    target_collection_id: Optional[int] = None
    new_collection_name: Optional[str] = None
    new_collection_description: Optional[str] = None
    use_pack_collections: bool = True


class StickerImportCancelRequest(BaseModel):
    temp_token: str


class StickerBatchDeleteRequest(BaseModel):
    sticker_ids: List[int]


class StickerExportPayload(BaseModel):
    series_ids: Optional[List[int]] = None
    collection_ids: Optional[List[int]] = None


class StickerPreviewItem(BaseModel):
    id: int
    name: str
    image_url: str
    is_active: bool = True


class StickerSeriesSummaryResponse(BaseModel):
    id: int
    collection_id: Optional[int] = None
    collection_name: Optional[str] = None
    collection_sort_order: int = 0
    collection_is_active: bool = True
    name: str
    sort_order: int
    is_active: bool = True
    is_deleted: bool = False
    created_at: datetime.datetime
    item_count: int = 0
    previews: List[StickerPreviewItem] = []

    model_config = ConfigDict(from_attributes=True)


# ==========================================
# 背景画布体系模型 (Canvas Schemas)
# ==========================================

class CanvasInstanceResponse(BaseModel):
    id: int
    canvas_set_id: int
    aspect_ratio: str
    image_url: str
    width: int
    height: int
    is_active: bool = True
    is_deleted: bool = False
    created_at: datetime.datetime

    model_config = ConfigDict(from_attributes=True)


class CanvasSetResponse(BaseModel):
    id: int
    series_id: Optional[int] = None
    name: str
    description: Optional[str] = None
    sort_order: int
    exchange_price: int
    original_price: Optional[int] = None
    is_on_sale: Optional[bool] = False
    is_active: bool = True
    is_deleted: bool = False
    created_at: datetime.datetime
    instances: List[CanvasInstanceResponse] = []

    model_config = ConfigDict(from_attributes=True)


class CanvasSeriesResponse(BaseModel):
    id: int
    collection_id: Optional[int] = None
    collection_name: Optional[str] = None
    collection_sort_order: int = 0
    collection_is_active: bool = True
    collection_cover_image_url: Optional[str] = None
    name: str
    sort_order: int
    is_active: bool = True
    is_deleted: bool = False
    created_at: datetime.datetime
    sets: List[CanvasSetResponse] = []

    model_config = ConfigDict(from_attributes=True)


class CanvasSyncPayload(BaseModel):
    canvas_inventory: str = ""
    egg_energy: int


class CanvasExchangeRequest(BaseModel):
    canvas_set_id: int


class CanvasSeriesCreate(BaseModel):
    collection_id: int
    name: str
    sort_order: int = 0


class CanvasSetCreate(BaseModel):
    series_id: Optional[int] = None
    name: str
    description: Optional[str] = None
    exchange_price: int = 50
    sort_order: int = 0


class CanvasSeriesUpdate(BaseModel):
    name: str
    sort_order: Optional[int] = None
    collection_id: Optional[int] = None


class CanvasSetUpdate(BaseModel):
    series_id: int
    name: str
    description: Optional[str] = None
    exchange_price: int = 50
    sort_order: int = 0


class CanvasSeriesSortPayload(BaseModel):
    series_ids: Optional[List[int]] = None
    ordered_ids: Optional[List[int]] = None

    def get_ids(self) -> List[int]:
        return self.ordered_ids or self.series_ids or []


class CanvasSetSortPayload(BaseModel):
    series_id: Optional[int] = None
    set_ids: Optional[List[int]] = None
    ordered_ids: Optional[List[int]] = None

    def get_ids(self) -> List[int]:
        return self.ordered_ids or self.set_ids or []


class CanvasSetBatchDeleteRequest(BaseModel):
    set_ids: List[int]


class CanvasExportPayload(BaseModel):
    series_ids: Optional[List[int]] = None
    collection_ids: Optional[List[int]] = None


class CanvasSetPreviewItem(BaseModel):
    set_id: int
    name: str
    instance_id: int
    aspect_ratio: str
    image_url: str


class CanvasSeriesSummaryResponse(BaseModel):
    id: int
    collection_id: Optional[int] = None
    collection_name: Optional[str] = None
    collection_sort_order: int = 0
    collection_is_active: bool = True
    name: str
    sort_order: int
    is_active: bool = True
    is_deleted: bool = False
    created_at: datetime.datetime
    item_count: int = 0
    has_builtin_set: bool = False
    previews: List[CanvasSetPreviewItem] = []

    model_config = ConfigDict(from_attributes=True)


class CanvasImportConfirmRequest(BaseModel):
    temp_token: str
    selected_series_names: List[str]
    conflict_resolution: str
    selected_sets_map: Optional[Dict[str, List[str]]] = None
    target_collection_id: Optional[int] = None
    new_collection_name: Optional[str] = None
    new_collection_description: Optional[str] = None
    use_pack_collections: bool = True


class CanvasImportCancelRequest(BaseModel):
    temp_token: str


"""
手账资产域 Pydantic 模型：贴纸与背景画布的 C 端及管理端请求/响应定义。
"""

import datetime
from typing import Optional, List, Dict
from pydantic import BaseModel, ConfigDict, Field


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
    name: str
    sort_order: int
    is_active: bool = True
    is_deleted: bool = False
    created_at: datetime.datetime
    stickers: List[StickerConfigResponse] = []

    model_config = ConfigDict(from_attributes=True)


class StickerSeriesCreate(BaseModel):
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


class StickerSeriesToggleActiveRequest(BaseModel):
    is_active: bool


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


class StickerImportCancelRequest(BaseModel):
    temp_token: str


class StickerBatchDeleteRequest(BaseModel):
    sticker_ids: List[int]


class StickerExportPayload(BaseModel):
    series_ids: Optional[List[int]] = None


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
    sort_order: int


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


class CanvasImportConfirmRequest(BaseModel):
    temp_token: str
    selected_series_names: List[str]
    conflict_resolution: str
    selected_sets_map: Optional[Dict[str, List[str]]] = None


class CanvasImportCancelRequest(BaseModel):
    temp_token: str


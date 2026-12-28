"""
好词好句本扩展领域 Pydantic Schema 定义。
保持向后兼容既有 AiGoldenPhraseItemDto / AiGoldenPhrasePageResponse 字段。
"""

from typing import List, Literal, Optional
from pydantic import BaseModel, Field

PhraseKind = Literal["word", "sentence"]
PhraseSortBy = Literal["diary_date_desc", "favorite_first", "diary_date_asc"]


class AiGoldenPhraseItemDto(BaseModel):
    id: int
    log_uuid: str
    phrase: str
    category: str
    canonical_category: str = "表达润色"
    phrase_kind: PhraseKind = "sentence"
    source_type: str
    explanation: str = ""
    diary_title: str = ""
    incident_date: str = ""
    diary_themes: List[str] = Field(default_factory=list)
    diary_emotions: List[str] = Field(default_factory=list)
    is_favorite: bool = False
    favorited_at: Optional[str] = None
    matched_terms: List[str] = Field(default_factory=list)
    created_at: str = ""


class AiGoldenPhraseFacetItemDto(BaseModel):
    key: str
    count: int = 0
    matched_count: int = 0
    selected: bool = False


class AiGoldenPhraseFacetsDto(BaseModel):
    total_all: int = 0
    favorite_count: int = 0
    original_count: int = 0
    suggested_count: int = 0
    categories: List[AiGoldenPhraseFacetItemDto] = Field(default_factory=list)
    phrase_kinds: List[AiGoldenPhraseFacetItemDto] = Field(default_factory=list)
    themes: List[AiGoldenPhraseFacetItemDto] = Field(default_factory=list)
    emotion_arcs: List[AiGoldenPhraseFacetItemDto] = Field(default_factory=list)


class AiGoldenPhrasePageResponse(BaseModel):
    total: int
    page: int
    limit: int
    companion_name: str
    items: List[AiGoldenPhraseItemDto] = Field(default_factory=list)
    facets: Optional[AiGoldenPhraseFacetsDto] = None


class AiGoldenPhraseSyncResponse(BaseModel):
    companion_name: str
    total: int
    items: List[AiGoldenPhraseItemDto] = Field(default_factory=list)


class AiGoldenPhraseFavoriteRequest(BaseModel):
    is_favorite: bool


class AiGoldenPhraseDeleteResponse(BaseModel):
    removed: bool = True
    id: int


"""
主题合集服务包统一出口。
"""

from .crud import (
    COLLECTION_START_ID,
    get_next_collection_id,
    get_next_collection_sort_order,
    get_collection_or_raise,
    create_collection,
    update_collection,
    reorder_collections,
    toggle_collection_active,
    delete_collection,
    move_series_to_collection,
)
from .query import list_collections
from .migration import (
    DEFAULT_COLLECTION_SPECS,
    classify_legacy_series_collection_id,
    ensure_collections_migrated,
)
from .storage import (
    save_collection_cover_bytes,
    ensure_default_cover_copied,
    resolve_collection_cover_path,
)

__all__ = [
    "COLLECTION_START_ID",
    "DEFAULT_COLLECTION_SPECS",
    "get_next_collection_id",
    "get_next_collection_sort_order",
    "list_collections",
    "get_collection_or_raise",
    "create_collection",
    "update_collection",
    "reorder_collections",
    "toggle_collection_active",
    "delete_collection",
    "move_series_to_collection",
    "classify_legacy_series_collection_id",
    "ensure_collections_migrated",
    "save_collection_cover_bytes",
    "ensure_default_cover_copied",
    "resolve_collection_cover_path",
]


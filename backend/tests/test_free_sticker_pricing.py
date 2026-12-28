"""免费贴纸（0 蛋）计价、ZIP 导入与兑换链路单元测试。"""

import io
import json
import os
import sys
import zipfile
from PIL import Image
import pytest
from sqlalchemy import create_engine
from sqlalchemy.orm import sessionmaker
from sqlalchemy.pool import StaticPool

sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app import models
from app.database import Base
from datetime import datetime, timedelta
from app.services.canvases_service import get_canvases_config
from app.services.shop.items import exchange_shop_items
from app.services.shop.migration import migrate_shop_items
from app.services.shop.pricing import calculate_item_price
from app.services.stickers import (
    confirm_import_stickers,
    get_nested_stickers_config,
    preview_import_zip,
)
from app.services.stickers import import_export as ie_mod
from app.services.stickers import storage as storage_mod


@pytest.fixture
def free_sticker_env(tmp_path, monkeypatch):
    engine = create_engine(
        "sqlite://",
        connect_args={"check_same_thread": False},
        poolclass=StaticPool,
    )
    TestingSessionLocal = sessionmaker(autocommit=False, autoflush=False, bind=engine)
    Base.metadata.create_all(bind=engine)

    upload_dir = tmp_path / "stickers_uploads"
    temp_dir = tmp_path / "temp_import"
    upload_dir.mkdir(parents=True, exist_ok=True)
    temp_dir.mkdir(parents=True, exist_ok=True)

    monkeypatch.setattr(storage_mod, "STICKERS_UPLOAD_DIR", upload_dir)
    monkeypatch.setattr(storage_mod, "TEMP_IMPORT_DIR", temp_dir)
    monkeypatch.setattr(ie_mod, "STICKERS_UPLOAD_DIR", upload_dir)
    monkeypatch.setattr(ie_mod, "TEMP_IMPORT_DIR", temp_dir)

    db = TestingSessionLocal()
    db.add(models.AssetCollection(id=8001, name="测试合集", is_active=True, is_deleted=False, sort_order=1))
    db.add(models.User(id=101, username="kid_zero", hashed_password="x", is_admin=False, egg_energy=0, sticker_inventory=""))
    db.commit()
    try:
        yield db
    finally:
        db.close()
        engine.dispose()


def test_calculate_item_price_free_and_paid_floor():
    """0 蛋免费商品在无活动/有折扣下均保持 0 蛋；有价商品百分比折扣继续保底 1 蛋。"""
    promo_half = models.PromotionTarget(
        id=1,
        promotion_id=1,
        target_scope="ALL",
        discount_rate=0.5,
    )
    assert calculate_item_price(0, "STICKER", 1, 1, [], 8001) == (0, False)
    assert calculate_item_price(0, "STICKER", 1, 1, [promo_half], 8001) == (0, False)
    assert calculate_item_price(1, "STICKER", 1, 1, [promo_half], 8001) == (1, False)

    promo_free = models.PromotionTarget(
        id=2,
        promotion_id=1,
        target_scope="SHOP_ITEM",
        target_type="STICKER",
        target_id=9,
        fixed_price=0,
    )
    assert calculate_item_price(10, "STICKER", 9, 1, [promo_free], 8001) == (0, True)


def test_import_and_exchange_zero_egg_sticker(free_sticker_env):
    """ZIP 导入 exchange_price=0 后，C 端与管理端配置均返回 0，0 余额用户可免费兑换。"""
    db = free_sticker_env
    im = Image.new("RGBA", (64, 40), (140, 100, 60, 255))
    buf = io.BytesIO()
    im.save(buf, format="WEBP", quality=90)

    zip_buf = io.BytesIO()
    with zipfile.ZipFile(zip_buf, "w", zipfile.ZIP_DEFLATED) as zf:
        zf.writestr("pack_info.json", json.dumps({
            "spec_version": "1.0",
            "app": "DinoRoar",
            "series_count": 1,
            "series_list": [{"series_name": "免费静物测试", "dir_name": "series_9101_免费静物测试", "sort_order": 1}],
        }, ensure_ascii=False))
        zf.writestr("series_9101_免费静物测试/series.json", json.dumps({
            "series_name": "免费静物测试",
            "sort_order": 1,
            "stickers": [{"name": "破天锤", "image_file": "hammer.webp", "sort_order": 1, "exchange_price": 0}],
        }, ensure_ascii=False))
        zf.writestr("series_9101_免费静物测试/hammer.webp", buf.getvalue())

    preview = preview_import_zip(zip_buf.getvalue(), db)
    confirm_import_stickers(
        temp_token=preview["temp_token"],
        selected_series_names=["免费静物测试"],
        conflict_resolution="merge",
        db=db,
        target_collection_id=8001,
    )

    series = db.query(models.StickerSeries).filter(models.StickerSeries.name == "免费静物测试").first()
    st = db.query(models.StickerConfig).filter(models.StickerConfig.series_id == series.id).first()
    shop_item = db.query(models.ShopItem).filter(
        models.ShopItem.item_type == "STICKER",
        models.ShopItem.target_id == st.id,
    ).first()
    assert st.exchange_price == 0
    assert shop_item is not None and shop_item.original_price == 0

    for apply_promo in (False, True):
        cfg = get_nested_stickers_config(db, only_active=False, apply_promo=apply_promo)
        target_s = next(s for s in cfg if s.id == series.id)
        target_st = target_s.stickers[0]
        assert target_st.exchange_price == 0
        assert target_st.original_price == 0

    res = exchange_shop_items(db, user_id=101, shop_item_ids=[shop_item.id])
    assert res["success"] is True
    assert res["total_cost"] == 0
    assert res["remaining_energy"] == 0
    user = db.query(models.User).filter(models.User.id == 101).first()
    assert user.egg_energy == 0
    assert user.sticker_inventory == f"{st.id}:1"


def test_zero_egg_canvas_pricing_migration_and_exchange(free_sticker_env):
    """0 蛋画布经迁移、配置读取（含 5 折活动）及兑换后均保持 0 蛋，不误回落 50 蛋。"""
    db = free_sticker_env
    series = models.CanvasSeries(
        id=901,
        collection_id=8001,
        name="免费画布测试",
        sort_order=1,
        is_active=True,
        is_deleted=False,
    )
    cset = models.CanvasSet(
        id=3901,
        series_id=901,
        name="极暗空房测试",
        description="免费画布单测样本",
        exchange_price=0,
        sort_order=1,
        is_active=True,
        is_deleted=False,
    )
    inst = models.CanvasInstance(
        id=5901,
        canvas_set_id=3901,
        aspect_ratio="4:3",
        image_url="/static/uploads/canvases/series_901/test.jpg",
        width=1440,
        height=1080,
    )
    db.add_all([series, cset, inst])
    db.commit()

    # 1. 迁移同步到 shop_items 时不得把 0 蛋覆写为 50 蛋
    migrate_shop_items(db)
    shop_item = db.query(models.ShopItem).filter(
        models.ShopItem.item_type == "CANVAS_SET",
        models.ShopItem.target_id == 3901,
    ).first()
    assert shop_item is not None and shop_item.original_price == 0

    # 2. 无活动及 5 折活动下，ADMIN 与 CLIENT 配置接口均保持 0 蛋且不标促销
    now = datetime.utcnow()
    promo = models.Promotion(
        id=701,
        name="全场五折测试",
        start_time=now - timedelta(hours=1),
        end_time=now + timedelta(hours=1),
        is_active=True,
        is_deleted=False,
    )
    promo_target = models.PromotionTarget(
        id=701,
        promotion_id=701,
        target_scope="ALL",
        discount_rate=0.5,
    )
    db.add_all([promo, promo_target])
    db.commit()

    for apply_promo in (False, True):
        cfg = get_canvases_config(db, only_active=False, apply_promo=apply_promo)
        s_node = next(s for s in cfg if s["id"] == 901)
        cs_node = s_node["sets"][0]
        assert cs_node["exchange_price"] == 0
        assert cs_node["original_price"] == 0
        assert cs_node["is_on_sale"] is False

    # 3. 0 余额用户可直接免费兑换画布并写入 canvas_inventory
    res = exchange_shop_items(db, user_id=101, shop_item_ids=[shop_item.id])
    assert res["success"] is True
    assert res["total_cost"] == 0
    assert res["remaining_energy"] == 0
    user = db.query(models.User).filter(models.User.id == 101).first()
    assert user.egg_energy == 0
    assert "3901" in [x.strip() for x in (user.canvas_inventory or "").split(",") if x.strip()]

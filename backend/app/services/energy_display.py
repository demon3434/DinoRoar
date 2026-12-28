"""
蛋能量流水资产物化解析与 DTO 组装模块：供用户端流水账本与管理端审计共用。
"""

from typing import Dict, Any, Optional
from sqlalchemy.orm import Session
from .. import models


def resolve_transaction_asset(db: Session, tx: models.EggEnergyTransaction) -> Dict[str, Any]:
    """
    动态物化解析器：依据 target_type_id 和 target_id 解析流水类型大类主干、附属业务明细与图片
    """
    target_type = db.query(models.EggEnergyTargetType).filter(
        models.EggEnergyTargetType.target_type_id == tx.target_type_id
    ).first()

    event_type = tx.event_type
    event_name = event_type.display_name if event_type else "能量变动"
    direction = event_type.direction if event_type else ("EARN" if tx.change_amount > 0 else "SPEND")

    badge_label = target_type.badge_label if target_type else "资产明细"
    title = event_name
    subtitle = ""
    type_icon = "/static/icons/ic_egg_cracked.png" if tx.change_amount > 0 else "/static/icons/ic_shop.png"
    image_url = None
    theme_color = "#10B981" if tx.change_amount > 0 else "#F59E0B"
    detail_info: Dict[str, Any] = {}

    if tx.target_type_id == 1:  # SHOP_ITEM
        title = "手账商城兑换"
        type_icon = "/static/icons/ic_shop.png"
        theme_color = "#F59E0B"
        direction = "SPEND"
        shop_item = db.query(models.ShopItem).filter(models.ShopItem.id == tx.target_id).first()
        if shop_item:
            if shop_item.item_type == "STICKER":
                sticker = db.query(models.StickerConfig).filter(
                    models.StickerConfig.id == shop_item.target_id
                ).first()
                if sticker:
                    series = db.query(models.StickerSeries).filter(
                        models.StickerSeries.id == sticker.series_id
                    ).first() if sticker.series_id else None
                    series_name = series.name if series else "经典贴纸"
                    subtitle = f"🛒 兑换商品: 贴纸 · {series_name} · {sticker.name}"
                    image_url = sticker.image_url
                    badge_label = "贴纸商品"
                    detail_info = {
                        "item_type": "STICKER",
                        "series_name": series_name,
                        "name": sticker.name,
                        "image_url": sticker.image_url,
                        "original_price": shop_item.original_price,
                        "paid_price": abs(tx.change_amount),
                        "target_id": sticker.id,
                    }
            elif shop_item.item_type == "CANVAS_SET":
                cset = db.query(models.CanvasSet).filter(
                    models.CanvasSet.id == shop_item.target_id
                ).first()
                if cset:
                    cseries = db.query(models.CanvasSeries).filter(
                        models.CanvasSeries.id == cset.series_id
                    ).first() if cset.series_id else None
                    series_name = cseries.name if cseries else "背景画布"
                    subtitle = f"🎨 兑换商品: 画布 · {series_name} · {cset.name}"
                    badge_label = "画布商品"
                    theme_color = "#8B5CF6"

                    instances = db.query(models.CanvasInstance).filter(
                        models.CanvasInstance.canvas_set_id == cset.id,
                        models.CanvasInstance.is_deleted == False,
                    ).all()
                    inst_map = {inst.aspect_ratio: inst for inst in instances}
                    chosen_inst = next(
                        (inst_map[r] for r in ["16:9", "4:3", "1:1", "2:1"] if r in inst_map),
                        instances[0] if instances else None,
                    )

                    image_url = chosen_inst.image_url if chosen_inst else None
                    aspect_ratio = chosen_inst.aspect_ratio if chosen_inst else "16:9"
                    detail_info = {
                        "item_type": "CANVAS_SET",
                        "series_name": series_name,
                        "name": cset.name,
                        "image_url": image_url,
                        "aspect_ratio": aspect_ratio,
                        "original_price": shop_item.original_price,
                        "paid_price": abs(tx.change_amount),
                        "target_id": cset.id,
                    }
        else:
            subtitle = f"🛒 兑换商品 (ID #{tx.target_id})"

    elif tx.target_type_id == 2:  # CHECK_IN
        title = "每日敲蛋签到"
        type_icon = None
        direction = "EARN"
        checkin = db.query(models.CheckInRecord).filter(models.CheckInRecord.id == tx.target_id).first()
        if checkin:
            crit_text = " (暴击! 💥)" if checkin.is_crit else ""
            subtitle = f"✨ 连续签到第 {checkin.streak_days} 天{crit_text} · 获得 {checkin.energy_reward} 能量"
            badge_label = "每日签到"
            image_url = None
            theme_color = "#EF4444" if checkin.is_crit else "#10B981"
            detail_info = {
                "check_in_date": checkin.check_in_date,
                "streak_days": checkin.streak_days,
                "is_crit": checkin.is_crit,
                "base_reward": checkin.energy_reward,
                "streak_bonus": checkin.streak_bonus,
            }
        else:
            subtitle = "✨ 每日签到获得蛋能量"

    elif tx.target_type_id == 3:  # LOG
        is_media_reward = bool(tx.request_uuid and tx.request_uuid.startswith("log_media_reward_"))
        is_ai_read_reward = (tx.event_type_id == 202)
        if is_ai_read_reward:
            title = "仔细阅读建议奖励"
            badge_label = "阅读建议"
        elif is_media_reward:
            title = "日记配图加成奖励"
            badge_label = "日记配图"
        else:
            title = "手账日记奖励"
            badge_label = "手账日记"
        direction = "EARN"
        theme_color = "#10B981"
        log = db.query(models.Log).filter(models.Log.id == tx.target_id).first()
        if log:
            dino = db.query(models.DinoConfig).filter(models.DinoConfig.id == log.mood_dino_id).first()
            dino_name = dino.name if dino else "心情恐龙"
            diary_title = (
                log.title.strip()
                if (log.title and log.title.strip())
                else f"{log.incident_date.strftime('%Y-%m-%d') if log.incident_date else ''} 手账"
            )
            if is_ai_read_reward:
                prefix_desc = "🦕 仔细阅读伙伴建议"
            elif is_media_reward:
                prefix_desc = "🖼️ 配图/多媒体加成"
            else:
                prefix_desc = "📖 关联日记"
            subtitle = f"{prefix_desc}: 《{diary_title}》 · {dino_name}"
            image_url = (
                (dino.image_url if dino.image_url.startswith("/") else f"/static/images/dinosaurs/{dino.image_url}")
                if (dino and dino.image_url)
                else None
            )
            detail_info = {
                "diary_uuid": log.uuid,
                "mood_id": log.mood_dino_id,
                "mood_name": dino_name,
                "title": diary_title,
                "incident_date": log.incident_date.strftime("%Y-%m-%d") if log.incident_date else "",
                "media_count": len(log.attachments) if log.attachments else 0,
            }
        else:
            subtitle = "📖 记录生活手账获得蛋能量"

    elif tx.target_type_id == 4:  # PRIZE
        title = "活动神秘宝箱"
        subtitle = f"🎉 获得活动奖励 #{tx.target_id}"
        badge_label = "活动奖品"
        theme_color = "#EC4899"
        direction = "EARN"
        detail_info = {"prize_id": tx.target_id}

    return {
        "title": title,
        "subtitle": subtitle,
        "badge_label": badge_label,
        "type_icon": type_icon,
        "image_url": image_url,
        "theme_color": theme_color,
        "direction": direction,
        "detail_info": detail_info,
    }


def serialize_energy_transaction(
    db: Session,
    tx: models.EggEnergyTransaction,
    extra_fields: Optional[Dict[str, Any]] = None,
) -> Dict[str, Any]:
    """
    将流水 ORM 记录及物化资产展示组装为统一 DTO 字典
    """
    event_type = tx.event_type
    event_name = event_type.display_name if event_type else "能量变动"
    asset_display = resolve_transaction_asset(db, tx)
    created_str = tx.created_at.strftime("%Y-%m-%d %H:%M:%S") if tx.created_at else ""
    month_group = tx.created_at.strftime("%Y-%m") if tx.created_at else ""

    base_amount = int(tx.base_amount) if tx.base_amount is not None else (int(tx.change_amount) if tx.change_amount > 0 else None)
    boost_campaign_id = tx.boost_campaign_id
    boost_multiplier = float(tx.boost_multiplier) if tx.boost_multiplier is not None else None
    boost_campaign_name = None
    bonus_amount = 0

    if boost_multiplier is not None and boost_multiplier > 1.0 and base_amount is not None:
        bonus_amount = max(0, int(tx.change_amount) - base_amount)
        if tx.boost_campaign is not None:
            boost_campaign_name = tx.boost_campaign.name
        elif boost_campaign_id is not None:
            camp = (
                db.query(models.EnergyBoostCampaign.name)
                .filter(models.EnergyBoostCampaign.id == boost_campaign_id)
                .first()
            )
            boost_campaign_name = camp[0] if camp else "限时加倍活动"
        else:
            boost_campaign_name = "限时加倍活动"

        detail = asset_display.get("detail_info") or {}
        detail["base_amount"] = base_amount
        detail["boost_campaign_id"] = boost_campaign_id
        detail["boost_multiplier"] = boost_multiplier
        detail["boost_campaign_name"] = boost_campaign_name
        detail["bonus_amount"] = bonus_amount
        asset_display["detail_info"] = detail

    dto = {
        "id": tx.id,
        "event_type_id": tx.event_type_id,
        "event_name": event_name,
        "change_amount": tx.change_amount,
        "balance_after": tx.balance_after,
        "target_type_id": tx.target_type_id,
        "target_id": tx.target_id,
        "transaction_uuid": tx.request_uuid,
        "request_uuid": tx.request_uuid,
        "created_at": created_str,
        "month_group": month_group,
        "title": asset_display.get("title"),
        "subtitle": asset_display.get("subtitle", ""),
        "badge_label": asset_display.get("badge_label"),
        "type_icon": asset_display.get("type_icon", "default"),
        "image_url": asset_display.get("image_url"),
        "theme_color": asset_display.get("theme_color"),
        "direction": asset_display.get("direction", "EARN"),
        "detail_info": asset_display.get("detail_info"),
        "asset_display": asset_display,
        "base_amount": base_amount,
        "boost_campaign_id": boost_campaign_id,
        "boost_multiplier": boost_multiplier,
        "boost_campaign_name": boost_campaign_name,
        "bonus_amount": bonus_amount,
    }
    if extra_fields:
        dto.update(extra_fields)
    return dto


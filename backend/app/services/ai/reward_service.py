"""
仔细阅读伙伴建议卡蛋能量奖励与防刷校验服务。
复用 EnergyEngineService.apply_transaction 与 request_uuid 终身幂等，跨库先落主账本再回写状态。
"""

import datetime
from typing import Optional

from sqlalchemy import func
from sqlalchemy.orm import Session

from ...models import EggEnergyTransaction, Log, User
from ...models_ai import AiDiaryFeedback, AiNotification
from ...schemas.ai import AiClaimReadRewardResponse
from ..energy_service import EnergyEngineService
from .config_service import get_companion_name, get_or_init_config, is_user_in_whitelist

AI_READ_EVENT_TYPE_ID = 202
LOG_TARGET_TYPE_ID = 3


def count_today_read_rewards(main_db: Session, user_id: int) -> int:
    """统计指定用户今日已获得的阅读建议蛋能量奖励篇数。"""
    today_start = datetime.datetime.combine(datetime.date.today(), datetime.time.min)
    cnt = (
        main_db.query(func.count(EggEnergyTransaction.id))
        .filter(
            EggEnergyTransaction.user_id == user_id,
            EggEnergyTransaction.event_type_id == AI_READ_EVENT_TYPE_ID,
            EggEnergyTransaction.created_at >= today_start,
        )
        .scalar()
        or 0
    )
    return int(cnt)


def _mark_feedback_and_notifications_read(ai_db: Session, feedback: AiDiaryFeedback) -> None:
    now = datetime.datetime.now()
    if not feedback.is_read:
        feedback.is_read = True
        feedback.read_at = now
        ai_db.add(feedback)
    ai_db.query(AiNotification).filter(
        AiNotification.user_id == feedback.user_id,
        AiNotification.log_uuid == feedback.log_uuid,
        AiNotification.is_read == False,
    ).update({AiNotification.is_read: True, AiNotification.read_at: now}, synchronize_session=False)


def claim_feedback_read_reward(
    main_db: Session,
    ai_db: Session,
    user_id: int,
    log_uuid: str,
    read_seconds: int,
    scrolled_to_bottom: bool,
) -> AiClaimReadRewardResponse:
    """
    判定孩子是否完成“仔细阅读”并幂等发放可配置的蛋能量奖励：
    1. 停留时长 >= read_min_seconds 且 scrolled_to_bottom == True；
    2. 每篇日记终身最多发放 1 次（request_uuid = ai_read:{user_id}:{log_uuid}）；
    3. 遵守每日最多领奖篇数上限（read_daily_limit）。
    """
    cfg = get_or_init_config(ai_db)
    companion_name = get_companion_name(ai_db)
    reward_energy = int(cfg.read_reward_energy or 0)
    min_seconds = int(cfg.read_min_seconds or 0)
    daily_limit = int(cfg.read_daily_limit or 0)
    today_count = count_today_read_rewards(main_db, user_id)

    if not is_user_in_whitelist(ai_db, user_id):
        return AiClaimReadRewardResponse(
            claimed=False,
            today_reward_count=today_count,
            read_daily_limit=daily_limit,
            message=f"{companion_name}尚未对当前账号开启",
        )

    log = (
        main_db.query(Log)
        .filter(Log.uuid == log_uuid, Log.user_id == user_id, Log.is_deleted == False)
        .first()
    )
    feedback = (
        ai_db.query(AiDiaryFeedback)
        .filter(AiDiaryFeedback.log_uuid == log_uuid, AiDiaryFeedback.user_id == user_id)
        .first()
    )
    if not log or not feedback:
        return AiClaimReadRewardResponse(
            claimed=False,
            today_reward_count=today_count,
            read_daily_limit=daily_limit,
            message=f"还没找到{companion_name}的建议哦",
        )

    # 若尚未满足仔细阅读条件，不标已读也不发奖，保留下次达标领取机会
    if read_seconds < min_seconds or not scrolled_to_bottom:
        return AiClaimReadRewardResponse(
            claimed=False,
            today_reward_count=today_count,
            read_daily_limit=daily_limit,
            message=f"再仔细看满 {min_seconds} 秒并滑到底部，就能领取小奖励啦",
        )

    # 达标后立即标记已读并同步消除未读通知
    _mark_feedback_and_notifications_read(ai_db, feedback)

    if feedback.reward_claimed:
        ai_db.commit()
        user = main_db.query(User).filter(User.id == user_id).first()
        return AiClaimReadRewardResponse(
            claimed=False,
            already_claimed=True,
            reward_amount=int(feedback.reward_amount or 0),
            new_balance=int(user.egg_energy or 0) if user else None,
            today_reward_count=today_count,
            read_daily_limit=daily_limit,
            message=f"这篇的{companion_name}建议奖励你已经领过啦",
        )

    if reward_energy <= 0 or daily_limit <= 0:
        ai_db.commit()
        return AiClaimReadRewardResponse(
            claimed=False,
            today_reward_count=today_count,
            read_daily_limit=daily_limit,
            message="感谢仔细阅读！当前未开启阅读能量奖励",
        )

    if today_count >= daily_limit:
        ai_db.commit()
        return AiClaimReadRewardResponse(
            claimed=False,
            today_reward_count=today_count,
            read_daily_limit=daily_limit,
            message=f"今天已经领满 {daily_limit} 篇阅读奖励啦，明天再来找{companion_name}吧！",
        )

    req_uuid = f"ai_read:{user_id}:{log.uuid}"
    # 先在主库幂等落账，避免跨库崩溃导致重复发奖
    existing_tx = (
        main_db.query(EggEnergyTransaction)
        .filter(EggEnergyTransaction.request_uuid == req_uuid)
        .first()
    )
    already_existed = existing_tx is not None
    tx = EnergyEngineService.apply_transaction(
        db=main_db,
        user_id=user_id,
        event_type_id=AI_READ_EVENT_TYPE_ID,
        change_amount=reward_energy,
        target_type_id=LOG_TARGET_TYPE_ID,
        target_id=log.id,
        request_uuid=req_uuid,
        commit=True,
    )

    feedback.reward_claimed = True
    feedback.reward_amount = int(tx.change_amount)
    feedback.reward_request_uuid = req_uuid
    ai_db.add(feedback)
    ai_db.commit()

    new_today_count = count_today_read_rewards(main_db, user_id)
    if already_existed:
        return AiClaimReadRewardResponse(
            claimed=False,
            already_claimed=True,
            reward_amount=int(tx.change_amount),
            new_balance=int(tx.balance_after),
            today_reward_count=new_today_count,
            read_daily_limit=daily_limit,
            message=f"这篇的{companion_name}建议奖励你已经领过啦",
        )

    return AiClaimReadRewardResponse(
        claimed=True,
        already_claimed=False,
        reward_amount=int(tx.change_amount),
        new_balance=int(tx.balance_after),
        today_reward_count=new_today_count,
        read_daily_limit=daily_limit,
        message=f"认真读完了{companion_name}的建议，奖励 +{int(tx.change_amount)} 蛋能量！",
    )


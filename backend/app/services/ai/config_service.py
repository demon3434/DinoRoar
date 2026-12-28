"""
写作伙伴服务端配置、API Key 脱敏掩码、4 档成长式批改风格与孩子账号白名单策略服务。
"""

import datetime
from typing import Dict, List

from fastapi import HTTPException
from sqlalchemy.orm import Session

from ...models import User
from ...models_ai import (
    AiDiaryFeedback,
    AiEssayMaterial,
    AiGoldenPhrase,
    AiNotification,
    AiPhotoPlay,
    AiPhotoPlayTask,
    AiPromptTemplate,
    AiServiceConfig,
    AiTask,
    AiUserPolicy,
)
from ...schemas.ai import (
    AiServiceConfigResponse,
    AiServiceConfigUpdateRequest,
    AiStylePresetDto,
    AiUserPoliciesUpdateRequest,
    AiUserPolicyItemDto,
)
from .gateway_options import (
    normalize_json_output_mode,
    normalize_thinking_mode,
    parse_and_validate_extra_body,
    resolve_json_output_mode,
    validate_temperature_min,
)
from .prompt_template_service import RANDOM_MODE_BADGE, format_template_badge

# 4 档成长式批改风格元数据（全档位遵循：简明扼要、深入浅出、不长篇说教、不出现“AI”字样）
STYLE_PRESETS: List[Dict[str, str]] = [
    {
        "code": "L1_ENLIGHTEN",
        "name": "启蒙童趣档",
        "target_grade": "小学 1~3 年级",
        "tone_summary": "温暖活泼、短句易懂，用生活小比喻讲清错字与病句，多鼓励少批评。",
        "sample_preview": "哇，你今天把操场上的风都写活啦！有个小字跑迷路了：“高兴”的“兴”少一笔哦。试着多讲一句当时你心里在想什么，小恐龙会听得更入迷！",
    },
    {
        "code": "L2_GUIDED",
        "name": "进阶引导档",
        "target_grade": "小学 4~6 年级",
        "tone_summary": "亲切平等，像懂写作的大哥哥/大姐姐，重点点破流水账并给出动作细节升格对照。",
        "sample_preview": "这段事情交代得很清楚，但“玩得很开心”稍微有点概括啦。如果换成“刚冲下水滑梯，水花扑了一脸，我和同桌笑得直不起腰”，画面是不是立刻就跳出来了？",
    },
    {
        "code": "L3_TEEN",
        "name": "少年思辨档",
        "target_grade": "初中 7~9 年级",
        "tone_summary": "彻底告别低龄口吻，平视尊重、干练真诚，侧重叙事节奏、情绪张力与思想引申探讨。",
        "sample_preview": "这次从期待到失望的转折很真实。美中不足是结尾收得太仓促，如果把冲突时那一刻的沉默细节补足，再顺着“面子与真诚”往深里问自己一句，立意会立刻拉开差距。",
    },
    {
        "code": "L4_MATURE",
        "name": "成熟精炼档",
        "target_grade": "高中及以上",
        "tone_summary": "克制犀利、直击要害，聚焦思辨深度、文风凝练与一材多用的高阶立意迁移。",
        "sample_preview": "开头入题利落，但中段存在两处重复抒情削弱了张力。删去解释性议论、让细节自己说话，这段经历既能支撑个人成长题，也能迁移到群体与规则的思辨写作。",
    },
]

STYLE_PRESET_MAP: Dict[str, Dict[str, str]] = {item["code"]: item for item in STYLE_PRESETS}


def mask_api_key(raw: str) -> str:
    """将 API Key 脱敏为掩码字符串，严禁将明文密钥回显给前端或写入普通日志。"""
    key = (raw or "").strip()
    if not key:
        return ""
    if len(key) <= 10:
        return "***"
    return f"{key[:6]}***{key[-4:]}"


def get_or_init_config(ai_db: Session) -> AiServiceConfig:
    """获取单例配置行（id=1），缺失时自动幂等初始化。"""
    cfg = ai_db.query(AiServiceConfig).filter(AiServiceConfig.id == 1).first()
    if cfg is None:
        cfg = AiServiceConfig(id=1)
        ai_db.add(cfg)
        ai_db.commit()
        ai_db.refresh(cfg)
    return cfg


def get_companion_name(ai_db: Session) -> str:
    """读取孩子端展示的拟人化写作伙伴名称（默认“小恐龙”）。"""
    cfg = get_or_init_config(ai_db)
    name = (cfg.companion_name or "").strip()
    return name or "小恐龙"


def is_user_ai_enabled(ai_db: Session, user_id: int) -> bool:
    """判定指定孩子账号是否同时满足全局开关开启与白名单启用。"""
    cfg = get_or_init_config(ai_db)
    if not cfg.enabled:
        return False
    policy = ai_db.query(AiUserPolicy).filter(AiUserPolicy.user_id == user_id).first()
    return bool(policy and policy.is_enabled)


def is_user_in_whitelist(ai_db: Session, user_id: int) -> bool:
    """仅判定孩子账号本身是否在白名单内（不依赖总开关，供离线历史阅读判断）。"""
    policy = ai_db.query(AiUserPolicy).filter(AiUserPolicy.user_id == user_id).first()
    return bool(policy and policy.is_enabled)


def get_enabled_user_ids(ai_db: Session) -> List[int]:
    """返回当前白名单内所有已启用写作伙伴的孩子 user_id 列表。"""
    rows = ai_db.query(AiUserPolicy.user_id).filter(AiUserPolicy.is_enabled == True).all()
    return [int(r[0]) for r in rows]


def has_user_ai_history(ai_db: Session, user_id: int) -> bool:
    """轻量探测指定账号是否曾产出过任何历史建议、素材档案、好词好句、看图互动或提醒记录。"""
    for model_cls in (AiDiaryFeedback, AiEssayMaterial, AiGoldenPhrase, AiNotification, AiPhotoPlay):
        if ai_db.query(model_cls.id).filter(model_cls.user_id == user_id).first() is not None:
            return True
    return False


def resolve_user_style_level(ai_db: Session, user_id: int) -> str:
    """解析孩子账号当前生效的成长式批改风格档位（账号覆盖 > 全局默认）。"""
    cfg = get_or_init_config(ai_db)
    policy = ai_db.query(AiUserPolicy).filter(AiUserPolicy.user_id == user_id).first()
    override = (policy.style_level_override or "").strip() if policy else ""
    if override and override in STYLE_PRESET_MAP:
        return override
    default_level = (cfg.default_style_level or "L2_GUIDED").strip()
    return default_level if default_level in STYLE_PRESET_MAP else "L2_GUIDED"


def list_child_policies(main_db: Session, ai_db: Session) -> List[AiUserPolicyItemDto]:
    """仅枚举普通孩子账号的白名单状态与风格覆盖（绝不暴露密码或手势锁）。"""
    cfg = get_or_init_config(ai_db)
    default_level = cfg.default_style_level if cfg.default_style_level in STYLE_PRESET_MAP else "L2_GUIDED"
    children = (
        main_db.query(User)
        .filter(User.is_admin == False)
        .order_by(User.id.asc())
        .all()
    )
    policies = {p.user_id: p for p in ai_db.query(AiUserPolicy).all()}
    tpl_map = {int(t.id): t for t in ai_db.query(AiPromptTemplate).all()}
    items: List[AiUserPolicyItemDto] = []
    for child in children:
        pol = policies.get(child.id)
        override = pol.style_level_override if (pol and pol.style_level_override in STYLE_PRESET_MAP) else None
        t_mode_ov = getattr(pol, "template_mode_override", None) if pol else None
        if t_mode_ov not in ("fixed", "random"):
            t_mode_ov = None
        t_id_ov = getattr(pol, "template_id_override", None) if (pol and t_mode_ov == "fixed") else None
        c_mode = getattr(pol, "child_last_template_mode", None) if pol else None
        if c_mode not in ("fixed", "random"):
            c_mode = None
        c_id = getattr(pol, "child_last_template_id", None) if (pol and c_mode == "fixed") else None
        c_badge = ""
        if c_mode == "random":
            c_badge = RANDOM_MODE_BADGE
        elif c_mode == "fixed" and c_id and int(c_id) in tpl_map:
            c_badge = format_template_badge(tpl_map[int(c_id)])
        items.append(
            AiUserPolicyItemDto(
                user_id=child.id,
                username=child.username,
                nickname=child.nickname,
                is_enabled=bool(pol and pol.is_enabled),
                style_level_override=override,
                effective_style_level=override or default_level,
                template_mode_override=t_mode_ov,
                template_id_override=int(t_id_ov) if t_id_ov else None,
                child_last_template_mode=c_mode,
                child_last_template_id=int(c_id) if c_id else None,
                child_last_template_badge=c_badge,
            )
        )
    return items


def serialize_service_config(main_db: Session, ai_db: Session) -> AiServiceConfigResponse:
    """组装管理端配置响应（API Key 仅返回脱敏掩码）。"""
    from .photo_play_backfill_service import parse_auto_photo_play_modes

    cfg = get_or_init_config(ai_db)
    raw_key = (cfg.api_key or "").strip()
    def_tpl_mode = getattr(cfg, "default_template_mode", "random") or "random"
    def_tpl_id = getattr(cfg, "default_template_id", None)
    if def_tpl_mode not in ("fixed", "random") or (def_tpl_mode == "fixed" and not def_tpl_id):
        def_tpl_mode = "random"
        def_tpl_id = None
    json_mode = resolve_json_output_mode(
        getattr(cfg, "json_output_mode", ""), getattr(cfg, "use_json_format", False)
    )
    return AiServiceConfigResponse(
        enabled=bool(cfg.enabled),
        companion_name=(cfg.companion_name or "小恐龙").strip() or "小恐龙",
        base_url=(cfg.base_url or "").strip(),
        has_api_key=bool(raw_key),
        api_key_masked=mask_api_key(raw_key),
        model_name=(cfg.model_name or "").strip(),
        image_analysis_enabled=bool(cfg.image_analysis_enabled),
        max_vision_images=max(1, min(6, int(getattr(cfg, "max_vision_images", 4) or 4))),
        default_style_level=(
            cfg.default_style_level if cfg.default_style_level in STYLE_PRESET_MAP else "L2_GUIDED"
        ),
        default_template_mode=def_tpl_mode,  # type: ignore[arg-type]
        default_template_id=def_tpl_id,
        allow_child_template_switch=bool(getattr(cfg, "allow_child_template_switch", True)),
        read_reward_energy=int(cfg.read_reward_energy),
        read_min_seconds=int(cfg.read_min_seconds),
        read_daily_limit=int(cfg.read_daily_limit),
        max_concurrency=int(cfg.max_concurrency),
        normal_cooldown_seconds=int(cfg.normal_cooldown_seconds),
        backfill_cooldown_seconds=int(cfg.backfill_cooldown_seconds),
        offline_probe_interval_seconds=int(cfg.offline_probe_interval_seconds),
        max_tokens=int(cfg.max_tokens),
        request_timeout_seconds=int(cfg.request_timeout_seconds),
        max_queued_photo_play_logs=max(1, min(50, int(getattr(cfg, "max_queued_photo_play_logs", 5) or 5))),
        backfill_paused=bool(cfg.backfill_paused),
        auto_photo_play_on_diary=bool(getattr(cfg, "auto_photo_play_on_diary", True)),
        auto_photo_play_modes=parse_auto_photo_play_modes(
            getattr(cfg, "auto_photo_play_modes_json", None)
        ),  # type: ignore[arg-type]
        auto_photo_play_skip_comfort=bool(getattr(cfg, "auto_photo_play_skip_comfort", True)),
        photo_backfill_paused=bool(getattr(cfg, "photo_backfill_paused", False)),
        active_profile_key=(getattr(cfg, "active_profile_key", "") or "").strip(),
        thinking_mode=normalize_thinking_mode(getattr(cfg, "thinking_mode", "default")),  # type: ignore[arg-type]
        use_json_format=(json_mode != "off"),
        json_output_mode=json_mode,  # type: ignore[arg-type]
        temperature_min=(
            float(cfg.temperature_min) if getattr(cfg, "temperature_min", None) is not None else None
        ),
        extra_body=parse_and_validate_extra_body(getattr(cfg, "extra_body_json", "{}"), strict=False),
        updated_at=cfg.updated_at.strftime("%Y-%m-%d %H:%M:%S") if cfg.updated_at else None,
        style_presets=[AiStylePresetDto(**preset) for preset in STYLE_PRESETS],
        user_policies=list_child_policies(main_db, ai_db),
    )


def update_service_config(ai_db: Session, payload: AiServiceConfigUpdateRequest) -> AiServiceConfig:
    """增量更新单例 AI 服务配置（仅在显式传入非空 api_key 或 clear_api_key 时修改密钥）。"""
    cfg = get_or_init_config(ai_db)
    data = payload.model_dump(exclude_unset=True)

    clear_key = data.pop("clear_api_key", False)
    new_key = data.pop("api_key", None)
    if clear_key:
        cfg.api_key = ""
    elif new_key is not None and new_key.strip():
        cfg.api_key = new_key.strip()

    clear_cache = False
    if clear_key or (new_key is not None and new_key.strip()):
        clear_cache = True

    if "companion_name" in data and data["companion_name"] is not None:
        cleaned = data["companion_name"].strip()
        if cleaned:
            cfg.companion_name = cleaned
        data.pop("companion_name")

    if "base_url" in data and data["base_url"] is not None:
        cfg.base_url = data.pop("base_url").strip().rstrip("/")
        clear_cache = True

    if "model_name" in data and data["model_name"] is not None:
        cfg.model_name = data.pop("model_name").strip()
        clear_cache = True

    if "thinking_mode" in data:
        raw_tm = data.pop("thinking_mode")
        if raw_tm is not None:
            cfg.thinking_mode = normalize_thinking_mode(raw_tm)
            clear_cache = True

    if "json_output_mode" in data:
        raw_jm = data.pop("json_output_mode")
        data.pop("use_json_format", None)
        if raw_jm is not None:
            norm_jm = normalize_json_output_mode(raw_jm)
            if norm_jm is None:
                ai_db.rollback()
                raise HTTPException(status_code=400, detail="json_output_mode 仅支持 off / json_object / json_schema")
            cfg.json_output_mode = norm_jm
            cfg.use_json_format = norm_jm != "off"
            clear_cache = True
    elif "use_json_format" in data:
        raw_jf = data.pop("use_json_format")
        if raw_jf is not None:
            enabled_jf = bool(raw_jf)
            cfg.use_json_format = enabled_jf
            cur_jm = resolve_json_output_mode(getattr(cfg, "json_output_mode", ""), False)
            cfg.json_output_mode = ("off" if not enabled_jf else ("json_schema" if cur_jm == "json_schema" else "json_object"))
            clear_cache = True

    if "temperature_min" in data:
        raw_tmin = data.pop("temperature_min")
        try:
            cfg.temperature_min = validate_temperature_min(raw_tmin)
            clear_cache = True
        except ValueError as err:
            ai_db.rollback()
            raise HTTPException(status_code=400, detail=str(err)) from err

    if "extra_body" in data:
        raw_eb = data.pop("extra_body")
        try:
            import json
            parsed_eb = parse_and_validate_extra_body(raw_eb, strict=True)
            cfg.extra_body_json = json.dumps(parsed_eb, ensure_ascii=False)
            clear_cache = True
        except ValueError as err:
            ai_db.rollback()
            raise HTTPException(status_code=400, detail=str(err)) from err

    if "default_template_id" in data:
        tid = data.pop("default_template_id")
        if tid is not None:
            exists = ai_db.query(AiPromptTemplate.id).filter(AiPromptTemplate.id == int(tid)).first()
            if exists is None:
                ai_db.rollback()
                raise HTTPException(status_code=400, detail="所选默认文学风格模板不存在")
            cfg.default_template_id = int(tid)
        else:
            cfg.default_template_id = None

    if "auto_photo_play_modes" in data:
        raw_modes = data.pop("auto_photo_play_modes")
        if raw_modes is not None:
            from .photo_play_backfill_service import dump_auto_photo_play_modes

            cfg.auto_photo_play_modes_json = dump_auto_photo_play_modes(raw_modes)

    for field_name, val in data.items():
        if val is not None and hasattr(cfg, field_name):
            setattr(cfg, field_name, val)

    if getattr(cfg, "default_template_mode", "random") == "random" or not getattr(cfg, "default_template_id", None):
        cfg.default_template_mode = "random"
        cfg.default_template_id = None

    if cfg.enabled and (not (cfg.base_url or "").strip() or not (cfg.model_name or "").strip()):
        ai_db.rollback()
        raise HTTPException(
            status_code=400,
            detail="启用写作伙伴总开关前，请先填写接口地址（Base URL）与模型名称（Model ID）",
        )

    cfg.updated_at = datetime.datetime.now()
    ai_db.add(cfg)
    ai_db.commit()
    ai_db.refresh(cfg)
    if clear_cache:
        from .gateway import clear_health_cache
        clear_health_cache()
    return cfg


def update_child_policies(
    main_db: Session,
    ai_db: Session,
    payload: AiUserPoliciesUpdateRequest,
) -> List[AiUserPolicyItemDto]:
    """批量保存普通孩子账号的白名单开关与独立成长风格覆盖（忽略管理员账号）。"""
    valid_child_ids = {
        int(row[0])
        for row in main_db.query(User.id).filter(User.is_admin == False).all()
    }
    now = datetime.datetime.now()
    for item in payload.policies:
        if item.user_id not in valid_child_ids:
            continue
        policy = ai_db.query(AiUserPolicy).filter(AiUserPolicy.user_id == item.user_id).first()
        t_mode_ov = item.template_mode_override
        t_id_ov = item.template_id_override if t_mode_ov == "fixed" else None
        if policy is None:
            policy = AiUserPolicy(
                user_id=item.user_id,
                is_enabled=bool(item.is_enabled),
                style_level_override=item.style_level_override,
                template_mode_override=t_mode_ov,
                template_id_override=t_id_ov,
                updated_at=now,
            )
            ai_db.add(policy)
        else:
            policy.is_enabled = bool(item.is_enabled)
            policy.style_level_override = item.style_level_override
            policy.template_mode_override = t_mode_ov
            policy.template_id_override = t_id_ov
            policy.updated_at = now
        if not item.is_enabled:
            # 移出白名单时自动暂停该账号名下尚在排队/休眠的积压任务，防止继续调度与污染队列统计
            ai_db.query(AiTask).filter(
                AiTask.user_id == item.user_id,
                AiTask.status.in_(("pending", "sleeping")),
            ).update(
                {AiTask.status: "paused", AiTask.last_error: "该账号已移出分析白名单"},
                synchronize_session=False,
            )
            ai_db.query(AiPhotoPlayTask).filter(
                AiPhotoPlayTask.user_id == item.user_id,
                AiPhotoPlayTask.status.in_(("pending", "sleeping")),
            ).update(
                {
                    AiPhotoPlayTask.status: "cancelled",
                    AiPhotoPlayTask.result_message: "该账号已移出分析白名单",
                    AiPhotoPlayTask.finished_at: now,
                },
                synchronize_session=False,
            )
    ai_db.commit()
    return list_child_policies(main_db, ai_db)


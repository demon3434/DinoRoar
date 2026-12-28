"""
AI 专属库（dinoroar_ai.db）ORM 实体模型定义。
严格遵守纯自增整数主键与独立号段规范：
- ai_service_configs: 单例 id=1
- ai_tasks: 10001 起步
- ai_diary_feedbacks: 11001 起步
- ai_essay_materials: 12001 起步
- ai_golden_phrases: 13001 起步
- ai_notifications: 14001 起步
- ai_user_policies: 15001 起步
- ai_run_metrics: 16001 起步
- ai_photo_plays: 17001 起步
- ai_prompt_templates: 18001 起步
- ai_prompt_overrides: 19001 起步
- ai_photo_play_tasks: 20001 起步
跨库与核心主库 dinoroar.db 通过 user_id / log_uuid 逻辑关联，不建立物理跨库外键。
"""

import datetime
from sqlalchemy import Boolean, Column, DateTime, Float, Index, Integer, String, Text, UniqueConstraint

from .ai_database import AIBase

class AiServiceConfig(AIBase):
    """服务端大模型连接、伙伴名称、阅读激励与任务调度限流配置表（固定单例 id=1）。"""

    __tablename__ = "ai_service_configs"

    id = Column(Integer, primary_key=True, index=True)
    enabled = Column(Boolean, nullable=False, default=False)
    companion_name = Column(String(32), nullable=False, default="小恐龙")
    base_url = Column(String(255), nullable=False, default="")
    api_key = Column(String(255), nullable=False, default="")
    model_name = Column(String(128), nullable=False, default="")
    image_analysis_enabled = Column(Boolean, nullable=False, default=False)
    max_vision_images = Column(Integer, nullable=False, default=4)
    default_style_level = Column(String(32), nullable=False, default="L2_GUIDED")
    # 文学风格模板默认模式（random | fixed）与模板 ID（严禁使用 -1 等魔法数字或硬编码默认作家）
    default_template_mode = Column(String(16), nullable=False, default="random")
    default_template_id = Column(Integer, nullable=True)
    allow_child_template_switch = Column(Boolean, nullable=False, default=True)

    # 仔细阅读蛋能量奖励规则
    read_reward_energy = Column(Integer, nullable=False, default=5)
    read_min_seconds = Column(Integer, nullable=False, default=15)
    read_daily_limit = Column(Integer, nullable=False, default=3)

    # 任务调度与限流策略
    max_concurrency = Column(Integer, nullable=False, default=1)
    normal_cooldown_seconds = Column(Integer, nullable=False, default=5)
    backfill_cooldown_seconds = Column(Integer, nullable=False, default=20)
    offline_probe_interval_seconds = Column(Integer, nullable=False, default=180)
    max_tokens = Column(Integer, nullable=False, default=6144)
    request_timeout_seconds = Column(Integer, nullable=False, default=180)
    # 单账号允许同时排队的看图互动日记上限（同篇多图多花样合算 1 篇，不含自动日记分析与批量任务）
    max_queued_photo_play_logs = Column(Integer, nullable=False, default=5)
    backfill_paused = Column(Boolean, nullable=False, default=False)
    # 写完日记自动触发层 2 看图互动策略与管理员看图批跑独立暂停开关
    auto_photo_play_on_diary = Column(Boolean, nullable=False, default=True)
    auto_photo_play_modes_json = Column(
        Text, nullable=False, default='["voice","detective","encyclopedia","mini_story"]'
    )
    auto_photo_play_skip_comfort = Column(Boolean, nullable=False, default=True)
    photo_backfill_paused = Column(Boolean, nullable=False, default=False)

    # 模型模板激活标记与推理适配参数（随模型模板切换）
    active_profile_key = Column(String(128), nullable=False, default="")
    thinking_mode = Column(String(16), nullable=False, default="default")
    use_json_format = Column(Boolean, nullable=False, default=False)
    # 三态 JSON 输出约束（"" 表示旧记录，读取时按 use_json_format 自动推导 off | json_object）
    json_output_mode = Column(String(16), nullable=False, default="")
    temperature_min = Column(Float, nullable=True)
    extra_body_json = Column(Text, nullable=False, default="{}")

    updated_at = Column(
        DateTime,
        default=datetime.datetime.now,
        onupdate=datetime.datetime.now,
        nullable=False,
    )

class AiUserPolicy(AIBase):
    """适用孩子账号白名单与单账号批改风格覆盖表（15001 起步）。"""

    __tablename__ = "ai_user_policies"
    __table_args__ = ({"sqlite_autoincrement": True},)

    id = Column(Integer, primary_key=True, index=True)
    user_id = Column(Integer, unique=True, index=True, nullable=False)
    is_enabled = Column(Boolean, nullable=False, default=False)
    style_level_override = Column(String(32), nullable=True)
    # 家长/管理员覆盖层（与孩子自选记忆层严格拆分，互不覆盖）
    template_mode_override = Column(String(16), nullable=True)
    template_id_override = Column(Integer, nullable=True)
    # 孩子上次自选记忆层（fixed | random；null 表示跟随家长/全局默认）
    child_last_template_mode = Column(String(16), nullable=True)
    child_last_template_id = Column(Integer, nullable=True)
    updated_at = Column(
        DateTime,
        default=datetime.datetime.now,
        onupdate=datetime.datetime.now,
        nullable=False,
    )

class AiTask(AIBase):
    """持久化异步任务队列（10001 起步），适配非 7×24 开机内网 AI 主机。"""

    __tablename__ = "ai_tasks"
    __table_args__ = (
        Index("idx_ai_tasks_status_prio", "status", "priority", "next_run_at"),
        Index("idx_ai_tasks_log_status", "log_uuid", "status"),
        {"sqlite_autoincrement": True},
    )

    id = Column(Integer, primary_key=True, index=True)
    log_uuid = Column(String(64), index=True, nullable=False)
    user_id = Column(Integer, index=True, nullable=False)
    # 优先级：高（新写/修改/孩子端手动补跑）=100，低（Admin 历史静默补跑）=10
    priority = Column(Integer, nullable=False, default=100)
    # 来源枚举：new_log | edited_log | edited_media | child_manual_rerun | admin_backfill
    source = Column(String(32), nullable=False, default="new_log")
    content_hash = Column(String(64), nullable=False, default="")
    # 状态枚举：pending | running | sleeping | completed | failed | paused | superseded | cancelled
    status = Column(String(24), nullable=False, default="pending")
    # 本次任务显式请求的风格模式（fixed | random | follow_default）与模板 ID
    requested_template_mode = Column(String(16), nullable=True)
    requested_template_id = Column(Integer, nullable=True)
    # 随机模式下本任务历次失败使用过的模板 ID（JSON 数组字符串，防 A→B→A 乒乓重抽）
    failed_template_ids = Column(Text, nullable=True)
    retry_count = Column(Integer, nullable=False, default=0)
    max_retries = Column(Integer, nullable=False, default=3)
    last_error = Column(Text, nullable=True)
    next_run_at = Column(DateTime, nullable=True)
    created_at = Column(DateTime, default=datetime.datetime.now, nullable=False)
    started_at = Column(DateTime, nullable=True)
    finished_at = Column(DateTime, nullable=True)

class AiDiaryFeedback(AIBase):
    """伙伴建议卡实体表（11001 起步），与原始日记正文物理隔离。"""

    __tablename__ = "ai_diary_feedbacks"
    __table_args__ = (
        Index("idx_ai_feedbacks_user_updated", "user_id", "updated_at"),
        {"sqlite_autoincrement": True},
    )

    id = Column(Integer, primary_key=True, index=True)
    log_uuid = Column(String(64), unique=True, index=True, nullable=False)
    user_id = Column(Integer, index=True, nullable=False)
    style_level = Column(String(32), nullable=False, default="L2_GUIDED")
    companion_name_snapshot = Column(String(32), nullable=False, default="小恐龙")
    # 实际生效/随机抽中的文学风格模板快照（含一句话文学特色，永久留痕）
    template_id = Column(Integer, nullable=True)
    template_name_snapshot = Column(String(48), nullable=False, default="")
    template_badge_snapshot = Column(String(32), nullable=False, default="")
    template_intro_snapshot = Column(String(160), nullable=False, default="")
    content_hash = Column(String(64), nullable=False, default="")

    summary = Column(Text, nullable=False, default="")
    issues_json = Column(Text, nullable=False, default="[]")
    prompts_json = Column(Text, nullable=False, default="[]")
    deep_discussion_json = Column(Text, nullable=True)
    badges_json = Column(Text, nullable=False, default="[]")
    # 情绪熔断与看图互动层 1 彩蛋扩展列
    response_mode = Column(String(16), nullable=False, default="normal")
    comfort_letter = Column(Text, nullable=True)
    photo_plays_json = Column(Text, nullable=False, default="[]")
    analyzed_image_count = Column(Integer, nullable=False, default=0)

    is_read = Column(Boolean, nullable=False, default=False)
    read_at = Column(DateTime, nullable=True)
    reward_claimed = Column(Boolean, nullable=False, default=False)
    reward_amount = Column(Integer, nullable=False, default=0)
    reward_request_uuid = Column(String(128), nullable=True)

    created_at = Column(DateTime, default=datetime.datetime.now, nullable=False)
    updated_at = Column(
        DateTime,
        default=datetime.datetime.now,
        onupdate=datetime.datetime.now,
        nullable=False,
    )

class AiEssayMaterial(AIBase):
    """作文素材档案实体表（12001 起步），承载十维含金量评估与多维检索标签。"""

    __tablename__ = "ai_essay_materials"
    __table_args__ = (
        Index("idx_ai_materials_user_score", "user_id", "richness_score"),
        {"sqlite_autoincrement": True},
    )

    id = Column(Integer, primary_key=True, index=True)
    log_uuid = Column(String(64), unique=True, index=True, nullable=False)
    user_id = Column(Integer, index=True, nullable=False)
    event_summary = Column(Text, nullable=False, default="")
    richness_score = Column(Float, nullable=False, default=0.0)
    # 含金量评级：TREASURE | NORMAL | PLAIN
    richness_grade = Column(String(16), nullable=False, default="NORMAL")
    dimension_scores_json = Column(Text, nullable=False, default="{}")
    emotion_arcs_json = Column(Text, nullable=False, default="[]")
    themes_json = Column(Text, nullable=False, default="[]")
    key_details_json = Column(Text, nullable=False, default="[]")
    skip_fluff_hints_json = Column(Text, nullable=False, default="[]")
    # 空间换时间：后台开放扩展检索词库（不平铺至前端筛选胶囊，专供本地毫秒级精确召回）
    search_keywords_json = Column(Text, nullable=False, default="[]")
    scenes_json = Column(Text, nullable=False, default="[]")
    characters_json = Column(Text, nullable=False, default="[]")
    writing_points_json = Column(Text, nullable=False, default="[]")
    # 索引版本：存量旧记录默认 1，包含受控主标签与扩展词库的新记录为 2
    index_version = Column(Integer, nullable=False, default=1)
    created_at = Column(DateTime, default=datetime.datetime.now, nullable=False)
    updated_at = Column(
        DateTime,
        default=datetime.datetime.now,
        onupdate=datetime.datetime.now,
        nullable=False,
    )

class AiGoldenPhrase(AIBase):
    """好词好句本实体表（13001 起步）。"""

    __tablename__ = "ai_golden_phrases"
    __table_args__ = (
        Index("idx_ai_phrases_user_created", "user_id", "created_at"),
        {"sqlite_autoincrement": True},
    )

    id = Column(Integer, primary_key=True, index=True)
    user_id = Column(Integer, index=True, nullable=False)
    log_uuid = Column(String(64), index=True, nullable=False)
    phrase = Column(Text, nullable=False)
    category = Column(String(32), nullable=False, default="好词好句")
    # 来源枚举：child_original | companion_suggested
    source_type = Column(String(32), nullable=False, default="companion_suggested")
    explanation = Column(Text, nullable=False, default="")
    # 收藏标星与软移除保护标记（重跑合并时保留收藏并屏蔽已移除词句复现）
    is_favorite = Column(Boolean, nullable=False, default=False)
    favorited_at = Column(DateTime, nullable=True)
    is_hidden = Column(Boolean, nullable=False, default=False)
    created_at = Column(DateTime, default=datetime.datetime.now, nullable=False)

class AiNotification(AIBase):
    """孩子端 APP 内部通知板块与手机本地通知拉取状态表（14001 起步）。"""

    __tablename__ = "ai_notifications"
    __table_args__ = (
        Index("idx_ai_notif_user_read", "user_id", "is_read", "created_at"),
        {"sqlite_autoincrement": True},
    )

    id = Column(Integer, primary_key=True, index=True)
    user_id = Column(Integer, index=True, nullable=False)
    log_uuid = Column(String(64), index=True, nullable=False)
    feedback_id = Column(Integer, nullable=False)
    # 通知类型：diary_feedback（日记建议）| photo_play（看图互动完成）
    notif_type = Column(String(24), nullable=False, default="diary_feedback")
    attachment_uuid = Column(String(64), index=True, nullable=True)
    play_mode = Column(String(24), nullable=True)
    title = Column(String(128), nullable=False)
    preview_text = Column(String(255), nullable=False, default="")
    is_read = Column(Boolean, nullable=False, default=False)
    is_pushed = Column(Boolean, nullable=False, default=False)
    created_at = Column(DateTime, default=datetime.datetime.now, nullable=False)
    read_at = Column(DateTime, nullable=True)

class AiRunMetric(AIBase):
    """纯脱敏运维指标流水表（16001 起步），严禁存储任何日记正文或批改文本。"""

    __tablename__ = "ai_run_metrics"
    __table_args__ = (
        Index("idx_ai_metrics_type_created", "task_type", "created_at"),
        {"sqlite_autoincrement": True},
    )

    id = Column(Integer, primary_key=True, index=True)
    task_id = Column(Integer, nullable=True)
    user_id = Column(Integer, nullable=True)
    # 类型枚举：diary_analysis | material_search | photo_play | health_test | offline_sleep
    task_type = Column(String(32), nullable=False, default="diary_analysis")
    duration_ms = Column(Integer, nullable=False, default=0)
    prompt_tokens = Column(Integer, nullable=False, default=0)
    completion_tokens = Column(Integer, nullable=False, default=0)
    reasoning_tokens = Column(Integer, nullable=False, default=0)
    is_truncated = Column(Boolean, nullable=False, default=False)
    http_status = Column(Integer, nullable=False, default=0)
    success = Column(Boolean, nullable=False, default=False)
    error_category = Column(String(64), nullable=True)
    # 纯脱敏归因扩展列（仅存模板 ID/名称、模型名、温度、结束原因与长度，严禁存任何正文）
    template_id = Column(Integer, nullable=True)
    template_name = Column(String(48), nullable=True)
    model_name = Column(String(128), nullable=True)
    temperature = Column(Float, nullable=True)
    finish_reason = Column(String(32), nullable=True)
    content_len = Column(Integer, nullable=True)
    created_at = Column(DateTime, default=datetime.datetime.now, nullable=False)

class AiPhotoPlay(AIBase):
    """单图按需多花样看图互动缓存表（17001 起步），按 (user_id, attachment_uuid, play_mode) 唯一缓存。"""

    __tablename__ = "ai_photo_plays"
    __table_args__ = (
        UniqueConstraint("user_id", "attachment_uuid", "play_mode", name="uq_ai_photo_play_user_att_mode"),
        Index("idx_ai_photo_plays_log", "log_uuid"),
        Index("idx_ai_photo_plays_att", "attachment_uuid"),
        {"sqlite_autoincrement": True},
    )

    id = Column(Integer, primary_key=True, index=True)
    user_id = Column(Integer, index=True, nullable=False)
    log_uuid = Column(String(64), index=True, nullable=False)
    attachment_uuid = Column(String(64), index=True, nullable=False)
    # 玩法枚举：voice | detective | encyclopedia | mini_story
    play_mode = Column(String(24), nullable=False, default="voice")
    lens_label = Column(String(32), nullable=False, default="")
    headline = Column(String(64), nullable=False, default="")
    content_text = Column(Text, nullable=False, default="")
    extra_json = Column(Text, nullable=False, default="{}")
    companion_name_snapshot = Column(String(32), nullable=False, default="小恐龙")
    # 实际生效/随机抽中的文学风格模板快照（含一句话文学特色，永久留痕）
    template_id = Column(Integer, nullable=True)
    template_name_snapshot = Column(String(48), nullable=False, default="")
    template_badge_snapshot = Column(String(32), nullable=False, default="")
    template_intro_snapshot = Column(String(160), nullable=False, default="")
    # 单图单花样独立风格偏好（默认 random；与日记级 child_last_template_* 彻底解耦）
    preferred_template_mode = Column(String(16), nullable=False, default="random")
    preferred_template_id = Column(Integer, nullable=True)
    created_at = Column(DateTime, default=datetime.datetime.now, nullable=False)
    updated_at = Column(
        DateTime,
        default=datetime.datetime.now,
        onupdate=datetime.datetime.now,
        nullable=False,
    )

class AiPromptTemplate(AIBase):
    """中外文学名家与伙伴风格模板表（18001 起步，独立数字主键）。"""

    __tablename__ = "ai_prompt_templates"
    __table_args__ = (
        Index("idx_ai_prompt_tpl_enabled_sort", "is_enabled", "sort_order"),
        {"sqlite_autoincrement": True},
    )

    id = Column(Integer, primary_key=True, index=True)
    template_key = Column(String(48), unique=True, index=True, nullable=False)
    name = Column(String(48), nullable=False)
    badge_emoji = Column(String(16), nullable=False, default="🦕")
    badge_label = Column(String(24), nullable=False)
    category = Column(String(24), nullable=False, default="自定义")
    author_intro = Column(String(160), nullable=False, default="")
    core_persona = Column(Text, nullable=False, default="")
    diary_style_rule = Column(Text, nullable=False, default="")
    photo_style_rule = Column(Text, nullable=False, default="")
    comfort_guardrail = Column(Text, nullable=False, default="")
    sample_preview = Column(Text, nullable=False, default="")
    avoid_words = Column(String(255), nullable=False, default="")
    temp_diary = Column(Float, nullable=False, default=0.35)
    temp_photo = Column(Float, nullable=False, default=0.35)
    temp_photo_refresh = Column(Float, nullable=False, default=0.50)
    is_builtin = Column(Boolean, nullable=False, default=False)
    is_enabled = Column(Boolean, nullable=False, default=True)
    sort_order = Column(Integer, nullable=False, default=100)
    # 上次由内置 TOML 同步的规格指纹（SHA-256 前 32 位），用于无损自动升级未定制的内置模板
    builtin_spec_hash = Column(String(64), nullable=False, default="")
    created_at = Column(DateTime, default=datetime.datetime.now, nullable=False)
    updated_at = Column(
        DateTime,
        default=datetime.datetime.now,
        onupdate=datetime.datetime.now,
        nullable=False,
    )

class AiPromptOverride(AIBase):
    """基础提示词在线覆盖表（19001 起步，L3 最高优先级，保存即热生效）。"""

    __tablename__ = "ai_prompt_overrides"
    __table_args__ = ({"sqlite_autoincrement": True},)

    id = Column(Integer, primary_key=True, index=True)
    prompt_key = Column(String(64), unique=True, index=True, nullable=False)
    override_content = Column(Text, nullable=False, default="")
    temperature_override = Column(Float, nullable=True)
    updated_at = Column(
        DateTime,
        default=datetime.datetime.now,
        onupdate=datetime.datetime.now,
        nullable=False,
    )


class AiPhotoPlayTask(AIBase):
    """单图看图互动独立异步任务队列（20001 起步，与 ai_tasks 物理隔离）。"""

    __tablename__ = "ai_photo_play_tasks"
    __table_args__ = (
        Index("idx_ai_photo_tasks_status_next", "status", "next_run_at"),
        Index("idx_ai_photo_tasks_status_prio_next", "status", "priority", "next_run_at"),
        Index("idx_ai_photo_tasks_user_status_log", "user_id", "status", "log_uuid"),
        Index("idx_ai_photo_tasks_att_mode_status", "attachment_uuid", "play_mode", "status"),
        {"sqlite_autoincrement": True},
    )

    id = Column(Integer, primary_key=True, index=True)
    user_id = Column(Integer, index=True, nullable=False)
    log_uuid = Column(String(64), index=True, nullable=False)
    attachment_uuid = Column(String(64), index=True, nullable=False)
    play_mode = Column(String(24), nullable=False, default="voice")
    # 来源枚举：child_manual(200) | auto_diary(60) | admin_backfill(5)
    source = Column(String(24), nullable=False, default="child_manual")
    priority = Column(Integer, nullable=False, default=200)
    force_refresh = Column(Boolean, nullable=False, default=False)
    requested_template_mode = Column(String(16), nullable=False, default="random")
    requested_template_id = Column(Integer, nullable=True)
    failed_template_ids = Column(Text, nullable=True)
    # 状态枚举：pending | running | sleeping | completed | unreadable | failed | cancelled
    status = Column(String(24), nullable=False, default="pending")
    result_message = Column(Text, nullable=True)
    retry_count = Column(Integer, nullable=False, default=0)
    max_retries = Column(Integer, nullable=False, default=2)
    next_run_at = Column(DateTime, nullable=True)
    created_at = Column(DateTime, default=datetime.datetime.now, nullable=False)
    started_at = Column(DateTime, nullable=True)
    finished_at = Column(DateTime, nullable=True)

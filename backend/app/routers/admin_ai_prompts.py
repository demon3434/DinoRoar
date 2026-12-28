"""
Web Admin「📝 提示词与模板」工坊路由。
全路由强制 Depends(get_current_admin) 鉴权，严禁普通孩子账号访问内部提示词正文。
"""

from fastapi import APIRouter, Depends, HTTPException
from sqlalchemy.orm import Session

from ..ai_database import get_ai_db
from ..auth import get_current_admin
from ..models import User
from ..models_ai import AiPromptTemplate
from ..schemas.ai_prompts import (
    AiBasePromptItemDto,
    AiBasePromptListResponse,
    AiBasePromptUpdateRequest,
    AiPromptTemplateCloneRequest,
    AiPromptTemplateCreateRequest,
    AiPromptTemplateDeleteResponse,
    AiPromptTemplateDto,
    AiPromptTemplateUpdateRequest,
)
from ..services.ai.prompt_registry import (
    PromptValidationError,
    ResolvedPrompt,
    delete_prompt_override,
    get_category_meta,
    list_all_prompts,
    save_prompt_override,
)
from ..services.ai.prompt_template_service import (
    clone_template,
    create_custom_template,
    delete_custom_template,
    format_template_badge,
    list_all_templates,
    reset_builtin_template,
    update_template,
)

router = APIRouter(prefix="/api/admin/ai", tags=["Admin AI Prompts"])


def _serialize_prompt(item: ResolvedPrompt) -> AiBasePromptItemDto:
    return AiBasePromptItemDto(
        prompt_key=item.prompt_key,
        title=item.title,
        used_in=item.used_in,
        required_placeholders=list(item.required_placeholders),
        editable=item.editable,
        source=item.source,  # type: ignore[arg-type]
        content=item.content,
        default_content=item.default_content,
        default_temperature=item.default_temperature,
        temperature=item.temperature,
    )


def _serialize_template(tpl: AiPromptTemplate) -> AiPromptTemplateDto:
    cmeta = get_category_meta(tpl.category)
    return AiPromptTemplateDto(
        id=int(tpl.id),
        template_key=tpl.template_key,
        name=tpl.name,
        badge_emoji=tpl.badge_emoji,
        badge_label=tpl.badge_label,
        badge_display=format_template_badge(tpl),
        category=tpl.category,
        category_icon=cmeta["icon"],
        category_desc=cmeta["description"],
        author_intro=tpl.author_intro or "",
        core_persona=tpl.core_persona or "",
        diary_style_rule=tpl.diary_style_rule or "",
        photo_style_rule=tpl.photo_style_rule or "",
        comfort_guardrail=tpl.comfort_guardrail or "",
        sample_preview=tpl.sample_preview or "",
        avoid_words=tpl.avoid_words or "",
        temp_diary=float(tpl.temp_diary),
        temp_photo=float(tpl.temp_photo),
        temp_photo_refresh=float(tpl.temp_photo_refresh),
        is_builtin=bool(tpl.is_builtin),
        is_enabled=bool(tpl.is_enabled),
        sort_order=int(tpl.sort_order),
        created_at=tpl.created_at.strftime("%Y-%m-%d %H:%M:%S") if tpl.created_at else "",
        updated_at=tpl.updated_at.strftime("%Y-%m-%d %H:%M:%S") if tpl.updated_at else "",
    )


@router.get("/prompts", response_model=AiBasePromptListResponse)
def get_admin_base_prompts(
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """列出全部基础提示词及其使用位置（used_in）、生效来源与必需占位符。"""
    return AiBasePromptListResponse(items=[_serialize_prompt(p) for p in list_all_prompts(ai_db)])


@router.put("/prompts/{prompt_key}", response_model=AiBasePromptItemDto)
def put_admin_base_prompt(
    prompt_key: str,
    payload: AiBasePromptUpdateRequest,
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """校验占位符后写入 DB 覆盖层，免重启热生效。"""
    try:
        updated = save_prompt_override(
            ai_db=ai_db,
            prompt_key=prompt_key,
            content=payload.content,
            temperature_override=payload.temperature_override,
        )
    except KeyError as err:
        raise HTTPException(status_code=404, detail=str(err)) from err
    except PromptValidationError as err:
        raise HTTPException(status_code=400, detail=str(err)) from err
    return _serialize_prompt(updated)


@router.delete("/prompts/{prompt_key}", response_model=AiBasePromptItemDto)
def delete_admin_base_prompt(
    prompt_key: str,
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """清空指定基础提示词的 DB 覆盖，恢复至文件覆盖层或内置默认。"""
    try:
        restored = delete_prompt_override(ai_db=ai_db, prompt_key=prompt_key)
    except KeyError as err:
        raise HTTPException(status_code=404, detail=str(err)) from err
    return _serialize_prompt(restored)


@router.get("/templates", response_model=list[AiPromptTemplateDto])
def get_admin_templates(
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """获取全部内置与自定义文学风格模板。"""
    return [_serialize_template(t) for t in list_all_templates(ai_db)]


@router.post("/templates", response_model=AiPromptTemplateDto)
def post_admin_template(
    payload: AiPromptTemplateCreateRequest,
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """新建自定义作家/伙伴风格模板（分配 18001+ 自增主键）。"""
    tpl = create_custom_template(ai_db, payload.model_dump())
    return _serialize_template(tpl)


@router.put("/templates/{template_id}", response_model=AiPromptTemplateDto)
def put_admin_template(
    template_id: int,
    payload: AiPromptTemplateUpdateRequest,
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """编辑风格模板或切换启停状态。"""
    tpl = update_template(ai_db, template_id, payload.model_dump(exclude_unset=True))
    return _serialize_template(tpl)


@router.post("/templates/{template_id}/clone", response_model=AiPromptTemplateDto)
def post_admin_template_clone(
    template_id: int,
    payload: AiPromptTemplateCloneRequest = AiPromptTemplateCloneRequest(),
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """克隆任意模板生成新的自定义模板副本。"""
    tpl = clone_template(ai_db, template_id, new_name=payload.new_name)
    return _serialize_template(tpl)


@router.post("/templates/{template_id}/reset", response_model=AiPromptTemplateDto)
def post_admin_template_reset(
    template_id: int,
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """将内置模板一键恢复为 TOML 出厂默认内容。"""
    tpl = reset_builtin_template(ai_db, template_id)
    return _serialize_template(tpl)


@router.delete("/templates/{template_id}", response_model=AiPromptTemplateDeleteResponse)
def delete_admin_template(
    template_id: int,
    admin: User = Depends(get_current_admin),
    ai_db: Session = Depends(get_ai_db),
):
    """删除自定义模板并自动清理全局默认/家长覆盖/孩子记忆中的引用。"""
    res = delete_custom_template(ai_db, template_id)
    return AiPromptTemplateDeleteResponse(**res)


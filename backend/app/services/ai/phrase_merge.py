"""
好词好句防重跑智能合并写入工具（自 phrase_service.py 拆出以严守 500 行上限）：
- 既有已收藏词句 100% 保留（新结果命中同句则原地继承星标与时间不重复）；
- 既有已移除词句维持软隐藏哨兵，新结果命中同句时跳过不复现；
- 仅删除既未收藏也未隐藏的旧普通词句。
"""

import datetime
from typing import Dict, List, Sequence

from sqlalchemy.orm import Session

from ...models_ai import AiGoldenPhrase
from .phrase_taxonomy import normalize_phrase_key


def refresh_diary_golden_phrases(
    ai_db: Session,
    user_id: int,
    log_uuid: str,
    golden_phrases: Sequence[Dict[str, str]],
    now: datetime.datetime,
) -> None:
    """按归一化文本键智能合并刷新单篇日记对应的好词好句集合。"""
    existing_rows = (
        ai_db.query(AiGoldenPhrase)
        .filter(AiGoldenPhrase.log_uuid == log_uuid)
        .all()
    )
    fav_by_key: Dict[str, AiGoldenPhrase] = {}
    hidden_keys: set[str] = set()
    removable_rows: List[AiGoldenPhrase] = []
    for row in existing_rows:
        key = normalize_phrase_key(row.phrase)
        if row.is_hidden:
            hidden_keys.add(key)
        elif row.is_favorite:
            if key not in fav_by_key:
                fav_by_key[key] = row
        else:
            removable_rows.append(row)

    for old_row in removable_rows:
        ai_db.delete(old_row)

    seen_new: set[str] = set()
    for gp in golden_phrases:
        raw_phrase = (gp.get("phrase") or "").strip()
        if not raw_phrase:
            continue
        key = normalize_phrase_key(raw_phrase)
        if not key or key in seen_new or key in hidden_keys:
            continue
        seen_new.add(key)

        fav_row = fav_by_key.get(key)
        if fav_row is not None:
            fav_row.category = gp.get("category") or fav_row.category
            fav_row.source_type = gp.get("source_type") or fav_row.source_type
            fav_row.explanation = gp.get("explanation") or fav_row.explanation
            ai_db.add(fav_row)
            continue

        ai_db.add(
            AiGoldenPhrase(
                user_id=user_id,
                log_uuid=log_uuid,
                phrase=raw_phrase,
                category=gp.get("category") or "表达润色",
                source_type=gp.get("source_type") or "companion_suggested",
                explanation=gp.get("explanation") or "",
                is_favorite=False,
                favorited_at=None,
                is_hidden=False,
                created_at=now,
            )
        )


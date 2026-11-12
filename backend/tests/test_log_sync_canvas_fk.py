import os
import sys
import datetime
import pytest
from sqlalchemy import create_engine, event
from sqlalchemy.orm import sessionmaker

# 确保 backend 路径在 sys.path 中
sys.path.insert(0, os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))

from app import models, schemas
from app.database import Base
from app.services.system_init import seed_energy_and_checkin_defaults
from app.services.log_service import sync_logs_service


@pytest.fixture
def fk_test_db():
    """
    构造开启 SQLite 外键约束检查（PRAGMA foreign_keys=ON）的测试数据库会话
    """
    engine = create_engine("sqlite:///:memory:")

    @event.listens_for(engine, "connect")
    def set_sqlite_pragmas(dbapi_connection, connection_record):
        cursor = dbapi_connection.cursor()
        cursor.execute("PRAGMA foreign_keys=ON")
        cursor.close()

    TestingSessionLocal = sessionmaker(autocommit=False, autoflush=False, bind=engine)
    Base.metadata.create_all(bind=engine)
    db = TestingSessionLocal()

    seed_energy_and_checkin_defaults(db)
    dino = models.DinoConfig(
        id=1,
        legacy_key="triceratops",
        name="快乐三角龙",
        mood_label="快乐",
        image_url="/static/images/dinosaurs/triceratops.png",
        is_active=True,
    )
    user = models.User(
        id=2,
        username="test_user",
        hashed_password="fake",
        egg_energy=100,
    )
    series = models.CanvasSeries(id=2, name="测试系列")
    db.add_all([dino, user, series])
    db.flush()

    cset = models.CanvasSet(id=3051, series_id=2, name="鬼阴山")
    db.add(cset)
    db.flush()

    cinst = models.CanvasInstance(
        id=4201,
        canvas_set_id=3051,
        aspect_ratio="16:9",
        image_url="/static/uploads/canvases/series_2/canvas_3051_16_9.jpg",
        width=1440,
        height=810,
    )
    cat = models.PersonCategory(
        user_id=2,
        uuid="cat-uuid-001",
        name="家人",
        sort_order=1,
    )
    db.add_all([cinst, cat])
    db.flush()

    person = models.Person(
        user_id=2,
        uuid="person-uuid-001",
        name="测试人物",
        abbreviation="CS",
        relationship="家人",
        category_uuid="cat-uuid-001",
    )
    db.add(person)
    db.commit()

    yield db
    db.close()


def test_sync_new_log_with_persons_and_canvas_respects_fk_order(fk_test_db):
    """
    回归测试：开启外键约束时，同步携带关联人物（person_uuids）与背景画布（canvas_instance_id）的新日记，
    必须先插入 logs 主记录再插入 log_canvases，不能触发 FOREIGN KEY constraint failed
    """
    user = fk_test_db.query(models.User).filter(models.User.id == 2).first()
    log_data = schemas.LogCreate(
        uuid="0e986683-c770-4156-8ea7-cca78e21e644",
        title="带人物和画布的日记",
        incident_date=datetime.datetime.now(),
        mood_dino_id=1,
        content="测试正文",
        own_thoughts="测试感想",
        updated_at=datetime.datetime.now(),
        person_uuids=["person-uuid-001"],
        canvas_instance_id=4201,
        canvas_aspect_ratio="16:9",
    )

    synced_logs = sync_logs_service(fk_test_db, user, schemas.LogSyncPayload(logs=[log_data]))
    assert len(synced_logs) == 1
    assert synced_logs[0].uuid == "0e986683-c770-4156-8ea7-cca78e21e644"
    assert synced_logs[0].canvas_instance_id == 4201
    assert synced_logs[0].canvas_aspect_ratio == "16:9"
    assert synced_logs[0].person_uuids == ["person-uuid-001"]


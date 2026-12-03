## Context

为配合 Android 客户端实现贴纸资产与蛋能量的云端漫游，需要在服务端扩展用户数据持久化能力并提供相应的获取与覆盖同步 API。

---

## Goals / Non-Goals

**Goals:**
- 在数据库 `User` 模型中增加 `sticker_inventory` (String) 与 `egg_energy` (Integer) 的列定义。
- 编写 API Schema 以接收客户端上传的库存串和能量，验证入参有效性。
- 提供仅对已认证登录用户可用的 REST 接口。
- 为已有历史账户和新账户提供可靠的数据库默认初始化值。

**Non-Goals:**
- 不涉及后台管理系统的贴纸核销或明细审计，只保留最新的当前余额快照。

---

## Decisions

### 决策 1：数据库模型字段定义与已有账号迁移
- **设计**：在 [models.py](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/models.py) 的 `User` 类中，增加如下定义：
  ```python
  sticker_inventory = Column(String, default="T-Rex_proud:3,Triceratops:3,Pterodactyl_happy:3", nullable=False)
  egg_energy = Column(Integer, default=0, nullable=False)
  ```
- **理由**：通过内置在用户主体表中，能够伴随 Token 登录认证直接获取或改写，避免了多余的 Join 关联查询，性能最佳。

### 决策 2：API 验证 Schema 设计
- 在 [schemas.py](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/schemas.py) 中，使用 Pydantic 定义请求体与响应结果：
  ```python
  from pydantic import BaseModel, Field

  class StickerSyncPayload(BaseModel):
      sticker_inventory: str = Field(..., description="本地贴纸库存数据串")
      egg_energy: int = Field(..., ge=0, description="本地已累积蛋能量")

  class StickerInventoryResponse(BaseModel):
      sticker_inventory: str
      egg_energy: int
  ```

### 决策 3：单一职责解耦路由与服务
根据 `RULE[AGENTS.md]` 的规定，路由模块仅处理网络层的入参验证及响应，业务存取和事务下沉至服务层：
- **路由层**：在 `backend/app/routers/stickers.py` 中定义 GET 和 POST 路由，依赖 `get_current_user` 进行鉴权拦截。
- **服务层**：调用专门的服务方法将修改 commit 进数据库中：
  ```python
  # router 接收并分发给 service
  @router.post("/inventory", response_model=schemas.StickerInventoryResponse)
  def sync_inventory(payload: schemas.StickerSyncPayload, db: Session = Depends(get_db), current_user: models.User = Depends(get_current_active_user)):
      return services.stickers.update_user_inventory(db, user_id=current_user.id, payload=payload)
  ```
- **注册挂载**：在 `backend/app/main.py` 中引入并挂载 `stickers.router`。

---

## Risks / Trade-offs

- **[Risk] 旧用户的空值（Null）报错**：数据库已有数据如果默认为 Null 会导致读取异常。
  - *Mitigation*：在迁移或启动时，使用 SQLAlchemy 执行一轮升级，确保所有已有行将 null 值强行更新为对应的默认初始值。

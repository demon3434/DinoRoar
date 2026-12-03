## Why

为实现客户端贴纸库存与蛋能量数据的多端漫游和跨设备持久化备份，需要在服务端建立资产的存储库并公开相应的资产获取与同步 API。

## What Changes

- **用户模型扩展**：在服务端的 `User` 数据库模型中新增 `sticker_inventory` 与 `egg_energy` 字段以持久化存储用户的贴纸和能量进度。
- **新增同步 API 路由**：
  - `GET /api/stickers/inventory`：供客户端获取当前登录账户的贴纸与能量进度。
  - `POST /api/stickers/inventory`：供客户端同步/上传最新的本地贴纸库存与能量数据，覆盖服务端记录。

## Capabilities

### Modified Capabilities

- `dino-backend`: 服务端能力修改，增设对用户贴纸库存与蛋能量的游戏资产数据存取与同步 API。

## Impact

- 影响后端服务端的 `backend/app/models.py`（用户模型）、`backend/app/schemas.py`（API 请求与响应结构）以及 `backend/app/main.py`（挂载新路由模块）。
- 在 `backend/app/routers/` 目录下新增 `stickers.py` 专用于处理贴纸与能量同步请求。

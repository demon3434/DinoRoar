## 1. 数据库模型及 API Schema 扩展

- [x] 1.1 修改 [models.py](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/models.py) 中的 `User` 模型，增加 `sticker_inventory` 与 `egg_energy` 列并配置相应的默认值。
- [x] 1.2 在 [schemas.py](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/schemas.py) 中，定义输入校验类 `StickerSyncPayload` 与响应类 `StickerInventoryResponse`。

## 2. 同步逻辑路由与服务开发

- [x] 2.1 创建服务层子模块 `backend/app/services/stickers.py` 并编写数据库读写与更新函数，封装底层事务。
- [x] 2.2 创建路由模块 `backend/app/routers/stickers.py`，定义 `GET /api/stickers/inventory` 与 `POST /api/stickers/inventory` 接口并进行鉴权拦截。
- [x] 2.3 在 [main.py](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/main.py) 中挂载新编写的贴纸路由模块。

## 3. 数据迁移与功能验证测试

- [x] 3.1 编写一次性初始化数据库升级脚本（或在 `main` 启动初始化中实现），对 users 数据库中原本存在的历史用户进行数据清洗，将空字段更新为默认初始值，防 Null 异常。
- [x] 3.2 启动服务端并使用测试账号，通过 `GET /api/stickers/inventory` 进行拉取测试，验证返回的 JSON 默认值正确。
- [x] 3.3 通过 `POST /api/stickers/inventory` 接口，使用合法和非法的 payload 发起推送，验证入参校验拦截及更新后数据库持久化结果。

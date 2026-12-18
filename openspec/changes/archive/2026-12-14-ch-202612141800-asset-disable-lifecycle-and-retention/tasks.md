## 1. 服务端统一商品联动与兑换防线

- [x] 1.1 在 `backend/app/services/shop/items.py` 中新增有效态计算、系列 `ShopItem` 联动同步（不误复活单停用项）与 `is_sticker_purchasable` / `is_canvas_set_purchasable` 校验，并强化 `list_shop_items` 与 `exchange_shop_items` 的父系列+子资产双重拦截；在 `backend/app/services/shop/migration.py` 中校准存量 `ShopItem.is_active`（通过后续后端单测验证）
- [x] 1.2 在 `backend/app/schemas/assets.py` 与 `__init__.py` 新增导出 `StickerToggleActiveRequest` 与 `StickerRenderItemResponse`；在 `services/stickers/inventory.py` 补全 `parse_owned_sticker_ids` 并修复 `get_user_inventory` 校验父系列启用态（通过后端单测验证）
- [x] 1.3 改造 `services/stickers/{crud,import_export,__init__}.py` 与 `routers/{stickers,admin_stickers}.py`：实现 `/api/stickers/config` 默认仅返在售及 `include_owned_inactive=true` 策略 B、新增 `GET /api/stickers/render-map`、新增单贴纸启停接口 `POST /api/stickers/admin/stickers/{sticker_id}/toggle-active`、强化 `/stickers/exchange` 校验并控制 `admin_stickers.py` ≤ 470 行（通过后端单测验证）
- [x] 1.4 改造 `services/canvases_service.py`、`services/canvases/import_export.py`、`routers/{canvases,admin_canvases,admin_users}.py` 与 `services/{system_init,log_service,shop/promotions,admin_dashboard_service}.py`：实现画布策略 B 查询与 `3001` 去硬编码、系列/套件启停及编辑不误上架 `ShopItem`、`sync_logs_service` 清洗 `canvas_instance_id <= 0`、促销横幅跳过停用系列、看板准确统计（通过后端单测验证）

## 2. Vue 3 管理端与孩子端 Web 改造

- [x] 2.1 修改 `frontend/src/views/canvases/components/CanvasSetDetailCard.vue` 替换 `⏸️/▶️` 为禁止符号 `🚫` + 绿色恢复 SVG 图标与停用角标；修改 `StickerListView.vue`、`StickerDetailModal.vue` 与 `assets-manager.css` 补全单贴纸启停开关、禁止符号交互与 `3D恐龙` 内置贴纸防误删锁定（通过 `npm run build` 验证）
- [x] 2.2 修改 `backend/app/static/js/{stickers,canvases,diary,diary_detail}.js`：商城过滤停用与 0 实例套件、去除 `3001` 硬编码、日记列表/详情改用 `/api/stickers/render-map`、修复详情页纯画布零贴纸展示，并执行 `npm run build` 产出 `static/dist/`（通过页面构建与逻辑核查验证）

## 3. Android 客户端架构重构与版本升级

- [x] 3.1 更新 `network/DinoApiService.kt` 新增 `StickerRenderItemDto`、`getStickerRenderMap()` 及 `include_owned_inactive` 参数并确保文件 ≤ 500 行；升级 `DinoDatabase.kt` 至 v18（新增 `MIGRATION_17_18`）、`Entities.kt`（`LogCanvasEntity.canvasImageUrl`）、`Daos.kt` 与 `DatabaseModule.kt`（通过 Gradle 编译与单测验证）
- [x] 3.2 改造 `DiaryLogSyncer.kt`（持久化 `canvasImageUrl` 并移除 `resolveCanvasInstanceUpsert` 伪造 `3001` 补丁）、`DiarySaveUseCase.kt`、`LogCreateViewModel.kt`、`LogDetailViewModel.kt`、`CanvasRepository.kt`、`StickerRepository.kt` 与 `StickerAssetSyncer.kt`（通过 `SyncPipelineAndReactiveCacheTest` 验证）
- [x] 3.3 新增 `AssetRetentionFilter.kt` 纯函数并更新 `StickerExchangeActivity.kt`、`StickerPickerActivity.kt`、`StickerPickerComponents.kt`、`CanvasExchangeScreen.kt`、`CanvasPickerActivity.kt`、`CanvasPickerComponents.kt`、`LogCreateUiContracts.kt`，实现纯正策略 B 已购保权（含 `3001`）、移除/未选不覆写 `0` 脏值，并升级 `android/app/build.gradle.kts` 至 `versionCode = 30` / `versionName = "1.3.0"`（通过 `AssetDisableRetentionPolicyTest` 验证）

## 4. 文档、全栈测试、部署 186 与 Android Release 出包

- [x] 4.1 撰写中文对接文档 `docs/android/DinoRoar_已停用贴纸画布全生命周期与已购保权开发对接文档.md` 并同步更新 `docs/reusable_modules_guide.md`
- [x] 4.2 编写 `backend/tests/test_asset_disable_lifecycle.py`、更新 `SyncPipelineAndReactiveCacheTest.kt` 并新增 `AssetDisableRetentionPolicyTest.kt`，运行后端 `pytest`、前端 `npm run build`、Android `testDebugUnitTest` 与三端 500 行上限扫描（确认 100% 通过）
- [x] 4.3 运行 `.\venv\Scripts\python.exe deploy_186.py` 部署至 186 测试服并校验接口可用；运行 `cmd /c "scripts\build_apk.bat release"` 生成签名的 `v1.3.0` Release APK 并核验产物存在


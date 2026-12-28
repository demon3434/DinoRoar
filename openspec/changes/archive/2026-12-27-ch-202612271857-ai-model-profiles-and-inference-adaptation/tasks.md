# 实施任务清单

- [x] 1. 扩展 `models_ai.py` 与 `ai_database.py` 幂等迁移（`active_profile_key`、`thinking_mode`、`use_json_format`、`temperature_min`、`extra_body_json`）
- [x] 2. 新增 `services/ai/gateway_options.py`，改造 `gateway.py`、`analyzer.py`、`photo_play_service.py`、`material_search.py` 与 `worker.py` 支持推理适配与 `llama-server` 503 兼容及脱敏格式诊断
- [x] 3. 新增 `schemas/ai_model_profiles.py` 并更新 `schemas/ai.py` 与 `schemas/__init__.py`
- [x] 4. 更新 `services/ai/config_service.py`，新增 `services/ai/model_profile_service.py` 与 `routers/admin_ai_profiles.py` 并在 `main.py` 注册
- [x] 5. 新增前端 `api/aiModelProfiles.ts`、`AiModelProfileSaveModal.vue`、`AiModelProfilesCard.vue`、`AiInferenceAdaptFields.vue`，更新 `api/aiAdmin.ts`、`AiConnectionCard.vue` 与 `AiAssistantView.vue`
- [x] 6. 同步更新 `docs/reusable_modules_guide.md`
- [x] 7. 新增 `backend/tests/test_ai_model_profiles.py` 并跑通全部 AI 后端测试、前端构建、500 行上限门禁、OpenSpec 校验与 186 测试服部署验收


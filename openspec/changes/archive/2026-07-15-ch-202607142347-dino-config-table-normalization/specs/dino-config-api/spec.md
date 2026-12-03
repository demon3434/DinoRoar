# dino-config-api Specification

## ADDED Requirements

### Requirement: 恐龙配置查询 API
FastAPI 服务端必须（MUST）公开 `GET /api/dino/config` 接口，并以 `sort_order` 升序返回所有 `is_active=True` 的恐龙配置列表。

#### Scenario: 成功获取恐龙配置列表
- **WHEN** 客户端以有效 token 发送 GET 请求到 `/api/dino/config` 时
- **THEN** 服务端返回 200 响应，且 JSON 数组中包含 11 种恐龙的完整配置（id, legacy_key, name, mood_label, mood_tip, image_url, mood_score, sort_order）

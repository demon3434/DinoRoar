## ADDED Requirements

### Requirement: 模型模板全生命周期编辑、重命名、克隆与草稿隔离试连接口
管理端模型模板管理接口 `/api/admin/ai/model-profiles*` MUST 全部强制管理员鉴权（非管理员返回 `401`/`403`），严禁在任何列表、编辑、差异或导出响应中下发明文 API Key。系统 MUST 在既有列表/创建/激活/试连/删除接口基础上补齐以下全生命周期能力：
1. **编辑与安全重命名（`PUT /api/admin/ai/model-profiles/{profile_key}`）**：允许直接编辑任意已激活或未激活模板的全部 16 项模型参数与名称备注（`base_url`、`api_key`、`model_name`、`image_analysis_enabled`、`max_vision_images`、`max_tokens`、`request_timeout_seconds`、`max_concurrency`、`normal_cooldown_seconds`、`backfill_cooldown_seconds`、`offline_probe_interval_seconds`、`thinking_mode`、`use_json_format`、`temperature_min`、`extra_body` 及 `profile_name`/`description`）；支持显式 `clear_api_key` 清空模板密钥；支持可选 `new_profile_key` 安全重命名（校验合法路径字符，若目标已存在则返回 `409 Conflict`；若重命名的恰好是当前激活模板，则同步更新运行态 `active_profile_key`）；支持可选 `apply_immediately` 在写盘成功后原子加载至当前运行态并唤醒调度器。
2. **服务端安全克隆与保存即启用（`POST /api/admin/ai/model-profiles`）**：新建模板时支持传入 `copy_api_key_from` 由服务端直接读取来源模板的真实密钥并写入新模板文件（前端全程不接触明文）；未传 `api_key` 且未传 `copy_api_key_from` 时支持按 `inherit_current_api_key` 控制是否继承线上密钥；支持 `apply_immediately` 在保存成功后直接切换生效。
3. **未保存草稿隔离试连（`POST /api/admin/ai/model-profiles/test-draft`）**：支持使用编辑器内尚未落盘的草稿参数执行 `/health` 探活与最小对话自检；密钥解析规则为：草稿输入了非空新 `api_key` 时优先使用新密钥，勾选 `clear_api_key` 时使用空密钥，留空且提供 `source_profile_key` 时仅回退读取该来源模板自身密钥（**严禁**借用当前线上其他模型的 API Key），均未提供时按空密钥执行探测。
4. **字段级脱敏差异对比（`GET /api/admin/ai/model-profiles`）与默认排序**：响应体 MUST 返回 `active_profile_diff` 数组，逐项列出当前运行态与已激活模板文件之间存在差异的字段（`field`、`label`、`profile_value`、`runtime_value`）；API Key 字段发生差异时 MUST 仅返回脱敏掩码或「已配置/未配置」摘要，严禁暴露明文密钥。返回列表 MUST 固定按 **`is_active=true` → `pinned=true` → `updated_at` 倒序** 排序（损坏文件置尾）。
5. **常用置顶与短标签管理元数据（向后兼容零 DB 变更）**：`AiModelProfileDto`、`POST`、`PUT` MUST 支持可选管理元数据 `pinned: boolean`（默认 `false`）与 `tags: string[]`（默认 `[]`，上限 8 项且每项 `≤ 16` 字符）；新增 `PATCH /api/admin/ai/model-profiles/{profile_key}/pin` 仅切换 `pinned` 状态（严禁覆盖密钥或改动运行态）。`pinned` 与 `tags` 仅用于管理端定位、排序与筛选，MUST NOT 计入 `active_profile_modified` 或 `active_profile_diff` 运行态漂移比对。

#### Scenario: 直接编辑未激活模板并重命名且不影响线上服务
- **WHEN** 管理员向 `PUT /api/admin/ai/model-profiles/old-name` 提交新 `new_profile_key = "new-name"`、`thinking_mode = "low"`、`max_tokens = 12288`、`apply_immediately = false` 且 `api_key` 留空时
- **THEN** 后端 SHALL 将原模板密钥完整保留并原子写入 `new-name.json`、删除 `old-name.json`、响应仅含脱敏掩码；当前线上运行态配置与 `active_profile_key` SHALL 保持不变。若 `new-name.json` 已存在则 SHALL 返回 `409 Conflict` 且不破坏原文件。

#### Scenario: 重命名当前激活模板同步维护激活绑定
- **WHEN** 当前 `active_profile_key` 为 `alpha`，管理员调用 `PUT /api/admin/ai/model-profiles/alpha` 并将 `new_profile_key` 改为 `alpha-v2` 时
- **THEN** 后端 SHALL 在完成原子重命名后同步将 `dinoroar_ai.db` 中的 `active_profile_key` 更新为 `alpha-v2`，随后列表查询仍 SHALL 准确标记 `alpha-v2` 为当前生效且无误报丢失。

#### Scenario: 服务端安全克隆来源模板密钥（前端零接触明文）
- **WHEN** 管理员调用 `POST /api/admin/ai/model-profiles` 创建新模板并传入 `copy_api_key_from = "strata-stable"` 且不传明文 `api_key` 时
- **THEN** 后端 SHALL 在服务端读取 `strata-stable.json` 的真实 API Key 并写入新模板文件，接口响应中 SHALL 仅返回 `has_api_key = true` 与脱敏 `api_key_masked`，若来源模板不存在或损坏则 SHALL 返回 `404`/`400`。

#### Scenario: 编辑器草稿隔离试连绝不串用线上其他模型密钥
- **WHEN** 当前线上激活模型 A（带密钥 A），管理员在编辑未激活模型 B 的草稿时留空 `api_key` 并携带 `source_profile_key = "model-b"` 调用 `POST /api/admin/ai/model-profiles/test-draft`（或新建空白模板留空 `api_key` 且不传 `source_profile_key`）时
- **THEN** 带 `source_profile_key = "model-b"` 时后端 SHALL 仅使用模型 B 的密钥发起探测；空白草稿未传 `source_profile_key` 时后端 SHALL 使用空密钥发起探测，严禁误借线上模型 A 的密钥。

#### Scenario: 调度参数变更后返回精确的脱敏字段级差异
- **WHEN** 当前激活模板 `max_tokens = 8192`，管理员在运行态将 `max_tokens` 改为 `6144` 或替换线上 API Key 后调用 `GET /api/admin/ai/model-profiles` 时
- **THEN** 响应 SHALL 返回 `active_profile_modified = true` 且 `active_profile_diff` 精确包含 `max_tokens`（模板值 `8192` vs 运行态 `6144`）及/或 `api_key`（仅脱敏掩码差异），绝不包含任何明文密钥。

#### Scenario: 切换常用置顶或编辑标签不误报运行态漂移
- **WHEN** 管理员对当前已激活模板调用 `PATCH /api/admin/ai/model-profiles/{profile_key}/pin` 设置 `pinned = true`，或在编辑器中仅调整其 `tags` 时
- **THEN** 模板文件 SHALL 原子更新管理元数据且不改动密钥与运行态配置，随后 `GET /api/admin/ai/model-profiles` SHALL 返回 `active_profile_modified = false` 与空的 `active_profile_diff`，且未激活的 `pinned = true` 模板 SHALL 排在其余未激活模板之前。

#### Scenario: 非管理员越权调用新增模板接口被拒绝
- **WHEN** 普通孩子账号或未登录用户调用 `PUT /api/admin/ai/model-profiles/{profile_key}`、`PATCH /api/admin/ai/model-profiles/{profile_key}/pin` 或 `POST /api/admin/ai/model-profiles/test-draft` 时
- **THEN** 后端 SHALL 返回 `401 Unauthorized` 或 `403 Forbidden`，严禁泄露任何配置或执行探测。

### Requirement: 管理端「模型与连接」单源模板优先界面与全功能模板编辑器
管理端原「🔌 连接与密钥」Tab MUST 重构升级为 **「🔌 模型与连接」** 单源工作台，移除旧版上下堆叠的双表单与语义重叠保存按钮（废除「将当前配置存为模板 / 另存为模板 / 更新当前模板 / 仅保存当前运行配置」并排混乱布局），改为以下三层清晰结构并适配 20+ 模型快速定位，且所有弹层与确认交互 MUST 复用 `BaseModal.vue`、`showConfirm()` 与 `showToast()`（严禁原生 `window.alert/confirm/prompt`）：
1. **顶部全局服务与当前生效摘要栏**：左区仅包含与具体模型无关的全局业务项（「启用写作伙伴总开关」「写作伙伴展示名称」）及独立保存按钮；右区只读展示当前生效模型摘要（模板名/文件名、`Base URL`、`Model ID`、脱敏密钥、关键参数胶囊与主机在线态）、快捷操作（「试连」「编辑」；未绑定模板时提供「归档为模板」）以及**「⚡ 快速切换」可搜索下拉**（无需滚屏翻找下方列表，输入关键字筛选后选定并经 `showConfirm` 二次确认即可切换）；当 `active_profile_modified = true` 时，MUST 展开展示 `active_profile_diff` 字段级差异对比清单，并提供「⬆️ 同步写回模板」与「↩️ 按模板还原」一键操作。
2. **主体服务器模型模板库（默认紧凑清单 + 工具栏 + `⋯ 更多` 菜单）**：顶栏提供「🔄 刷新」「📥 导入 JSON」「➕ 新建模板」及 **`☰ 列表 / ⊞ 卡片` 视图切换**（**默认紧凑清单视图**，一屏可见 8~10 个模型，按「标识/星标 | 连接信息 | 关键能力 3 胶囊 | 操作区」列对齐）；单行筛选工具栏提供**即时搜索框**（匹配名称/文件名/Model ID/Base URL/备注/标签）、**快捷筛选胶囊**（`全部` / `⭐ 常用` / `📷 支持看图` / `📝 仅纯文本`）与**按 `Base URL` 自动提取主机筛选下拉**。每项提供 `⭐` 一键常用置顶与高频 3 动作（`⚡ 切换启用 / ✓ 生效中`、`✏️ 编辑`、`🔌 试连`），将低频的「📋 复制」「📤 导出（脱敏）」「↻ 重新加载」「🗑️ 删除」收进 **`⋯ 更多`** 浮层（支持点击外部与 `Escape` 关闭）；损坏 JSON 项保留错误提示并允许删除。
3. **统一全功能模板编辑器与脱敏导入导出**：新建、编辑（任意已激活或未激活模板）、复制、导入 JSON 与归档运行态统一复用同一编辑器弹窗，分 4 组完整呈现全部 16 项模型参数与管理元数据：① 模板标识（文件名含编辑态可选重命名、显示名称、备注、短标签 `tags` 与常用置顶 `pinned`）；② 连接与鉴权（Base URL、Model ID、API Key 留空保留/输入覆盖与独立「清空模板密钥」开关）；③ 视觉与推理适配（图片分析开关、单篇最多送图 `1~6` 张、`thinking_mode`、`use_json_format`、`temperature_min`、`extra_body` JSON 校验）；④ 输出预算与调度限流（`max_tokens`、`request_timeout_seconds`、`max_concurrency`、`normal_cooldown_seconds`、`backfill_cooldown_seconds`、`offline_probe_interval_seconds`）。编辑器内 MUST 提供「🔌 试连当前草稿」；底部操作按钮语义明确（编辑已激活模板：主按钮「💾 保存并立即生效」+ 次按钮「仅更新模板」；新建或编辑未激活模板：「💾 保存模板」+「保存并切换启用」）。导入 JSON 弹窗 MUST 支持本地 `.json` 文件选择或粘贴文本，校验解析后载入编辑器核对并允许试连后再保存；导出功能 MUST 生成 `api_key` 置空的脱敏 `.json` 文件下载。

#### Scenario: 管理员直接编辑未激活模板而无需先切换线上模型
- **WHEN** 当前激活模板为 `qwen38-zh-writing-8081`，管理员在 `strata-qwen4-35b-8080` 卡片上点击「✏️ 编辑」，修改备注、`max_tokens` 与 `thinking_mode` 并点击「💾 保存模板」时
- **THEN** 界面 SHALL 打开全功能模板编辑器并完整回填该未激活模板全部 16 项参数；点击「💾 保存模板」后仅更新 `strata-qwen4-35b-8080.json`，线上运行态仍维持 `qwen38-zh-writing-8081` 不受干扰。

#### Scenario: 管理员修改当前生效模板并一键保存生效
- **WHEN** 管理员在顶部生效摘要栏或当前生效模板卡片点击「✏️ 编辑」，调整 `temperature_min` 或 `request_timeout_seconds` 后点击主按钮「💾 保存并立即生效」时
- **THEN** 系统 SHALL 原子写回模板文件并同步刷新运行态配置、清空健康缓存并唤醒调度器，顶部摘要与差异状态即时更新为无漂移。

#### Scenario: 调度页调整参数后在模型页查看精确差异并一键同步或还原
- **WHEN** 管理员在「⚙️ 调度与补跑」页修改 `max_tokens` 或冷却间隔并保存，随后切回「🔌 模型与连接」Tab 时
- **THEN** 顶部生效摘要栏 SHALL 自动刷新并列出具体漂移字段对比（模板值 vs 运行态值）；点击「⬆️ 同步写回模板」可将当前运行态差异覆写回模板文件，点击「↩️ 按模板还原」可将运行态恢复为模板文件值（均需经 `showConfirm` 二次确认）。

#### Scenario: 通过粘贴或上传 JSON 导入模板并先试连后保存
- **WHEN** 管理员点击「📥 导入 JSON」，上传本地 `.json` 文件或粘贴合法模型模板 JSON 文本并点击「校验并载入编辑器」时
- **THEN** 前端 SHALL 解析校验字段并打开统一编辑器预填参数（保留提醒需补填或确认 API Key）；管理员可在编辑器内执行「🔌 试连当前草稿」后再点击「💾 保存模板」落盘服务器。

#### Scenario: 导出模板文件严格脱敏不含明文密钥
- **WHEN** 管理员在模板行/卡片的 `⋯ 更多` 菜单中点击「📤 导出」按钮时
- **THEN** 浏览器 SHALL 下载格式合法的 `.json` 文件（含 `schema_version: 1` 及全部非敏感模型参数），且 `api_key` 字段强制为空字符串 `""`，同时通过 Toast 提示已脱敏导出。

#### Scenario: 20+ 模型下通过搜索、主机筛选、常用置顶与顶部快速切换定位模型
- **WHEN** 服务器存在 20 个以上模型模板，管理员在默认紧凑清单视图中先将 2 个主力模型点亮 `⭐ 常用`，随后输入 `8081` 或选择主机 `192.168.4.30` 与「📷 支持看图」过滤，或直接点击顶部「⚡ 快速切换」输入关键字选定目标模型时
- **THEN** 未过滤态下默认清单 SHALL 将 `生效中` 与 `⭐ 常用` 置顶展示且仅露 3 个高频操作（低频操作收进 `⋯ 更多`）；搜索与多维筛选 SHALL 即时收敛列表；顶部「⚡ 快速切换」选定目标后 SHALL 弹出 `showConfirm` 确认切换弹窗，无需滚屏翻找列表。

### Requirement: 模型切换前在途调用检测与安全排空自动切换保护
系统 MUST 在执行模型切换（`POST /api/admin/ai/model-profiles/{profile_key}/activate`）或模板保存并立即生效（`POST` / `PUT` 且 `apply_immediately=true`）前，通过内存级在途调用追踪器与数据库 `AiTask.status="running"` 双源校验是否存在正在执行的业务推理调用（涵盖日记分析、孩子端看图互动、深度素材淘金；管理员连通自检不纳入阻断）：
1. **实时运行态查询与取消**：新增 `GET /api/admin/ai/model-profiles/runtime-status` 返回脱敏运行态（`busy`、`active_call_count`、`running_task_count`、`active_calls` 与 `pending_switch`）；新增 `DELETE /api/admin/ai/model-profiles/pending-switch` 允许随时取消排空待切换并恢复正常派发。全部接口强制 `Depends(get_current_admin)` 鉴权。
2. **默认 `strict` 防误切与 `queue` 安全排空自动切换**：忙碌态下 `strict` 模式 MUST 返回 HTTP `409`（`detail.code = "MODEL_BUSY"`、`detail.msg` 与脱敏 `runtime_status`），且 `POST`/`PUT` 严禁在被拒前改写磁盘文件；`queue` 模式下 MUST 登记排空待切换目标并立即停接新单（Worker 返回 `draining`、看图互动提示孩子稍候且不含“AI”字样、素材淘金平滑降级本地词库），待最后一笔在途调用完成且 DB 无 `running` 任务时自动原子切换并唤醒调度器。删除或重命名处于待切换队列的模板 MUST 同步取消或更新目标键。
3. **零双弹窗安全切换 UI**：前端在「🔌 模型与连接」顶部展示实时忙碌/排空横幅（含进行中任务耗时胶囊与「取消待切换」按钮），待切换目标行/卡片标示 `⏳ 待切换`；管理员点击切换（含按模板还原）时若检测到忙碌，MUST 直接弹出统一安全拦截弹窗（避免双重确认），支持一键「等待当前任务完成后自动切换」；编辑器点击立即生效遇忙时提供「保存并等待完成后自动生效」与「仅保存模板」；排空完成自动切换后，2 秒轻轮询 MUST 自动刷新页面并弹出完成提示。

#### Scenario: 忙碌态触发模型切换阻止热切并进入安全排空自动切换
- **WHEN** 后台正在执行日记分析或孩子端看图互动，管理员点击另一模型「⚡ 启用」时
- **THEN** 界面 SHALL 直接弹出安全拦截弹窗展示当前在途任务与耗时（`strict` 请求返 `409 MODEL_BUSY`）；选择「等待当前任务完成后自动切换」后系统 SHALL 暂停派发新任务并展示 `⏳ 安全排空切换中` 横幅，在最后一笔调用退出后自动完成切换并通知管理员。

#### Scenario: 编辑器保存并立即生效遇忙时保留草稿并允许仅存模板或排空生效
- **WHEN** 管理员在全功能编辑器点击「保存并立即生效」时恰好有在途调用正在执行
- **THEN** 后端 `strict` 校验 SHALL 拒切并保持原模板文件未被破坏，编辑器弹出安全拦截框提供「保存并等待完成后自动生效」与「仅保存模板」，表单内容零丢失。


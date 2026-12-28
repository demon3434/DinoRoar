## MODIFIED Requirements

### Requirement: 纯脱敏 AI 运维简易看板与零隐私泄露红线
管理端 MUST 提供纯脱敏的 **「AI 运维简易看板」**，帮助管理员评估 AI 主机负载并逐步增减任务强度，展示指标包括：
1. **吞吐与覆盖率**：已分析日记总数、待排队数、失败待重试数、启用账号日记覆盖率、近 7/30 天日均分析篇数；
2. **耗时监控**：单篇平均耗时、P95 耗时、近期任务耗时趋势；
3. **Token 与截断告警**：平均输入/输出 Token（含思考 Token）、区分 `truncated`（思考耗尽截断）与 `truncated_json`（JSON 输出截断）的告警次数、标签与折线图 tooltip，顶部告警文案 MUST 中性提示检查严格 Schema 约束、思考策略或输出预算（严禁无条件误导调大 `max_tokens`）；
4. **主机与接口健康度**：AI 主机当前在线状态灯、离线休眠等待次数、接口成功率与错误分类计数，以及**近期隐性重试波动提醒**（聚合近 1 小时截断与超时发生次数——含已自动重试恢复的记录——及近 24 小时异常重试总计；近 1 小时截断+超时合计 `>= 3` 次时展示温和黄色波动提示条）；
5. **孩子端脱敏互动转化与模板健康度**：批改仔细阅读率、作文素材检索频次、**单图按需看图互动调用次数（累计与近 7 天）**、**暖心回信模式触发汇总次数**，以及默认折叠的 **「近 7 天按文学模板失败/截断统计」** 脱敏小表（按 `template_id` 聚合展示模板名、总调用数、失败数、截断数、超时数、失败率、平均输出 Tokens 与平均耗时）。
看板接口与界面 MUST NOT 返回或展示任何孩子的日记正文、`own_thoughts`、日记标题、单篇日记情绪判定明细、具体照片缩略图、AI 批改正文、暖心回信内容、看图互动台词、好词好句内容或作文素材摘要。

#### Scenario: 管理员在运维看板查看分析数量与耗时趋势且零内容泄露
- **WHEN** 管理员打开「AI 写作助手」运维看板并刷新数据时
- **THEN** 页面 SHALL 展示脱敏后的已分析日记数、平均/P95 耗时、Token 消耗、截断告警、主机在线状态、孩子端阅读率、看图互动累计/近 7 天调用次数与暖心回信汇总触发次数，且接口响应体中完全不包含任何日记、照片、情绪明细或 AI 批改/回信/互动的文本内容。

#### Scenario: 区分两类截断标签与中性告警文案
- **WHEN** 看板存在 `truncated`（思考耗尽截断）或 `truncated_json`（JSON 输出截断）未解决任务或近期走势点时
- **THEN** 错误标签与折线图 tooltip SHALL 分别显示「思考耗尽截断」与「JSON输出截断」，顶部告警提示条 SHALL 中性引导核查 `json_output_mode` 严格 Schema 约束、思考策略或输出预算，不再断言所有截断均因思考过长或要求调大 `max_tokens`。

#### Scenario: 近 1 小时隐性截断或超时重试达阈值触发波动提醒
- **WHEN** 过去 1 小时内 `ai_run_metrics` 中累计出现至少 `3` 次 `truncated`、`truncated_json` 或 `timeout`（即便任务最终已自动重试成功）时
- **THEN** 看板接口 SHALL 返回准确的近 1 小时截断/超时与近 24 小时异常重试汇总数值，界面 SHALL 展示温和黄色隐性波动提醒条帮助管理员早发现退化。

#### Scenario: 展开近 7 天按文学模板失败与截断统计折叠小表
- **WHEN** 管理员在运维看板点击展开默认折叠的「近 7 天按文学模板失败/截断统计」区域时
- **THEN** 页面 SHALL 仅基于 `template_id` 非空的脱敏流水展示各模板的调用总数、失败数、截断数、超时数、失败率、平均输出 Tokens 与平均耗时（历史旧行 `template_id` 为空不导致异常），且严禁泄露任何日记或批改文案。

### Requirement: 模型模板全生命周期编辑、重命名、克隆与草稿隔离试连接口
管理端模型模板管理接口 `/api/admin/ai/model-profiles*` MUST 全部强制管理员鉴权（非管理员返回 `401`/`403`），严禁在任何列表、编辑、差异或导出响应中下发明文 API Key。系统 MUST 在既有列表/创建/激活/试连/删除接口基础上补齐以下全生命周期能力：
1. **编辑与安全重命名（`PUT /api/admin/ai/model-profiles/{profile_key}`）**：允许直接编辑任意已激活或未激活模板的全部模型参数与名称备注（`base_url`、`api_key`、`model_name`、`image_analysis_enabled`、`max_vision_images`、`max_tokens`、`request_timeout_seconds`、`max_concurrency`、`normal_cooldown_seconds`、`backfill_cooldown_seconds`、`offline_probe_interval_seconds`、`thinking_mode`、`json_output_mode`、`use_json_format`、`temperature_min`、`extra_body` 及 `profile_name`/`description`）；`json_output_mode` 支持 `off | json_object | json_schema`，读取缺失 `json_output_mode` 的历史 JSON 文件时由 `use_json_format` 自动推导，写盘时同步维护 `use_json_format = (json_output_mode != "off")`；支持显式 `clear_api_key` 清空模板密钥；支持可选 `new_profile_key` 安全重命名（校验合法路径字符，若目标已存在则返回 `409 Conflict`；若重命名的恰好是当前激活模板，则同步更新运行态 `active_profile_key`）；支持可选 `apply_immediately` 在写盘成功后原子加载至当前运行态并唤醒调度器。
2. **服务端安全克隆与保存即启用（`POST /api/admin/ai/model-profiles`）**：新建模板时支持传入 `copy_api_key_from` 由服务端直接读取来源模板的真实密钥并写入新模板文件（前端全程不接触明文）；未传 `api_key` 且未传 `copy_api_key_from` 时支持按 `inherit_current_api_key` 控制是否继承线上密钥；支持 `apply_immediately` 在保存成功后直接切换生效。
3. **未保存草稿隔离试连（`POST /api/admin/ai/model-profiles/test-draft`）**：支持使用编辑器内尚未落盘的草稿参数（含 `json_output_mode`）执行 `/health` 探活与最小对话自检（最小对话自检仍不注入 Schema）；密钥解析规则为：草稿输入了非空新 `api_key` 时优先使用新密钥，勾选 `clear_api_key` 时使用空密钥，留空且提供 `source_profile_key` 时仅回退读取该来源模板自身密钥（**严禁**借用当前线上其他模型的 API Key），均未提供时按空密钥执行探测。
4. **字段级脱敏差异对比（`GET /api/admin/ai/model-profiles`）与默认排序**：响应体 MUST 返回 `active_profile_diff` 数组，逐项列出当前运行态与已激活模板文件之间存在差异的字段（`field`、`label`、`profile_value`、`runtime_value`）；JSON 输出约束差异统一以 `json_output_mode` 中文标签呈现（避免与兼容字段 `use_json_format` 重复报出两条同义差异）；API Key 字段发生差异时 MUST 仅返回脱敏掩码或「已配置/未配置」摘要，严禁暴露明文密钥。返回列表 MUST 固定按 **`is_active=true` → `pinned=true` → `updated_at` 倒序** 排序（损坏文件置尾）。
5. **常用置顶与短标签管理元数据（向后兼容零 DB 变更）**：`AiModelProfileDto`、`POST`、`PUT` MUST 支持可选管理元数据 `pinned: boolean`（默认 `false`）与 `tags: string[]`（默认 `[]`，上限 8 项且每项 `≤ 16` 字符）；新增 `PATCH /api/admin/ai/model-profiles/{profile_key}/pin` 仅切换 `pinned` 状态（严禁覆盖密钥或改动运行态）。`pinned` 与 `tags` 仅用于管理端定位、排序与筛选，MUST NOT 计入 `active_profile_modified` 或 `active_profile_diff` 运行态漂移比对。

#### Scenario: 直接编辑未激活模板并重命名且不影响线上服务
- **WHEN** 管理员向 `PUT /api/admin/ai/model-profiles/old-name` 提交新 `new_profile_key = "new-name"`、`thinking_mode = "low"`、`json_output_mode = "json_schema"`、`max_tokens = 12288`、`apply_immediately = false` 且 `api_key` 留空时
- **THEN** 后端 SHALL 将原模板密钥完整保留并原子写入 `new-name.json`（同步写入 `use_json_format = true`）、删除 `old-name.json`、响应仅含脱敏掩码；当前线上运行态配置与 `active_profile_key` SHALL 保持不变。若 `new-name.json` 已存在则 SHALL 返回 `409 Conflict` 且不破坏原文件。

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
- **WHEN** 当前激活模板 `max_tokens = 8192` 且 `json_output_mode = "off"`，管理员在运行态将 `max_tokens` 改为 `6144`、`json_output_mode` 改为 `"json_schema"` 或替换线上 API Key 后调用 `GET /api/admin/ai/model-profiles` 时
- **THEN** 响应 SHALL 返回 `active_profile_modified = true` 且 `active_profile_diff` 精确包含 `max_tokens`、`json_output_mode`（不重复报出 `use_json_format`）及/或 `api_key`（仅脱敏掩码差异），绝不包含任何明文密钥。

#### Scenario: 切换常用置顶或编辑标签不误报运行态漂移
- **WHEN** 管理员对当前已激活模板调用 `PATCH /api/admin/ai/model-profiles/{profile_key}/pin` 设置 `pinned = true`，或在编辑器中仅调整其 `tags` 时
- **THEN** 模板文件 SHALL 原子更新管理元数据且不改动密钥与运行态配置，随后 `GET /api/admin/ai/model-profiles` SHALL 返回 `active_profile_modified = false` 与空的 `active_profile_diff`，且未激活的 `pinned = true` 模板 SHALL 排在其余未激活模板之前。

#### Scenario: 读取历史无 json_output_mode 的模型模板 JSON 向后兼容
- **WHEN** 服务器目录中存在仅含 `use_json_format: true` 或 `false`、缺失 `json_output_mode` 的旧版模板 `.json` 文件时
- **THEN** 列表与差异对比逻辑 SHALL 自动分别将其识别为 `json_output_mode = "json_object"` 或 `"off"`，零报错且不触发虚假漂移。

#### Scenario: 非管理员越权调用新增模板接口被拒绝
- **WHEN** 普通孩子账号或未登录用户调用 `PUT /api/admin/ai/model-profiles/{profile_key}`、`PATCH /api/admin/ai/model-profiles/{profile_key}/pin` 或 `POST /api/admin/ai/model-profiles/test-draft` 时
- **THEN** 后端 SHALL 返回 `401 Unauthorized` 或 `403 Forbidden`，严禁泄露任何配置或执行探测。

### Requirement: 管理端「模型与连接」单源模板优先界面与全功能模板编辑器
管理端原「🔌 连接与密钥」Tab MUST 重构升级为 **「🔌 模型与连接」** 单源工作台，移除旧版上下堆叠的双表单与语义重叠保存按钮（废除「将当前配置存为模板 / 另存为模板 / 更新当前模板 / 仅保存当前运行配置」并排混乱布局），改为以下三层清晰结构并适配 20+ 模型快速定位，且所有弹层与确认交互 MUST 复用 `BaseModal.vue`、`showConfirm()` 与 `showToast()`（严禁原生 `window.alert/confirm/prompt`）：
1. **顶部全局服务与当前生效摘要栏**：左区仅包含与具体模型无关的全局业务项（「启用写作伙伴总开关」「写作伙伴展示名称」）及独立保存按钮；右区只读展示当前生效模型摘要（模板名/文件名、`Base URL`、`Model ID`、脱敏密钥、关键参数胶囊含 `Schema约束`/`JSON对象` 区分与主机在线态）、快捷操作（「试连」「编辑」；未绑定模板时提供「归档为模板」）以及**「⚡ 快速切换」可搜索下拉**（无需滚屏翻找下方列表，输入关键字筛选后选定并经 `showConfirm` 二次确认即可切换）；当 `active_profile_modified = true` 时，MUST 展开展示 `active_profile_diff` 字段级差异对比清单，并提供「⬆️ 同步写回模板」与「↩️ 按模板还原」一键操作。
2. **主体服务器模型模板库（默认紧凑清单 + 工具栏 + `⋯ 更多` 菜单）**：顶栏提供「🔄 刷新」「📥 导入 JSON」「➕ 新建模板」及 **`☰ 列表 / ⊞ 卡片` 视图切换**（**默认紧凑清单视图**，一屏可见 8~10 个模型，按「标识/星标 | 连接信息 | 关键能力胶囊含 JSON 约束模式 | 操作区」列对齐）；单行筛选工具栏提供**即时搜索框**（匹配名称/文件名/Model ID/Base URL/备注/标签）、**快捷筛选胶囊**（`全部` / `⭐ 常用` / `📷 支持看图` / `📝 仅纯文本`）与**按 `Base URL` 自动提取主机筛选下拉**。每项提供 `⭐` 一键常用置顶与高频 3 动作（`⚡ 切换启用 / ✓ 生效中`、`✏️ 编辑`、`🔌 试连`），将低频的「📋 复制」「📤 导出（脱敏）」「↻ 重新加载」「🗑️ 删除」收进 **`⋯ 更多`** 浮层（支持点击外部与 `Escape` 关闭）；损坏 JSON 项保留错误提示并允许删除。
3. **统一全功能模板编辑器与脱敏导入导出**：新建、编辑（任意已激活或未激活模板）、复制、导入 JSON 与归档运行态统一复用同一编辑器弹窗，分 4 组完整呈现全部模型参数与管理元数据：① 模板标识（文件名含编辑态可选重命名、显示名称、备注、短标签 `tags` 与常用置顶 `pinned`）；② 连接与鉴权（Base URL、Model ID、API Key 留空保留/输入覆盖与独立「清空模板密钥」开关）；③ 视觉与推理适配（图片分析开关、单篇最多送图 `1~6` 张、`thinking_mode`、**三态 `json_output_mode` 下拉选择**「关闭 / 基础 JSON 对象 / 严格 JSON Schema（含长度上限，推荐 llama-server）」、`temperature_min` 并附清楚的“作家模板自带 0.31~0.42 基准温度、此处仅作下限保底，更多采样参数请填下方 `extra_body`”分层说明、`extra_body` JSON 校验）；④ 输出预算与调度限流（`max_tokens`、`request_timeout_seconds`、`max_concurrency`、`normal_cooldown_seconds`、`backfill_cooldown_seconds`、`offline_probe_interval_seconds`）。编辑器内 MUST 提供「🔌 试连当前草稿」；底部操作按钮语义明确（编辑已激活模板：主按钮「💾 保存并立即生效」+ 次按钮「仅更新模板」；新建或编辑未激活模板：「💾 保存模板」+「保存并切换启用」）。导入 JSON 弹窗 MUST 支持本地 `.json` 文件选择或粘贴文本，双向兼容 `json_output_mode` 与旧 `use_json_format` 解析载入编辑器核对并允许试连后再保存；导出功能 MUST 生成含 `json_output_mode` 与兼容 `use_json_format`、且 `api_key` 置空的脱敏 `.json` 文件下载。

#### Scenario: 管理员直接编辑未激活模板而无需先切换线上模型
- **WHEN** 当前激活模板为 `qwen38-zh-writing-8081`，管理员在 `strata-qwen4-35b-8080` 卡片上点击「✏️ 编辑」，修改备注、`max_tokens`、`thinking_mode` 与 `json_output_mode` 并点击「💾 保存模板」时
- **THEN** 界面 SHALL 打开全功能模板编辑器并完整回填该未激活模板全部参数；点击「💾 保存模板」后仅更新 `strata-qwen4-35b-8080.json`，线上运行态仍维持 `qwen38-zh-writing-8081` 不受干扰。

#### Scenario: 管理员在编辑器选择严格 JSON Schema 模式并查看温度分层说明
- **WHEN** 管理员打开模型模板编辑器切换「JSON 输出约束」下拉为「严格 JSON Schema（json_schema）」并查看温度下限提示时
- **THEN** 下拉 SHALL 清晰提示推荐在关闭思考模式下启用、兼容裸 `llama-server` 与透传代理，温度下限旁 SHALL 说明文学模板自带 `0.31~0.42` 基准温度且高级采样参数放 `extra_body`；保存激活后顶部生效摘要与模板列表胶囊 SHALL 显示 `Schema约束`。

#### Scenario: 管理员修改当前生效模板并一键保存生效
- **WHEN** 管理员在顶部生效摘要栏或当前生效模板卡片点击「✏️ 编辑」，调整 `temperature_min` 或 `request_timeout_seconds` 后点击主按钮「💾 保存并立即生效」时
- **THEN** 系统 SHALL 原子写回模板文件并同步刷新运行态配置、清空健康缓存并唤醒调度器，顶部摘要与差异状态即时更新为无漂移。

#### Scenario: 调度页调整参数后在模型页查看精确差异并一键同步或还原
- **WHEN** 管理员在「⚙️ 调度与补跑」页修改 `max_tokens` 或冷却间隔并保存，随后切回「🔌 模型与连接」Tab 时
- **THEN** 顶部生效摘要栏 SHALL 自动刷新并列出具体漂移字段对比（模板值 vs 运行态值）；点击「⬆️ 同步写回模板」可将当前运行态差异覆写回模板文件，点击「↩️ 按模板还原」可将运行态恢复为模板文件值（均需经 `showConfirm` 二次确认）。

#### Scenario: 通过粘贴或上传 JSON 导入模板并先试连后保存
- **WHEN** 管理员点击「📥 导入 JSON」，上传本地 `.json` 文件（含新 `json_output_mode` 或仅含旧 `use_json_format`）或粘贴合法模型模板 JSON 文本并点击「校验并载入编辑器」时
- **THEN** 前端 SHALL 正确解析并映射三态 `json_output_mode` 预填编辑器（保留提醒需补填或确认 API Key）；管理员可在编辑器内执行「🔌 试连当前草稿」后再点击「💾 保存模板」落盘服务器。

#### Scenario: 导出模板文件严格脱敏不含明文密钥
- **WHEN** 管理员在模板行/卡片的 `⋯ 更多` 菜单中点击「📤 导出」按钮时
- **THEN** 浏览器 SHALL 下载格式合法的 `.json` 文件（含 `schema_version: 1`、`json_output_mode`、兼容 `use_json_format` 及全部非敏感模型参数），且 `api_key` 字段强制为空字符串 `""`，同时通过 Toast 提示已脱敏导出。

#### Scenario: 20+ 模型下通过搜索、主机筛选、常用置顶与顶部快速切换定位模型
- **WHEN** 服务器存在 20 个以上模型模板，管理员在默认紧凑清单视图中先将 2 个主力模型点亮 `⭐ 常用`，随后输入 `8081` 或选择主机 `192.168.4.30` 与「📷 支持看图」过滤，或直接点击顶部「⚡ 快速切换」输入关键字选定目标模型时
- **THEN** 未过滤态下默认清单 SHALL 将 `生效中` 与 `⭐ 常用` 置顶展示且仅露 3 个高频操作（低频操作收进 `⋯ 更多`）；搜索与多维筛选 SHALL 即时收敛列表；顶部「⚡ 快速切换」选定目标后 SHALL 弹出 `showConfirm` 确认切换弹窗，无需滚屏翻找列表。

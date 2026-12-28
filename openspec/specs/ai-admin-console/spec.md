# ai-admin-console Specification

## Purpose

为 DinoRoar Vue 3 管理后台提供「AI 写作助手」统一配置管理与纯脱敏「AI 运维简易看板」，支持管理员安全配置内网大模型 API Key、账号白名单、成长式批改风格、仔细阅读蛋能量奖励、任务调度与限流策略、历史日记低优先级静默补跑，并严格守住零日记正文与零 AI 批改内容泄露红线。

## Requirements

### Requirement: 管理端 AI 连接鉴权与权限守卫
管理端所有 AI 配置与运维接口 MUST 使用统一管理员鉴权守卫保护（非管理员返回 `401`/`403`）。配置页面 MUST 支持配置 AI 总开关、Base URL、API Key、Model ID、图片附件分析开关（默认关闭）及**一键连通性测试**（探测 `/health` 与鉴权最小对话）。API Key 保存后前端回显 MUST 仅展示脱敏掩码（如 `sk-st***LSfZ`），严禁将完整明文 API Key 下发给前端或记录到普通运行日志。

#### Scenario: 管理员保存新 API Key 并执行一键连通测试
- **WHEN** 管理员在「AI 写作助手」配置页输入内网 Strata Base URL、完整 API Key 与 Model ID，点击保存并触发一键连通测试时
- **THEN** 后端 SHALL 将密钥持久化至 `dinoroar_ai.db` 并在响应中仅返回脱敏掩码；连通测试 SHALL 返回主机 `/health` 状态、模型名称、是否支持图片及实测鉴权对话延迟，前端通过全局 Toast 反馈结果（严禁使用原生 `window.alert`）。

#### Scenario: 普通孩子账号越权访问管理端 AI 配置或看板接口被拒绝
- **WHEN** 普通孩子账号或未登录用户请求 `/api/admin/ai/*` 任意接口时
- **THEN** 后端 SHALL 返回 `401 Unauthorized` 或 `403 Forbidden`，严禁泄露任何配置或统计信息。

### Requirement: 适用账号白名单、写作伙伴名称、4 档成长式批改风格与阅读蛋能量配置
管理端 MUST 支持配置面向孩子端展示的**写作伙伴名称**（`companion_name`，默认初始化为“小恐龙”，并下发给孩子端动态渲染，使软件面向孩子完全不出现生硬的“AI”字样）；MUST 支持勾选启用分析的普通孩子账号白名单（未启用账号写日记不入队且孩子端不展示写作伙伴入口）；MUST 提供 4 档成长式批改风格（`L1_ENLIGHTEN` 启蒙童趣档、`L2_GUIDED` 进阶引导档、`L3_TEEN` 少年思辨档、`L4_MATURE` 成熟精炼档），支持全局默认档位与按孩子账号单独覆盖，并附带各档口吻示例预览。管理端 MUST 支持配置“仔细阅读”蛋能量奖励数值（`0` 表示关闭）、最低有效阅读停留秒数（默认 `15` 秒）及每日最多领奖篇数上限。

#### Scenario: 管理员修改写作伙伴名称并按成长阶段切换账号风格
- **WHEN** 管理员将写作伙伴名称从默认“小恐龙”调整为自定义昵称（如“霸王龙小助手”），仅勾选孩子账号 A 启用并将风格由 `L2_GUIDED` 切换为 `L3_TEEN`，同时未勾选孩子账号 B 时
- **THEN** 孩子端拉取配置后 SHALL 动态以“霸王龙小助手的建议”等文案渲染且不出现“AI”字样；账号 A 后续新提交的日记 SHALL 按少年思辨档口吻生成伙伴建议卡，账号 B 提交日记 SHALL 不触发任务队列且其客户端不显示写作伙伴入口。

### Requirement: 任务调度与限流策略及历史日记低优先级静默补跑
管理端配置页 MUST 提供 **「任务调度与限流策略」** 区块（不使用“单卡保护”等硬件口语命名），允许配置并发上限（默认 `1`）、常规任务冷却间隔、历史补跑冷却间隔、AI 主机离线探测周期、`max_tokens` 上限、单次请求超时时间，以及 **「单账号看图排队日记上限」（`max_queued_photo_play_logs`，默认 `5`，允许范围 `1 ~ 50`）**（同一篇日记的多张图片与多个花样合算 1 篇，保存即热生效且不计入自动日记分析或历史补跑任务）。管理端 MUST 提供历史老日记静默补跑控制台，支持 `recent_days`（按最近天数未分析）、`all`（全部未分析）及 `outdated_index`（补齐/升级旧素材词库，仅重跑 `index_version < 2` 的已分析老日记）三种范围启动与暂停；所有入队任务均为低优先级（新日记、孩子手动补跑与看图互动任务随时插队优先），且补跑完成 MUST NOT 向孩子手机推送历史系统通知，MUST NOT 重复发放已领过的阅读蛋能量。

#### Scenario: 管理员启动历史日记静默补跑并随时暂停
- **WHEN** 管理员选择“近 6 个月未分析日记”并在自定义确认弹窗点击确认启动历史补跑，随后中途点击暂停时
- **THEN** 系统 SHALL 将符合白名单且尚未分析的历史日记以低优先级加入队列并按历史冷却间隔逐篇静默处理，暂停后已入队未执行的低优先级历史任务停止调度而不影响新日记与看图互动的即时调度。

#### Scenario: 管理员选择升级旧素材词库并确认低优先级静默重跑
- **WHEN** 管理员在历史补跑下拉框选择“补齐/升级旧素材词库（`outdated_index`）”并在自定义确认弹窗中确认启动时
- **THEN** 弹窗文案 SHALL 明确说明“仅静默重跑旧版索引老日记、不向孩子发送历史通知、不重复发放阅读蛋能量”；后端 SHALL 仅将白名单内已分析且 `index_version < 2`（且当前无活跃任务）的未删除日记以低优先级加入队列，完成后更新至 `index_version = 2`。

#### Scenario: 管理员热更新单账号看图排队日记上限并校验边界
- **WHEN** 管理员在「任务调度与限流策略」中将「单账号看图排队日记上限」修改为 `3`（或尝试输入越界值 `0` / `60`）并点击保存时
- **THEN** 输入非法越界值时界面与后端 API SHALL 拒绝并给出清晰范围提示（`1 ~ 50`）；合法保存为 `3` 后 SHALL 立即持久化到 `ai_service_configs.max_queued_photo_play_logs` 并免重启热生效于后续孩子端看图排队限流判定。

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

### Requirement: 图片附件分析开关耗时预期与内网隐私提示
管理端「AI 写作助手」配置页在图片附件分析开关旁 MUST 清晰展示基于内网实测的运行与隐私说明：图片仅在内网本地模型服务内解析且绝不出网；采用长边 `768px` 缩略并保留思考模式，预计单图耗时约 `13~16` 秒；单图按需互动结果将持久化缓存以避免重复占用显卡算力。

#### Scenario: 管理员在配置页查看图片附件分析开关的耗时与隐私说明
- **WHEN** 管理员进入管理端「AI 写作助手」连接配置区块查看图片附件分析开关时
- **THEN** 开关附近 SHALL 清晰展示 `768px` 缩略、保留思考模式约 `13~16` 秒耗时、结果持久化缓存与内网零出网隐私保障说明，且不出现任何明文 API Key。


### Requirement: 管理端「提示词与模板」工坊、使用位置全景清单与自定义作家模板 CRUD
Vue 3 管理端「写作伙伴」页面 MUST 新增第 5 个 Tab「📝 提示词与模板」，并由全部强制 `Depends(get_current_admin)` 鉴权的 `/api/admin/ai/prompts*` 与 `/api/admin/ai/templates*` 接口驱动。工坊 MUST 提供：① **基础提示词全景清单**：逐项展示中文名、`prompt_key`、精确的 `used_in` 使用位置标签（如「大图预览 → 💬 配台词按钮」）、生效来源徽章（`内置默认` / `文件覆盖` / `在线修改`）、必需占位符提示、采样温度（若支持）以及行内编辑保存与「一键恢复默认」；② **文学风格模板库管理**：以卡片网格展示全部内置与自定义模板（徽标、类别、适用场景、核心预览句、启停状态），按服务端返回顺序与 `category_icon` 动态生成分类筛选栏（**严禁在前端硬编码分类清单**）；新建/编辑弹窗支持服务端下发的分类下拉（附 `category_desc` 提示）及「➕ 新建自定义分类…」，并配备 10×10（100 格）`EmojiMatrixPicker` 徽标方阵；支持**新建自定义作家模板、克隆任意模板、编辑正文与情绪护栏、启停切换、内置模板一键恢复默认、以及经 `showConfirm` 确认删除自定义模板**（内置模板严禁删除；若删掉的自定义模板正被设为默认、家长覆盖或孩子记忆，服务端 MUST 自动清空悬空引用并安全切回 `random` 随机模式）。全部弹窗 MUST 复用 `BaseModal.vue`（防拖拽误触 + ESC 逐层关闭）与 `showConfirm()` / `showToast()`，严禁原生弹窗 API。

#### Scenario: 管理员在工坊查看基础提示词使用位置并在线热修改
- **WHEN** 管理员打开「📝 提示词与模板」，在标明「大图预览 → 💬 配台词按钮」的条目中修改文案并点击保存时
- **THEN** 后端 SHALL 校验必需占位符通过后写入 `ai_prompt_overrides` 并立刻刷新生效来源徽章为「在线修改」，后续看图请求无需重启即可生效；点击「恢复默认」后清空覆盖并还原为「内置默认」或「文件覆盖」。

#### Scenario: 管理员克隆汪曾祺创建自定义名家模板并删除自定义模板
- **WHEN** 管理员在模板库中点击「汪曾祺」卡片的「克隆」按钮，修改为自定义模板保存启用（可选 10×10 徽标方阵与服务端分类下拉），随后再次确认删除该自定义模板时
- **THEN** 新模板 SHALL 获分配 `18001+` 独立自增 ID 并出现在孩子端可选列表中；删除经 `showConfirm` 确认后服务端 SHALL 移除该自定义模板，并将引用它的全局默认置为 `default_template_id = None` 与 `default_template_mode = "random"`（同时清空家长覆盖与孩子记忆中的悬空引用）。

#### Scenario: 普通孩子账号越权访问提示词工坊管理接口被拒绝
- **WHEN** 非管理员孩子账号携带 JWT 调用 `/api/admin/ai/prompts` 或 `/api/admin/ai/templates` 系列接口时
- **THEN** 服务端 SHALL 一律返回 HTTP `403`，严禁泄露任何内部提示词文本或管理配置。

### Requirement: 全局默认文学模式（默认随机/指定）、家长覆盖、孩子记忆隔离与精简补跑控制台
管理端「🎯 风格与白名单」页面与配置接口 MUST 支持：① 选择全局默认文学风格模式与模板（`default_template_mode`: `random | fixed`，**系统默认一律为 `random` 随机风格且零硬编码具体作家**；`fixed` 仅在显式选定已启用 `default_template_id` 时生效，若未指定或模板退场自动回退 `random`）；② 在孩子账号白名单表格中为每个孩子独立配置家长覆盖文学风格模式与模板（`template_mode_override`: 跟随全局默认 / `🎲 随机风格` / 指定 `template_id_override`，**与孩子记忆层严格隔离**）；③ 只读轻提示展示孩子当前自选记忆状态（如“上次自选：🎲 随机风格”或“上次自选：🪷 朱自清”，无记录时留空）；④ 开关控制是否允许孩子端主动切换作家风格赏析（`allow_child_template_switch`，默认开启；关闭时孩子记忆暂停生效但保留历史值）。上述配置变更保存后 SHALL 立即对后续分析任务与 `/api/ai/status` 下发清单生效（含 `active_template_mode`、`style_preference_source`、`default_template_badge`、`category_icon`）。管理端「⚙️ 调度与补跑」下拉 MUST 精简为 **3 选 1** 无重复选项：① `补跑未分析日记`（同时涵盖纯文本与带图日记，并自动顺带升级 `index_version < 2` 的早期旧索引）；② `批量分析带图日记`（旁侧联动 `含已分析图片` 复选框，默认不勾选仅补漏未分析图的带图日记，勾选则覆盖重跑全部带图日记）；③ `全量强制重跑（按所选风格刷新全部日记）`（旁侧联动分层风格选择器 `AiStyleHierarchyPicker`——采用 `BaseModal` 圆角矩形实底、即时细垂直滚动条、顶部单行「当前已选胶囊 + 作家搜索框」、点击卡片/随机按钮仅更新草稿选中态不直接关闭弹窗、固定底栏提供「🎲 随机风格 / 取消 / ✓ 确定」显式提交）。三种模式统一共用 `限近 N 天（留空=全部）` 输入框（后端 `AiBackfillStartRequest.days` 默认 `None`，留空绝不按 180 天截断历史老日记），后端保留既有 `scope` 枚举兼容全部历史接口调用；补跑不弹历史通知、不重复发放蛋能量，管理端界面与 API 严禁查询或展示任何日记正文、互动文案或回信原文。

#### Scenario: 管理员为不同孩子设置默认随机风格或指定作家模板并查看孩子记忆
- **WHEN** 管理员保持全局默认为 `🎲 随机风格`（`default_template_mode = "random"`）、将某位高年级孩子账号家长覆盖为固定「汪曾祺」（`template_mode_override = "fixed"` + `template_id_override`），并将「允许孩子自选切换风格」切换保存后
- **THEN** 未自选且未单独覆盖的孩子账号后续分析与互动 SHALL 自动从 33 位启用文豪模板中智能防连抽随机抽取，开启自选开关且已有 `child_last_template_*` 记忆的孩子继续优先沿用记忆，关闭开关时孩子记忆暂停生效并严格以家长覆盖（如「汪曾祺」）或全局默认执行；白名单表格可只读展示孩子当前自选记忆轻提示且不泄露任何日记/互动内容。

#### Scenario: 管理员使用精简 3 选 1 补跑与草稿态分层风格选择器确认入队
- **WHEN** 管理员在「⚙️ 调度与补跑」选择「全量强制重跑」，打开分层风格选择器后先浏览分类并点击某位作家卡片（或底部「🎲 随机风格」），最后点击「✓ 确定」并留空天数点击「启动静默补跑」时
- **THEN** 点击作家卡片或随机按钮 SHALL 仅高亮更新草稿态而不关闭弹出层，点击「✓ 确定」才回写并关闭；提交 `POST /api/admin/ai/backfill/start` 未传 `days` 时后端 SHALL 不按 180 天截断而纳入 300 天前等全部历史活跃日记（即便 `allow_child_template_switch = false` 管理员显式指定的风格仍严格生效）。

### Requirement: 服务器多模型配置模板文件库（JSON 持久化与零硬编码）
系统 MUST 支持将不同大模型的连接鉴权、视觉上限、调度限流与推理适配参数保存为服务器持久化目录 `{DATA_DIR}/ai_model_profiles/*.json` 下的独立 JSON 模板文件，严禁在初始化代码或仓库中预置或硬编码任何个人私密模型配置。全部 `/api/admin/ai/model-profiles*` 接口 MUST 强制 `Depends(get_current_admin)` 鉴权，所有列表与响应 MUST 仅返回脱敏后的 API Key 掩码（严禁下发明文密钥）。单个模板文件 JSON 损坏时系统 MUST 容错标记为 `corrupted=true`，不得影响其余模板浏览、删除或主服务运行。

#### Scenario: 将当前线上配置一键固化为服务器独立模板并脱敏回显
- **WHEN** 管理员在「🔌 模型与连接」点击「归档为模板」或新建保存模板，输入合法模板文件名与名称并提交（`from_current_config=true`）时
- **THEN** 后端 SHALL 通过原子写入将当前运行态的全部模型参数（含数据库内真实 API Key）保存至 `{DATA_DIR}/ai_model_profiles/<key>.json`（非 Windows 权限 `0600`），接口响应 SHALL 仅回显脱敏后的 `api_key_masked` 且不修改当前运行态配置。

#### Scenario: 同名模板防误覆盖与非法路径拦截
- **WHEN** 管理员保存已存在同名模板且未传 `overwrite=true`，或传入含 `..`、`/`、`\` 的非法 `profile_key` 时
- **THEN** 同名未确认覆盖 SHALL 返回 HTTP `409`，前端通过自定义确认弹窗（`showConfirm`）二次确认后再带 `overwrite=true` 提交；非法路径参数 SHALL 一律返回 HTTP `400` 拦截。

#### Scenario: 隔离试连模板与一键原子切换加载
- **WHEN** 管理员在模板列表中点击某模板的「试连」，或在确认弹窗后点击「切换加载」时
- **THEN** 「试连」SHALL 严格使用该模板文件自身的 URL、真实 API Key 与推理适配参数执行探活与最小对话（不回退线上密钥、不改写运行态）；「切换加载」SHALL 原子覆盖 `dinoroar_ai.db` 中的模型相关字段并更新 `active_profile_key`、清理健康缓存并唤醒调度器，且绝不改变总开关、伙伴昵称、白名单、风格模板、蛋能量规则或 `backfill_paused`。

#### Scenario: 非管理员越权访问模型模板接口被拒绝
- **WHEN** 普通孩子账号或未登录用户调用 `/api/admin/ai/model-profiles*` 任意接口时
- **THEN** 服务端 SHALL 返回 HTTP `401` 或 `403`，严禁泄露任何模板列表或配置信息。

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

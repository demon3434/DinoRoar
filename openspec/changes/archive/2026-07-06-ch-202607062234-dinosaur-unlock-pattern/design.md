## Context

目前，管理员在 Web 管理端对特定孩子账号执行“解锁码还原”操作时，系统只会将其重置为硬编码的默认序列（霸王龙 -> 三角龙 -> 翼龙，对应后台字符 `"1,2,3"`）。这限制了管理员的自主选择性。为了让管理员能够灵活地自定义重置解锁序列，并提供更加直观的图形化体验，我们需要在 Web 后台引入图形化选择恐龙并序列重置的功能。

## Goals / Non-Goals

**Goals:**
- 定义 5 种形态各异的恐龙（霸王龙、三角龙、剑龙、翼手龙、腕龙）并与数字 1-5 建立映射。
- 在后端静态资源中准备 5 张正方形的恐龙图片。
- 修改管理后台重置接口 `/api/admin/users/{user_id}/reset-lock`，支持接收自定义的 `lock_pattern` 序列参数。
- 在 Web 管理端 `admin.html` 引入一个自定义的恐龙选择重置弹窗，通过点击恐龙图标组合成 3 个恐龙的序列，并在界面展示对应的数字序列以供核对。
- 在用户列表的“解锁序列”列中隐藏明文数字，新增一个“查看序列”按钮。点击该按钮后弹出一个精致的层，显示对应的恐龙图像及名称顺序。
- 实现清空及提交等控制逻辑，确保管理员能点击并为用户重置解锁码。

**Non-Goals:**
- 本次变更不包含 Android 手机端界面的重新开发（手机端会在下一次同步时自动拉取更新后的 `lock_pattern` 及 `lock_reset_flag` 进行提示，且手机端展示仅提示恐龙顺序，本设计文档中已明确提示逻辑的设计约束，但具体实现暂不包含在本次后端/Web端的任务中）。

## Decisions

### 1. 恐龙与数字映射及静态资源设计
我们定义 5 种恐龙及其对应的图片资源路径：
- `1` 对应 **霸王龙** (T-Rex) -> `/static/images/dinosaurs/t_rex.png`
- `2` 对应 **三角龙** (Triceratops) -> `/static/images/dinosaurs/triceratops.png`
- `3` 对应 **剑龙** (Stegosaurus) -> `/static/images/dinosaurs/stegosaurus.png`
- `4` 对应 **翼手龙** (Pterodactyl) -> `/static/images/dinosaurs/pterodactyl.png`
- `5` 对应 **腕龙** (Brachiosaurus) -> `/static/images/dinosaurs/brachiosaurus.png`

**理由**：映射简单清晰，易于存储在数据库中（如 `"2,2,4"` 代表三角龙 -> 三角龙 -> 翼手龙）。

### 2. 后端 API 接口更新
修改 `/api/admin/users/{user_id}/reset-lock` 接口：
- **请求方法**：POST
- **请求体（JSON）**：
  ```json
  {
    "lock_pattern": "2,2,4"
  }
  ```
- **行为**：校验 `lock_pattern` 格式（必须为 3 个数字，用逗号分隔，数字范围 1-5）。然后将用户的 `lock_pattern` 字段更新为该值，并将 `lock_reset_flag` 更新为 `"default_requested"`。

**备选方案**：保留 GET/无参 POST 接口并新增一个接口。
**选择理由**：直接修改原有接口最符合职责单一原则，且原有的确认重置可以在前端直接调用更新后的 API（通过前端传入默认序列）。

### 3. Web 管理端重置弹窗设计
在 `admin.html` 中：
- 替换原有的 `confirm` 逻辑，改为弹出一个精致的 Modal（弹窗）。
- Modal 包含：
  - 5 张恐龙的正方形图片按钮，排列为一行或网格。
  - 选择预览区：直观展示当前已选的恐龙图片列表。
  - 数字序列显示区（如图中所示“解锁序列：1, 2, 3”）。
  - 清空（Clear）按钮和提交重置（Submit）按钮（仅在选满 3 个恐龙时才可点击）。

### 4. 账号列表“解锁序列”展示重构
在 `admin.html` 用户表格中：
- 将原有的 `<td><code>${user.lock_pattern}</code></td>` 替换为一个“查看序列”按钮：`<button onclick="viewUserLockSequence(...)">查看序列</button>`。
- 新建一个弹窗层 `viewLockSeqModal`，显示内容包括：
  - 一个包含 3 个槽位的预览区域，分别加载当前用户密码中数字对应的恐龙正方形图片。
  - 恐龙名称顺序的文本描述（如 `霸王龙 -> 三角龙 -> 翼手龙`）。
  - 用于关闭弹窗的“关闭”按钮。

**理由**：避免在管理员列表界面直接暴露数字密码，加强直观显示的同时保障密码隐私。


## Risks / Trade-offs

- **[Risk] 静态恐龙图片缺失导致界面加载异常** -> [Mitigation] 使用 `generate_image` 预先生成这 5 张精美的正方形恐龙图片，放置在 `backend/app/static/images/dinosaurs/` 文件夹下，并随应用一同部署。
- **[Risk] 输入格式不匹配导致同步异常** -> [Mitigation] 后端对接口传入的 `lock_pattern` 序列格式进行严格的正则/格式校验。

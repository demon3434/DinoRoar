# Issue Tracker: GitHub

本项目的所有 issues 和 PRD 均存放在 GitHub issues 中。所有的操作都使用 `gh` CLI。

## 约定规范

- **创建 issue**：`gh issue create --title "..." --body "..."`。多行 body 可使用 heredoc。
- **读取 issue**：`gh issue view <number> --comments`，配合 `jq` 过滤 comments，并同时获取 labels。
- **列出 issue**：`gh issue list --state open --json number,title,body,labels,comments --jq '[.[] | {number, title, body, labels: [.labels[].name], comments: [.comments[].body]}]'`，按需加上 `--label` 和 `--state` 过滤。
- **在 issue 下发表评论**：`gh issue comment <number> --body "..."`
- **应用/移除标签**：`gh issue edit <number> --add-label "..."` / `--remove-label "..."`
- **关闭 issue**：`gh issue close <number> --comment "..."`

从 `git remote -v` 可以推断 repo 信息；在克隆的仓库内部运行时，`gh` 会自动处理。

## 引入 Pull Request 作为分流界面 (PRs as a triage surface)

**将 PR 作为请求界面：否。** _（如果此项目需要将外部 PR 作为功能请求，则应设为 `yes`；`/triage` 技能会读取该标志。）_

如果设置为 `yes`，PR 将采用与 issue 相同的标签和状态，使用 `gh pr` 的对应命令：

- **读取 PR**：`gh pr view <number> --comments`，以及 `gh pr diff <number>` 来获取 diff。
- **列出需要分流的外部 PR**：`gh pr list --state open --json number,title,body,labels,author,authorAssociation,comments`，然后只保留 `authorAssociation` 为 `CONTRIBUTOR`、`FIRST_TIME_CONTRIBUTOR` 或 `NONE` 的（丢弃 `OWNER`、`MEMBER`、`COLLABORATOR`）。
- **发表评论/打标签/关闭**：`gh pr comment`、`gh pr edit --add-label`/`--remove-label`、`gh pr close`。

GitHub 会在 issues 和 PRs 之间共享一个编号空间，因此裸 `#42` 可能是两者之一——可以使用 `gh pr view 42` 解析，如果失败则回退到 `gh issue view 42`。

## 当技能提示 "publish to the issue tracker" 时

创建一个 GitHub issue。

## 当技能提示 "fetch the relevant ticket" 时

运行 `gh issue view <number> --comments`。

## 寻路操作 (Wayfinding operations)

供 `/wayfinder` 技能使用。**Map** 是单个 issue，包含多个作为子任务（tickets）的 **child** issues。

- **Map**：单个带有 `wayfinder:map` 标签的 issue，保存 Notes（笔记）/ Decisions-so-far（至今的决策）/ Fog body（迷雾主体）。运行 `gh issue create --label wayfinder:map` 创建。
- **Child ticket**：作为链接到 map 的 GitHub 子 issue（通过 sub-issues 接口或 `gh api` 使用）。未启用 sub-issues 时，将 child 写入 map body 的任务列表中，并在 child body 顶部写上 `Part of #<map>`。标签：`wayfinder:<type>`（`research`/`prototype`/`grilling`/`task`）。一旦被认领（claim），ticket 会分配给当前负责的开发者。
- **Blocking 阻塞关系**：使用 GitHub 原生的 issue 依赖关系——这是标准且在 UI 上直观可视的表达。使用 `gh api --method POST repos/<owner>/<repo>/issues/<child>/dependencies/blocked_by -F issue_id=<blocker-db-id>` 添加阻塞关联，其中 `<blocker-db-id>` 是 blocker 的数字 **database id**（通过 `gh api repos/<owner>/<repo>/issues/<n> --jq .id` 获取，_不是_ `#number` 或 `node_id`）。GitHub 会在 `issue_dependencies_summary.blocked_by` 字段中返回（只统计 open blockers）。如果此依赖机制不可用，则回退到 child body 顶部的 `Blocked by: #<n>, #<n>` 行。当所有 blockers 都关闭时，此 ticket 被视为 unblocked。
- **Frontier query 边界查询**：列出 map 中所有 open 状态 of child issues（`gh issue list --state open`，限制在 map 的 sub-issues / task list），过滤掉任何带有 open blocker 的（`issue_dependencies_summary.blocked_by > 0` 或 `Blocked by` 行中有 open 状态的 issue）或者已有负责人的 issue；按 map 中声明的顺序取第一个。
- **认领 (Claim)**：运行 `gh issue edit <n> --add-assignee @me` — 这是当前会话的第一次写入操作。
- **解决 (Resolve)**：运行 `gh issue comment <n> --body "<answer>"`，然后 `gh issue close <n>`，最后向 map 的 Decisions-so-far 追加上下文指针（主要结论与链接）。

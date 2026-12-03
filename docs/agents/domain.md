# 领域文档规范 (Domain Docs)

AI 技能探索 codebase 时，应如何消费此项目的领域文档（domain documentation）。

## 开始探索前必读

- 读取项目根目录的 **`CONTEXT.md`**，或
- 读取项目根目录的 **`CONTEXT-MAP.md`**（如果存在）——它会指向每个 context 对应的 `CONTEXT.md` 文件。请读取所有与当前任务相关的上下文文档。
- 读取 **`docs/adr/`** 下的决策文件——阅读与您将要修改的区域相关的 ADRs。在 multi-context 项目中，还需检查位于 `src/<context>/docs/adr/` 中的局部决策。

如果这些文件不存在，**请静默继续**。不要标记为缺失，也不要提前提议创建。`/domain-modeling` 技能（通过 `/grill-with-docs` 或 `/improve-codebase-architecture` 触发时）只会在术语或决策需要明确解决时懒创建它们。

## 目录结构

单上下文结构 (Single-context repo)（大多数项目的默认布局）：

```
/
├── CONTEXT.md
├── docs/adr/
│   ├── 0001-event-sourced-orders.md
│   └── 0002-postgres-for-write-model.md
└── src/
```

多上下文结构 (Multi-context repo)（当根目录存在 `CONTEXT-MAP.md` 时）：

```
/
├── CONTEXT-MAP.md
├── docs/adr/                          ← 全局系统设计决策
└── src/
    ├── ordering/
    │   ├── CONTEXT.md
    │   └── docs/adr/                  ← 针对该上下文的特定决策
    └── billing/
        ├── CONTEXT.md
        └── docs/adr/
```

## 遵循词汇表中的术语规范

当输出中需要命名某个领域概念（例如 issue 标题、重构建议、假设、测试名称）时，请**必须**使用 `CONTEXT.md` 中定义的术语。不要漂移到词汇表中已明确要求避免的同义词。

如果您需要的概念尚未存在于词汇表中，这是一个信号：要么您在发明本项目未使用的术语（请重新审视），要么确实存在定义缺口（请记录并用于 `/domain-modeling` 技能）。

## 标记与 ADR 的冲突

如果您的输出/方案与现有的 ADR 冲突，请明确指出，而不是静默覆盖：

> _与 ADR-0007 (event-sourced orders) 冲突 — 但由于以下原因值得重新讨论：…_

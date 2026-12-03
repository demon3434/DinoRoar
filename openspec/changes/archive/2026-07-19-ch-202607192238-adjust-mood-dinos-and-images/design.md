## Context

当前系统中，心情配置第 6 档“一般”对应“懒懒甲龙”，第 7 档“紧张”对应“缩壳甲龙”。这两个心情品种发生了重复，且“缩壳甲龙”原画绘制错误（含有六肢/多余的前爪，且没有明显的甲龙护甲和尾锤）。
同时，系统要求双端的图片规格、分辨率和数据库保持完全一致。经测定，原有的恐龙配置图片规范为：心情图统一是 `509x509` 像素，贴纸图统一是 `1024x1024` 像素。

## Goals / Non-Goals

**Goals:**
- 将心情第 6 档更名为“佛系迅猛龙”，更新 `legacy_key` 为 `Velociraptor`，贴纸 ID 1006 更新为“迅猛龙”。
- 替换并覆盖“缩壳甲龙”（ID 7 / 1007）的心情图，去除其前爪，使其符合带有坚硬背甲、尾锤、蜷缩委屈的形象。
- 处理好存量旧数据的兼容重定向，避免因英文字符标识变更导致已同步在服务端的历史日记展示崩溃。
- 将图片按双端尺寸规范（`509x509` 心情，`1024x1024` 贴纸）进行裁剪缩放，并在服务端（PNG）与 Android（WEBP）上精确落盘。
- 重构 `backend/app/main.py`，通过代码抽取将其行数控制在 500 行以内。
- 重新部署 186 服务端并构建 Android release-apk。

**Non-Goals:**
- 不修改除第 6、7 档外的其他恐龙心情名称或图案。
- 不修改解锁九宫格中所用的恐龙品种（目前仅包含霸王龙、三角龙、剑龙、翼手龙、腕龙）。

## Decisions

### Decision 1: 图像资源规格统一
- **决策**：使用 PIL (Pillow) 库将我们生成选定的 3 张图片进行缩放处理：
  - `mood_velociraptor_final_no_shadow.png` 缩放为 `509 x 509` 并保存为服务端的 `mood_velociraptor.png`，同时转换为 webp 格式保存为 Android 的 `mood_velociraptor.webp`。
  - `velociraptor_no_shadow.png` 缩放为 `1024 x 1024` 并保存为服务端的 `velociraptor.png`，同时转换为 webp 格式保存为 Android 的 `velociraptor.webp`。
  - `mood_ankylosaurus_scared.png` 缩放为 `509 x 509` 并覆盖保存为服务端的 `mood_ankylosaurus_scared.png`，同时转换为 webp 格式覆盖保存为 Android 的 `mood_ankylosaurus_scared.webp`。
- **理由**：保证新恐龙的显示效果和占用空间与原有一致，解决分辨率不匹配导致的排版问题。

### Decision 2: 历史数据平滑重定向
- **决策**：
  - 在服务端的 `LEGACY_REDIRECT` 字典中增加 `"Ankylosaurus": "Velociraptor"`。
  - 在 Android 端的 `DinoHelper.kt` 中保留对历史英文 Key `Ankylosaurus` 的映射，将其静默指向新版迅猛龙的 Drawable。
- **理由**：线上已存在以旧 `legacy_key`（`Ankylosaurus`）提交的日志记录。在做重定向后，这些存量日记在加载和重新计算心情分值时能够自动、平滑地转为新版迅猛龙，不需要直接改写历史日记数据库的大量文本。

### Decision 3: 服务端代码拆分重构（main.py）
- **决策**：将 `backend/app/main.py` 中一些独立的逻辑，例如 mDNS 的广播设置和启动管理代码，抽取到新建的 `backend/app/services/mdns.py` 中。
- **理由**：目前 `main.py` 共 509 行。重构后，可使其缩减到 460 行左右，完美契合 `AGENTS.md` 对单个 Python 文件不超过 500 行的强约束。

## Risks / Trade-offs

- **[Risk]**：Android 端本地数据库如果含有旧种子的缓存，会导致本地依然读取“懒懒甲龙”。
  - **Mitigation**：Android 客户端具备同步更新缓存机制。每次拉取接口时会利用 `/api/dino/config` 的返回结果覆盖 Room。但为了确保冷启动或断网状态下的初次数据对齐，我们也会将 `assets/dinos_init.json` 替换为最新版本。

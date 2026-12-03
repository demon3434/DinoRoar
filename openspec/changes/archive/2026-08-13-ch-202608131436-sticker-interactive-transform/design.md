## Context

目前手账日记中的贴纸数据以 `[sticker:id:x,y]` 的简易纯文本格式嵌入在 `log.content` 字段。Web 与 Android 仅支持简单的平面位移坐标映射，尺寸固定为 56x56，不支持任何缩放、旋转或翻转，且老版本 App 的过滤正则较为死板，易因格式变化导致明文残留。动机详见 `proposal.md`。

---

## Goals / Non-Goals

**Goals:**
- 定义贴纸多维变换（缩放、旋转、镜像）在协议层、Web前端渲染层、Android渲染层与交互层的具体对齐方式。
- 重构双端过滤贴纸的正则表达式为宽匹配，防范格式变动引入的明文外泄漏洞。
- 给出 Android 客户端多参数编辑交互（控制框+底部微调 Slider 抽屉）与自适应越界锁定截断算法设计。

**Non-Goals:**
- 不支持 Web 端的贴纸编辑操作（Web 端仅为查看和展示端）。
- 不支持 3D 旋转（如围绕 X 或 Y 轴的三维翻转，仅支持顺时针/逆时针 2D 平面旋转）。

---

## Decisions

### 决策点 1：序列化标记语法扩展与向后兼容
在保持离线优先文本内嵌模式的前提下，扩展贴纸语法：
`[sticker:stickerId:x,y,scale,rotation,flipH,flipV]`
- **解析正则**：
  `\[sticker:([^:]+):([0-9.-]+),([0-9.-]+)(?:,([0-9.-]+),([0-9.-]+),([0-1]),([0-1]))?\]`
  - 使用非捕获性可选匹配组 `(?:...)?` 来兼容历史数据。若历史日记中没有后四个参数，默认补齐为：`scale=1.0f`, `rotation=0.0f`, `flipH=false`, `flipV=false`。
- **宽过滤正则**：
  `\[sticker:[^\]]+\]`
  - 双端（Android/Web）提取正文时的 replace 统一升级为宽匹配正则，从根本上斩断新旧格式冲突引发的文本残留漏洞。

### 决策点 2：双端几何变换计算模型与渲染对齐
变换原点（Anchor）统一使用贴纸组件的几何中心（Center），变换链顺序统一设定为：
$$\text{Transform} = \text{Translation}(x, y) \rightarrow \text{Scale}(s) \rightarrow \text{Rotation}(\theta) \rightarrow \text{Flip}(H, V)$$
- **Web 端 (Jinja2 + JS)**：
  - 对 [`diary_detail.js`](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/static/js/diary_detail.js) 解析出来的每一个贴纸配置，使用绝对定位 `left` / `top` 控制 Translation。
  - 应用 CSS 样式：
    ```css
    transform-origin: center;
    transform: scale(${scale}) rotate(${rotation}deg) scale(${flipH ? -1 : 1}, ${flipV ? -1 : 1});
    ```
- **Android 端 (Jetpack Compose)**：
  - 对 `StickerViewerCanvas` 和 `StickerEditorCanvas` 中的贴纸 Box，使用 Compose 的 `Modifier.graphicsLayer` 转换：
    ```kotlin
    Modifier
        .offset((x * scaleX).dp, (y * scaleY).dp)
        .graphicsLayer(
            scaleX = scale * (if (flipH) -1f else 1f),
            scaleY = scale * (if (flipV) -1f else 1f),
            rotationZ = rotation
        )
    ```
  两端由于变换顺序、原点（中心点）和数学参数均 100% 物理对齐，因而渲染效果一致。

### 决策点 3：Android 编辑器交互设计与自适应限位
- **编辑交互与防滚动拦截**：
  - 双指手势在 56dp 小贴纸上操作精度较差。因此采用精美的**“点击选中贴纸 + 环绕悬浮控制柄”**的直观交互。
  - 选中贴纸时，四周渲染霓虹虚线框。各个角落与正方向挂载控制柄：
    - ↖️ 左上：垂直镜像翻转（Windows 画图风格，上下对称直角三角形，下半部实心，上半部空心）。
    - ↙️ 左下：水平镜像翻转（Windows 画图风格，左右对称直角三角形，左半部实心，右半部空心）。
    - ↗️ 右上：一键删除贴纸（白叉号）。
    - ↘️ 右下：等比缩放控制柄（↖ ↘ 斜向双箭头）。
    - ⬆️ 正上：带连接线延伸的旋转控制柄（实心圆背景，白色顺时针圆弧旋转箭头）。
    - ⬇️ 正下：重置控制按钮（一键将缩放、旋转、镜像重置为初始状态，带连接线延伸，实心圆内画重置箭头）。
  - **防滚动抢夺手势处理**：
    - 控制手势在滑动时，若超出 touch slop 阈值前很容易触发外层可滚动父容器（如 `verticalScroll`）的滚动，导致滑动中断。
    - **改进方案**：引入自定义 `detectDragGesturesWithoutTouchSlop` 替代 Compose 默认的 `detectDragGestures`。在触摸事件发生位移时立刻消费事件并进行操作，防止外层 Scrollable 接管手势。
- **自适应限位算法与缩放限制**：
  - 缩放范围限制在 $[1.0, 3.0]$ 之间。
  - 缩放会改变贴纸边界。在拖拽或调整缩放比时，左上角逻辑坐标 `x, y` 必须依照缩放因子 `scale` 实施动态 coercion：
    $$x_{\text{min}} = \max(0f, 28f \times (scale - 1f))$$
    $$x_{\text{max}} = 360f - 28f \times (scale + 1f)$$
    $$y_{\text{min}} = \max(0f, 28f \times (scale - 1f))$$
    $$y_{\text{max}} = \text{logicalHeight} - 28f \times (scale + 1f)$$
  - 贴纸在旋转时，允许贴纸的部分外角稍微溢出画布边缘。

---

## Risks / Trade-offs

- **[Risk] 贴纸大范围缩放后，高倍率下旋转溢出严重**
  - **Mitigation**：将缩放上限控制在 3.0 倍，且越界算法锁定其原图矩形框在画布边界，保证其旋转时的溢出处于可接受的视觉范围内。
- **[Risk] 历史旧版本 Android 客户端拉取新日记数据可能解析失败**
  - **Mitigation**：由于老版本无法解析带有 7 个参数的新标签，需要在发布新版 Web 端和 API 服务的同时，一并向应用商店/用户强制推送升级 Android 客户端，并在本次变更中将双端正文文本清理重构为宽匹配，作为未来属性再次扩展的防护罩。

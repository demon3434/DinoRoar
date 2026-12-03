# stickers Specification

## Purpose
TBD - created by archiving change ch-202607211721-redesign-child-stickers-page. Update Purpose after archive.
## Requirements
### Requirement: 贴纸仓库双栏重构与按系列选单切换
Web端孩子账号在我的贴纸页面 MUST 能够通过左侧分类导航查看不同的贴纸系列，右侧展示该分类下的贴纸卡片。

#### Scenario: 切换贴纸分类选单
- **WHEN** 用户点击左侧分类导航栏中的某一个贴纸系列
- **THEN** 右侧网格区域 MUST 更新为该系列下的贴纸卡片，且单次渲染卡片数不得超过该系列包含的总贴纸数

### Requirement: 贴纸卡片视觉与持存数量角标保留
贴纸卡片 MUST 保留原有的灰度滤镜、数量角标和描述展示规范。

#### Scenario: 持有数量大于 0 的贴纸卡片展示
- **WHEN** 用户某个贴纸的持有数量大于 0
- **THEN** 贴纸图片 MUST 显示彩色高亮，右上角展示红底白字圆形数量角标，卡片下方显示文字描述

#### Scenario: 持有数量等于 0 的贴纸卡片展示
- **WHEN** 用户某个贴纸的持有数量等于 0
- **THEN** 贴纸图片 MUST 应用灰度滤镜黑白显示，右上角隐藏数量角标，卡片下方显示兑换标价按钮

### Requirement: 贴纸持存品种数统计显示
系统 MUST 实时计算并展示各个分类以及全馆下用户当前持有的不同贴纸款数。

#### Scenario: 左侧导航与右侧面板标题品种数计算
- **WHEN** 系统加载完成资产配置与用户库存数据
- **THEN** 左侧分类选单和右侧面板标题 MUST 正确显示对应分类下 `count > 0` 的不同贴纸款数汇总


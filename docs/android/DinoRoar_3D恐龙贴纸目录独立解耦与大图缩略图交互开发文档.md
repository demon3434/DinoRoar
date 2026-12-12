# DinoRoar 3D恐龙贴纸目录独立解耦与双端对齐说明文档

## 1. 变更背景与架构解耦原则

依据 **《DinoRoar 开发者与 AI 协同约定》** 的“数据库主键规范化与双端数据一致性约定”，手账贴纸体系与心情恐龙配置体系在业务逻辑、物理资产及云端数据库存储上必须做到真正的**彻底解耦**。

此前 `3D恐龙` 系列贴纸（Sticker ID: 1001 ~ 1011）直接复用了心情恐龙（DinoConfig）的静态图片 URL。为彻底斩断跨业务线的隐式依赖，防止在贴纸包导入导出、数据迁移与客户端渲染时产生错乱，现对 3D 恐龙贴纸的物理文件路径及尺寸进行全新规范落地。

---

## 2. 贴纸物理目录与尺寸统一标准

### 2.1 存储路径与图片命名
- **服务端物理路径**：`backend/app/static/uploads/stickers/`
- **静态访问 URL 前缀**：`/static/uploads/stickers/`
- **图片尺寸规范**：标准手账贴纸统一调整并固定为 **`256 * 256`** 像素分辨率的 PNG 格式。

### 2.2 3D 恐龙贴纸资源映射清单

| 贴纸 ID (`id`) | 贴纸名称 (`name`) | 云端独立 URL 路径 (`image_url`) | 分辨率 |
| :--- | :--- | :--- | :--- |
| `1001` | 三角龙 | `/static/uploads/stickers/sticker_3d_triceratops.png` | 256×256 |
| `1002` | 翼手龙 | `/static/uploads/stickers/sticker_3d_pterodactyl.png` | 256×256 |
| `1003` | 霸王龙 | `/static/uploads/stickers/sticker_3d_t_rex.png` | 256×256 |
| `1004` | 雷龙 | `/static/uploads/stickers/sticker_3d_brachiosaurus.png` | 256×256 |
| `1005` | 剑龙 | `/static/uploads/stickers/sticker_3d_stegosaurus.png` | 256×256 |
| `1006` | 迅猛龙 | `/static/uploads/stickers/sticker_3d_velociraptor.png` | 256×256 |
| `1007` | 甲龙 | `/static/uploads/stickers/sticker_3d_ankylosaurus.png` | 256×256 |
| `1008` | 肿头龙 | `/static/uploads/stickers/sticker_3d_pachycephalosaurus.png` | 256×256 |
| `1009` | 副栉龙 | `/static/uploads/stickers/sticker_3d_parasaurolophus.png` | 256×256 |
| `1010` | 棘龙 | `/static/uploads/stickers/sticker_3d_spinosaurus.png` | 256×256 |
| `1011` | 双脊龙 | `/static/uploads/stickers/sticker_3d_dilophosaurus.png` | 256×256 |

---

## 3. Android 端改造指导

1. **零转换直传**：Android 客户端读取 `GET /api/stickers/config` 贴纸配置时，直接使用 API Payload 中返回的 `image_url`。无需在客户端本地编写复杂的“文件名替换映射表”或转换逻辑。
2. **预制资源更新**：若 Android 端本地（如 `drawable` 或本地缓存 Asset）存在预制的 3D 恐龙贴纸，需更新替换为 256×256 标准规格，文件名保持与 `sticker_3d_xxx.png` 格式齐平。
3. **选择托盘与日记渲染**：
   - 交互点选托盘（`StickerPickerActivity`）与日记编辑器（`LogCreateScreen.kt`）接收服务端数据后，直接按统一标准的 256×256 高清贴纸渲染。
   - 遵从手账贴纸上限约束：每篇日记最多允许添加 **`6`** 张贴纸。

---

## 4. Web 管理端交互提升记录

1. **导入解析全量横向滚动**：取消原有的 `+N` 截断折叠，改为可通过平滑滚动条左右无缝滑动预览包内**所有**贴纸。
2. **原图大图 Click-to-Zoom 预览**：点击预检解析弹窗中的任意贴纸缩略图，自动唤起 Lightbox 弹窗展示高清原图大图。

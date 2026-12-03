## Why

目前 Android 客户端贴纸商店内的 11 张 3D 恐龙贴纸图片资源（WebP 格式）与服务端最新的静态资源贴纸图片（PNG 格式）存在像素层面的不一致。不一致率在 10% ~ 25% 之间。这导致两端在贴纸展示及渲染上存在视觉差异。

本变更旨在利用无损 WebP 格式（lossless WebP）将服务端的最新 3D 恐龙系列贴纸同步转换并替换至 Android 本地资源目录中，实现像素级 100% 的视觉一致性，并优化打包体积。

## What Changes

### 1. Android 客户端贴纸图片替换
- 将服务端的 11 张最新 3D 恐龙系列图片（`sticker_3d_*.png`）通过无损 WebP（lossless WebP）格式转换并输出，直接覆盖 Android 项目中的本地对应 `sticker_3d_*.webp` 资源文件。
- 替换过程不需要修改任何 Kotlin 或 XML 代码逻辑。

## Capabilities

### New Capabilities
- 无

### Modified Capabilities
- `dino-android`: 替换 11 张 3D 恐龙系列贴纸的本地 WebP 资源。

## Impact

- **Android 端资源文件**：
  - `app/src/main/res/drawable/sticker_3d_triceratops.webp`
  - `app/src/main/res/drawable/sticker_3d_pterodactyl.webp`
  - `app/src/main/res/drawable/sticker_3d_t_rex.webp`
  - `app/src/main/res/drawable/sticker_3d_brachiosaurus.webp`
  - `app/src/main/res/drawable/sticker_3d_stegosaurus.webp`
  - `app/src/main/res/drawable/sticker_3d_velociraptor.webp`
  - `app/src/main/res/drawable/sticker_3d_ankylosaurus.webp`
  - `app/src/main/res/drawable/sticker_3d_pachycephalosaurus.webp`
  - `app/src/main/res/drawable/sticker_3d_parasaurolophus.webp`
  - `app/src/main/res/drawable/sticker_3d_spinosaurus.webp`
  - `app/src/main/res/drawable/sticker_3d_dilophosaurus.webp`

## Context

当管理员上传包含已存在系列名称的贴纸 Zip 包，并选择“追加/合并到现有同名系列”后，后端服务会遍历包中的每一张贴纸，并像处理全新贴纸一样将其写入数据库。这导致即使导入的贴纸与该系列下原有的某张贴纸完全同名同图片，数据库也会产生两个重名贴纸，并产生重复的 UUID 图片文件。

本设计旨在优化 [confirm_import_stickers](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/services/stickers/import_export.py#L205) 中的贴纸循环体逻辑，使同系列同名贴纸在导入时自动覆盖合并，且不累积冗余文件。

## Goals / Non-Goals

**Goals:**
- **同名就地覆盖**：如果导入系列中的贴纸与数据库中该系列下的未软删除贴纸同名，则直接修改老记录。
- **磁盘无用文件清理**：在替换图片路径时，主动物理删除老记录关联的旧图片文件，避免磁盘空耗。
- **字段同步（排除排序）**：将导入的新贴纸包含的 `description` 和 `exchange_price` 字段覆盖合并至原贴纸记录中，但不更改 `sort_order` 排序字段以保留既有的展示顺序。

**Non-Goals:**
- 不支持已软删除贴纸的找回。覆盖判断时仅匹配未软删除 (`is_deleted == False`) 的同名贴纸。
- 不影响冲突解决策略为 `skip` (跳过整个系列) 和 `rename` (重命名新建系列) 的行为。
- 不修改原贴纸的 `sort_order`，防止因为合并导入而导致数据库中同一系列内产生相同展示排位的索引冲突。

## Decisions

### 1. 冲突检测与定位
在贴纸遍历时，通过 `db.query` 查询当前系列下有无同名的非删除贴纸：
```python
existing_sticker = db.query(StickerConfig).filter(
    StickerConfig.series_id == series_id,
    StickerConfig.name == st_name,
    StickerConfig.is_deleted == False
).first()
```

### 2. 覆盖合并流程设计

如下 ASCII 图所展示的覆盖替换与清理过程：

```
                      开始遍历 Zip 包内贴纸
                                │
                                ▼
                   从数据库检索当前系列下是否已有
                   同名未删除的现有贴纸 record？
                              /      \
                             /        \
                          (是)        (否)
                           /            \
                          ▼              ▼
                 1. 生成新 UUID 图片名     1. 生成新 UUID 图片名
                    并写入磁盘                 并写入磁盘
                 2. 获取 record.image_url 2. 新建 StickerConfig 记录
                 3. 如果旧图存在，         3. 绑定 series_id 后落库
                    在磁盘上执行 os.remove
                 4. 更新 record 的描述、售价
                    与新图片 url (保留原排序)
```

### 3. 旧图片文件物理删除的安全性保障
物理删除旧图片文件时，提取原图片 URL 的文件名，优先在 [get_series_upload_dir](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/services/stickers/storage.py#L26) 目录下寻找；若未定位则利用 [STICKERS_UPLOAD_DIR](file:///e:/home/lyc/Documents/code/DinoRoar/backend/app/services/stickers/storage.py#L21) 兜底寻找，规避了直接用 `STATIC_DIR` 进行字符串替换在 Docker 挂载环境下的解析失效问题。
为了保证系统健壮性：
- 用 `try-except` 捕获所有 `OSError` 异常，即使删除老图片因权限、路径不存在等原因失败，也静默跳过，绝不干扰数据库事务的提交，确保导入工作流主线程稳定完成。

### 4. 采用“新 UUID 替换”而非“同名覆盖写入”的设计决策
如果在替换图片时保持原 UUID/文件名不变，仅重写对应的磁盘图片，会触发严重的客户端图片强缓存 Bug：
- **浏览器及 CDN 强缓存**：由于图片 URL (含有 UUID 的文件名) 保持一致，浏览器和网络缓存节点会认为资源未更改，从而直接读取旧的本地缓存图片，导致用户看不到图片更新。
- **Android Glide/Coil 缓存**：移动端的图片框架对相同的资源 URL 会有持久化磁盘缓存，如果 URL 保持不变，Android App 上将极难加载出更新后的图片。
因此，必须生成全新的 UUID 作为文件名并更新 URL，同时将旧的物理文件清除，这是最科学的缓存失效解决方案。

## Risks / Trade-offs

- **[风险] 写入时异常**：若先写入新 UUID 文件再更新 URL 并物理删除老文件，可在最大程度上保障数据安全；若写入中途失败，原图片不会被损坏，这比直接重写覆盖同名文件要安全得多。
- **[风险] 并发导入冲突**：当大批量导入同系列贴纸时，多线程或并发调用可能引起短暂的 `StickerConfig` 数据行锁定。由于该导入操作为管理员独占权限，并发风险极低。

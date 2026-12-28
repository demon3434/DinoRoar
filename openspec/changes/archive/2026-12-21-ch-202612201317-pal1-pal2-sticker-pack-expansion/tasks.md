## 1. 阶段零：公共静态物品抠图与 1080P/2K 高清超分底座升级

- [x] 1.1 在 `scripts/animated_sticker_toolkit/` 新增 `item_cutout.py`（≤500 行），实现黑底金框内窗裁剪 + 外围连通泛洪去黑（支持 `glow_cutout` 发光件走 `Luma-to-Alpha`）、固定底盘像素级中值模板差分剥离 + 柔边羽化，以及 `inspect_cutout_quality` 残边/黑晕/直线框/过掏空自动质检报告，并在 `__init__.py` 导出；通过 `py_compile` 与合成样本自检确认无黑边且暗色主体内部未被掏空
- [x] 1.2 扩展 `scripts/animated_sticker_toolkit/sprite_upscaler.py`（≤500 行），支持通过 `model_name` 切换本地 `realesrgan-x4plus-anime`、`realesrgan-x4plus` 与 `realesr-animevideov3`，补充 `<80px` 超迷你精灵多级超分能力并完整保留 `realesrgan → xbr → LANCZOS` 逐级安全降级链；通过样本对比确认多模型可正常调用与降级
- [x] 1.3 扩展 `scripts/animated_sticker_toolkit/frame_pipeline.py`（严格 ≤500 行），新增 `"item"` 类别、将 RealESRGAN 4× 超分覆盖扩展至 `≤320px` 实体图并超采样回 `440–512px`、解除 `<80px` 超迷你精灵旧版 `5×` 封顶至 `360–512px`，保持纯光晕法术走 `Luma-to-Alpha` + `LANCZOS` 并兜底全帧零留白裁切
- [x] 1.4 扩展 `backend/tests/test_animated_sticker_toolkit.py` 覆盖黑底去框泛洪（含暗色主体保护）、模板中值差分、`inspect_cutout_quality` 告警、`item` 类别缩放与超迷你精灵分辨率解封逻辑，运行 `.\venv\Scripts\python.exe -m pytest backend/tests/test_animated_sticker_toolkit.py` 确认全部通过，并扫描确认改动脚本均 `≤500` 行

## 2. 阶段一：《新仙剑奇侠传》全家桶童趣增补、质检图鉴与双服无损导入

- [x] 2.1 在 `scripts/game_assets/pal1/sticker_packer/` 新增 `catalog_items.py`（≤500 行），解析 `D:\Program Files\07.游戏\PalGame\all_item.act` 全部 253 条官方简体名称与精确 `(tsw_idx, frame_idx)` 映射，按复杂度梯度定价编排 `新仙剑神兵利器`（`1007`，`8~15` 蛋）、`新仙剑华服配饰`（`1008`，`3~10` 蛋）、`新仙剑灵草仙药`（`1009`，普通 `2` 蛋/华丽丹药灵芝 `3~4` 蛋）、`新仙剑奇珍宝物`（`1010`，`3~8` 蛋）且剔除少儿不宜项；运行校验脚本确认 0 越界、0 重名、名称均 `≤6` 字
- [x] 2.2 在 `scripts/game_assets/pal1/sticker_packer/` 新增 `catalog_expansion.py`（≤500 行），定义既有 4 系列追加条目（`新仙剑人物立绘` +天鬼皇 `10` 蛋、`新仙剑妖魔` +~22 战斗小怪 `5~8/10~15` 蛋、`新仙剑仙术` +~20 简单魔法与招式小特效 `5` 蛋及复杂漏网大招 `10~15` 蛋、`新仙剑人物动图` +~5 童趣生活动图 `5~10` 蛋）以及新增系列 `新仙剑萌宠奇趣`（`1005`）与 `新仙剑奇蛊法宝`（`1006`），严剔 `尸腐肉`/`化尸水` 等不适项并确保与存量 482 张老贴纸无重名
- [x] 2.3 升级 `scripts/game_assets/pal1/sticker_packer/pack_exporter.py`（≤500 行，必要时拆分打包模块），支持 `all_map1.tsw[38]` 透明 PNG 回退、多线程渲染 + `_GPU_LOCK` 互斥、`--preview-only` 暗底网格图鉴与 `inspect_cutout_quality` 自动告警报告，以及 `--build-zip` 输出双产物（ZIP 2.0 全量母包 + 与旧包差集校验后的纯增量补丁/新增系列 ZIP 2.0）；先做 `realesrgan-x4plus` vs `realesrgan-x4plus-anime` 静态物品样图对比选型
- [x] 2.4 运行 `pal1` `--preview-only` 生成全部新增/追加预览 WebP、自动质检告警报告与暗底网格图鉴，由 AI 主动抽检全部告警项与各系列图鉴并修复黑晕、残边、误掏或命名瑕疵直至干净，然后暂停并向用户提交总览暗底图鉴等待 **门禁 1** 确认
- [x] 2.5 【门禁 1 确认后执行】运行 `--build-zip` 更新权威全量母包存档至 `docs/贴纸素材/新仙剑/` 并生成纯增量补丁 ZIP 与 6 个新增独立系列 ZIP 2.0（断言增量补丁与既有 482 张老贴纸零重名），执行 `.\venv\Scripts\python.exe -m scripts.animated_sticker_toolkit verify <zip> --max-margin 0` 确认全部通过零留白逐帧验收
- [x] 2.6 先将《新仙剑》纯增量补丁 ZIP（`merge`）与 6 个新增独立系列 ZIP 2.0 导入 **186 测试服**（`192.168.7.186:8081`），核验既有 482 张老贴纸 `id` 与图片 URL 100% 未变更且全部新系列/新贴纸落入 `新仙剑奇侠传` 合集并可正常读取解码
- [x] 2.7 在 186 测试服验收通过后，分批将《新仙剑》纯增量补丁 ZIP 与 6 个新增独立系列 ZIP 2.0 无损导入 **玩客云正式服**，抽检老贴纸零改动与新贴纸在线解码展示正常

## 3. 阶段二：《仙剑奇侠传二》对称全家桶增补、质检图鉴与双服无损导入

- [x] 3.1 在 `scripts/game_assets/pal2/sticker_packer/` 新增 `catalog_items.py`（≤500 行），解析 `D:\Program Files\07.游戏\Pal2\Game_Data\Item.dat` 与 `PicLib\all_item.act` 对齐 `all_item.tsw` 奇数帧 `372×356` 手绘原画，严剔 `腐屍肉`/`屍蛆`/`血乳娘`/`化屍水`/`人參蛆` 等不适项，按梯度定价编排 `仙剑2神兵利器`（`2009`，`8~15` 蛋）、`仙剑2华服配饰`（`2010`，`3~10` 蛋）、`仙剑2灵草仙药`（`2011`，普通 `2` 蛋/华丽丹药灵芝 `3~4` 蛋）、`仙剑2奇珍宝物`（`2012`，`3~8` 蛋）；运行校验脚本确认 0 缺失、0 重名、名称均 `≤6` 字
- [x] 3.2 在 `scripts/game_assets/pal2/sticker_packer/` 新增 `catalog_expansion.py`（≤500 行），核验 `all_map1.tsw[23]`（王小虎-1）是否与现有立绘重复后编排既有系列追加条目（`仙剑2妖魔` +蜜蜂/蜂蛹/蝙蝠/小蜘蛛/鼠类 `5~8` 蛋、`仙剑2仙术`/`仙剑2苗疆奇蛊` +5 药效与小特效 `5` 蛋及华丽动效 `10` 蛋、`仙剑2人物立绘` 视核验结果补齐）及新增系列 `仙剑2萌宠奇趣`（`2008`）
- [x] 3.3 扩展 `scripts/game_assets/pal2/sticker_packer/pack_exporter.py`（≤500 行，超长则将打包与差集校验抽离至 `incremental_bundler.py`），接入公共 `item_cutout` 云纹底盘中值模板差分缓存、自动质检报告及 ZIP 2.0 双产物输出（全量母包 + 纯增量补丁/5 个新增系列 ZIP，断言增量补丁与既有 516 张老贴纸零重名）
- [x] 3.4 运行 `pal2` `--preview-only` 生成全部新增/追加预览 WebP、自动质检告警报告与暗底网格图鉴，由 AI 主动抽检全部告警项与各系列图鉴并清理残边/黄晕/误裁瑕疵直至干净，然后暂停并向用户提交总览暗底图鉴等待 **门禁 2** 确认
- [x] 3.5 【门禁 2 确认后执行】运行 `--build-zip` 输出《仙剑二》全量母包、纯增量补丁 ZIP 与 5 个新增独立系列 ZIP 2.0，执行 `.\venv\Scripts\python.exe -m scripts.animated_sticker_toolkit verify <zip> --max-margin 0` 确认全部通过零留白逐帧验收
- [x] 3.6 先将《仙剑二》纯增量补丁 ZIP（`merge`）与 5 个新增独立系列 ZIP 2.0 导入 **186 测试服**（`192.168.7.186:8081`），核验既有 516 张老贴纸 `id` 与图片 URL 100% 未变更且全部新系列/新贴纸落入 `仙剑奇侠传二` 合集并可正常读取解码
- [x] 3.7 在 186 测试服验收通过后，分批将《仙剑二》纯增量补丁 ZIP 与 5 个新增独立系列 ZIP 2.0 无损导入 **玩客云正式服**，抽检老贴纸零改动与新贴纸在线解码展示正常

## 5. 第二轮全量补齐、精准重分类与双服 100% 一致性验收

- [x] 5.1 全量收录原标记“少儿不宜”的毒蛊/腐肉/化尸水/尸蛆/血乳娘等项、新仙剑 `all_item.tsw[23]` 全部 24 件隐藏未引用物品、`3600` 组 26 件 + `3651` 蛊卵 + `4210/4211/4306/3902`、以及仙剑二 `3600` 组全部 81 件手绘原画与动态 `2006` 增补 7 项；修正仙剑二 8 处繁体名转简体、新仙剑 `3619 血海堂→血海棠`，完成 `神兵利器 / 华服配饰 / 灵草仙药 / 奇珍宝物` 精准重分类，并同步 `逍遥苗装` 至 186
- [x] 5.2 完成双服（`192.168.7.186:8081` 与 `192.168.7.52:8080`）及合并母包 ZIP 三端 100% 一致性校验：已安全清理两服历史重复错别字旧图 `逍遥苗装`（保留 `逍遥喵装`），并按方案 A 调价及母包 ZIP 顺序逐系列连续重排 `1..N`；`#8002 新仙剑奇侠传`（10 系列 / `867` 张）与 `#8003 仙剑奇侠传二`（12 系列 / `868` 张，合计 `1,735` 张）在母包 ZIP、186、玩客云三端的数量、价格、系列顺序、系列内部顺序完全全等；只读核验玩客云生产库确认孩子账号 `lirunyao` 已购 `292` 款贴纸与 `35` 套画布均 100% 零影响

## 4. 阶段三：文档同步与全仓自检收尾

- [x] 4.1 同步更新 `docs/reusable_modules_guide.md`（登记 `item_cutout.py` 与超分扩展导出 API）、`docs/DinoRoar_动图贴纸制作与帧裁剪规范.md`（补充 `item` 静态物品抠图超分规范与 `1005–1010`/`2008–2012` 分段）及 `scripts/game_assets/README.md`；本次不涉及服务端接口或 Android 改造，无需新增 `docs/android/` 对接文档
- [x] 4.2 复核本次全部新增/修改的脚本及三端源码物理行数均 `≤500` 行，重跑 `.\venv\Scripts\python.exe -m pytest backend/tests/test_animated_sticker_toolkit.py` 与 `git status` 检查确认无遗留临时垃圾或无关改动


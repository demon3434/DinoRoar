import io
import json
import sys
import zipfile
from pathlib import Path
from PIL import Image
import pytest

REPO_ROOT = Path(__file__).resolve().parents[2]
if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))

from scripts.animated_sticker_toolkit.cli import main as toolkit_cli_main
from scripts.animated_sticker_toolkit.frame_loader import (
    load_frames_from_dir,
    load_image_frames,
    scan_directory_to_manifest,
    slice_frames,
)
from scripts.animated_sticker_toolkit.frame_pipeline import (
    align_max_canvas,
    crop_sparse_particle_core,
    crop_union_bbox,
    process_animation_to_webp,
)
from scripts.animated_sticker_toolkit.item_cutout import (
    build_median_bg_template,
    cutout_framed_black_item,
    cutout_template_diff_item,
    inspect_cutout_quality,
)
from scripts.animated_sticker_toolkit.verifier import verify_sticker_zip
from scripts.animated_sticker_toolkit.zip_packager import write_zip_bundle


def _solid_frame(size, rect, color=(60, 180, 255, 255)) -> Image.Image:
    im = Image.new("RGBA", size, (0, 0, 0, 0))
    px = im.load()
    x0, y0, x1, y1 = rect
    for y in range(y0, y1):
        for x in range(x0, x1):
            px[x, y] = color
    return im


def test_union_crop_preserves_frame_displacement_and_zero_margins():
    # 帧 0 为带头肩轮廓的精灵在左侧，帧 1 整体向右平移 10px；联合包围盒 x=[10, 40) y=[15, 45) -> 30x30
    f0 = _solid_frame((80, 80), (10, 25, 30, 45), (255, 80, 80, 255))
    for y in range(15, 25):
        for x in range(14, 26):
            f0.putpixel((x, y), (255, 80, 80, 255))

    f1 = _solid_frame((80, 80), (20, 25, 40, 45), (80, 255, 80, 255))
    for y in range(15, 25):
        for x in range(24, 36):
            f1.putpixel((x, y), (80, 255, 80, 255))

    webp_bytes, (out_w, out_h), nf = process_animation_to_webp([f0, f1], kind="pixel", fps=5)
    assert nf == 2
    assert (out_w, out_h) == (150, 150)  # 30 * 5 (最近邻整数放大)

    with Image.open(io.BytesIO(webp_bytes)) as im:
        assert im.mode == "RGBA"
        im.seek(0)
        p0 = im.convert("RGBA")
        # 第 0 帧左侧贴边不透明、右侧 [100..149] 全透明
        assert p0.getpixel((2, 75))[3] == 255
        assert p0.getpixel((135, 75))[3] == 0

        im.seek(1)
        p1 = im.convert("RGBA")
        # 第 1 帧左侧 [0..49] 全透明、右侧贴边不透明，帧间位移 100% 保持
        assert p1.getpixel((10, 75))[3] == 0
        assert p1.getpixel((148, 75))[3] == 255


def test_align_max_canvas_center_vs_bottom_center():
    tall = _solid_frame((40, 60), (10, 10, 30, 60), (255, 0, 0, 255))
    short = _solid_frame((40, 30), (10, 0, 30, 30), (0, 255, 0, 255))

    centered = align_max_canvas([tall, short], align_mode="center")
    assert centered[1].getchannel("A").getbbox() == (10, 15, 30, 45)

    bottom_aligned = align_max_canvas([tall, short], align_mode="bottom_center")
    # 水平居中且脚底精确贴合 y=60
    assert bottom_aligned[1].getchannel("A").getbbox() == (10, 30, 30, 60)

    cropped = crop_union_bbox([tall, short], pad=0, align_mode="bottom_center")
    assert cropped[0].size == (20, 50)
    assert cropped[1].getchannel("A").getbbox() == (0, 20, 20, 50)


def test_glow_then_crop_preserves_dim_pixels_and_removes_black_box():
    frames = []
    for _ in range(2):
        im = Image.new("RGBA", (120, 120), (0, 0, 0, 255))
        px = im.load()
        for y in range(40, 80):
            for x in range(30, 70):
                px[x, y] = (240, 180, 80, 255)
        # 微弱有效光晕点（luma=26 > black_floor=20），绝不可被当成噪点切掉
        px[24, 60] = (26, 20, 10, 255)
        frames.append(im)

    # 关闭稀疏粒子外圈裁切，纯粹验证去黑底后再严格按 alpha>0 联合裁切绝不丢失单个微弱像素
    webp_bytes, (out_w, out_h), nf = process_animation_to_webp(
        frames, kind="magic", fps=12, remove_black_glow=True, trim_sparse_particles=False
    )
    assert nf == 2
    # 原裁切矩形 x=[24,70) y=[40,80) 即 46x40 -> magic (<220) 2x 放大为 92x80
    assert (out_w, out_h) == (92, 80)
    with Image.open(io.BytesIO(webp_bytes)) as im:
        im.seek(0)
        rgba = im.convert("RGBA")
        assert rgba.getchannel("A").getbbox() == (0, 0, 92, 80)
        assert rgba.getpixel((0, 40))[3] > 0


def test_filter_shadow_frames_can_be_disabled_for_dark_subjects():
    dark_boss = _solid_frame((60, 60), (10, 10, 50, 50), (8, 8, 10, 255))
    bright_hit = _solid_frame((60, 60), (10, 10, 50, 50), (200, 50, 50, 255))

    # 默认 combat 开启阴影过滤：dark_boss (RGB 均值 < 12) 被剔除，只剩 1 帧
    _, _, nf_filtered = process_animation_to_webp([dark_boss, bright_hit], kind="combat")
    assert nf_filtered == 1

    # 显式关闭阴影过滤：两帧均保留
    _, _, nf_kept = process_animation_to_webp(
        [dark_boss, bright_hit], kind="combat", filter_shadow_frames=False
    )
    assert nf_kept == 2


def test_frame_loader_natural_sort_rpgviewer_and_gif_expand(tmp_path):
    seq_dir = tmp_path / "seq"
    seq_dir.mkdir()
    _solid_frame((20, 20), (0, 0, 20, 20), (10, 0, 0, 255)).save(seq_dir / "1.png")
    _solid_frame((20, 20), (0, 0, 20, 20), (20, 0, 0, 255)).save(seq_dir / "2.png")
    _solid_frame((20, 20), (0, 0, 20, 20), (100, 0, 0, 255)).save(seq_dir / "10.png")

    loaded = load_frames_from_dir(seq_dir)
    assert [f.getpixel((10, 10))[0] for f in loaded] == [10, 20, 100]

    rpg_dir = tmp_path / "rpg"
    rpg_dir.mkdir()
    _solid_frame((20, 20), (0, 0, 20, 20), (1, 10, 10, 255)).save(rpg_dir / "27-2.png")
    _solid_frame((20, 20), (0, 0, 20, 20), (2, 10, 10, 255)).save(rpg_dir / "27-1.png")
    _solid_frame((20, 20), (0, 0, 20, 20), (9, 10, 10, 255)).save(rpg_dir / "28-1.png")

    g27 = load_frames_from_dir(rpg_dir, group_id=27)
    assert len(g27) == 2
    assert [f.getpixel((5, 5))[0] for f in g27] == [2, 1]
    assert len(slice_frames(g27, single_frame_index=1)) == 1
    assert len(slice_frames(g27, frame_indices=[0])) == 1
    assert len(slice_frames(g27, frame_slice=[0, 2])) == 2

    gif_path = tmp_path / "anim.gif"
    f_a = _solid_frame((24, 24), (2, 2, 20, 20), (255, 0, 0, 255))
    f_b = _solid_frame((24, 24), (4, 4, 22, 22), (0, 0, 255, 255))
    f_a.save(gif_path, save_all=True, append_images=[f_b], duration=100, loop=0)
    gif_frames = load_image_frames(gif_path)
    assert len(gif_frames) == 2


def test_scan_directory_and_cli_build_verify_e2e(tmp_path):
    raw_root = tmp_path / "pal2_raw"
    (raw_root / "仙剑二人物动图" / "01_王小虎正动作").mkdir(parents=True)
    (raw_root / "仙剑二立绘").mkdir(parents=True)

    # 带 20px 透明边的像素序列帧
    _solid_frame((60, 80), (20, 20, 40, 60), (255, 160, 0, 255)).save(
        raw_root / "仙剑二人物动图" / "01_王小虎正动作" / "1.png"
    )
    _solid_frame((60, 80), (22, 20, 42, 60), (255, 180, 0, 255)).save(
        raw_root / "仙剑二人物动图" / "01_王小虎正动作" / "2.png"
    )
    _solid_frame((100, 120), (15, 10, 85, 110), (80, 160, 255, 255)).save(
        raw_root / "仙剑二立绘" / "01_沈欺霜.png"
    )

    manifest = scan_directory_to_manifest(raw_root, start_series_id=2001, start_sort_order=201)
    by_name = {s["name"]: s for s in manifest["series"]}
    assert by_name["仙剑二人物动图"]["items"][0]["kind"] == "pixel"
    assert len(by_name["仙剑二人物动图"]["items"][0]["name"]) <= 6
    assert by_name["仙剑二立绘"]["items"][0]["kind"] == "portrait"

    manifest_path = tmp_path / "pal2_manifest.json"
    out_dir = tmp_path / "out"
    assert toolkit_cli_main([
        "init-manifest",
        "--input-dir", str(raw_root),
        "-o", str(manifest_path),
    ]) == 0
    assert manifest_path.is_file()

    assert toolkit_cli_main([
        "build",
        "--manifest", str(manifest_path),
        "--base-dir", str(raw_root),
        "--out-dir", str(out_dir),
        "--combined-name", "pal2_all.zip",
        "--verify",
    ]) == 0

    assert (out_dir / "preview_仙剑二人物动图.png").is_file()
    assert (out_dir / "preview_仙剑二立绘.png").is_file()
    combined_zip = out_dir / "pal2_all.zip"
    rep = verify_sticker_zip(combined_zip, max_margin=0)
    assert rep.passed is True
    assert rep.zero_margin_count == 2

    # pack-single 子命令测试
    single_out = out_dir / "single.webp"
    assert toolkit_cli_main([
        "pack-single",
        str(raw_root / "仙剑二人物动图" / "01_王小虎正动作"),
        "-o", str(single_out),
        "--kind", "pixel",
    ]) == 0
    assert single_out.is_file()


def test_verifier_detects_transparent_margins_and_long_names(tmp_path):
    # 故意构造一张带 10px 留白的贴纸和超过 6 字的贴纸名称
    padded_img = _solid_frame((50, 50), (10, 10, 40, 40), (255, 0, 0, 255))
    buf = io.BytesIO()
    padded_img.save(buf, format="WEBP", lossless=True)

    bad_zip = tmp_path / "bad.zip"
    payload = [{
        "meta": {"id": 2099, "name": "不良测试", "sort_order": 299},
        "dir_name": "series_2099_不良测试",
        "series_json": {
            "series_name": "不良测试",
            "sort_order": 299,
            "description": "",
            "stickers": [{
                "name": "这是一个七个字名称",
                "image_file": "bad.webp",
                "sort_order": 1,
                "exchange_price": 10,
                "description": "",
            }],
        },
        "webp_files": [("bad.webp", buf.getvalue())],
    }]
    write_zip_bundle(payload, bad_zip)

    rep = verify_sticker_zip(bad_zip, max_margin=0)
    assert rep.passed is False
    assert len(rep.results) == 1
    err_text = " ".join(rep.results[0].errors)
    assert "超过 6 字上限" in err_text
    assert "超标透明留白" in err_text
    assert toolkit_cli_main(["verify", str(bad_zip)]) == 1


def test_sparse_particle_core_crop_trims_outer_sparks_for_glow_magic():
    # 构造 200x200 黑底发光图：中心 [70..130, 70..130] 为密集亮块，最外缘四角仅零星 1px 淡蓝雪点
    frames = []
    for fi in range(3):
        im = Image.new("RGBA", (200, 200), (0, 0, 0, 255))
        px = im.load()
        for y in range(70, 130):
            for x in range(70, 130):
                px[x, y] = (180, 220, 255, 255)
        # 最外圈 4 个极淡单像素飞屑（总能量占比 < 0.25%）
        px[2 + fi, 100] = (35, 40, 50, 255)
        px[196 - fi, 100] = (35, 40, 50, 255)
        px[100, 3 + fi] = (35, 40, 50, 255)
        px[100, 195 - fi] = (35, 40, 50, 255)
        frames.append(im)

    # 默认自动启用稀疏粒子核心裁切（kind="magic" + remove_black_glow=True）
    webp_bytes, (out_w, out_h), nf = process_animation_to_webp(
        frames, kind="magic", fps=12, remove_black_glow=True
    )
    assert nf == 3
    # 稀疏外圈雪屑被切净，仅中心 60x60 经 magic <220 策略 2x 放大为 120x120，且四边保持 L=T=R=B=0
    assert (out_w, out_h) == (120, 120)
    with Image.open(io.BytesIO(webp_bytes)) as im:
        im.seek(0)
        assert im.convert("RGBA").getchannel("A").getbbox() == (0, 0, 120, 120)


def test_sparse_particle_core_single_frame_and_solid_entity_protection():
    # 1. 单帧主体保护：f0 在右下角，f1 在左上角，两帧各占该帧 100% 能量 (>3%)，四边绝不可被误切
    f0 = _solid_frame((200, 200), (160, 160, 200, 200), (200, 220, 255, 255))
    f1 = _solid_frame((200, 200), (0, 0, 12, 12), (200, 220, 255, 255))
    protected = crop_sparse_particle_core([f0, f1])
    assert protected[0].size == (200, 200)

    # 2. 实体法术保护：kind="magic" 且 remove_black_glow=False 时默认不触发粒子裁切，保留边缘点
    solid_magic = _solid_frame((200, 200), (70, 70, 130, 130), (255, 200, 60, 255))
    solid_magic.putpixel((0, 100), (255, 200, 60, 255))
    solid_magic.putpixel((199, 100), (255, 200, 60, 255))
    webp_bytes, (out_w, out_h), _ = process_animation_to_webp(
        [solid_magic, solid_magic.copy()], kind="magic", fps=12, remove_black_glow=False
    )
    assert (out_w, out_h) == (400, 120)  # 200x60 -> 2x 放大，x=[0..199] 完整保留


def test_cutout_framed_black_item_removes_frame_preserves_dark_interior():
    # 构造 236x148 青铜金框 + 纯黑内底 + 亮色金属剑身内嵌深色中心块（RGB=5,5,5）
    im = Image.new("RGBA", (236, 148), (210, 168, 78, 255))
    px = im.load()
    for y in range(25, 120):
        for x in range(60, 174):
            px[x, y] = (0, 0, 0, 255)
    # 银色外框包裹暗色内部纹理（不与外围纯黑连通）
    for y in range(50, 95):
        for x in range(95, 140):
            px[x, y] = (180, 185, 200, 255)
    for y in range(60, 85):
        for x in range(105, 130):
            px[x, y] = (5, 5, 5, 255)

    out = cutout_framed_black_item(im, inset_box=(60, 25, 174, 120), black_tol=18)
    assert out.size == (114, 95)
    # 原内窗左上角外黑已变透明，主体中心不连通的暗核仍保持 100% 不透明
    assert out.getpixel((0, 0))[3] == 0
    assert out.getpixel((57, 47))[3] == 255
    assert out.getpixel((38, 28))[3] == 255


def test_cutout_framed_black_item_remove_interior_black_flag():
    # 构造带纯黑闭合内孔的亮色环形物件
    im = Image.new("RGBA", (236, 148), (210, 168, 78, 255))
    px = im.load()
    for y in range(25, 120):
        for x in range(60, 174):
            px[x, y] = (0, 0, 0, 255)
    for y in range(45, 100):
        for x in range(90, 145):
            px[x, y] = (80, 220, 120, 255)
    for y in range(58, 86):
        for x in range(104, 131):
            px[x, y] = (0, 0, 0, 255)

    kept = cutout_framed_black_item(im, inset_box=(60, 25, 174, 120), black_tol=18)
    assert kept.getpixel((57, 47))[3] == 255
    assert kept.getpixel((35, 30))[3] == 255

    cleaned = cutout_framed_black_item(
        im, inset_box=(60, 25, 174, 120), black_tol=18, remove_interior_black=True
    )
    assert cleaned.getpixel((0, 0))[3] == 0
    assert cleaned.getpixel((57, 47))[3] == 0
    assert cleaned.getpixel((35, 30))[3] == 255


def test_cutout_template_diff_item_removes_patterned_disc():
    # 构造 5 张共享相同纹理底盘 + 各异前景的 120x120 图像
    samples = []
    for i in range(5):
        bg = Image.new("RGBA", (120, 120), (0, 0, 0, 0))
        bpx = bg.load()
        for y in range(10, 110):
            for x in range(10, 110):
                bpx[x, y] = (210 + (x % 15), 195 + (y % 15), 130, 255)
        # 在不同位置画小前景块，使每像素中值仍为底盘
        fx0 = 15 + i * 18
        for y in range(45, 75):
            for x in range(fx0, min(110, fx0 + 16)):
                bpx[x, y] = (40, 140, 220, 255)
        samples.append(bg)

    tpl = build_median_bg_template(samples)
    cut = cutout_template_diff_item(samples[2], tpl, diff_tol=18, soft_tol=36)
    # 底盘四角变透明，前景中心保持不透明
    assert cut.getpixel((20, 20))[3] == 0
    assert cut.getpixel((59, 60))[3] == 255
    assert cut.getchannel("A").getbbox() == (51, 45, 67, 75)


def test_mode_template_and_interior_hole_cutout():
    # 构造 5 帧含中心闭合圆环与大量中心重合暗块的样本栈（模拟中值被中心覆盖污染）
    # 3 帧空底盘 + 2 帧不同前景，且测试图是一个内部包住底盘的闭合方环 + 1 个零散撞色噪点
    bg_base = Image.new("RGBA", (100, 100), (0, 0, 0, 0))
    bpx = bg_base.load()
    for y in range(5, 95):
        for x in range(5, 95):
            bpx[x, y] = (232, 224, 178, 255)

    samples = [bg_base.copy() for _ in range(3)]
    for i in range(2):
        im = bg_base.copy()
        px = im.load()
        for y in range(30, 70):
            for x in range(30, 70):
                px[x, y] = (30 + i * 20, 50, 90, 255)
        samples.append(im)

    tpl = build_median_bg_template(samples, method="mode")
    assert tpl.getpixel((50, 50)) == (232, 224, 178, 255)

    # 构造带内部闭合底盘大孔（[40..60, 40..60] = 400px >= 20）的绿色方环
    ring = bg_base.copy()
    rpx = ring.load()
    for y in range(25, 75):
        for x in range(25, 75):
            if not (40 <= x < 60 and 40 <= y < 60):
                rpx[x, y] = (40, 180, 90, 255)
    # 放入 1 个孤立撞色点（面积 1 < min_interior_hole_px=20）应被保护不打穿
    rpx[30, 30] = (232, 224, 178, 255)

    cut = cutout_template_diff_item(
        ring,
        tpl,
        diff_tol=6,
        soft_tol=18,
        remove_interior_bg=True,
        interior_diff_tol=4,
        min_interior_hole_px=20,
    )
    assert cut.getpixel((10, 10))[3] == 0
    assert cut.getpixel((50, 50))[3] == 0
    assert cut.getpixel((30, 30))[3] == 255
    assert cut.getpixel((35, 35))[3] == 255


def test_inspect_cutout_quality_flags_dark_halo_and_empty():
    empty_im = Image.new("RGBA", (60, 60), (0, 0, 0, 0))
    rep_empty = inspect_cutout_quality(empty_im, name="空图")
    assert rep_empty.passed is False
    assert any(i.code == "empty" for i in rep_empty.issues)

    # 构造外轮廓全部为纯黑的矩形 -> 同时触发 dark_halo 与 frame_residue
    halo_im = Image.new("RGBA", (60, 60), (10, 10, 10, 255))
    rep_halo = inspect_cutout_quality(halo_im, name="黑边残框")
    codes = {i.code for i in rep_halo.issues}
    assert "dark_halo" in codes
    assert "frame_residue" in codes

    # 干净彩色圆形主体应无告警
    clean_im = Image.new("RGBA", (80, 80), (0, 0, 0, 0))
    cpx = clean_im.load()
    for y in range(80):
        for x in range(80):
            if (x - 40) ** 2 + (y - 40) ** 2 <= 30 ** 2:
                cpx[x, y] = (230, 120, 90, 255)
    rep_clean = inspect_cutout_quality(clean_im, name="干净圆珠")
    assert rep_clean.passed is True


def test_item_kind_and_min_long_edge_hd_upscale_zero_margin():
    # 1) 静态物品 90x70 -> item 类别自动放大至 460–512px 且四边零留白
    item_img = _solid_frame((110, 90), (10, 10, 100, 80), (220, 170, 60, 255))
    webp_item, (iw, ih), nf_item = process_animation_to_webp(
        [item_img], kind="item", fps=1, upscale_max_dim=320
    )
    assert nf_item == 1
    assert 460 <= max(iw, ih) <= 512
    with Image.open(io.BytesIO(webp_item)) as wim:
        assert wim.convert("RGBA").getchannel("A").getbbox() == (0, 0, iw, ih)

    # 2) 超迷你 20x20 精灵传 min_long_edge=360 -> 触发两级超分并稳定在 360x360 零留白
    mini_f0 = _solid_frame((24, 24), (2, 2, 22, 22), (255, 220, 80, 255))
    mini_f1 = _solid_frame((24, 24), (2, 2, 22, 22), (255, 190, 60, 255))
    webp_mini, (mw, mh), nf_mini = process_animation_to_webp(
        [mini_f0, mini_f1], kind="pixel", fps=5, min_long_edge=360, upscale_max_dim=320
    )
    assert nf_mini == 2
    assert max(mw, mh) >= 360 and max(mw, mh) <= 512
    with Image.open(io.BytesIO(webp_mini)) as wim:
        wim.seek(0)
        assert wim.convert("RGBA").getchannel("A").getbbox() == (0, 0, mw, mh)


def test_find_ffmpeg_relative_and_assert_upscaler_ready():
    from scripts.animated_sticker_toolkit import assert_upscaler_ready, resolve_hd_min_long_edge
    from scripts.animated_sticker_toolkit.sprite_upscaler import _find_ffmpeg_exe

    ff = _find_ffmpeg_exe()
    assert ff is not None and ff.is_file()
    info = assert_upscaler_ready(require_ffmpeg=True)
    assert Path(info["realesrgan_exe"]).is_file()
    assert Path(info["ffmpeg_exe"]).is_file()

    # 高清长边自动解析规则验证
    assert resolve_hd_min_long_edge("magic", 23, remove_black_glow=True) == 360
    assert resolve_hd_min_long_edge("magic", 200, remove_black_glow=True) == 400
    assert resolve_hd_min_long_edge("combat", 260, remove_black_glow=False) == 440
    assert resolve_hd_min_long_edge("pixel", 150, remove_black_glow=False) == 440
    assert resolve_hd_min_long_edge("combat", 380, remove_black_glow=False) == 0


def test_preglow_upscale_tiny_magic_hd_zero_margin():
    # 模拟 24x24 黑底星光 2 帧动画，开启前置 RealESRGAN-x4plus + 自动高清下限 -> >=360px 零留白
    frames = []
    for fi in range(2):
        im = Image.new("RGBA", (40, 40), (0, 0, 0, 255))
        px = im.load()
        for y in range(10, 30):
            for x in range(10, 30):
                dist = abs(x - 20) + abs(y - 20)
                if dist <= 9 + fi:
                    val = max(40, 255 - dist * 20)
                    px[x, y] = (val, val, min(255, val + 30), 255)
        frames.append(im)

    webp_bytes, (ow, oh), nf = process_animation_to_webp(
        frames,
        kind="magic",
        fps=10,
        remove_black_glow=True,
        upscale_max_dim=320,
        preglow_upscale=True,
        strict_upscaler=True,
        auto_hd_floor=True,
    )
    assert nf == 2
    assert 360 <= max(ow, oh) <= 512
    with Image.open(io.BytesIO(webp_bytes)) as wim:
        for i in range(wim.n_frames):
            wim.seek(i)
            assert wim.convert("RGBA").size == (ow, oh)
        wim.seek(0)
        bb = wim.convert("RGBA").getchannel("A").getbbox()
        assert bb is not None and bb[0] >= 0 and bb[2] <= ow




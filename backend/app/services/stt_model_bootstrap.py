import logging
import shutil
import tarfile
import threading
import time
import urllib.request
import zipfile
from pathlib import Path
from typing import BinaryIO, Optional

from ..config import settings
from .stt_model_catalog import get_models_dir, invalidate_sha256_cache
from .stt_model_store import (
    SttModelConfigEntry,
    get_model_config,
    list_model_configs,
)

logger = logging.getLogger("STTModelBootstrap")

_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) DinoRoar-Server/1.0"
_CHUNK_SIZE = 512 * 1024
_MAX_DOWNLOAD_RETRIES = 6

_BOOTSTRAP_LOCK = threading.Lock()
_STATE_LOCK = threading.Lock()
_RUNTIME_STATES: dict[str, dict] = {}


def _set_state(model_id: str, status: str, progress: int = 0, error: str = "") -> None:
    with _STATE_LOCK:
        _RUNTIME_STATES[model_id] = {
            "status": status,
            "progress": max(0, min(99, int(progress))),
            "error": error,
        }


def _clear_state(model_id: str) -> None:
    with _STATE_LOCK:
        _RUNTIME_STATES.pop(model_id, None)


def get_bootstrap_runtime_states() -> dict[str, dict]:
    """返回各模型当前后台下载实时状态快照"""
    with _STATE_LOCK:
        return {k: dict(v) for k, v in _RUNTIME_STATES.items()}


def _stream_download_url(
    url: str,
    dest: Path,
    on_progress: Optional[callable] = None,
) -> None:
    """支持 HTTP Range 断点续传与断流自动重试的流式下载器"""
    total = 0
    downloaded = 0
    last_err: Optional[Exception] = None

    for attempt in range(1, _MAX_DOWNLOAD_RETRIES + 1):
        headers = {"User-Agent": _USER_AGENT}
        if downloaded > 0:
            headers["Range"] = f"bytes={downloaded}-"

        req = urllib.request.Request(url, headers=headers)
        try:
            with urllib.request.urlopen(req, timeout=120) as resp:
                status_code = getattr(resp, "status", None) or resp.getcode()
                content_len = int(resp.headers.get("Content-Length") or 0)

                if downloaded > 0 and status_code == 206:
                    mode = "ab"
                    if total == 0 and content_len > 0:
                        total = downloaded + content_len
                else:
                    mode = "wb"
                    downloaded = 0
                    if content_len > 0:
                        total = content_len

                with dest.open(mode) as out:
                    while True:
                        chunk = resp.read(_CHUNK_SIZE)
                        if not chunk:
                            break
                        out.write(chunk)
                        downloaded += len(chunk)
                        if on_progress and total > 0:
                            on_progress(downloaded, total)

            if total > 0 and downloaded < total:
                raise RuntimeError(f"下载连接提前中断 ({downloaded}/{total} bytes)")
            return
        except Exception as exc:
            last_err = exc
            if attempt < _MAX_DOWNLOAD_RETRIES:
                wait_sec = min(2 * attempt, 8)
                logger.warning(
                    f"下载中断，第 {attempt}/{_MAX_DOWNLOAD_RETRIES} 次重试（已下 {downloaded} bytes），{wait_sec}s 后续传 ({url}): {exc}"
                )
                time.sleep(wait_sec)
            else:
                break

    raise RuntimeError(f"重试 {_MAX_DOWNLOAD_RETRIES} 次后仍下载失败: {last_err}")


def validate_extracted_files(src: SttModelConfigEntry, work_dir: Path) -> None:
    """按动态配置的 required_files 通用校验单文件或多权重模型完整性"""
    total_onnx_bytes = 0
    for fname in src.required_files:
        fpath = work_dir / fname
        if not fpath.is_file():
            raise RuntimeError(f"缺失必需模型文件: {fname}")
        size = fpath.stat().st_size
        if fname.endswith(".onnx"):
            if size < 1024 * 1024:
                raise RuntimeError(f"模型权重文件体积过小 ({size} bytes): {fname}")
            total_onnx_bytes += size
        elif fname == "tokens.txt" and size < 512:
            raise RuntimeError(f"词表文件体积异常 ({size} bytes): {fname}")

    if total_onnx_bytes < src.min_total_onnx_bytes:
        raise RuntimeError(
            f"模型权重总体积异常 ({total_onnx_bytes} bytes < 最小阈值 {src.min_total_onnx_bytes} bytes)"
        )


def _try_download_from_file_mirrors(src: SttModelConfigEntry, work_dir: Path) -> bool:
    """优先从国内单文件镜像源（魔搭 / HF-Mirror 等）逐个拉取文件"""
    onnx_files = [f for f in src.required_files if f.endswith(".onnx")]
    onnx_count = max(len(onnx_files), 1)

    for base in src.file_mirror_bases:
        try:
            logger.info(f"[{src.id}] 尝试单文件镜像源: {base}")
            onnx_done = 0
            for fname in src.required_files:
                url = f"{base}/{fname}"
                dest = work_dir / fname

                def _progress_cb(dl: int, total: int, fn: str = fname, done_idx: int = onnx_done) -> None:
                    if fn.endswith(".onnx"):
                        seg = 88.0 / onnx_count
                        pct = int(done_idx * seg + (dl * seg / max(total, 1)))
                        _set_state(src.id, "downloading", progress=pct)

                _stream_download_url(url, dest, on_progress=_progress_cb)
                if fname.endswith(".onnx"):
                    onnx_done += 1

            validate_extracted_files(src, work_dir)
            return True
        except Exception as exc:
            logger.warning(f"[{src.id}] 单文件镜像源拉取失败 ({base}): {exc}")
            for fname in src.required_files:
                (work_dir / fname).unlink(missing_ok=True)
    return False


def _try_download_from_tar_archive(src: SttModelConfigEntry, work_dir: Path) -> bool:
    """从 .tar.bz2 归档镜像源拉取并按 required_files 提取目标文件"""
    tar_tmp = work_dir / "fallback_archive.tar.bz2"
    required_set = set(src.required_files)

    for url in src.fallback_tar_bz2_urls:
        try:
            logger.info(f"[{src.id}] 尝试归档镜像源: {url}")
            _stream_download_url(
                url,
                tar_tmp,
                on_progress=lambda dl, total: _set_state(
                    src.id, "downloading", progress=int(dl * 82 / max(total, 1))
                ),
            )
            _set_state(src.id, "downloading", progress=85)
            with tarfile.open(tar_tmp, "r:bz2") as tar:
                for member in tar.getmembers():
                    if not member.isfile():
                        continue
                    basename = Path(member.name).name
                    if basename in required_set:
                        extracted = tar.extractfile(member)
                        if extracted is not None:
                            with extracted, (work_dir / basename).open("wb") as out:
                                shutil.copyfileobj(extracted, out, length=_CHUNK_SIZE)

            tar_tmp.unlink(missing_ok=True)
            validate_extracted_files(src, work_dir)
            return True
        except Exception as exc:
            logger.warning(f"[{src.id}] 归档镜像源失败 ({url}): {exc}")
            tar_tmp.unlink(missing_ok=True)
            for fname in src.required_files:
                (work_dir / fname).unlink(missing_ok=True)
    return False


def _ensure_single_model(src: SttModelConfigEntry, force: bool = False) -> None:
    models_dir = get_models_dir()
    target_zip = models_dir / src.archive_name
    if not force and target_zip.is_file() and target_zip.stat().st_size > max(1024, src.min_total_onnx_bytes // 2):
        _clear_state(src.id)
        return

    if not src.file_mirror_bases and not src.fallback_tar_bz2_urls:
        _set_state(src.id, "failed", progress=0, error="该模型未配置任何镜像源地址，请编辑镜像源或直接手动上传 ZIP")
        return

    staging_dir = models_dir / ".staging" / src.id
    tmp_zip = models_dir / f".{src.archive_name}.tmp"

    shutil.rmtree(staging_dir, ignore_errors=True)
    staging_dir.mkdir(parents=True, exist_ok=True)
    tmp_zip.unlink(missing_ok=True)
    _set_state(src.id, "downloading", progress=1)

    try:
        if src.prefer_tar_first:
            ok = _try_download_from_tar_archive(src, staging_dir)
            if not ok:
                ok = _try_download_from_file_mirrors(src, staging_dir)
        else:
            ok = _try_download_from_file_mirrors(src, staging_dir)
            if not ok:
                ok = _try_download_from_tar_archive(src, staging_dir)
        if not ok:
            raise RuntimeError("所有国内镜像站与兜底线路均拉取失败，请检查网络或在管理后台手动上传 ZIP")

        _set_state(src.id, "downloading", progress=92)
        logger.info(f"[{src.id}] 正在流式打包 {src.archive_name} ...")
        with zipfile.ZipFile(tmp_zip, mode="w", compression=zipfile.ZIP_DEFLATED) as zf:
            for fname in src.required_files:
                zf.write(staging_dir / fname, arcname=fname)

        tmp_zip.replace(target_zip)
        invalidate_sha256_cache(target_zip)
        _clear_state(src.id)
        size_mb = target_zip.stat().st_size / (1024 * 1024)
        logger.info(f"[{src.id}] 端侧离线模型归档就绪 ({size_mb:.1f} MB)")
    except Exception as exc:
        logger.error(f"[{src.id}] 模型初始化失败: {exc}")
        tmp_zip.unlink(missing_ok=True)
        _set_state(src.id, "failed", progress=0, error=str(exc))
    finally:
        shutil.rmtree(staging_dir, ignore_errors=True)


def _run_bootstrap_worker(target_ids: Optional[list[str]] = None, force: bool = False) -> None:
    if not _BOOTSTRAP_LOCK.acquire(blocking=False):
        return
    try:
        entries = list_model_configs()
        if target_ids is not None:
            id_set = set(target_ids)
            entries = [e for e in entries if e.id in id_set]
        for src in entries:
            _ensure_single_model(src, force=force)
    finally:
        _BOOTSTRAP_LOCK.release()


def trigger_stt_models_sync(
    model_ids: Optional[list[str]] = None,
    force: bool = False,
) -> bool:
    """手动或自动触发后台守护线程检查并补齐/强制重拉端侧语音模型"""
    if _BOOTSTRAP_LOCK.locked():
        return False
    worker = threading.Thread(
        target=_run_bootstrap_worker,
        args=(model_ids, force),
        name="dinoroar-stt-model-bootstrap",
        daemon=True,
    )
    worker.start()
    return True


def ensure_stt_models_background() -> None:
    """服务启动钩子：若开启了自动拉取开关，则在后台守护线程异步准备端侧模型"""
    if not settings.stt_auto_download_models:
        logger.info("STT_AUTO_DOWNLOAD_MODELS=false，跳过端侧模型自动预拉取")
        return
    trigger_stt_models_sync()


def delete_model_cache(model_id: str) -> bool:
    """删除指定模型的本地 .zip 缓存文件并重置其运行态"""
    entry = get_model_config(model_id)
    if entry is None:
        return False
    target_zip = get_models_dir() / entry.archive_name
    existed = target_zip.is_file()
    target_zip.unlink(missing_ok=True)
    invalidate_sha256_cache(target_zip)
    _clear_state(model_id)
    return existed


def install_uploaded_model_zip(entry: SttModelConfigEntry, file_stream: BinaryIO) -> tuple[Path, int]:
    """
    流式接收管理员手动上传的 .zip 模型包，防 Zip Slip 路径穿越并校验 required_files 后原子落盘。
    返回 (target_zip_path, size_bytes)；校验失败抛出 ValueError。
    """
    models_dir = get_models_dir()
    upload_tmp = models_dir / f".upload_{entry.id}_{int(time.time())}.zip.tmp"
    staging_dir = models_dir / ".staging" / f"upload_{entry.id}"
    repack_tmp = models_dir / f".{entry.archive_name}.upload.tmp"
    target_zip = models_dir / entry.archive_name

    shutil.rmtree(staging_dir, ignore_errors=True)
    staging_dir.mkdir(parents=True, exist_ok=True)

    try:
        # 1. 流式分块写入临时文件，避免 1GB 内存轻量主机 OOM
        with upload_tmp.open("wb") as out:
            while chunk := file_stream.read(_CHUNK_SIZE):
                out.write(chunk)

        if not zipfile.is_zipfile(upload_tmp):
            raise ValueError("上传的文件不是有效的 ZIP 压缩包")

        required_set = set(entry.required_files)
        extracted_names: set[str] = set()

        # 2. 安全校验路径穿越并按文件名扁平提取所需文件
        with zipfile.ZipFile(upload_tmp, "r") as zf:
            for info in zf.infolist():
                if info.is_dir():
                    continue
                normalized = info.filename.replace("\\", "/")
                if normalized.startswith("/") or ".." in normalized.split("/"):
                    raise ValueError(f"压缩包包含非法路径（存在路径穿越风险）: {info.filename}")
                basename = Path(normalized).name
                if basename in required_set and basename not in extracted_names:
                    with zf.open(info, "r") as src_fp, (staging_dir / basename).open("wb") as dst_fp:
                        shutil.copyfileobj(src_fp, dst_fp, length=_CHUNK_SIZE)
                    extracted_names.add(basename)

        # 3. 通用校验必需文件完整性与最小权重体积
        try:
            validate_extracted_files(entry, staging_dir)
        except RuntimeError as exc:
            raise ValueError(str(exc)) from exc

        # 4. 规范化扁平重打包（确保所有必需文件位于压缩包根目录）并原子替换
        with zipfile.ZipFile(repack_tmp, mode="w", compression=zipfile.ZIP_DEFLATED) as out_zf:
            for fname in entry.required_files:
                out_zf.write(staging_dir / fname, arcname=fname)

        repack_tmp.replace(target_zip)
        invalidate_sha256_cache(target_zip)
        _clear_state(entry.id)
        return target_zip, target_zip.stat().st_size
    finally:
        upload_tmp.unlink(missing_ok=True)
        repack_tmp.unlink(missing_ok=True)
        shutil.rmtree(staging_dir, ignore_errors=True)
